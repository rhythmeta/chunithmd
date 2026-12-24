package org.rhythmeta.chunithmd.ui.chart.audio

import com.jcraft.jogg.Packet
import com.jcraft.jogg.Page
import com.jcraft.jogg.StreamState
import com.jcraft.jogg.SyncState
import com.jcraft.jorbis.Block
import com.jcraft.jorbis.Comment
import com.jcraft.jorbis.DspState
import com.jcraft.jorbis.Info

/**
 * Incremental Ogg Vorbis decoder backed by the pure-Java JOrbis codec.
 *
 * Ogg pages are parsed as bytes arrive, so decoding starts while the track is
 * still downloading (MediaExtractor cannot follow a growing file). Decoded
 * stereo PCM16 is appended to [buffer] for the mixer to read on its audio
 * thread. All methods are intended to be called from one decode/download
 * thread; [PcmChunkBuffer] guards the hand-off to the mixer.
 */
internal class VorbisPcmDecoder(
    private val buffer: PcmChunkBuffer,
    private val isOpen: () -> Boolean,
    private val onFormat: (sampleRate: Int, channels: Int) -> Unit,
) {
    private val sync = SyncState()
    private val stream = StreamState()
    private val page = Page()
    private val packet = Packet()
    private val info = Info()
    private val comment = Comment()
    private val dsp = DspState()
    private val block = Block(dsp)

    private var headers = 0
    private var streamInitialized = false
    private var ready = false
    private var ended = false
    private val pcm = Array<Array<FloatArray>>(1) { emptyArray() }
    private val pcmIndex = IntArray(2)

    var sampleRate: Int = 0
        private set
    var channels: Int = 2
        private set
    val isComplete: Boolean get() = ended

    init {
        sync.init()
        info.init()
        comment.init()
    }

    fun consume(bytes: ByteArray, offset: Int, length: Int) {
        if (length <= 0 || ended) return
        var written = 0
        while (written < length) {
            val count = minOf(16 * 1024, length - written)
            val index = sync.buffer(count)
            System.arraycopy(bytes, offset + written, sync.data, index, count)
            sync.wrote(count)
            written += count
            drainPages()
            if (ended) return
        }
    }

    private fun drainPages() {
        while (true) {
            val pageResult = sync.pageout(page)
            if (pageResult == 0) return
            if (pageResult < 0) continue // skipped corrupt bytes; SyncState resynchronises
            if (!streamInitialized) {
                stream.init(page.serialno())
                streamInitialized = true
            }
            stream.pagein(page)
            while (true) {
                val packetResult = stream.packetout(packet)
                if (packetResult == 0) break
                if (packetResult == -1) continue
                if (headers < 3) {
                    if (info.synthesis_headerin(comment, packet) < 0) {
                        throw IllegalStateException("Ogg stream is not Vorbis audio")
                    }
                    headers++
                    if (headers == 3) {
                        sampleRate = info.rate
                        channels = info.channels
                        dsp.synthesis_init(info)
                        block.init(dsp)
                        ready = true
                        onFormat(sampleRate, channels)
                    }
                } else if (ready) {
                    if (block.synthesis(packet) == 0) dsp.synthesis_blockin(block)
                    drainPcm()
                }
            }
            if (page.eos() != 0) {
                ended = true
                break
            }
        }
    }

    private fun drainPcm() {
        while (true) {
            val samples = dsp.synthesis_pcmout(pcm, pcmIndex)
            if (samples <= 0) break
            val source = pcm[0]
            if (source.isEmpty()) break
            val out = ShortArray(samples * 2)
            val left = source[0]
            val leftIndex = pcmIndex[0]
            if (channels <= 1 || source.size < 2) {
                for (i in 0 until samples) {
                    val value = toPcm16(left[leftIndex + i])
                    out[i * 2] = value
                    out[i * 2 + 1] = value
                }
            } else {
                val right = source[1]
                val rightIndex = pcmIndex[1]
                for (i in 0 until samples) {
                    out[i * 2] = toPcm16(left[leftIndex + i])
                    out[i * 2 + 1] = toPcm16(right[rightIndex + i])
                }
            }
            if (isOpen()) buffer.append(out, 0, out.size)
            dsp.synthesis_read(samples)
        }
    }

    private fun toPcm16(value: Float): Short =
        (value * 32768f).toInt().coerceIn(-32768, 32767).toShort()

    fun clear() {
        ready = false
        ended = true
        runCatching { block.clear() }
        runCatching { dsp.clear() }
        runCatching { stream.clear() }
        runCatching { sync.clear() }
        runCatching { info.clear() }
    }
}
