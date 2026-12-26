package org.rhythmeta.chunithmd.ui.chart.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class SfxReleaseTest {
    @Test fun releaseUsesTheReference64PointCurve() {
        assertEquals(1f, releaseGain(0f, true), 0f)
        assertEquals(.5f, releaseGain(.5f, false), 0f)
        assertEquals((31f * 31 + 32f * 32) / (2 * 63 * 63), releaseGain(.5f, true), 1e-6f)
        assertEquals(0f, releaseGain(1f, true), 0f)
    }
}
