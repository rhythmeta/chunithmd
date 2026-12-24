package org.rhythmeta.chunithmd.ui.chart

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.rhythmeta.chunithmd.shared.chart.C2s

class JudgmentTest {
    private fun fixture(name: String) =
        requireNotNull(javaClass.getResourceAsStream("/chart/timing.$name")).bufferedReader().use { it.readText() }

    @Test fun compareJudgmentSteps() {
        assertEquals(fixture("txt"), measure(fixture("c2s"), 3))
        val directory = System.getenv("CHART_TIMING_DIR")?.let(::File) ?: return
        val reports = File("build/reports/chart-timing").apply { mkdirs() }
        val mismatch = mutableListOf<String>()
        for (file in directory.listFiles().orEmpty().filter { it.extension == "c2s" }) {
            val name = file.nameWithoutExtension
            val actual = measure(file.readText(), name.substringAfterLast('-').toInt())
            File(reports, "$name.steps").writeText(actual)
            if (File(directory, "$name.steps").readText() != actual) mismatch.add(name)
        }
        assertEquals(emptyList<String>(), mismatch)
    }

    private fun measure(input: String, difficulty: Int): String {
        val chart = C2s.parse(input, difficulty)
        return chart.judgments.map { it.step to it.note.kind.name }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("") { (step, kind) -> "$step $kind\n" }
    }
}
