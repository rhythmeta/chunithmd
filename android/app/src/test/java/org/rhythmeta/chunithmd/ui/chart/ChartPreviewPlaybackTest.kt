package org.rhythmeta.chunithmd.ui.chart

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rhythmeta.chunithmd.ui.chart.audio.ChartAudioState

class ChartPreviewPlaybackTest {
    @Test fun audioGateStaysClosedOnlyWhilePreparingOrIdle() {
        assertTrue(previewAudioPending(hasAudio = true, ChartAudioState.Idle))
        assertTrue(previewAudioPending(hasAudio = true, ChartAudioState.Preparing))
        assertFalse(previewAudioPending(hasAudio = true, ChartAudioState.Ready(120_000)))
        // A failed track opens the gate so the chart still plays silently.
        assertFalse(previewAudioPending(hasAudio = true, ChartAudioState.Failed("HTTP 404")))
    }

    @Test fun missingAudioAssetNeverBlocksTheChart() {
        assertFalse(previewAudioPending(hasAudio = false, ChartAudioState.Idle))
        assertFalse(previewAudioPending(hasAudio = false, ChartAudioState.Preparing))
        assertFalse(previewAudioPending(hasAudio = false, ChartAudioState.Failed("no audio")))
    }
}
