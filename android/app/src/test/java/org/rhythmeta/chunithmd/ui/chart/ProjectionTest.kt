package org.rhythmeta.chunithmd.ui.chart

import org.junit.Assert.assertEquals
import org.junit.Test
import org.rhythmeta.chunithmd.shared.chart.ChartMotion
import org.rhythmeta.chunithmd.shared.chart.C2s

class ProjectionTest {
    private fun resource(name: String) =
        requireNotNull(javaClass.getResourceAsStream("/chart/$name")).bufferedReader().use { it.readText() }

    @Test fun compareReferenceMeasurements() {
        val chart = C2s.parse(resource("projection.c2s"), 3)
        val notes = chart.notes.sortedBy { it.points.first().ms }
        val camera = PlayCamera(1920f, 1080f)
        val motion = chart.motion()
        val errors = mutableListOf<String>()
        var compared = 0
        for (line in resource("projection.txt").lineSequence()) {
            if (line.isBlank() || line.startsWith('#')) continue
            val fields = line.split(' ')
            val ms = fields[1].toFloat()
            motion.seek(ms, fields[0].toInt())
            val actual = if (fields[2] == "bar") {
                chart.bars.filter { it > ms }.map(motion::barDepth).filter { it in ChartMotion.FAR..40f }
            } else {
                val note = notes[fields[2].toInt()]
                val p = note.points.first()
                val z = motion.depth(p, note.kind)
                if (z in ChartMotion.FAR..40f && p.ms > ms + motion.lookAheadMs()) {
                    errors.add("Visible note was culled: $line")
                }
                val x = camera.worldX((p.left + p.right) * .5f)
                listOf(p.ms, p.layer.toFloat(), x, z, camera.x(x, z), camera.y(z))
            }
            val expected = fields.drop(3).map(String::toFloat)
            if (expected != actual) errors.add("$line -> $actual")
            compared++
        }
        assertEquals(errors.take(6).joinToString("\n"), 0, errors.size)
        assertEquals(349, compared)
    }
}
