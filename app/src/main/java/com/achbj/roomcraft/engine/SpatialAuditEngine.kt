package com.achbj.roomcraft.engine

import com.achbj.roomcraft.model.AuditFinding
import com.achbj.roomcraft.model.AuditSeverity
import com.achbj.roomcraft.model.DesignGoal
import com.achbj.roomcraft.model.FurnitureCatalog
import com.achbj.roomcraft.model.PlacedItem
import com.achbj.roomcraft.model.SpatialAuditResult
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Deterministic 3D ergonomic, lighting, clearance, and collision audit engine.
 * Works both standalone (zero-latency offline guarantee) and as ground-truth measurements
 * fed into the Frontier Multimodal AI Copilot.
 */
object SpatialAuditEngine {

    fun totalBudgetEur(items: List<PlacedItem>): Int =
        items.sumOf { FurnitureCatalog.get(it.catalogId).priceEur }

    fun analyze(
        items: List<PlacedItem>,
        goal: DesignGoal = DesignGoal.ERGONOMICS,
        sourceLabel: String = "Spatial Engine",
    ): SpatialAuditResult {
        val findings = mutableListOf<AuditFinding>()
        var ergonomicPenalty = 0
        var lightingPenalty = 0
        var clearancePenalty = 0

        val desk = items.firstOrNull { it.catalogId == "standing_desk" }
        val chair = items.firstOrNull { it.catalogId == "ergonomic_chair" }
        val monitor = items.firstOrNull { it.catalogId == "monitor_rig" }
        val lamp = items.firstOrNull { it.catalogId == "floor_lamp" }
        val shelf = items.firstOrNull { it.catalogId == "bookshelf" }

        // 1. Chair-to-Desk ergonomic setback & collision check
        if (desk != null && chair != null) {
            val dist = hypot(chair.x - desk.x, chair.z - desk.z)
            val facingDelta = angularDiffDeg(chair.yawDeg, (desk.yawDeg + 180f) % 360f)
            when {
                dist < 0.56f -> {
                    ergonomicPenalty += 34
                    clearancePenalty += 18
                    findings += AuditFinding(
                        id = "chair_collision",
                        itemId = chair.id,
                        severity = AuditSeverity.CRITICAL,
                        title = "Chair overlaps desk leg zone",
                        detail = "Move chair back to 0.68 m setback and square orientation toward screen.",
                        metric = "${"%.2f".format(dist)} m (min 0.58 m)",
                    )
                }
                dist > 0.92f -> {
                    ergonomicPenalty += 18
                    findings += AuditFinding(
                        id = "chair_far",
                        itemId = chair.id,
                        severity = AuditSeverity.WARNING,
                        title = "Chair exceeds reach envelope",
                        detail = "Pull chair closer to 0.68 m from desk centerline for neutral shoulder posture.",
                        metric = "${"%.2f".format(dist)} m (ideal 0.68 m)",
                    )
                }
                facingDelta > 25f -> {
                    ergonomicPenalty += 14
                    findings += AuditFinding(
                        id = "chair_angle",
                        itemId = chair.id,
                        severity = AuditSeverity.WARNING,
                        title = "Chair misaligned with monitor",
                        detail = "Rotate chair to face desk centerline to prevent neck torsion.",
                        metric = "${facingDelta.roundToInt()} deg offset",
                    )
                }
                else -> {
                    findings += AuditFinding(
                        id = "chair_ok",
                        itemId = chair.id,
                        severity = AuditSeverity.OPTIMAL,
                        title = "Ergonomic seating setback verified",
                        detail = "Neutral elbow-to-desk reach and centered viewing axis.",
                        metric = "${"%.2f".format(dist)} m setback",
                    )
                }
            }
        }

        // 2. Floor lamp glare & bias lighting check relative to monitor
        if (monitor != null && lamp != null) {
            val inFrontOfScreen = lamp.z > monitor.z + 0.35f && abs(lamp.x - monitor.x) < 0.65f
            val lampDist = hypot(lamp.x - monitor.x, lamp.z - monitor.z)
            if (inFrontOfScreen) {
                lightingPenalty += 42
                findings += AuditFinding(
                    id = "lamp_glare",
                    itemId = lamp.id,
                    severity = AuditSeverity.CRITICAL,
                    title = "Direct screen glare behind user",
                    detail = "Relocate floor lamp to left bias position (-1.08 m, -2.28 m) off screen reflection axis.",
                    metric = "Glare cone hit",
                )
            } else if (lampDist > 2.0f) {
                lightingPenalty += 18
                findings += AuditFinding(
                    id = "lamp_dim",
                    itemId = lamp.id,
                    severity = AuditSeverity.WARNING,
                    title = "Task lighting too far from desk",
                    detail = "Bring floor lamp within 1.2 m of workstation side for balanced ambient contrast.",
                    metric = "${"%.2f".format(lampDist)} m away",
                )
            } else {
                findings += AuditFinding(
                    id = "lamp_ok",
                    itemId = lamp.id,
                    severity = AuditSeverity.OPTIMAL,
                    title = "Glare-free bias lighting",
                    detail = "Diffused side illumination avoids specular monitor reflections.",
                    metric = "${"%.2f".format(lampDist)} m side bias",
                )
            }
        }

        // 3. Pairwise floor furniture clearance check (excluding desk<->monitor and desk<->chair)
        val floorItems = items.filter {
            val cat = FurnitureCatalog.get(it.catalogId)
            cat.defaultY == 0.0f
        }
        var minClearance = 9.9f
        var crowdedPair: Pair<PlacedItem, PlacedItem>? = null
        for (i in floorItems.indices) {
            for (j in i + 1 until floorItems.size) {
                val a = floorItems[i]
                val b = floorItems[j]
                if ((a.catalogId == "standing_desk" && b.catalogId == "ergonomic_chair") ||
                    (b.catalogId == "standing_desk" && a.catalogId == "ergonomic_chair")
                ) continue
                val gap = footprintGapMeters(a, b)
                if (gap < minClearance) {
                    minClearance = gap
                    crowdedPair = a to b
                }
            }
        }

        if (crowdedPair != null && minClearance < 0.25f) {
            val target = if (crowdedPair.second.catalogId == "bookshelf") crowdedPair.second else crowdedPair.first
            clearancePenalty += 32
            findings += AuditFinding(
                id = "clearance_crowded",
                itemId = target.id,
                severity = if (minClearance < 0.08f) AuditSeverity.CRITICAL else AuditSeverity.WARNING,
                title = "Tight corridor clearance near ${FurnitureCatalog.get(target.catalogId).shortName}",
                detail = "Expand side walkway to >= 0.45 m for comfortable room circulation.",
                metric = "${"%.2f".format(max(0f, minClearance))} m gap",
            )
        } else if (shelf != null) {
            findings += AuditFinding(
                id = "clearance_ok",
                itemId = shelf.id,
                severity = AuditSeverity.OPTIMAL,
                title = "Clear circulation paths",
                detail = "All floor footprints preserve open movement lanes around the workstation.",
                metric = "${"%.2f".format(min(minClearance, 1.5f))} m min gap",
            )
        }

        // 4. Monitor desk surface alignment
        if (desk != null && monitor != null) {
            val dx = abs(monitor.x - desk.x)
            val dy = abs(monitor.y - 0.754f)
            if (dx > 0.45f || dy > 0.08f) {
                ergonomicPenalty += 20
                findings += AuditFinding(
                    id = "monitor_offset",
                    itemId = monitor.id,
                    severity = AuditSeverity.WARNING,
                    title = "Monitor rig off desk centerline",
                    detail = "Snap ultrawide display directly onto desk surface (y = 0.75 m).",
                    metric = "dx=${"%.2f".format(dx)} m",
                )
            } else {
                findings += AuditFinding(
                    id = "monitor_ok",
                    itemId = monitor.id,
                    severity = AuditSeverity.OPTIMAL,
                    title = "Monitor aligned at eye-level deck",
                    detail = "Centered on walnut slab with balanced acoustic speaker spacing.",
                    metric = "0.75 m deck",
                )
            }
        }

        val ergonomicScore = (100 - ergonomicPenalty).coerceIn(20, 100)
        val lightingScore = (100 - lightingPenalty).coerceIn(20, 100)
        val clearanceScore = (100 - clearancePenalty).coerceIn(20, 100)
        val overallScore = ((ergonomicScore * 0.42f) + (lightingScore * 0.28f) + (clearanceScore * 0.30f))
            .roundToInt()
            .coerceIn(0, 100)

        val redesigned = computeOptimalLayout(items, goal)
        val issueCount = findings.count { it.severity != AuditSeverity.OPTIMAL }
        val summary = if (issueCount == 0) {
            "Studio layout passes all ergonomic, glare, and clearance rules (${overallScore}/100)."
        } else {
            "Found $issueCount spatial defect${if (issueCount == 1) "" else "s"} — tap Apply AI Redesign to auto-fix."
        }

        return SpatialAuditResult(
            score = overallScore,
            ergonomicScore = ergonomicScore,
            lightingScore = lightingScore,
            clearanceScore = clearanceScore,
            budgetEur = totalBudgetEur(items),
            sourceLabel = sourceLabel,
            summary = summary,
            findings = findings,
            redesignedItems = redesigned,
        )
    }

    fun computeOptimalLayout(items: List<PlacedItem>, goal: DesignGoal): List<PlacedItem> {
        val deskX = when (goal) {
            DesignGoal.ZERO_GLARE -> 0.08f
            DesignGoal.BUDGET -> 0.0f
            DesignGoal.ERGONOMICS -> 0.0f
        }
        val deskZ = -2.85f
        val deskYaw = if (goal == DesignGoal.ZERO_GLARE) -8f else 0f

        var extraIndex = 0
        return items.map { item ->
            when (item.catalogId) {
                "standing_desk" -> item.copy(x = deskX, y = 0.0f, z = deskZ, yawDeg = deskYaw)
                "monitor_rig" -> item.copy(x = deskX, y = 0.754f, z = deskZ - 0.09f, yawDeg = deskYaw)
                "ergonomic_chair" -> item.copy(
                    x = deskX + if (goal == DesignGoal.ZERO_GLARE) -0.09f else 0.0f,
                    y = 0.0f,
                    z = deskZ + 0.69f,
                    yawDeg = (deskYaw + 180f) % 360f,
                )
                "floor_lamp" -> item.copy(x = deskX - 1.20f, y = 0.0f, z = deskZ + 0.09f, yawDeg = 42f)
                "bookshelf" -> item.copy(x = deskX + 1.48f, y = 0.0f, z = deskZ - 0.05f, yawDeg = -22f)
                "potted_plant" -> item.copy(x = deskX - 1.52f, y = 0.0f, z = deskZ + 0.95f, yawDeg = 12f)
                "acoustic_panel" -> item.copy(x = deskX, y = 1.24f, z = deskZ - 0.42f, yawDeg = deskYaw)
                else -> {
                    val slotX = -1.2f + (extraIndex++ % 4) * 0.8f
                    item.copy(x = slotX, z = -1.55f)
                }
            }
        }
    }

    private fun footprintGapMeters(a: PlacedItem, b: PlacedItem): Float {
        val ca = FurnitureCatalog.get(a.catalogId)
        val cb = FurnitureCatalog.get(b.catalogId)
        val dx = abs(a.x - b.x) - (ca.widthM * a.scale + cb.widthM * b.scale) * 0.5f
        val dz = abs(a.z - b.z) - (ca.depthM * a.scale + cb.depthM * b.scale) * 0.5f
        return when {
            dx > 0f && dz > 0f -> hypot(dx, dz)
            dx > 0f -> dx
            dz > 0f -> dz
            else -> max(dx, dz)
        }
    }

    private fun angularDiffDeg(a: Float, b: Float): Float {
        var diff = ((a - b) % 360f + 540f) % 360f - 180f
        if (diff < -180f) diff += 360f
        return abs(diff)
    }
}
