package com.achbj.roomcraft.content

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.achbj.roomcraft.model.CatalogItem
import com.achbj.roomcraft.model.DesignGoal
import com.achbj.roomcraft.model.FurnitureCatalog
import com.achbj.roomcraft.model.PlacedItem
import com.achbj.roomcraft.model.RoomPresets
import com.achbj.roomcraft.ui.AiCopilotPanel
import com.achbj.roomcraft.ui.StudioConsolePanel
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.GroundShadowComponent
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.PhysicsVelocityComponent
import com.pico.spatial.core.ecs.PhysicsWorldComponent
import com.pico.spatial.core.ecs.RigidBodyComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionResponseMode
import com.pico.spatial.core.ecs.simulation.MassProperties
import com.pico.spatial.core.ecs.simulation.RigidBodyMode
import com.pico.spatial.core.math.Bool3
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import com.pico.spatial.ui.platform.SpatialSoundEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

private const val TAG = "RoomCraftStage"

/**
 * Owns the shared PICO PhysicsWorldComponent, static floor collider, 3D furniture rigid bodies,
 * contact ground shadows, floating AI audit beacons, floor ergonomic zone, and selection halo.
 * All ECS entity and component mutations run strictly on the main thread.
 */
private class RoomSceneController {
    var root: Entity? = null
    var floorCollider: Entity? = null
    val furnitureEntities = linkedMapOf<String, Entity>()
    val furnitureCatalogIds = mutableMapOf<String, String>()
    val beaconEntities = linkedMapOf<String, Entity>()
    val beaconAssets = mutableMapOf<String, String>()
    val beaconBasePos = mutableMapOf<String, Vector3>()
    var selectionRingEntity: Entity? = null
    var ergoZoneEntity: Entity? = null
    private val loadJobs = mutableMapOf<String, Job>()

    var convertDeltaToMeters: ((Offset3D) -> Vector3)? = null

    fun ensureStaticFloorCollider() {
        val sceneRoot = root ?: return
        if (floorCollider != null) return
        try {
            val floor = Entity().apply {
                setName("room_floor_collider")
                applyTransform(this, x = 0f, y = -0.20f, z = -2.50f, yawDeg = 0f, scale = 1f)
                val floorShape = ShapeResource.createBox(Vector3(14f, 0.40f, 14f))
                val floorMat = PhysicsMaterialResource(0.75f, 0.65f, 0.05f)
                components.set(
                    CollisionComponent(
                        collisionShape = listOf(floorShape),
                        physicsMaterial = floorMat,
                        collisionResponseMode = CollisionResponseMode.COLLIDER_FULL,
                    ),
                )
            }
            sceneRoot.addChild(floor)
            floorCollider = floor
        } catch (e: Exception) {
            Log.e(TAG, "Failed creating static room floor collider", e)
        }
    }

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

    fun setAllDynamicModes(dynamicEnabled: Boolean) {
        furnitureEntities.forEach { (id, entity) ->
            val catId = furnitureCatalogIds[id] ?: return@forEach
            val cat = FurnitureCatalog.get(catId)
            val rb = entity.components[RigidBodyComponent::class.java] ?: return@forEach
            val mode = if (dynamicEnabled && cat.isDynamicPhysics) {
                RigidBodyMode.DYNAMIC
            } else {
                RigidBodyMode.KINEMATIC
            }
            rb.rigidBodyMode = mode
            rb.isAffectedByGravity = (mode == RigidBodyMode.DYNAMIC)
            zeroVelocity(entity)
        }
    }

    fun triggerGravityDrop(dropHeightM: Float = 0.38f) {
        furnitureEntities.forEach { (id, entity) ->
            val catId = furnitureCatalogIds[id] ?: return@forEach
            val cat = FurnitureCatalog.get(catId)
            if (!cat.isDynamicPhysics) return@forEach
            val tf = entity.components[TransformComponent::class.java] ?: return@forEach
            val pos = tf.position
            val baseFloorY = if (catId == "monitor_rig") 0.754f else 0.0f
            tf.setPosition(Vector3(pos.x, max(pos.y, baseFloorY) + dropHeightM, pos.z))
            val rb = entity.components[RigidBodyComponent::class.java]
            rb?.rigidBodyMode = RigidBodyMode.DYNAMIC
            rb?.isAffectedByGravity = true
            zeroVelocity(entity)
        }
    }

    /**
     * Reads back live rigid-body positions so UI audit score, 3D pins, and selection ring
     * follow real physics motion when objects drop or collide.
     */
    fun readBackDynamicPoses(currentItems: List<PlacedItem>): List<PlacedItem>? {
        var changed = false
        val updated = currentItems.map { item ->
            val cat = FurnitureCatalog.get(item.catalogId)
            if (!cat.isDynamicPhysics) return@map item
            val entity = furnitureEntities[item.id] ?: return@map item
            val tf = entity.components[TransformComponent::class.java] ?: return@map item
            val pos = tf.position
            val yaw = ((tf.eulerAngles.yaw % 360f) + 360f) % 360f
            // Guard against NaN or runaway bounds
            if (!pos.x.isFinite() || !pos.y.isFinite() || !pos.z.isFinite()) return@map item
            val cx = pos.x.coerceIn(-2.2f, 2.2f)
            val cy = pos.y.coerceIn(0.0f, 2.5f)
            val cz = pos.z.coerceIn(-3.6f, -1.0f)
            val moved = abs(cx - item.x) > 0.015f || abs(cy - item.y) > 0.015f || abs(cz - item.z) > 0.015f ||
                abs(yaw - item.yawDeg) > 1.5f
            if (moved) {
                changed = true
                item.copy(x = cx, y = cy, z = cz, yawDeg = yaw)
            } else {
                item
            }
        }
        return if (changed) updated else null
    }

    fun syncScene(
        scope: CoroutineScope,
        items: List<PlacedItem>,
        selectedItemId: String?,
        severityByItemId: Map<String, AuditSeverity>,
        showPins: Boolean,
        showZones: Boolean,
        physicsEnabled: Boolean,
        writeTransformsToPhysics: Boolean,
    ) {
        val sceneRoot = root ?: return
        ensureStaticFloorCollider()
        val desiredIds = items.map { it.id }.toSet()

        // Remove deleted furniture
        furnitureEntities.keys.filter { it !in desiredIds }.forEach { id ->
            loadJobs.remove("item_$id")?.cancel()
            furnitureEntities.remove(id)?.destroy(true)
            furnitureCatalogIds.remove(id)
        }

        // Create or update furniture entities
        items.forEach { item ->
            val cat = FurnitureCatalog.get(item.catalogId)
            val existing = furnitureEntities[item.id]
            val jobKey = "item_${item.id}"
            if (existing != null && furnitureCatalogIds[item.id] == item.catalogId) {
                if (writeTransformsToPhysics || !physicsEnabled || !cat.isDynamicPhysics) {
                    applyTransform(existing, item.x, item.y, item.z, item.yawDeg, item.scale)
                    if (writeTransformsToPhysics) zeroVelocity(existing)
                }
            } else if (furnitureCatalogIds[item.id] == item.catalogId && loadJobs[jobKey]?.isActive == true) {
                // Already loading this exact catalog asset — do not starve in-flight load during physics updates
            } else {
                existing?.destroy(true)
                furnitureEntities.remove(item.id)
                furnitureCatalogIds[item.id] = item.catalogId
                loadJobs[jobKey]?.cancel()
                loadJobs[jobKey] = scope.launch {
                    var loaded: Entity? = null
                    try {
                        val entity = Entity.loadSuspend(cat.usdzAsset)
                        loaded = entity
                        entity.setName(sanitizeEntityName(item.id))
                        applyTransform(entity, item.x, item.y, item.z, item.yawDeg, item.scale)
                        attachPhysicsAndInteraction(entity, cat, physicsEnabled)
                        entity.enableGroundShadowsHierarchy()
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

        // Sync architectural 3D floor ergonomic clearance zone anchored to standing_desk
        val desk = items.firstOrNull { it.catalogId == "standing_desk" }
        if (showZones && desk != null) {
            val existingZone = ergoZoneEntity
            if (existingZone != null) {
                applyTransform(existingZone, desk.x, 0.0f, desk.z, desk.yawDeg, 1f)
            } else if (loadJobs["ergo_zone"]?.isActive != true) {
                loadJobs["ergo_zone"] = scope.launch {
                    var loaded: Entity? = null
                    try {
                        val zone = Entity.loadSuspend(RoomPresets.ERGO_ZONE_ASSET)
                        loaded = zone
                        zone.setName("ergo_floor_zone")
                        applyTransform(zone, desk.x, 0.0f, desk.z, desk.yawDeg, 1f)
                        sceneRoot.addChild(zone)
                        ergoZoneEntity = zone
                        loaded = null
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed loading ergo_zone", e)
                    } finally {
                        loaded?.destroy(true)
                    }
                }
            }
        } else {
            loadJobs.remove("ergo_zone")?.cancel()
            ergoZoneEntity?.destroy(true)
            ergoZoneEntity = null
        }

        // Sync 3D selection halo around selected furniture footprint
        val selected = items.firstOrNull { it.id == selectedItemId }
        if (showZones && selected != null) {
            val cat = FurnitureCatalog.get(selected.catalogId)
            val radiusScale = (max(cat.widthM, cat.depthM) * 0.62f / 0.46f).coerceIn(0.65f, 1.75f)
            val existingHalo = selectionRingEntity
            if (existingHalo != null) {
                applyTransform(existingHalo, selected.x, 0.0f, selected.z, selected.yawDeg, radiusScale)
            } else if (loadJobs["selection_ring"]?.isActive != true) {
                loadJobs["selection_ring"] = scope.launch {
                    var loaded: Entity? = null
                    try {
                        val ring = Entity.loadSuspend(RoomPresets.SELECTION_RING_ASSET)
                        loaded = ring
                        ring.setName("selection_floor_halo")
                        applyTransform(ring, selected.x, 0.0f, selected.z, selected.yawDeg, radiusScale)
                        sceneRoot.addChild(ring)
                        selectionRingEntity = ring
                        loaded = null
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed loading selection_ring", e)
                    } finally {
                        loaded?.destroy(true)
                    }
                }
            }
        } else {
            loadJobs.remove("selection_ring")?.cancel()
            selectionRingEntity?.destroy(true)
            selectionRingEntity = null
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
            beaconBasePos.remove(id)
        }

        desiredPins.forEach { (item, severity) ->
            val assetUri = if (severity == AuditSeverity.OPTIMAL) {
                RoomPresets.AUDIT_PIN_OK_ASSET
            } else {
                RoomPresets.AUDIT_PIN_WARN_ASSET
            }
            val cat = FurnitureCatalog.get(item.catalogId)
            val pinY = item.y + cat.heightM * item.scale + 0.16f
            beaconBasePos[item.id] = Vector3(item.x, pinY, item.z)

            val existingPin = beaconEntities[item.id]
            val jobKey = "pin_${item.id}"
            if (existingPin != null && beaconAssets[item.id] == assetUri) {
                applyTransform(existingPin, item.x, pinY, item.z, item.yawDeg, 1f)
            } else if (beaconAssets[item.id] == assetUri && loadJobs[jobKey]?.isActive == true) {
                // Keep in-flight beacon load alive during continuous physics pose readback
            } else {
                existingPin?.destroy(true)
                beaconEntities.remove(item.id)
                beaconAssets[item.id] = assetUri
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

    fun tickBeacons(phaseRad: Float) {
        var idx = 0
        beaconEntities.forEach { (itemId, entity) ->
            val base = beaconBasePos[itemId] ?: return@forEach
            val offsetPhase = phaseRad + idx * 0.85f
            val bobY = base.y + 0.024f * sin(offsetPhase.toDouble()).toFloat()
            val spinYaw = ((offsetPhase * 32f) % 360f)
            applyTransform(entity, base.x, bobY, base.z, spinYaw, 1f)
            idx++
        }
    }

    fun close() {
        loadJobs.values.forEach { it.cancel() }
        loadJobs.clear()
        furnitureEntities.values.forEach { it.destroy(true) }
        furnitureEntities.clear()
        beaconEntities.values.forEach { it.destroy(true) }
        beaconEntities.clear()
        beaconBasePos.clear()
        selectionRingEntity?.destroy(true)
        selectionRingEntity = null
        ergoZoneEntity?.destroy(true)
        ergoZoneEntity = null
        floorCollider?.destroy(true)
        floorCollider = null
        root?.destroy(true)
        root = null
        convertDeltaToMeters = null
    }
}

private fun attachPhysicsAndInteraction(
    entity: Entity,
    cat: CatalogItem,
    physicsEnabled: Boolean,
) {
    // 1. Clean floor-anchored box collider aligned to our Y-up [0..heightM] USDZ geometry
    val boxShape = ShapeResource.createBox(
        Vector3(cat.widthM * 0.94f, cat.heightM, cat.depthM * 0.94f),
    ).offsetByTranslation(Vector3(0f, cat.heightM * 0.5f, 0f))

    val material = PhysicsMaterialResource(
        /* staticFriction = */ 0.72f,
        /* dynamicFriction = */ 0.62f,
        /* restitution = */ 0.06f,
    )
    entity.components.set(
        CollisionComponent(
            collisionShape = listOf(boxShape),
            physicsMaterial = material,
            collisionResponseMode = CollisionResponseMode.COLLIDER_FULL,
        ),
    )
    entity.components.set(InteractableComponent())
    entity.components.set(HoverEffectComponent())

    // 2. Native RigidBodyComponent with upright pitch/roll locking (stays realistically upright!)
    val massProps = MassProperties(
        cat.massKg,
        Vector3(cat.massKg * 0.15f, cat.massKg * 0.12f, cat.massKg * 0.15f),
        Vector3(0f, cat.heightM * 0.35f, 0f),
        com.pico.spatial.core.math.Quat.identity(),
    )
    val bodyMode = if (physicsEnabled && cat.isDynamicPhysics) {
        RigidBodyMode.DYNAMIC
    } else {
        RigidBodyMode.KINEMATIC
    }
    val rb = RigidBodyComponent(massProps, bodyMode).apply {
        isAffectedByGravity = (bodyMode == RigidBodyMode.DYNAMIC)
        isRotationLocked = Bool3(true, false, true)
        linearDamping = 2.4f
        angularDamping = 3.8f
    }
    entity.components.set(rb)
    entity.components.set(PhysicsVelocityComponent(Vector3(0f, 0f, 0f), Vector3(0f, 0f, 0f)))
}

private fun zeroVelocity(entity: Entity) {
    val vel = entity.components[PhysicsVelocityComponent::class.java] ?: return
    vel.linearVelocity = Vector3(0f, 0f, 0f)
    vel.angularVelocity = Vector3(0f, 0f, 0f)
}

private fun Entity.enableGroundShadowsHierarchy() {
    components.set(GroundShadowComponent(castsShadowEnabled = true, receivesShadowEnabled = true))
    getChildren().forEach { it.enableGroundShadowsHierarchy() }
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

private fun lerpAngleDeg(fromDeg: Float, toDeg: Float, t: Float): Float {
    var diff = ((toDeg - fromDeg) % 360f + 540f) % 360f - 180f
    if (diff < -180f) diff += 360f
    return ((fromDeg + diff * t) % 360f + 360f) % 360f
}

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val audioPlayer = LocalAudioEffectPlayer.current
    val controller = remember { RoomSceneController() }

    val initialPreset = remember { RoomPresets.all.first() }
    var activePresetId by remember { mutableStateOf(initialPreset.id) }
    var items by remember { mutableStateOf(initialPreset.items) }
    var selectedItemId by remember { mutableStateOf<String?>(initialPreset.items.firstOrNull()?.id) }
    var selectedGoal by remember { mutableStateOf(DesignGoal.ERGONOMICS) }
    var showPins by remember { mutableStateOf(true) }
    var showZones by remember { mutableStateOf(true) }
    var physicsEnabled by remember { mutableStateOf(true) }
    var isAuditing by remember { mutableStateOf(false) }
    var isAnimatingLayout by remember { mutableStateOf(false) }
    var writeTransformNonce by remember { mutableIntStateOf(0) }
    var spawnCounter by remember { mutableIntStateOf(2) }
    var transitionJob by remember { mutableStateOf<Job?>(null) }
    var auditResult by remember {
        mutableStateOf(SpatialAuditEngine.analyze(initialPreset.items, DesignGoal.ERGONOMICS))
    }

    val latestItems = rememberUpdatedState(items)
    val latestGoal = rememberUpdatedState(selectedGoal)
    val latestPhysicsEnabled = rememberUpdatedState(physicsEnabled)

    fun refreshLocalAudit(updatedItems: List<PlacedItem>, goal: DesignGoal = latestGoal.value) {
        auditResult = SpatialAuditEngine.analyze(updatedItems, goal)
    }

    /** Temporarily switches to KINEMATIC during glide animation, then restores live DYNAMIC physics! */
    fun animateToLayout(targetItems: List<PlacedItem>, onDone: () -> Unit = {}) {
        transitionJob?.cancel()
        isAnimatingLayout = true
        controller.setAllDynamicModes(false)
        val startById = latestItems.value.associateBy { it.id }
        val steps = 22
        val stepDelayMs = 26L
        transitionJob = scope.launch {
            try {
                for (step in 1..steps) {
                    val u = step.toFloat() / steps.toFloat()
                    val eased = 1f - (1f - u).toDouble().pow(3.0).toFloat()
                    val frame = targetItems.map { target ->
                        val start = startById[target.id]
                        if (start != null && start.catalogId == target.catalogId) {
                            target.copy(
                                x = start.x + (target.x - start.x) * eased,
                                y = start.y + (target.y - start.y) * eased,
                                z = start.z + (target.z - start.z) * eased,
                                yawDeg = lerpAngleDeg(start.yawDeg, target.yawDeg, eased),
                            )
                        } else {
                            target
                        }
                    }
                    items = frame
                    writeTransformNonce++
                    if (step < steps) delay(stepDelayMs)
                }
                items = targetItems
                writeTransformNonce++
                refreshLocalAudit(targetItems)
                onDone()
            } finally {
                isAnimatingLayout = false
                controller.setAllDynamicModes(latestPhysicsEnabled.value)
            }
        }
    }

    fun triggerAiAudit(targetItems: List<PlacedItem> = latestItems.value, goal: DesignGoal = latestGoal.value) {
        isAuditing = true
        scope.launch {
            try {
                auditResult = FrontierSpatialCopilot.auditAndRedesign(targetItems, goal)
                showPins = true
                audioPlayer.playSystem(SpatialSoundEffect.StateSuccess)
            } finally {
                isAuditing = false
            }
        }
    }

    // Gentle live beacon animation loop (~20 Hz)
    LaunchedEffect(controller, showPins) {
        if (!showPins) return@LaunchedEffect
        var phase = 0f
        while (isActive) {
            controller.tickBeacons(phase)
            phase = (phase + 0.14f) % (2f * PI.toFloat())
            delay(50L)
        }
    }

    // Live rigid-body physics readback loop (~12 Hz) so audit score & pins track real gravity/collisions
    LaunchedEffect(controller, physicsEnabled, isAnimatingLayout) {
        if (!physicsEnabled || isAnimatingLayout) return@LaunchedEffect
        while (isActive) {
            delay(85L)
            val synced = controller.readBackDynamicPoses(latestItems.value)
            if (synced != null) {
                items = synced
                refreshLocalAudit(synced)
            }
        }
    }

    DisposableEffect(controller) {
        onDispose {
            transitionJob?.cancel()
            controller.close()
        }
    }

    val severityByItemId = remember(auditResult) {
        auditResult.findings.associate { it.itemId to it.severity }
    }

    val leftPanelSize = panelSize(400.dp, Dp.Unspecified)
    val rightPanelSize = panelSize(410.dp, Dp.Unspecified)
    var lastAppliedNonce by remember { mutableIntStateOf(-1) }

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(context, controller) {
                detectSpatialTapGesture(
                    context,
                    targetedToEntity = TargetEntity.any { controller.itemIdForHit(it) != null },
                ) { event ->
                    controller.itemIdForHit(event.targetEntity)?.let { hitId ->
                        if (selectedItemId != hitId) {
                            selectedItemId = hitId
                            audioPlayer.playSystem(SpatialSoundEffect.StateSelected)
                        }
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
                    transitionJob?.cancel()
                    selectedItemId = hitId
                    val updated = latestItems.value.map { item ->
                        if (item.id == hitId) {
                            item.copy(
                                x = (item.x + deltaM.x).coerceIn(-2.0f, 2.0f),
                                z = (item.z + deltaM.z).coerceIn(-3.4f, -1.2f),
                            )
                        } else {
                            item
                        }
                    }
                    items = updated
                    writeTransformNonce++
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
                    physicsEnabled = physicsEnabled,
                    onSelectPreset = { preset ->
                        activePresetId = preset.id
                        selectedItemId = preset.items.firstOrNull()?.id
                        audioPlayer.playSystem(SpatialSoundEffect.StateSelected)
                        animateToLayout(preset.items)
                    },
                    onSpawnCatalogItem = { cat ->
                        val nextId = "${cat.id}_${spawnCounter++}"
                        val offsetX = ((spawnCounter % 5) - 2) * 0.35f
                        // Gravity Drop-In Spawn when live physics is enabled!
                        val dropOffset = if (physicsEnabled && cat.isDynamicPhysics) 0.44f else 0.0f
                        val desk = items.firstOrNull { it.catalogId == "standing_desk" }
                        val spawnX = if (cat.id == "monitor_rig" && desk != null) desk.x else offsetX
                        val spawnZ = when {
                            cat.id == "acoustic_panel" -> -3.22f
                            cat.id == "monitor_rig" && desk != null -> desk.z - 0.09f
                            else -> -2.20f
                        }
                        val spawned = PlacedItem(
                            id = nextId,
                            catalogId = cat.id,
                            x = spawnX,
                            y = cat.defaultY + dropOffset,
                            z = spawnZ,
                            yawDeg = 0f,
                        )
                        val updated = items + spawned
                        items = updated
                        selectedItemId = nextId
                        audioPlayer.playSystem(SpatialSoundEffect.StateSuccess)
                        refreshLocalAudit(updated)
                    },
                    onSelectItem = { id ->
                        selectedItemId = id
                        audioPlayer.playSystem(SpatialSoundEffect.StateSelected)
                    },
                    onRotateSelected = { deltaDeg ->
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val updated = items.map {
                            if (it.id == targetId) it.copy(yawDeg = ((it.yawDeg + deltaDeg) % 360f + 360f) % 360f)
                            else it
                        }
                        items = updated
                        writeTransformNonce++
                        refreshLocalAudit(updated)
                    },
                    onNudgeSelected = { dx, dz ->
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val updated = items.map {
                            if (it.id == targetId) {
                                it.copy(
                                    x = (it.x + dx).coerceIn(-2.0f, 2.0f),
                                    z = (it.z + dz).coerceIn(-3.4f, -1.2f),
                                )
                            } else it
                        }
                        items = updated
                        writeTransformNonce++
                        refreshLocalAudit(updated)
                    },
                    onSnapMonitorToDesk = {
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val desk = items.firstOrNull { it.catalogId == "standing_desk" } ?: return@StudioConsolePanel
                        val updated = items.map {
                            if (it.id == targetId) {
                                it.copy(x = desk.x, y = 0.754f, z = desk.z - 0.09f, yawDeg = desk.yawDeg)
                            } else it
                        }
                        items = updated
                        writeTransformNonce++
                        audioPlayer.playSystem(SpatialSoundEffect.StateSuccess)
                        refreshLocalAudit(updated)
                    },
                    onDeleteSelected = {
                        val targetId = selectedItemId ?: return@StudioConsolePanel
                        val updated = items.filterNot { it.id == targetId }
                        items = updated
                        selectedItemId = updated.firstOrNull()?.id
                        audioPlayer.playSystem(SpatialSoundEffect.OpClose)
                        refreshLocalAudit(updated)
                    },
                    onTogglePhysics = {
                        physicsEnabled = !physicsEnabled
                        controller.setAllDynamicModes(physicsEnabled)
                        audioPlayer.playSystem(if (physicsEnabled) SpatialSoundEffect.StateOn else SpatialSoundEffect.StateOff)
                    },
                    onDropPhysicsTest = {
                        transitionJob?.cancel()
                        isAnimatingLayout = false
                        physicsEnabled = true
                        controller.triggerGravityDrop(dropHeightM = 0.40f)
                        audioPlayer.playSystem(SpatialSoundEffect.OpDragBegin)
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
                    showZones = showZones,
                    onSelectGoal = { goal ->
                        selectedGoal = goal
                        audioPlayer.playSystem(SpatialSoundEffect.StateSelected)
                        refreshLocalAudit(items, goal)
                    },
                    onRunAudit = { triggerAiAudit() },
                    onApplyRedesign = {
                        val redesigned = auditResult.redesignedItems
                        activePresetId = "ai_redesigned"
                        showPins = true
                        showZones = true
                        animateToLayout(redesigned) {
                            audioPlayer.playSystem(SpatialSoundEffect.StateSuccess)
                        }
                    },
                    onTogglePins = {
                        showPins = !showPins
                        audioPlayer.playSystem(if (showPins) SpatialSoundEffect.StateOn else SpatialSoundEffect.StateOff)
                    },
                    onToggleZones = {
                        showZones = !showZones
                        audioPlayer.playSystem(if (showZones) SpatialSoundEffect.StateOn else SpatialSoundEffect.StateOff)
                    },
                    onFocusItem = { itemId ->
                        selectedItemId = itemId
                        audioPlayer.playSystem(SpatialSoundEffect.StateSelected)
                    },
                )
            }
        },
        initial = { content, attachments ->
            val rootEntity = Entity().apply {
                setName("roomcraft_root")
                // Shared native PICO PhysicsWorldComponent so floor + all furniture collide in one world!
                components.set(PhysicsWorldComponent())
            }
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

            controller.syncScene(
                scope = scope,
                items = items,
                selectedItemId = selectedItemId,
                severityByItemId = severityByItemId,
                showPins = showPins,
                showZones = showZones,
                physicsEnabled = physicsEnabled,
                writeTransformsToPhysics = true,
            )
            lastAppliedNonce = writeTransformNonce
        },
        update = { _, _ ->
            val shouldPushTransforms = writeTransformNonce != lastAppliedNonce
            if (shouldPushTransforms) lastAppliedNonce = writeTransformNonce
            controller.syncScene(
                scope = scope,
                items = items,
                selectedItemId = selectedItemId,
                severityByItemId = severityByItemId,
                showPins = showPins,
                showZones = showZones,
                physicsEnabled = physicsEnabled,
                writeTransformsToPhysics = shouldPushTransforms,
            )
        },
    )
}
