package com.achbj.roomcraft

import com.achbj.roomcraft.engine.SpatialAuditEngine
import com.achbj.roomcraft.model.AuditSeverity
import com.achbj.roomcraft.model.DesignGoal
import com.achbj.roomcraft.model.RoomPresets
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
    fun focusStudioPresetPassesHighErgonomicThreshold() {
        val studio = RoomPresets.all.first { it.id == "focus_studio" }
        val result = SpatialAuditEngine.analyze(studio.items, DesignGoal.ERGONOMICS)
        assertTrue("Focus studio should score >= 95, got ${result.score}", result.score >= 95)
        assertTrue("Budget should be positive", result.budgetEur > 1000)
    }
}
