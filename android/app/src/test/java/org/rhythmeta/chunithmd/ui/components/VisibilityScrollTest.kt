package org.rhythmeta.chunithmd.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import org.junit.Assert.assertEquals
import org.junit.Test

class VisibilityScrollTest {
    private fun VisibilityScroll.drag(vararg deltas: Int) {
        for (dy in deltas) {
            val consumed = onPreScroll(Offset(0f, dy.toFloat()), NestedScrollSource.UserInput)
            assertEquals(Offset.Zero, consumed)
        }
    }

    @Test fun switcherCountsConsecutiveMotionAndIgnoresRedundantChanges() {
        val changes = mutableListOf<Boolean>()
        val scroll = VisibilityScroll(56f, 36f, { changes.lastOrNull() ?: true }) { changes += it }
        scroll.drag(60, -35, 1, -20, 0, -16, -50, 55)
        assertEquals(listOf(false), changes)
        scroll.drag(1, 70)
        assertEquals(listOf(false, true), changes)
    }

    @Test fun searchBarTracksBothDirectionsWithIndependentThresholds() {
        val changes = mutableListOf<Boolean>()
        val scroll = VisibilityScroll(24f, 36f) { changes += it }
        scroll.drag(-35, 23, -1, 24, -35)
        assertEquals(listOf(true), changes)
        scroll.drag(-1, 12, 12)
        assertEquals(listOf(true, false, true), changes)
    }
}
