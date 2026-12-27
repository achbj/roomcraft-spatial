package com.achbj.roomcraft.content

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.achbj.roomcraft.ai.FrontierSpatialCopilot
import com.achbj.roomcraft.engine.SpatialAuditEngine
import com.achbj.roomcraft.model.AuditSeverity
import com.achbj.roomcraft.model.DesignGoal
import com.achbj.roomcraft.model.FurnitureCatalog
import com.achbj.roomcraft.model.PlacedItem
import com.achbj.roomcraft.model.RoomPresets
import com.achbj.roomcraft.ui.AiCopilotPanel
import com.achbj.roomcraft.ui.StudioConsolePanel
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.geometry.Offset3D
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val TAG = "RoomCraftStage"

/**
 * Owns all runtime ECS 3D furniture entities and floating 3D audit beacon entities.
 * All entity mutations execute strictly on the main thread.
 */
private class RoomSceneController {
    var root: Entity? = null
    val furnitureEntities = linkedMapOf<String, Entity>()
    val furnitureCatalogIds = mutableMapOf<String, String>()
    val beaconEntities = linkedMapOf<String, Entity>()
    val beaconAssets = mutableMapOf<String, String>()
    private val loadJobs = mutableMapOf<String, Job>()

    var convertDeltaToMeters: ((Offset3D) -> Vector3)? = null

    fun itemIdForHit(hit: Entity?): String? {
        var cursor = hit
        while (cursor != null) {
            for ((itemId, entity) in furnitureEntities) {
                if (cursor.id == entity.id) return itemId
            }
            cursor = cursor.getParent()
        }
        return null
    }

    fun syncScene(
        scope: CoroutineScope,
        items: List<PlacedItem>,
        severityByItemId: Map<String, AuditSeverity>,
        showPins: Boolean,
    ) {
        val sceneRoot = root ?: return
        val desiredIds = items.map { it.id }.toSet()

        // Remove deleted furniture
        val removed = furnitureEntities.keys.filter { it !in desiredIds }
        removed.forEach { id ->
            loadJobs.remove("item_$id")?.cancel()
            furnitureEntities.remove(id)?.destroy(true)
            furnitureCatalogIds.remove(id)
        }

        // Create or update furniture transforms
        items.forEach { item ->
            val existing = furnitureEntities[item.id]
            if (existing != null && furnitureCatalogIds[item.id] == item.catalogId) {
                applyTransform(existing, item.x, item.y, item.z, item.yawDeg, item.scale)
            } else {
                existing?.destroy(true)
                furnitureEntities.remove(item.id)
                furnitureCatalogIds[item.id] = item.catalogId
                val jobKey = "item_${item.id}"
                loadJobs[jobKey]?.cancel()
                loadJobs[jobKey] = scope.launch {
                    var loaded: Entity? = null
                    try {
                        val assetUri = FurnitureCatalog.get(item.catalogId).usdzAsset
                        val entity = Entity.loadSuspend(assetUri)
                        loaded = entity
                        entity.setName(sanitizeEntityName(item.id))
                        applyTransform(entity, item.x, item.y, item.z, item.yawDeg, item.scale)
                        entity.createCollisionShapes(true)
                        entity.enableInteractiveHierarchy()
                        sceneRoot.addChild(entity)
                        furnitureEntities[item.id] = entity
                        loaded = null
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed loading furniture ${item.id} (${item.catalogId})", e)
                    } finally {
                        loaded?.destroy(true)
                    }
                }
            }
        }

        // Sync floating 3D AI Audit beacons above audited items
        val desiredPins = if (showPins) {
            items.mapNotNull { item ->
                val sev = severityByItemId[item.id] ?: return@mapNotNull null
                item to sev
            }
        } else {
            emptyList()
        }
        val desiredPinIds = desiredPins.map { it.first.id }.toSet()

        beaconEntities.keys.filter { it !in desiredPinIds }.forEach { id ->
            loadJobs.remove("pin_$id")?.cancel()
            beaconEntities.remove(id)?.destroy(true)
            beaconAssets.remove(id)
        }

        desiredPins.forEach { (item, severity) ->
            val assetUri = if (severity == AuditSeverity.OPTIMAL) {
                RoomPresets.AUDIT_PIN_OK_ASSET
            } else {
                RoomPresets.AUDIT_PIN_WARN_ASSET
            }
            val cat = FurnitureCatalog.get(item.catalogId)
            val pinY = item.y + cat.heightM * item.scale + 0.16f
            val existingPin = beaconEntities[item.id]
            if (existingPin != null && beaconAssets[item.id] == assetUri) {
                applyTransform(existingPin, item.x, pinY, item.z, item.yawDeg, 1f)
            } else {
                existingPin?.destroy(true)
                beaconEntities.remove(item.id)
                beaconAssets[item.id] = assetUri
                val jobKey = "pin_${item.id}"
                loadJobs[jobKey]?.cancel()
                loadJobs[jobKey] = scope.launch {
                    var loaded: Entity? = null
                    try {
                        val pin = Entity.loadSuspend(assetUri)
                        loaded = pin
                        pin.setName(sanitizeEntityName("pin_${item.id}"))
                        applyTransform(pin, item.x, pinY, item.z, item.yawDeg, 1f)
                        sceneRoot.addChild(pin)
                        beaconEntities[item.id] = pin
                        loaded = null
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed loading audit beacon for ${item.id}", e)
                    } finally {
                        loaded?.destroy(true)
                    }
                }
            }
        }
    }

    fun close() {
        loadJobs.values.forEach { it.cancel() }
        loadJobs.clear()
        furnitureEntities.values.forEach { it.destroy(true) }
        furnitureEntities.clear()
        beaconEntities.values.forEach { it.destroy(true) }
        beaconEntities.clear()
        root?.destroy(true)
        root = null
        convertDeltaToMeters = null
    }
}

private fun sanitizeEntityName(raw: String): String =
    raw.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "entity" }

private fun applyTransform(
    entity: Entity,
    x: Float,
    y: Float,
    z: Float,
    yawDeg: Float,
    scale: Float,
) {
    val transform = entity.components[TransformComponent::class.java]
        ?: TransformComponent().also { entity.components.set(it) }
    transform.setPosition(Vector3(x, y, z))
    transform.setEulerAngles(EulerAngles(0f, yawDeg, 0f))
    transform.setScaleVector(Vector3(scale, scale, scale))
}

private fun Entity.enableInteractiveHierarchy() {
    if (components.has(CollisionComponent::class.java)) {
        components.set(InteractableComponent())
        components.set(HoverEffectComponent())
    }
    getChildren().forEach { it.enableInteractiveHierarchy() }
}

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { RoomSceneController() }

    val initialPreset = remember { RoomPresets.all.first() }
    var activePresetId by remember { mutableStateOf(initialPreset.id) }
    var items by remember { mutableStateOf(initialPreset.items) }
    var selectedItemId by remember { mutableStateOf<String?>(initialPreset.items.firstOrNull()?.id) }
    var selectedGoal by remember { mutableStateOf(DesignGoal.ERGONOMICS) }
    var showPins by remember { mutableStateOf(true) }
    var isAuditing by remember { mutableStateOf(false) }
    var spawnCounter by remember { mutableIntStateOf(2) }
    var auditResult by remember {
        mutableStateOf(SpatialAuditEngine.analyze(initialPreset.items, DesignGoal.ERGONOMICS))
    }

    val latestItems = rememberUpdatedState(items)
    val latestGoal = rememberUpdatedState(selectedGoal)

    fun refreshLocalAudit(updatedItems: List<PlacedItem>, goal: DesignGoal = latestGoal.value) {
        auditResult = SpatialAuditEngine.analyze(updatedItems, goal)
    }

    fun triggerAiAudit(targetItems: List<PlacedItem> = latestItems.value, goal: DesignGoal = latestGoal.value) {
        isAuditing = true
        scope.launch {
            try {
                auditResult = FrontierSpatialCopilot.auditAndRedesign(targetItems, goal)
                showPins = true
            } finally {
                isAuditing = false
            }
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.close() }
    }

    val severityByItemId = remember(auditResult) {
        auditResult.findings.associate { it.itemId to it.severity }
    }

    val leftPanelSize = panelSize(400.dp, Dp.Unspecified)
    val rightPanelSize = panelSize(410.dp, Dp.Unspecified)

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            // Separate pointerInput blocks per SDK contract: tap vs drag
            .pointerInput(context, controller) {
                detectSpatialTapGesture(
                    context,
                    targetedToEntity = TargetEntity.any { controller.itemIdForHit(it) != null },
                ) { event ->
                    controller.itemIdForHit(event.targetEntity)?.let { hitId ->
                        selectedItemId = hitId
                    }
                }
            }
            .pointerInput(context, controller) {
                detectSpatialDragGesture(
                    context,
                    targetedToEntity = TargetEntity.any { controller.itemIdForHit(it) != null },
                ) { event ->
                    val hitId = controller.itemIdForHit(event.targetEntity) ?: return@detectSpatialDragGesture
                    val deltaM = controller.convertDeltaToMeters?.invoke(event.dragAmount) ?: return@detectSpatialDragGesture
                    selectedItemId = hitId
                    val updated = latestItems.value.map { item ->
                        if (item.id == hitId) {
                            item.copy(
                                x = (item.x + deltaM.x).coerceIn(-2.0f, 2.0f),
                                z = (item.z + deltaM.z).coerceIn(-3.0f, -1.0f),
                            )
                        } else {
                            item
                        }
                    }
                    items = updated
                    refreshLocalAudit(updated)
                }
            },
        attachments = {
            AttachmentPanel(
                id = "studio_console",
                size = leftPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                StudioConsolePanel(
                    activePresetId = activePresetId,
                    items = items,
                    selectedItemId = selectedItemId,
                    totalBudgetEur = SpatialAuditEngine.totalBudgetEur(items),
                    onSelectPreset = { preset ->
                        activePresetId = preset.id
                        items = preset.items
                        selectedItemId = preset.items.firstOrNull()?.id
                        refreshLocalAudit(preset.items)
                    },
                    onSpawnCatalogItem = { cat ->
                        val nextId = "${cat.id}_${spawnCounter++}"
                        val offsetX = ((spawnCounter % 5) - 2) * 0.35f
                        val spawned = PlacedItem(
                            id = nextId,
                            catalogId = cat.id,
                            x = offsetX,
                            y = cat.defaultY,
                            z = if (cat.id == "acoustic_panel") -2.74f else -1.85f,
                            yawDeg = 0f,
                        )
                        val updated = items + spawned
                        items = updated
                        selectedItemId = nextId
                        refreshLocalAudit(updated)
                    },
                    onSelectItem = { id -> selectedItemId = id },
                    onRotateSelected = { deltaDeg ->
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val updated = items.map {
                            if (it.id == targetId) it.copy(yawDeg = ((it.yawDeg + deltaDeg) % 360f + 360f) % 360f)
                            else it
                        }
                        items = updated
                        refreshLocalAudit(updated)
                    },
                    onNudgeSelected = { dx, dz ->
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val updated = items.map {
                            if (it.id == targetId) {
                                it.copy(
                                    x = (it.x + dx).coerceIn(-2.0f, 2.0f),
                                    z = (it.z + dz).coerceIn(-3.0f, -1.0f),
                                )
                            } else it
                        }
                        items = updated
                        refreshLocalAudit(updated)
                    },
                    onSnapMonitorToDesk = {
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val desk = items.firstOrNull { it.catalogId == "standing_desk" } ?: return@StudioConsolePanel
                        val updated = items.map {
                            if (it.id == targetId) {
                                it.copy(x = desk.x, y = 0.754f, z = desk.z - 0.08f, yawDeg = desk.yawDeg)
                            } else it
                        }
                        items = updated
                        refreshLocalAudit(updated)
                    },
                    onDeleteSelected = {
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val updated = items.filterNot { it.id == targetId }
                        items = updated
                        selectedItemId = updated.firstOrNull()?.id
                        refreshLocalAudit(updated)
                    },
                )
            }

            AttachmentPanel(
                id = "ai_copilot",
                size = rightPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                AiCopilotPanel(
                    audit = auditResult,
                    selectedGoal = selectedGoal,
                    isAuditing = isAuditing,
                    showPins = showPins,
                    onSelectGoal = { goal ->
                        selectedGoal = goal
                        refreshLocalAudit(items, goal)
                    },
                    onRunAudit = { triggerAiAudit() },
                    onApplyRedesign = {
                        val redesigned = auditResult.redesignedItems
                        items = redesigned
                        activePresetId = "ai_redesigned"
                        showPins = true
                        refreshLocalAudit(redesigned)
                    },
                    onTogglePins = { showPins = !showPins },
                    onFocusItem = { itemId -> selectedItemId = itemId },
                )
            }
        },
        initial = { content, attachments ->
            val rootEntity = Entity().apply { setName("roomcraft_root") }
            controller.root = rootEntity
            content.addEntity(rootEntity)

            controller.convertDeltaToMeters = { pixels ->
                val origin = content.convertPosition(
                    Vector3(0f, 0f, 0f),
                    ViewCoordinateSpace.Local,
                    content.localSpatialCoordinateSpace,
                )
                val end = content.convertPosition(
                    Vector3(pixels.x, pixels.y, pixels.z),
                    ViewCoordinateSpace.Local,
                    content.localSpatialCoordinateSpace,
                )
                Vector3(end.x - origin.x, end.y - origin.y, end.z - origin.z)
            }

            // Position the two curved-wing SpatialUI floating panels cleanly framing the 3D workstation
            attachments.entity("studio_console")?.let { panel ->
                panel.setName("panel_studio_console")
                applyTransform(panel, x = -1.60f, y = 1.48f, z = -2.18f, yawDeg = 24f, scale = 1f)
                rootEntity.addChild(panel)
            }
            attachments.entity("ai_copilot")?.let { panel ->
                panel.setName("panel_ai_copilot")
                applyTransform(panel, x = 1.60f, y = 1.48f, z = -2.18f, yawDeg = -24f, scale = 1f)
                rootEntity.addChild(panel)
            }

            controller.syncScene(scope, items, severityByItemId, showPins)
        },
        update = { _, _ ->
            controller.syncScene(scope, items, severityByItemId, showPins)
        },
    )
}
