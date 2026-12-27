package com.achbj.roomcraft.model

enum class FurnitureCategory(val label: String) {
    WORKSTATION("Workstation"),
    SEATING("Seating"),
    LIGHTING("Lighting"),
    STORAGE("Storage"),
    ACOUSTICS("Acoustics"),
    DECOR("Biophilic"),
}

data class CatalogItem(
    val id: String,
    val displayName: String,
    val shortName: String,
    val usdzAsset: String,
    val category: FurnitureCategory,
    val widthM: Float,
    val heightM: Float,
    val depthM: Float,
    val defaultY: Float,
    val priceEur: Int,
    val massKg: Float,
    val isDynamicPhysics: Boolean,
    val summary: String,
)

data class PlacedItem(
    val id: String, // SDK-safe underscore identifier (never hyphens)
    val catalogId: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawDeg: Float = 0f,
    val scale: Float = 1f,
)

data class PhysicsTelemetry(
    val enabled: Boolean = true,
    val dynamicBodyCount: Int = 5,
    val totalMassKg: Float = 120.0f,
    val peakSpeedMs: Float = 0.0f,
    val isSettled: Boolean = true,
    val dropTestCount: Int = 0,
    val impulseTestCount: Int = 0,
)

enum class AuditSeverity {
    CRITICAL,
    WARNING,
    OPTIMAL,
}

data class AuditFinding(
    val id: String,
    val itemId: String,
    val severity: AuditSeverity,
    val title: String,
    val detail: String,
    val metric: String,
)

data class SpatialAuditResult(
    val score: Int,
    val ergonomicScore: Int,
    val lightingScore: Int,
    val clearanceScore: Int,
    val budgetEur: Int,
    val sourceLabel: String,
    val summary: String,
    val findings: List<AuditFinding>,
    val redesignedItems: List<PlacedItem>,
)

enum class DesignGoal(val label: String, val promptHint: String) {
    ERGONOMICS("Ergonomics", "Optimize desk-to-chair setback (0.62-0.75m), monitor eye alignment, and 0.85m+ walkway clearance."),
    ZERO_GLARE("Zero Glare", "Position workstation perpendicular to the left window (-X wall) and place warm bias lamp beside monitor."),
    BUDGET("Compact", "Keep layout tight, balanced, and clutter-free with clear acoustic framing behind the workstation."),
}

data class RoomPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val items: List<PlacedItem>,
)

object FurnitureCatalog {
    val items: List<CatalogItem> = listOf(
        CatalogItem(
            id = "standing_desk",
            displayName = "Walnut Standing Desk",
            shortName = "Desk",
            usdzAsset = "asset://models/standing_desk.usdz",
            category = FurnitureCategory.WORKSTATION,
            widthM = 1.40f,
            heightM = 0.754f,
            depthM = 0.72f,
            defaultY = 0.0f,
            priceEur = 540,
            massKg = 38.0f,
            isDynamicPhysics = false, // Static/kinematic support surface so monitor lands solidly on top
            summary = "140x72 cm walnut slab with steel T-frame",
        ),
        CatalogItem(
            id = "ergonomic_chair",
            displayName = "Ergonomic Mesh Chair",
            shortName = "Chair",
            usdzAsset = "asset://models/ergonomic_chair.usdz",
            category = FurnitureCategory.SEATING,
            widthM = 0.64f,
            heightM = 1.125f,
            depthM = 0.58f,
            defaultY = 0.0f,
            priceEur = 380,
            massKg = 16.5f,
            isDynamicPhysics = true,
            summary = "Breathable mesh with teal lumbar support",
        ),
        CatalogItem(
            id = "monitor_rig",
            displayName = "34\" Ultrawide Studio Rig",
            shortName = "Monitor",
            usdzAsset = "asset://models/monitor_rig.usdz",
            category = FurnitureCategory.WORKSTATION,
            widthM = 1.14f,
            heightM = 0.515f,
            depthM = 0.36f,
            defaultY = 0.754f,
            priceEur = 690,
            massKg = 11.0f,
            isDynamicPhysics = true,
            summary = "Ultrawide display, studio monitors & keyboard",
        ),
        CatalogItem(
            id = "floor_lamp",
            displayName = "Nordic Brass Floor Lamp",
            shortName = "Lamp",
            usdzAsset = "asset://models/floor_lamp.usdz",
            category = FurnitureCategory.LIGHTING,
            widthM = 0.40f,
            heightM = 1.49f,
            depthM = 0.57f,
            defaultY = 0.0f,
            priceEur = 165,
            massKg = 9.5f,
            isDynamicPhysics = true,
            summary = "Travertine base & warm linen bias diffuser",
        ),
        CatalogItem(
            id = "bookshelf",
            displayName = "Nordic Oak Bookshelf",
            shortName = "Shelf",
            usdzAsset = "asset://models/bookshelf.usdz",
            category = FurnitureCategory.STORAGE,
            widthM = 0.89f,
            heightM = 1.46f,
            depthM = 0.33f,
            defaultY = 0.0f,
            priceEur = 240,
            massKg = 32.0f,
            isDynamicPhysics = true,
            summary = "4-tier oak shelving with books & ceramics",
        ),
        CatalogItem(
            id = "potted_plant",
            displayName = "Terracotta Studio Plant",
            shortName = "Plant",
            usdzAsset = "asset://models/potted_plant.usdz",
            category = FurnitureCategory.DECOR,
            widthM = 0.57f,
            heightM = 0.91f,
            depthM = 0.54f,
            defaultY = 0.0f,
            priceEur = 75,
            massKg = 8.5f,
            isDynamicPhysics = true,
            summary = "Biophilic greenery for visual comfort",
        ),
        CatalogItem(
            id = "acoustic_panel",
            displayName = "Oak Slat Acoustic Panel",
            shortName = "Acoustic",
            usdzAsset = "asset://models/acoustic_panel.usdz",
            category = FurnitureCategory.ACOUSTICS,
            widthM = 1.16f,
            heightM = 0.78f,
            depthM = 0.05f,
            defaultY = 1.12f,
            priceEur = 135,
            massKg = 4.5f,
            isDynamicPhysics = false, // Wall-mounted acoustic panel
            summary = "15-slat oak sound absorption panel",
        ),
    )

    private val byId = items.associateBy { it.id }

    fun get(id: String): CatalogItem = byId[id] ?: items.first()
}

object RoomPresets {
    const val AUDIT_PIN_WARN_ASSET = "asset://models/audit_pin_warn.usdz"
    const val AUDIT_PIN_OK_ASSET = "asset://models/audit_pin_ok.usdz"
    const val SELECTION_RING_ASSET = "asset://models/selection_ring.usdz"
    const val ERGO_ZONE_ASSET = "asset://models/ergo_zone.usdz"

    val all: List<RoomPreset> = listOf(
        // Default preset intentionally showcases real spatial defects for live AI Audit -> Redesign demo!
        RoomPreset(
            id = "draft_audit",
            name = "Draft (Audit)",
            subtitle = "3 ergonomic & glare issues ready for AI fix",
            items = listOf(
                PlacedItem("desk_1", "standing_desk", x = -0.05f, y = 0.0f, z = -2.85f, yawDeg = 0f),
                PlacedItem("monitor_1", "monitor_rig", x = -0.05f, y = 0.754f, z = -2.92f, yawDeg = 0f),
                // Issue 1: Chair tucked too close & angled awkwardly against desk
                PlacedItem("chair_1", "ergonomic_chair", x = -0.10f, y = 0.0f, z = -2.42f, yawDeg = 148f),
                // Issue 2: Lamp sits off-center in front of monitor glare cone
                PlacedItem("lamp_1", "floor_lamp", x = 0.42f, y = 0.0f, z = -2.28f, yawDeg = 195f),
                // Issue 3: Bookshelf crowding right side of desk (<0.20m clearance)
                PlacedItem("shelf_1", "bookshelf", x = 1.02f, y = 0.0f, z = -2.78f, yawDeg = -18f),
                PlacedItem("plant_1", "potted_plant", x = -1.16f, y = 0.0f, z = -2.68f, yawDeg = 15f),
                PlacedItem("acoustic_1", "acoustic_panel", x = -0.05f, y = 1.18f, z = -3.26f, yawDeg = 0f),
            ),
        ),
        RoomPreset(
            id = "focus_studio",
            name = "Focus Studio",
            subtitle = "Balanced Nordic workstation with zero glare",
            items = listOf(
                PlacedItem("desk_1", "standing_desk", x = 0.0f, y = 0.0f, z = -2.85f, yawDeg = 0f),
                PlacedItem("monitor_1", "monitor_rig", x = 0.0f, y = 0.754f, z = -2.94f, yawDeg = 0f),
                PlacedItem("chair_1", "ergonomic_chair", x = 0.0f, y = 0.0f, z = -2.16f, yawDeg = 180f),
                PlacedItem("lamp_1", "floor_lamp", x = -1.20f, y = 0.0f, z = -2.76f, yawDeg = 42f),
                PlacedItem("shelf_1", "bookshelf", x = 1.48f, y = 0.0f, z = -2.88f, yawDeg = -22f),
                PlacedItem("plant_1", "potted_plant", x = -1.52f, y = 0.0f, z = -1.90f, yawDeg = 12f),
                PlacedItem("acoustic_1", "acoustic_panel", x = 0.0f, y = 1.24f, z = -3.26f, yawDeg = 0f),
            ),
        ),
        RoomPreset(
            id = "ml_lab",
            name = "ML Lab",
            subtitle = "Wide angled desk with acoustic & archive zone",
            items = listOf(
                PlacedItem("desk_1", "standing_desk", x = -0.15f, y = 0.0f, z = -2.80f, yawDeg = 10f),
                PlacedItem("monitor_1", "monitor_rig", x = -0.17f, y = 0.754f, z = -2.88f, yawDeg = 10f),
                PlacedItem("chair_1", "ergonomic_chair", x = -0.03f, y = 0.0f, z = -2.12f, yawDeg = 190f),
                PlacedItem("lamp_1", "floor_lamp", x = -1.38f, y = 0.0f, z = -2.68f, yawDeg = 52f),
                PlacedItem("shelf_1", "bookshelf", x = 1.38f, y = 0.0f, z = -2.88f, yawDeg = -28f),
                PlacedItem("plant_1", "potted_plant", x = 1.22f, y = 0.0f, z = -2.02f, yawDeg = -15f),
                PlacedItem("acoustic_1", "acoustic_panel", x = -0.20f, y = 1.24f, z = -3.22f, yawDeg = 10f),
            ),
        ),
    )
}
