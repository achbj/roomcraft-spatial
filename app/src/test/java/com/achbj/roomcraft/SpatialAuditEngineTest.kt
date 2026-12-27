package com.achbj.roomcraft

import com.achbj.roomcraft.engine.SpatialAuditEngine
import com.achbj.roomcraft.model.AuditSeverity
import com.achbj.roomcraft.model.DesignGoal
import com.achbj.roomcraft.model.FurnitureCatalog
import com.achbj.roomcraft.model.RoomPresets
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialAuditEngineTest {

    @Test
    fun draftPresetDetectsCriticalIssuesAndRedesignFixesAll() {
        val draft = RoomPresets.all.first { it.id == "draft_audit" }
        val before = SpatialAuditEngine.analyze(draft.items, DesignGoal.ERGONOMICS)

        assertTrue("Draft preset should have critical issues", before.findings.any { it.severity == AuditSeverity.CRITICAL })
        assertTrue("Draft score should be < 75, got ${before.score}", before.score < 75)

        val after = SpatialAuditEngine.analyze(before.redesignedItems, DesignGoal.ERGONOMICS)
        assertTrue("Redesigned score should be >= 95, got ${after.score}", after.score >= 95)
        assertTrue(
            "Redesigned layout should have zero critical defects",
            after.findings.none { it.severity == AuditSeverity.CRITICAL },
        )
    }

    @Test
    fun allOptimizationGoalsConvergeToHighScore() {
        val draft = RoomPresets.all.first { it.id == "draft_audit" }
        DesignGoal.entries.forEach { goal ->
            val optimal = SpatialAuditEngine.computeOptimalLayout(draft.items, goal)
            val result = SpatialAuditEngine.analyze(optimal, goal)
            assertTrue(
                "Goal $goal should converge to >= 95, got ${result.score}",
                result.score >= 95,
            )
            assertTrue(
                "Goal $goal should have zero critical defects",
                result.findings.none { it.severity == AuditSeverity.CRITICAL },
            )
        }
    }

    @Test
    fun focusStudioPresetPassesHighErgonomicThreshold() {
        val studio = RoomPresets.all.first { it.id == "focus_studio" }
        val result = SpatialAuditEngine.analyze(studio.items, DesignGoal.ERGONOMICS)
        assertTrue("Focus studio should score >= 95, got ${result.score}", result.score >= 95)
        assertTrue("Budget should be positive", result.budgetEur > 1000)
    }

    @Test
    fun catalogDefinesValidMassesAndKinematicAnchors() {
        assertFalse("Standing desk should be kinematic support anchor", FurnitureCatalog.get("standing_desk").isDynamicPhysics)
        assertFalse("Acoustic panel should be wall-mounted kinematic anchor", FurnitureCatalog.get("acoustic_panel").isDynamicPhysics)
        val dynamicItems = FurnitureCatalog.items.filter { it.isDynamicPhysics }
        assertTrue("Should have at least 5 dynamic rigid-body furniture types", dynamicItems.size >= 5)
        assertTrue("All catalog items must have realistic positive mass", FurnitureCatalog.items.all { it.massKg in 2f..80f })
    }
}
