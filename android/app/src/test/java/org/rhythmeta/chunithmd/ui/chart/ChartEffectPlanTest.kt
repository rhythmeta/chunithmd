package org.rhythmeta.chunithmd.ui.chart

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.rhythmeta.chunithmd.shared.chart.C2s

class ChartEffectPlanTest {
    private fun plan(body: String) = ChartEffectPlan(C2s.parse("BPM 0 0 120\n$body", 3))

    private fun ChartEffectPlan.count(id: Int, step: Int): Int {
        var count = 0
        forEachActive(id, step) { count++ }
        return count
    }

    @Test fun stackedExHeadsShareLocalGlowsAndOneCurtain() {
        val effects = plan((0..14 step 2).joinToString("\n") { lane ->
            "CHR 1 0 $lane 2 BS\nSXC 1 0 $lane 2 96 7 2 SLD BS"
        })
        assertEquals(1, effects.count(21, 239))
        assertEquals(8, effects.count(22, 239))
        assertEquals(16, effects.count(24, 239))
        assertEquals(16, effects.count(25, 239))
        assertEquals(0, effects.count(23, 239))
    }

    @Test fun exDirectionsUseIndependentLocalAndGlobalCooldowns() {
        val effects = plan("CHR 1 0 0 4 RC\nCHR 1 4 0 4 BS\nCHR 1 48 0 4 LC")
        assertEquals(1, effects.count(17, 240))
        assertEquals(0, effects.count(21, 245))
        assertEquals(2, effects.count(22, 245))
        assertEquals(1, effects.count(18, 270))
    }

    @Test fun denseHitsEvictOldestParticlesEvenWhenSeekingBackwards() {
        val effects = plan((0..24).joinToString("\n") { "TAP 1 $it 0 1" })
        assertEquals(24, effects.count(23, 255))
        assertEquals(24, effects.count(25, 255))
        assertEquals(1, effects.count(23, 239))
        assertEquals(0, effects.count(24, 400))
    }

    @Test fun crushJudgmentFollowsTheSampleHeight() {
        val effects = plan("ALD 1 0 4 4 38400 5 24 4 4 5 NON")
        val heights = mutableListOf<Float>()
        for (id in intArrayOf(60, 25)) effects.forEachActive(id, 240) { heights.add(it.lift) }
        assertEquals(2, heights.size)
        for (y in heights) assertEquals(15.724f, y, .001f)
    }

    @Test fun compareReferenceTriggers() {
        fun measure(input: String, difficulty: Int): String {
            val plan = ChartEffectPlan(C2s.parse(input, difficulty))
            return plan.events.flatMapIndexed { id, events -> events.map { it.start to id } }
                .sortedWith(compareBy({ it.first }, { it.second }))
                .joinToString("") { "${it.first} ${it.second}\n" }
        }
        fun fixture(name: String) = requireNotNull(javaClass.getResourceAsStream("/chart/timing.$name"))
            .bufferedReader().use { it.readText() }
        assertEquals(fixture("effects"), measure(fixture("c2s"), 3))
        val directory = System.getenv("CHART_EFFECT_DIR")?.let(::File) ?: return
        val cases = directory.listFiles().orEmpty().filter { it.extension == "effects" }
        require(cases.isNotEmpty()) { "No .effects files in $directory" }
        for (expected in cases) {
            val name = expected.nameWithoutExtension
            val input = File(directory, "$name.c2s").readText()
            assertEquals(name, expected.readText(), measure(input, name.substringAfterLast('-').toInt()))
        }
    }
}
