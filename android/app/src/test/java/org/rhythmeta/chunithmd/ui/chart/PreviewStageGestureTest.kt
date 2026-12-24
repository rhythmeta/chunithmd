package org.rhythmeta.chunithmd.ui.chart

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.rhythmeta.chunithmd.shared.chart.C2s
import org.rhythmeta.chunithmd.shared.chart.PreviewSettings
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PreviewStageGestureTest {
    @get:Rule val compose = createComposeRule()
    private val clock = PreviewClock()
    private var commits = 0
    private val boosts = mutableListOf<Boolean>()
    private val stage get() = compose.onNodeWithTag("stage")
    private val overlay get() = compose.onNodeWithTag("fullscreen-density")

    private fun setup(fullscreen: Boolean, disableFullscreenGestures: Boolean = false) {
        val chart = C2s.parse("BPM 0 0 120\nTAP 60 0 0 1", 3)
        val density = chart.analysis(chart.durationMs.toFloat()).density
        clock.position = 60_000.0
        clock.isPlaying = true
        compose.setContent {
            PreviewStage(
                clock = clock, chart = chart, density = density, art = null,
                settings = PreviewSettings(disableFullscreenGestures = disableFullscreenGestures),
                scale = 1f, waitingForStage = false, waitingForAudio = false, downloadProgress = null,
                speedBoostActive = false, onSpeedBoost = { boosts.add(it) }, onTogglePlay = { clock.isPlaying = !clock.isPlaying },
                onSeekPreview = { clock.position = it; clock.isScrubbing = true },
                onSeekFinished = { commits++; clock.isScrubbing = false },
                playerName = "", playerRating = 0.0, fullscreen = fullscreen, onToggleFullscreen = {},
                modifier = Modifier.size(320.dp, 180.dp).testTag("stage"),
            )
        }
    }

    @Test fun fullscreenShowsTemporaryTimelineAndSupportsBothSeekGestures() {
        setup(true)
        overlay.assertDoesNotExist()
        stage.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(700)
        overlay.assertExists()
        assertEquals(0, commits)
        overlay.performTouchInput { click(Offset(width * .25f, height * .8f)) }
        compose.waitForIdle()
        assertEquals(1, commits)
        assertTrue(clock.position < 40_000)
        compose.mainClock.advanceTimeBy(3200)
        overlay.assertDoesNotExist()
        stage.performTouchInput { swipe(Offset(width * .2f, height * .3f), Offset(width * .6f, height * .3f), 200) }
        compose.waitForIdle()
        overlay.assertExists()
        assertEquals(2, commits)
        assertTrue(clock.position > 55_000)
    }

    @Test fun progressStaysVisibleUntilTheDragFinishes() {
        setup(true)
        stage.performTouchInput {
            down(Offset(width * .2f, height * .3f))
            moveTo(Offset(width * .5f, height * .3f))
        }
        compose.mainClock.advanceTimeBy(3200)
        overlay.assertExists()
        assertTrue(clock.isScrubbing)
        assertEquals(0, commits)
        stage.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(1, commits)
        assertTrue(!clock.isScrubbing && clock.isPlaying)
        compose.mainClock.advanceTimeBy(3200)
        overlay.assertDoesNotExist()
    }

    @Test fun pauseAndBoostDoNotSeekAndPausedSwipesStayPaused() {
        setup(true)
        stage.performTouchInput { longClick() }
        compose.waitForIdle()
        assertTrue(true in boosts && !boosts.last())
        stage.performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertTrue(!clock.isPlaying)
        assertEquals(0, commits)
        stage.performTouchInput { swipe(Offset(width * .2f, height * .2f), Offset(width * .6f, height * .2f), 200) }
        compose.waitForIdle()
        assertEquals(1, commits)
        assertTrue(!clock.isScrubbing && !clock.isPlaying)
    }

    @Test fun fullscreenLockHidesTimelineAndDisablesStageGestures() {
        setup(fullscreen = true, disableFullscreenGestures = true)
        stage.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(700)
        overlay.assertDoesNotExist()
        stage.performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertTrue(clock.isPlaying)
        stage.performTouchInput { longClick() }
        compose.waitForIdle()
        assertTrue(true !in boosts)
        stage.performTouchInput { swipe(Offset(width * .2f, height * .2f), Offset(width * .6f, height * .2f), 200) }
        compose.waitForIdle()
        overlay.assertDoesNotExist()
        assertEquals(0, commits)
        assertEquals(60_000.0, clock.position, .01)
        assertTrue(!clock.isScrubbing)
    }

    @Test fun fullscreenLockLeavesInlineGesturesEnabled() {
        setup(fullscreen = false, disableFullscreenGestures = true)
        stage.performTouchInput { longClick() }
        compose.waitForIdle()
        assertTrue(true in boosts && !boosts.last())
        stage.performTouchInput { swipe(Offset(width * .2f, centerY), Offset(width * .6f, centerY), 200) }
        stage.performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals(1, commits)
        assertTrue(!clock.isPlaying)
        overlay.assertDoesNotExist()
    }

    @Test fun swipesClampAtBothEnds() {
        assertEquals(0.0, stageSeekPosition(500.0, -40f, 100, 2_000.0), .01)
        assertEquals(2_000.0, stageSeekPosition(1800.0, 40f, 100, 2_000.0), .01)
        assertEquals(1_200.0, stageSeekPosition(1_000.0, 10f, 100, 2_000.0), .01)
    }

    @Test fun inlineSwipeSeeksWithoutAnOverlay() {
        setup(false)
        stage.performTouchInput { swipe(Offset(width * .8f, centerY), Offset(width * .5f, centerY), 200) }
        compose.waitForIdle()
        assertEquals(1, commits)
        assertTrue(clock.position < 45_000)
        overlay.assertDoesNotExist()
    }
}
