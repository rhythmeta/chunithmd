package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import java.io.File
import android.graphics.Canvas
import org.junit.Assert.assertEquals
import org.rhythmeta.chunithmd.shared.chart.C2s
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], manifest = Config.NONE)
class StageSceneTest {
    @Test fun shrineAndFieldIgnoreChartStage() {
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        assertEquals("chart/1001.jpg", ChartArt.STAGE)
        assertEquals(1920, art.stage.width)
        assertEquals(1080, art.stage.height)
        fun frame(stage: String): Bitmap {
            val input = "MUSIC $stage\nBPM 0 0 120\nMET 0 0 4 4\nTAP 1 0 1 4"
            val chart = C2s.parse(input, 3)
            val bitmap = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
            ChartRenderer(chart, art, 768f, 432f).draw(Canvas(bitmap), 1800f, 28, false)
            return bitmap
        }
        val reference = frame("1001")
        for (id in listOf("0", "54", "9999")) {
            assertTrue("Unexpected stage override for $id", reference.sameAs(frame(id)))
        }
    }
}
