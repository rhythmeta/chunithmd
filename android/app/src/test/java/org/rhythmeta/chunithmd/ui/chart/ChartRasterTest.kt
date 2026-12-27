package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.rhythmeta.chunithmd.shared.chart.C2s
import org.rhythmeta.chunithmd.shared.chart.PreviewSettings
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Runs the Android Canvas path on the host. GPU acceptance is still a separate device test. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], manifest = Config.NONE)
class ChartRasterTest {
    @Test fun dividersStayVisibleAtNearAndFarDepths() {
        val chart = C2s.parse("BPM 0 0 120\nTAP 0 0 0 1", 3)
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        for (width in listOf(480, 1920)) {
            val height = width * 9 / 16
            val camera = PlayCamera(width.toFloat(), height.toFloat())
            val renderer = ChartRenderer(chart, art, camera.width, camera.height)
            fun frame(row: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                renderer.draw(Canvas(it), 1000f, PreviewSettings(divider = row), 1f)
            }
            val off = frame(0)
            for (row in 1..4) {
                val on = frame(row)
                val divisions = 1 shl row
                for (z in listOf(-380f, -170f, -75f)) {
                    val y = camera.y(z).toInt()
                    for (i in 0..divisions) {
                        val x = camera.x(camera.worldX(i * 16f / divisions), z).toInt()
                        val gain = (x - 1..x + 1).maxOf {
                            (on.getPixel(it, y) and 255) - (off.getPixel(it, y) and 255)
                        }
                        assertTrue("width=$width divisions=$divisions line=$i depth=$z gain=$gain", gain >= 40)
                    }
                }
            }
        }
    }

    @Test fun displayOptionsChangePixels() {
        val chart = C2s.parse("""
            BPM 0 0 120
            TAP 0 192 2 3
            TAP 0 288 10 3
        """.trimIndent(), 3)
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        val renderer = ChartRenderer(chart, art, 768f, 432f)
        fun frame(options: PreviewSettings): Bitmap {
            val bitmap = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(bitmap), 1100f, options, 1f)
            return bitmap
        }
        val defaults = PreviewSettings()
        val baseline = frame(defaults)
        for (divider in listOf(0, 1, 3, 4)) {
            assertFalse("divider $divider", baseline.sameAs(frame(defaults.copy(divider = divider))))
        }
        for (wall in listOf(9, 17)) {
            assertFalse("wall $wall", baseline.sameAs(frame(defaults.copy(wall = wall))))
        }
        val noEffects = frame(defaults.copy(showHitEffects = false))
        val neither = frame(defaults.copy(showHitEffects = false, showJudge = false))
        assertFalse("Hit particles should disappear", baseline.sameAs(noEffects))
        assertFalse("Labels should survive disabling hit effects", noEffects.sameAs(neither))
        val hidden = frame(defaults.copy(showJudge = false))
        assertFalse("Particles should survive disabling judgments", hidden.sameAs(neither))
        assertFalse("hidden", baseline.sameAs(hidden))
        for (position in 1..3) {
            assertFalse("judge $position", baseline.sameAs(frame(defaults.copy(judgePosition = position))))
            assertTrue(hidden.sameAs(frame(defaults.copy(showJudge = false, judgePosition = position))))
        }
        assertTrue(baseline.sameAs(frame(defaults)))
    }

    @Test fun disablingEffectsSuppressesExCurtainsAndSlideKeep() {
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        fun frame(note: String, enabled: Boolean): Bitmap {
            val chart = C2s.parse("BPM 0 0 120\n$note", 3)
            val bitmap = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
            ChartRenderer(chart, art, 768f, 432f).draw(Canvas(bitmap), 1100f,
                PreviewSettings(showJudge = false, showHitEffects = enabled), 1f)
            return bitmap
        }
        val up = "CHR 0 192 6 4 UP"
        val down = "CHR 0 192 6 4 DW"
        assertFalse(frame(up, true).sameAs(frame(down, true)))
        assertTrue(frame(up, false).sameAs(frame(down, false)))
        val slide = "SLD 0 192 6 4 192 6 4 SLD"
        val effects = ChartEffects(art.effects, PlayCamera(768f, 432f), C2s.parse("BPM 0 0 120\n$slide", 3))
        effects.showJudge = false
        val blank = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
        val rendered = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
        effects.foreground(Canvas(rendered), 160, false, false)
        assertTrue(rendered.sameAs(blank))
        effects.foreground(Canvas(rendered), 160, false, true)
        assertFalse(rendered.sameAs(blank))
    }

    @Test fun deterministicFrames() {
        val input = System.getenv("CHART_TEST_FILE")?.let { File(it).readText() }
            ?: requireNotNull(javaClass.getResourceAsStream("/chart/projection.c2s")).bufferedReader().use { it.readText() }
        val chart = C2s.parse(input, System.getenv("CHART_TEST_LEVEL")?.toInt() ?: 3)
        val width = System.getenv("CHART_TEST_WIDTH")?.toInt() ?: 768
        require(width in 16..3840 && width % 16 == 0)
        val height = width * 9 / 16
        val art = ChartArt.load(System.getenv("CHART_TEST_JACKET")) { File("src/main/assets", it).inputStream() }
        checkHudAnchors(art.hud)
        val renderer = ChartRenderer(chart, art, width.toFloat(), height.toFloat())
        val speedRow = System.getenv("CHART_TEST_SPEED_ROW")?.toInt() ?: 28
        fun draw(ms: Float, mirror: Boolean = false): Bitmap {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(bitmap), ms, speedRow, mirror)
            return bitmap
        }
        val times = System.getenv("CHART_TEST_TIMES")?.split(',')?.map(String::toInt) ?: listOf(1399, 2384, 8180, 8870)
        val out = File("build/reports/chart-raster").apply { mkdirs() }
        val first = draw(times.first().toFloat())
        for (time in times) {
            val bitmap = draw(time.toFloat())
            File(out, "$time.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        if (System.getenv("CHART_TEST_FILE") == null) {
            assertFalse(first.sameAs(draw(1399f, mirror = true)))
            assertFalse(first.sameAs(draw(2384f)))
        }
        assertTrue("Seeking should not change pixels", first.sameAs(draw(times.first().toFloat())))
    }

    @Test fun tallAirLadderClipsAtCameraWithoutFlippingAcrossTheStage() {
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        // A high decorative ladder descends on the right, as in 夢と希望 MASTER m.83.
        fun renderer(color: String): ChartRenderer {
            val chart = C2s.parse("BPM 0 0 120\nTAP 2 0 0 2\nALD 0 0 8 2 0 20 96 8 2 1 $color", 3)
            return ChartRenderer(chart, art, 768f, 432f)
        }
        val ladder = renderer("LIM")
        val control = renderer("NON")
        fun frame(renderer: ChartRenderer, ms: Float) =
            Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888).also {
                renderer.draw(Canvas(it), ms, 28, false)
            }
        for (ms in listOf(150f, 200f, 250f, 300f, 350f)) {
            val actual = frame(ladder, ms)
            val background = frame(control, ms)
            fun half(bitmap: Bitmap, x: Int) = Bitmap.createBitmap(bitmap, x, 0, 384, 432)
            assertTrue("Ladder flipped at $ms", half(actual, 0).sameAs(half(background, 0)))
            assertFalse("Visible ladder lost at $ms", half(actual, 384).sameAs(half(background, 384)))
        }
    }

    @Test fun airHoldCrossesTheLineWithoutMovingItsStripes() {
        val chart = C2s.parse("""
            BPM 0 0 180
            FLK 0 0 0 3 L
            AHD 0 0 0 3 FLK 240
            AHD 0 240 0 3 AHD 240
        """.trimIndent(), 3)
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        val renderer = ChartRenderer(chart, art, 960f, 540f)
        fun row(ms: Float): IntArray {
            val frame = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(frame), ms, 22, false)
            return IntArray(100).also { frame.getPixels(it, 0, 100, 90, 530, 100, 1) }
        }
        // At 6.5 speed the first element passes judgment at 833 ms. The belt
        // should extend to the bottom on both sides of that transition.
        val before = row(800f)
        assertTrue("Missing AIR HOLD below the line", before.count { android.graphics.Color.green(it) > 200 } > 4)
        for (ms in listOf(825f, 842f, 858f, 1100f, 1300f)) {
            val after = row(ms)
            val changed = before.indices.count {
                kotlin.math.abs(android.graphics.Color.green(before[it]) - android.graphics.Color.green(after[it])) > 10
            }
            assertTrue("AIR HOLD stripes moved at $ms ms: $changed pixels", changed <= 2)
        }
    }

    @Test fun airSlideCenterLineBlendsOnceInEitherDirection() {
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        val meshes = ChartMeshes(art, PlayCamera(960f, 540f))
        val frame = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame)
        val pixels = IntArray(frame.width * frame.height)
        for (band in 7..9) for (reverse in listOf(false, true)) {
            frame.eraseColor(0)
            val start = if (reverse) -250f else -65f
            val end = if (reverse) -65f else -250f
            // A half-opacity opaque core on transparent black reaches 128 once, 192 twice.
            meshes.band(canvas, band, -1.96f, 1.96f, start, 15.574f,
                -1.96f, 1.96f, end, 15.574f, alpha = 128)
            frame.getPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
            assertEquals("band=$band reverse=$reverse", 128, pixels.maxOf { it ushr 24 })
        }
    }

    @Test fun airHoldBeltsKeepAuthoredMipsAndMaterialState() {
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        assertEquals(2, art.chains.size)
        val roof = art.chains.values.first { it.lodBias < 0f }
        assertEquals(-1.5f, roof.lodBias, 0f)
        assertEquals(25, roof.alphaRef)
        assertEquals(listOf(64, 32, 16), roof.levels.map { it.width })
        assertEquals(listOf(8, 4, 2), roof.levels.map { it.height })
        val line = art.chains.values.first { it.lodBias == 0f }
        assertEquals(0f, line.lodBias, 0f)
        assertEquals(25, line.alphaRef)
        assertEquals(listOf(64, 32, 16), line.levels.map { it.width })
        assertEquals(listOf(64, 32, 16), line.levels.map { it.height })
        // AIR SLIDE has no authored levels in the pack and must not gain system-generated mips.
        for (id in listOf(2, 3, 4, 7, 8, 9, 10)) {
            assertFalse("band $id", art.bands[id].hasMipMap())
        }
    }

    @Test fun ribbonLayersAndLocalJacket() {
        val jacket = File.createTempFile("chart-jacket", ".png")
        val color = 0xff0c5291.toInt()
        val art = try {
            val cover = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            cover.eraseColor(color)
            jacket.outputStream().use { check(cover.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            ChartArt.load(jacket.path) { File("src/main/assets", it).inputStream() }
        } finally {
            jacket.delete()
        }
        fun frame(body: String, ms: Float): Bitmap {
            val input = "BPM 0 0 120\nMET 0 0 4 4\n" + body
            val chart = C2s.parse(input, 3)
            val bitmap = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
            ChartRenderer(chart, art, 768f, 432f).draw(Canvas(bitmap), ms, 28, false)
            return bitmap
        }
        // A short hidden segment has already passed the judgment line at this time.
        val air = frame("TAP 0 192 6 4\nASC 0 192 6 4 TAP 5 180 6 4 5 DEF\nASC 0 372 6 4 ASC 5 8 6 4 5 DEF\nASD 0 380 6 4 ASC 5 196 6 4 5 DEF", 2000f)
        assertEquals(color, air.getPixel(572, 44))
        assertTrue("AIR strip must continue below the line", (376..392).any {
            android.graphics.Color.green(air.getPixel(it, 423)) > 200
        })
        // Two three-lane HOLDs offset by one lane, as in Melodiniq ULTIMA.
        val left = "HLD 0 192 6 3 48"
        val right = "HLD 0 192 7 3 48"
        val holds = frame("$left\n$right", 950f)
        val solo = frame(left, 950f)
        assertTrue("Overlapping HOLDs must add light", android.graphics.Color.green(holds.getPixel(384, 300)) >
            android.graphics.Color.green(solo.getPixel(384, 300)))
        assertTrue("HOLD cap order must be independent of file order", holds.sameAs(frame("$right\n$left", 950f)))
        // A terminal hidden joint still gets the same cap as a visible one.
        val terminal = "0 192 6 4 48 6 4"
        val standard = frame("SLD $terminal SLD", 950f)
        assertTrue(standard.sameAs(frame("SLC $terminal SLD", 950f)))
        assertFalse(standard.sameAs(frame("SLD $terminal NCL", 950f)))
        for (id in 82..97) {
            assertTrue("Missing EX glow on model $id", art.models.getValue(id).parts.any {
                it.additive && it.animation != null
            })
            assertTrue("Missing stacked EX model", art.models.containsKey(id + 16))
        }
        val slide = "SLC 0 192 0 16 192 0 16 SLD\nSLD 1 0 0 16 192 7 2 SLD"
        val single = frame(slide, 2080f)
        val pair = frame(slide + "\n" + slide, 2080f)
        assertTrue("Stacked slide bodies must add light", android.graphics.Color.red(pair.getPixel(320, 320)) >
            android.graphics.Color.red(single.getPixel(320, 320)))
        // A tint of none hides only the connecting line. Changing its end time
        // leaves the single sampled marker and its own glow unchanged.
        val crush = "ALD 1 24 6 4 38400 1 "
        val first = frame(crush + "24 6 4 1 NON", 2000f)
        assertTrue(first.sameAs(frame(crush + "48 6 4 1 NON", 2000f)))
        assertFalse(first.sameAs(frame(crush + "48 6 4 1 CYN", 2000f)))
    }



    @Test fun previewHudOnlyShowsJusticeCriticalAndMatchesItsLabelColor() {
        val chart = C2s.parse("BPM 0 0 120\nTAP 0 192 0 1", 3)
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        fun frame(ms: Float): Bitmap {
            val bitmap = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
            ChartRenderer(chart, art, 768f, 432f).draw(Canvas(bitmap), ms, 28, false)
            return bitmap
        }
        // Before the first note every judgment count is zero: the whole top row is covered.
        val before = frame(100f)
        for (x in 234..330) for (y in 5..11) {
            val c = before.getPixel(x, y)
            assertTrue("pre-roll label not covered at $x,$y", maxOf(
                android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c),
            ) < 30)
        }
        // After the note the only visible judgment is JUSTICE CRITICAL; JUSTICE/ATTACK/MISS are
        // covered by the same zero-count quads the reference HUD draws.
        val after = frame(1500f)
        for ((name, range) in listOf("JUSTICE" to 341..395, "ATTACK" to 410..463, "MISS" to 479..532)) {
            var bright = 0
            for (x in range) for (y in 5..11) {
                val c = after.getPixel(x, y)
                if (maxOf(android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c)) > 40) bright++
            }
            assertTrue("$name label still visible ($bright pixels)", bright <= 4)
        }
        // JUSTICE CRITICAL count "1" is tinted with the label multiply color #F0CA22, not white.
        var tinted = 0
        for (x in 312..336) for (y in 4..12) {
            val c = after.getPixel(x, y)
            val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
            // Antialiased glyph pixels are the #F0CA22 tint scaled by coverage: yellow hue, not white.
            if (r > 150 && g > 120 && b < 70 && r - g in 20..50 && g - b > 70) tinted++
        }
        assertTrue("JUSTICE CRITICAL digits were not tinted yellow", tinted > 2)
    }




    @Test fun mineModelsKeepAnimatedLightningPasses() {
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        // Reference mine model 145..130 has five material passes: the static body plus electric
        // rim/spark passes whose uvc/ntt_dmg UV tracks run on the mine's 49-frame clock.
        for (id in 130..145) {
            val model = art.models.getValue(id)
            assertEquals("mine model $id passes", 5, model.parts.size)
            assertEquals("mine model $id animated passes", 4, model.parts.count { it.animation != null })
        }
    }

    @Test fun airBeamPackingKeepsItsFullDepthRange() {
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        fun zRange(frame: List<HitArt.Batch>): Pair<Float, Float> {
            val z = frame.flatMap { batch -> batch.xyz.filterIndexed { index, _ -> index % 3 == 2 }.toList() }
            return z.min() to z.max()
        }
        // Resource 48 translates a ±200 world-depth beam backwards. At precision 256 the int16
        // store clamped it to ±128 and the gray strip stopped halfway down the track.
        val first = zRange(art.effects.clips[48]!!.first())
        assertTrue("beam start ${first}", first.first < -220f && first.second > 150f)
        val last = zRange(art.effects.clips[48]!!.last())
        assertTrue("beam end ${last}", last.first < -480f)
    }

    @Test fun worldsEndLevelDrawsWeKanjiInTheLevelBox() {
        val chart = C2s.parse("BPM 0 0 120\nTAP 0 0 0 1", 5, title = "Name", artist = "Artist", level = "田")
        val plain = C2s.parse("BPM 0 0 120\nTAP 0 0 0 1", 5, title = "Name", artist = "Artist", level = "")
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        fun frame(c: org.rhythmeta.chunithmd.shared.chart.PreviewChart): Bitmap {
            val bitmap = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
            ChartRenderer(c, art, 768f, 432f).draw(Canvas(bitmap), 1000f, 28, false)
            return bitmap
        }
        val withTag = frame(chart)
        val without = frame(plain)
        var changed = 0
        // Level box in HUD coordinates: x 1752..1846, y 62..120 -> screenshot / 2.5.
        for (y in 24..48) for (x in 700..739) {
            if (withTag.getPixel(x, y) != without.getPixel(x, y)) changed++
        }
        assertTrue("we_kanji was not drawn in the level box: changed=$changed", changed > 20)
        var yellow = 0
        var green = 0
        var magenta = 0
        var blue = 0
        for (y in 24..48) for (x in 700..739) {
            val pixel = withTag.getPixel(x, y)
            if (pixel == without.getPixel(x, y)) continue
            val r = android.graphics.Color.red(pixel)
            val g = android.graphics.Color.green(pixel)
            val b = android.graphics.Color.blue(pixel)
            if (x < 720 && y < 37 && g > r + 15 && g > b + 15) green++
            if (x < 720 && y >= 37 && minOf(r, g) > b + 30) yellow++
            if (x >= 720 && y < 37 && r > g + 15 && b > g + 15) magenta++
            if (x >= 720 && y >= 37 && b > r + 15 && b > g + 15) blue++
        }
        assertTrue("WE tag colors: green=$green magenta=$magenta yellow=$yellow blue=$blue",
            green > 0 && magenta > 0 && yellow > 0 && blue > 0)
    }

    @Test fun profileNameAndRatingUseHudSlotsAndRatingBrush() {
        val chart = C2s.parse("BPM 0 0 120\nTAP 0 0 0 1", 3)
        val art = ChartArt.load { File("src/main/assets", it).inputStream() }
        val bitmap = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
        ChartRenderer(chart, art, 768f, 432f, "落雪查分器", 16.25).draw(Canvas(bitmap), 1000f, 28, false)
        File("build/reports/chart-raster").mkdirs()
        File("build/reports/chart-raster/profile.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        // Name is left-aligned in the reference nameplate slot (HUD x 235, y 102..130) instead
        // of being centered around x338. Lv.** occupies HUD x <=225, so start scanning at 229.
        var nameLeft = Int.MAX_VALUE
        for (y in 31..54) for (x in 91..182) {
            val c = bitmap.getPixel(x, y)
            if (android.graphics.Color.red(c) < 100 && android.graphics.Color.green(c) < 100 &&
                android.graphics.Color.blue(c) < 100
            ) nameLeft = minOf(nameLeft, x)
        }
        assertTrue("name was not drawn in the player slot: $nameLeft", nameLeft in 93..97)

        // The rating value sits after the RATING label (HUD x 220.., baseline y 160) and uses the
        // 16+ rainbow rating material, so its pixels are chromatic rather than the old grey
        // placeholder glyphs.
        var colored = 0
        for (y in 59..66) for (x in 88..125) {
            val c = bitmap.getPixel(x, y)
            val r = android.graphics.Color.red(c)
            val g = android.graphics.Color.green(c)
            val b = android.graphics.Color.blue(c)
            if (maxOf(r, g, b) - minOf(r, g, b) > 30) colored++
        }
        assertTrue("rating brush was not applied: colored=$colored", colored > 10)
    }

    // First corners measured in the 1920x1080 HUD with LXNS layoutHudDigits.
    private fun checkHudAnchors(hud: HudArt) {
        fun verify(slot: Int, value: Int, glyphs: List<Int>, positions: List<Float>, baseline: Float) {
            var count = 0
            hud.digits[slot].layout(value) { glyph, left, top, _, _ ->
                assertEquals(glyphs[count], glyph)
                assertEquals(positions[count], left, .001f)
                assertEquals(if (glyph == 10) 45.2f else baseline, top, .001f)
                count++
            }
            assertEquals(positions.size, count)
        }
        verify(0, 7, listOf(7), listOf(1784f), 72f)
        verify(0, 12, listOf(2, 1), listOf(1796f, 1772f), 72f)
        verify(1, 53, listOf(3, 5), listOf(903.2f, 885.2f), 41.6f)
        verify(2, 46146, listOf(6, 4, 1, 10, 6, 4),
            listOf(1180.6f, 1162.6f, 1144.6f, 1137.4f, 1115.8f, 1097.8f), 41.6f)
        verify(2, 1010000, listOf(0, 0, 0, 10, 0, 1, 0, 10, 1),
            listOf(1204f, 1186f, 1168f, 1160.8f, 1139.2f, 1121.2f, 1103.2f, 1096f, 1074.4f), 41.6f)
    }
}
