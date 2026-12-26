package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.rhythmeta.chunithmd.shared.chart.C2s
import org.rhythmeta.chunithmd.shared.chart.PreviewSettings

/** Robolectric's host Skia does not compile AGSL; these run on a real Android graphics stack. */
@RunWith(AndroidJUnit4::class)
class ChartAirHoldShaderDeviceTest {
    @Test fun beltShaderCompilesWithAuthoredMips() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val art = ChartArt.load { context.assets.open(it) }
        val roof = art.chains.values.first { it.lodBias < 0f }
        assertEquals(3, roof.levels.size)
        assertEquals(64, roof.levels[0].width)
        assertEquals(8, roof.levels[0].height)
        assertEquals(32, roof.levels[1].width)
        assertEquals(16, roof.levels[2].width)
        assertEquals(25, roof.alphaRef)
        assertNotNull("AGSL belt shader did not compile", AirHoldShader.create(roof.levels))
    }
}

/** Exercises the hardware-accelerated Compose/Canvas path used by the app, including RuntimeShader. */
@RunWith(AndroidJUnit4::class)
class ChartAirHoldFrameDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun airHoldCrossesTheLineThroughRuntimeShader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val chart = C2s.parse(
            """
            BPM 0 0 180
            FLK 0 0 0 3 L
            AHD 0 0 0 3 FLK 240
            AHD 0 240 0 3 AHD 240
            """.trimIndent(),
            3,
        )
        val art = ChartArt.load { context.assets.open(it) }
        val now = mutableStateOf(800f)
        compose.setContent {
            val size = with(LocalDensity.current) {
                Modifier.requiredSize(960.toDp(), 540.toDp()).testTag("chart")
            }
            ChartSurface(chart, art, PreviewSettings(speedRow = 22), 1f, size) { now.value }
        }
        compose.waitForIdle()
        val before = compose.onNodeWithTag("chart").captureToImage().asAndroidBitmap()
        assertEquals(960, before.width)
        assertEquals(540, before.height)
        fun green(bitmap: Bitmap, x: Int, y: Int) = (bitmap.getPixel(x, y) ushr 8) and 255
        assertTrue(
            "AIR HOLD belt did not render below the judgment line",
            (90 until 190).any { green(before, it, 530) > 150 },
        )
        now.value = 1100f
        compose.waitForIdle()
        val after = compose.onNodeWithTag("chart").captureToImage().asAndroidBitmap()
        assertTrue("Frame did not change while the belt crossed the line", !before.sameAs(after))
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        File(dir, "air-hold-800.png").outputStream().use {
            before.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        File(dir, "air-hold-1100.png").outputStream().use {
            after.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
