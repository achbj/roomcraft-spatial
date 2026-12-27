package com.achbj.roomcraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.achbj.roomcraft.model.AuditFinding
import com.achbj.roomcraft.model.AuditSeverity
import com.achbj.roomcraft.model.CatalogItem
import com.achbj.roomcraft.model.DesignGoal
import com.achbj.roomcraft.model.FurnitureCatalog
import com.achbj.roomcraft.model.PhysicsTelemetry
import com.achbj.roomcraft.model.PlacedItem
import com.achbj.roomcraft.model.RoomPreset
import com.achbj.roomcraft.model.RoomPresets
import com.achbj.roomcraft.model.SpatialAuditResult
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material

private val PanelShape = RoundedCornerShape(28.dp)
private val CardShape = RoundedCornerShape(16.dp)
private val ChipShape = RoundedCornerShape(12.dp)

@Composable
fun StudioConsolePanel(
    activePresetId: String,
    items: List<PlacedItem>,
    selectedItemId: String?,
    totalBudgetEur: Int,
    physicsTelemetry: PhysicsTelemetry,
    onSelectPreset: (RoomPreset) -> Unit,
    onSpawnCatalogItem: (CatalogItem) -> Unit,
    onSelectItem: (String) -> Unit,
    onRotateSelected: (Float) -> Unit,
    onNudgeSelected: (Float, Float) -> Unit,
    onSnapMonitorToDesk: () -> Unit,
    onDeleteSelected: () -> Unit,
    onTogglePhysics: () -> Unit,
    onDropPhysicsTest: () -> Unit,
    onImpulsePhysicsTest: () -> Unit,
) {
    val selected = items.firstOrNull { it.id == selectedItemId }
    val selectedCatalog = selected?.let { FurnitureCatalog.get(it.catalogId) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PanelShape)
            .backgroundMaterial(enable = true, style = Material.Regular)
            .border(1.dp, PicoTheme.colorScheme.dividerLine, PanelShape)
            .padding(22.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "RoomCraft Spatial",
                    style = PicoTheme.typography.titleLarge,
                    color = PicoTheme.colorScheme.labelPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "3D Passthrough Studio · ${items.size} items · €${totalBudgetEur}",
                    style = PicoTheme.typography.bodySmall,
                    color = PicoTheme.colorScheme.labelSecondary,
                )
            }
        }

        // Preset selector
        SectionTitle("Room Presets")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoomPresets.all.forEach { preset ->
                val isSelected = preset.id == activePresetId
                SelectableChip(
                    label = preset.name,
                    selected = isSelected,
                    modifier = Modifier.weight(1f),
                    contentDesc = "Preset ${preset.name}",
                    onClick = { onSelectPreset(preset) },
                )
            }
        }

        // Real Rigid-Body Physics bar + live telemetry readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle("Real Physics (-9.81 m/s²)")
            SelectableChip(
                label = if (physicsTelemetry.enabled) "Mode: Live" else "Mode: Snap",
                selected = physicsTelemetry.enabled,
                contentDesc = "Toggle Live Rigid Body Physics",
                onClick = onTogglePhysics,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ChipShape)
                .background(PicoTheme.colorScheme.fillSecondary)
                .border(1.dp, PicoTheme.colorScheme.dividerLine, ChipShape)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${physicsTelemetry.dynamicBodyCount} dynamic · ${"%.0f".format(physicsTelemetry.totalMassKg)} kg",
                style = PicoTheme.typography.bodySmall,
                color = PicoTheme.colorScheme.labelSecondary,
            )
            val stateLabel = when {
                !physicsTelemetry.enabled -> "Kinematic Snap"
                physicsTelemetry.isSettled -> "Settled · 0.00 m/s"
                else -> "Active · ${"%.2f".format(physicsTelemetry.peakSpeedMs)} m/s"
            }
            Text(
                text = stateLabel,
                style = PicoTheme.typography.labelMedium,
                color = if (physicsTelemetry.enabled && !physicsTelemetry.isSettled) {
                    PicoTheme.colorScheme.alert
                } else {
                    PicoTheme.colorScheme.interaction
                },
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onDropPhysicsTest,
                size = ButtonDefaults.Regular,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Trigger Gravity Drop Test" },
            ) {
                Text("Gravity Drop")
            }
            Button(
                onClick = onImpulsePhysicsTest,
                size = ButtonDefaults.Regular,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Trigger Stability Impulse Test" },
            ) {
                Text("Impulse Test")
            }
        }

        // Furniture spawn catalog
        SectionTitle("Drop 3D Furniture (Gravity Spawn)")
        val rows = FurnitureCatalog.items.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { cat ->
                        CatalogSpawnCard(
                            item = cat,
                            modifier = Modifier.weight(1f),
                            onClick = { onSpawnCatalogItem(cat) },
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Selected item inspector
        SectionTitle("Selected 3D Object")
        if (selected != null && selectedCatalog != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(PicoTheme.colorScheme.fillSecondary)
                    .border(1.dp, PicoTheme.colorScheme.dividerLine, CardShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = selectedCatalog.displayName,
                            style = PicoTheme.typography.titleSmall,
                            color = PicoTheme.colorScheme.labelPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Pos (${"%.2f".format(selected.x)}, ${"%.2f".format(selected.y)}, ${"%.2f".format(selected.z)}) m · ${selectedCatalog.massKg} kg",
                            style = PicoTheme.typography.bodySmall,
                            color = PicoTheme.colorScheme.labelSecondary,
                        )
                    }
                    Text(
                        text = "€${selectedCatalog.priceEur}",
                        style = PicoTheme.typography.labelLarge,
                        color = PicoTheme.colorScheme.interaction,
                        fontWeight = FontWeight.Bold,
                    )
                }

                // Rotation & nudge controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SmallActionButton("-15°", Modifier.weight(1f)) { onRotateSelected(-15f) }
                    SmallActionButton("+15°", Modifier.weight(1f)) { onRotateSelected(15f) }
                    SmallActionButton("←", Modifier.weight(0.75f)) { onNudgeSelected(-0.15f, 0f) }
                    SmallActionButton("→", Modifier.weight(0.75f)) { onNudgeSelected(0.15f, 0f) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SmallActionButton("Forward", Modifier.weight(1f)) { onNudgeSelected(0f, -0.15f) }
                    SmallActionButton("Back", Modifier.weight(1f)) { onNudgeSelected(0f, 0.15f) }
                    if (selected.catalogId == "monitor_rig") {
                        SmallActionButton("Snap Desk", Modifier.weight(1.1f)) { onSnapMonitorToDesk() }
                    }
                    SmallActionButton(
                        label = "Remove",
                        modifier = Modifier.weight(1f),
                        accentColor = PicoTheme.colorScheme.error,
                    ) { onDeleteSelected() }
                }
            }
        } else {
            // Quick item picker chips when nothing selected
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items.take(4).forEach { placed ->
                    val label = FurnitureCatalog.get(placed.catalogId).shortName
                    SelectableChip(
                        label = label,
                        selected = false,
                        modifier = Modifier.weight(1f),
                        contentDesc = "Select $label",
                        onClick = { onSelectItem(placed.id) },
                    )
                }
            }
        }

        Text(
            text = "Pinch or drag any 3D object directly in the room to move it.",
            style = PicoTheme.typography.bodyTiny,
            color = PicoTheme.colorScheme.labelTertiary,
        )
    }
}

@Composable
fun AiCopilotPanel(
    audit: SpatialAuditResult,
    selectedGoal: DesignGoal,
    isAuditing: Boolean,
    showPins: Boolean,
    showZones: Boolean,
    onSelectGoal: (DesignGoal) -> Unit,
    onRunAudit: () -> Unit,
    onApplyRedesign: () -> Unit,
    onTogglePins: () -> Unit,
    onToggleZones: () -> Unit,
    onFocusItem: (String) -> Unit,
) {
    val scoreColor = when {
        audit.score >= 85 -> PicoTheme.colorScheme.interaction
        audit.score >= 65 -> PicoTheme.colorScheme.alert
        else -> PicoTheme.colorScheme.error
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PanelShape)
            .backgroundMaterial(enable = true, style = Material.Regular)
            .border(1.dp, PicoTheme.colorScheme.dividerLine, PanelShape)
            .padding(22.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header + Score pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "AI Spatial Architect",
                    style = PicoTheme.typography.titleLarge,
                    color = PicoTheme.colorScheme.labelPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = audit.sourceLabel,
                    style = PicoTheme.typography.bodySmall,
                    color = PicoTheme.colorScheme.labelSecondary,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(scoreColor)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${audit.score}/100",
                    style = PicoTheme.typography.titleMedium,
                    color = PicoTheme.colorScheme.labelPrimaryLight,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Sub-metric strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricTile("Ergo", "${audit.ergonomicScore}", Modifier.weight(1f))
            MetricTile("Light", "${audit.lightingScore}", Modifier.weight(1f))
            MetricTile("Flow", "${audit.clearanceScore}", Modifier.weight(1f))
            MetricTile("BOM", "€${audit.budgetEur}", Modifier.weight(1.1f))
        }

        // Design Goal chips
        SectionTitle("Optimization Goal")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DesignGoal.entries.forEach { goal ->
                SelectableChip(
                    label = goal.label,
                    selected = goal == selectedGoal,
                    modifier = Modifier.weight(1f),
                    contentDesc = "Goal ${goal.label}",
                    onClick = { onSelectGoal(goal) },
                )
            }
        }

        // Primary AI Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onRunAudit,
                enabled = !isAuditing,
                size = ButtonDefaults.Regular,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Run AI Spatial Audit" },
            ) {
                Text(if (isAuditing) "Auditing..." else "Run AI Audit")
            }
            Button(
                onClick = onApplyRedesign,
                enabled = !isAuditing,
                size = ButtonDefaults.Regular,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PicoTheme.colorScheme.interaction,
                    contentColor = PicoTheme.colorScheme.labelPrimaryLight,
                ),
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Apply AI Redesign" },
            ) {
                Text("Apply Redesign")
            }
        }

        // Summary + 3D Overlays toggles
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = audit.summary,
                style = PicoTheme.typography.bodySmall,
                color = PicoTheme.colorScheme.labelPrimary,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectableChip(
                    label = if (showPins) "3D Pins: On" else "3D Pins: Off",
                    selected = showPins,
                    modifier = Modifier.weight(1f),
                    contentDesc = "Toggle 3D Audit Pins",
                    onClick = onTogglePins,
                )
                SelectableChip(
                    label = if (showZones) "Floor Zone: On" else "Floor Zone: Off",
                    selected = showZones,
                    modifier = Modifier.weight(1f),
                    contentDesc = "Toggle Floor Ergonomic Zone",
                    onClick = onToggleZones,
                )
            }
        }

        // Findings list
        SectionTitle("Live Spatial Findings (${audit.findings.size})")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            audit.findings.forEach { finding ->
                FindingCard(finding = finding, onClick = { onFocusItem(finding.itemId) })
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = PicoTheme.typography.labelLarge,
        color = PicoTheme.colorScheme.labelSecondary,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    contentDesc: String = label,
    onClick: () -> Unit,
) {
    val bg = if (selected) PicoTheme.colorScheme.interaction else PicoTheme.colorScheme.fillSecondary
    val fg = if (selected) PicoTheme.colorScheme.labelPrimaryLight else PicoTheme.colorScheme.labelPrimary
    Box(
        modifier = modifier
            .clip(ChipShape)
            .background(bg)
            .border(1.dp, PicoTheme.colorScheme.dividerLine, ChipShape)
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun CatalogSpawnCard(
    item: CatalogItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(CardShape)
            .background(PicoTheme.colorScheme.fillSecondary)
            .border(1.dp, PicoTheme.colorScheme.dividerLine, CardShape)
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Spawn ${item.displayName}" }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "+ ${item.shortName}",
                style = PicoTheme.typography.labelLarge,
                color = PicoTheme.colorScheme.labelPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = "€${item.priceEur}",
                style = PicoTheme.typography.bodyTiny,
                color = PicoTheme.colorScheme.labelSecondary,
            )
        }
    }
}

@Composable
private fun SmallActionButton(
    label: String,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    onClick: () -> Unit,
) {
    val bg = accentColor?.copy(alpha = 0.24f) ?: PicoTheme.colorScheme.fillTertiary
    val fg = accentColor ?: PicoTheme.colorScheme.labelPrimary
    Box(
        modifier = modifier
            .clip(ChipShape)
            .background(bg)
            .border(1.dp, accentColor ?: PicoTheme.colorScheme.dividerLine, ChipShape)
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(CardShape)
            .background(PicoTheme.colorScheme.fillSecondary)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = PicoTheme.typography.titleSmall,
            color = PicoTheme.colorScheme.labelPrimary,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny,
            color = PicoTheme.colorScheme.labelSecondary,
        )
    }
}

@Composable
private fun FindingCard(finding: AuditFinding, onClick: () -> Unit) {
    val badgeColor = when (finding.severity) {
        AuditSeverity.CRITICAL -> PicoTheme.colorScheme.error
        AuditSeverity.WARNING -> PicoTheme.colorScheme.alert
        AuditSeverity.OPTIMAL -> PicoTheme.colorScheme.interaction
    }
    val tag = when (finding.severity) {
        AuditSeverity.CRITICAL -> "FIX"
        AuditSeverity.WARNING -> "WARN"
        AuditSeverity.OPTIMAL -> "PASS"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(PicoTheme.colorScheme.fillSecondary)
            .border(1.dp, badgeColor.copy(alpha = 0.65f), CardShape)
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "[$tag] ${finding.title}",
                style = PicoTheme.typography.labelLarge,
                color = badgeColor,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = finding.metric,
                style = PicoTheme.typography.bodyTiny,
                color = PicoTheme.colorScheme.labelSecondary,
            )
        }
        Text(
            text = finding.detail,
            style = PicoTheme.typography.bodySmall,
            color = PicoTheme.colorScheme.labelPrimary,
        )
    }
}
