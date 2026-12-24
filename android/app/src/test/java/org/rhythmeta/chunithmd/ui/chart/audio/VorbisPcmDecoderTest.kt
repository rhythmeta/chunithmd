package org.rhythmeta.chunithmd.ui.chart.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM checks that the incremental JOrbis wrapper decodes real Ogg Vorbis PCM. */
class VorbisPcmDecoderTest {
    private fun toneBytes(): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/chart/tone.ogg")) { "missing tone fixture" }
            .use { it.readBytes() }

    @Test fun decodesToneAfterFormatHeadersAndAccumulatesStereoFrames() {
        val bytes = toneBytes()
        val buffer = PcmChunkBuffer()
        var rate = 0
        var channels = 0
        val decoder = VorbisPcmDecoder(buffer, { true }) { r, c ->
            rate = r
            channels = c
        }
        var offset = 0
        while (offset < bytes.size) {
            val count = minOf(513, bytes.size - offset)
            decoder.consume(bytes, offset, count)
            offset += count
        }
        assertEquals(48_000, rate)
        assertEquals(2, channels)
        val frames = buffer.availableFrames()
        assertTrue("frames=$frames", frames in 380_000L..390_000L)
        val out = ShortArray(512)
        val read = buffer.readFrames(48_000, out, 0, 256)
        assertEquals(256, read)
        assertTrue("decoded audio should not be silent", out.take(512).any { it.toInt() != 0 })
        // The 440 Hz test tone is duplicated to both channels.
        assertTrue(kotlin.math.abs(out[0].toInt() - out[1].toInt()) <= 2)
    }

    @Test fun rejectsNonVorbisBytesWithoutCrashingTheCaller() {
        val buffer = PcmChunkBuffer()
        val decoder = VorbisPcmDecoder(buffer, { true }) { _, _ -> }
        val junk = ByteArray(8_192) { 0x2A }
        decoder.consume(junk, 0, junk.size)
        assertEquals(0L, buffer.availableFrames())
    }
}
