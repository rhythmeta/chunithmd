package org.rhythmeta.chunithmd.ui.chart.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class SfxReleaseTest {
    @Test fun linearReleaseIsLinear() {
        assertEquals(0f, releaseProgress(0, 0f, 1f), 1e-6f)
        assertEquals(0.25f, releaseProgress(0, 0.25f, 1f), 1e-6f)
        assertEquals(1f, releaseProgress(0, 1f, 1f), 1e-6f)
    }

    @Test fun curve2AmountOneIsTheReferenceSmoothTail() {
        // pcm5 (tap echo, cue 57) uses releaseCurve 2, releaseAmount 1:
        // progress = (2 - x) * x, so gain = 1 - progress = (1 - x)^2.
        assertEquals(0.75f, releaseProgress(2, 0.5f, 1f), 1e-6f)
        assertEquals(0.4375f, releaseProgress(2, 0.25f, 1f), 1e-6f)
    }
}
