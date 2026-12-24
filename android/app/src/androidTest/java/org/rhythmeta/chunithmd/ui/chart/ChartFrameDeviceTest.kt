package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.requiredSize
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
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.rhythmeta.chunithmd.shared.chart.PreviewSettings
import org.rhythmeta.chunithmd.shared.chart.C2s

/** Optional comparison of a fixed reference frame against the real Compose drawing path. */
@RunWith(AndroidJUnit4::class)
class ChartFrameDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun exactFrame() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Requires a local reference frame", args.getString("chartFrame") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cache = context.cacheDir
        val dir = File(cache, "chart-parity")
        val chart = C2s.parse(File(dir, "input.c2s").readText(), args.getString("difficulty", "3").toInt())
        val art = ChartArt.load() { context.assets.open(it) }
        val ms = requireNotNull(args.getString("ms")).toFloat()
        val row = args.getString("speedRow", "28").toInt()
        val mirror = args.getString("mirror", "false").toBooleanStrict()
        val reference = requireNotNull(BitmapFactory.decodeFile(File(dir, "reference.png").path))
        val w = reference.width
        val h = reference.height
        require(w * 9 == h * 16) { "Expected a complete 16:9 canvas without controls" }

        compose.setContent {
            val size = with(LocalDensity.current) { Modifier.requiredSize(w.toDp(), h.toDp()) }
            ChartSurface(chart, art, PreviewSettings(speedRow = row, mirror = mirror), 1f, size.testTag("chart")) { ms }
        }
        compose.waitForIdle()
        val actual = compose.onNodeWithTag("chart").captureToImage().asAndroidBitmap()
        assertEquals("Frame clipped horizontally", w, actual.width)
        assertEquals("Frame clipped vertically", h, actual.height)
        fun save(bitmap: Bitmap, name: String) {
            File(dir, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        save(actual, "actual.png")
        val expectedRow = IntArray(w)
        val actualRow = IntArray(w)
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        var different = 0
        for (y in 0 until h) {
            reference.getPixels(expectedRow, 0, w, 0, y, w, 1)
            actual.getPixels(actualRow, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                actualRow[x] = if (actualRow[x] == expectedRow[x]) 0xff000000.toInt() else {
                    different++
                    0xffff00ff.toInt()
                }
            }
            mask.setPixels(actualRow, 0, w, 0, y, w, 1)
        }
        save(mask, "diff.png")
        assertEquals("Changed pixels at $ms ms out of ${w * h}", 0, different)
    }
}
