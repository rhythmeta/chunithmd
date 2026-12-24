package org.rhythmeta.chunithmd.ui.chart.audio

import android.content.res.AssetManager
import android.util.Log
import java.nio.ByteBuffer
import java.io.InputStream
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Loads the CHUNPACK cue samples (baked to little-endian stereo PCM16 at 48 kHz
 * by the offline chart-asset script) into memory for the PCM mixer.
 *
 * The common case needs no conversion; other output rates are resampled with
 * linear interpolation so the cue always shares the music's frame timeline.
 */
class ChartSfxSampleBank private constructor(
    override val sampleRate: Int,
    private val samples: Map<ChartSfxKind, SfxSample>,
) : SfxSampleBank {
    override fun sample(kind: ChartSfxKind): SfxSample? = samples[kind]

    companion object {
        private const val TAG = "ChartSfxSampleBank"
        private const val ASSET_RATE = 48_000
        private const val ASSET_CHANNELS = 2

        fun load(assets: AssetManager, sampleRate: Int = ASSET_RATE): ChartSfxSampleBank =
            load({ path -> assets.open(path) }, sampleRate)

        internal fun load(open: (String) -> InputStream, sampleRate: Int = ASSET_RATE): ChartSfxSampleBank {
            val loaded = HashMap<ChartSfxKind, SfxSample>()
            val byIndex = HashMap<Int, SfxSample>()
            for (kind in ChartSfxKind.entries) {
                try {
                    val sample = byIndex.getOrPut(kind.index) {
                        val bytes = open("chart/sfx/${kind.index}.pcm").use { it.readBytes() }
                        val shorts = ShortArray(bytes.size / 2)
                        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                        val samples = if (sampleRate == ASSET_RATE) shorts else {
                            resample(shorts, ASSET_CHANNELS, ASSET_RATE, sampleRate)
                        }
                        val loop = LOOPS[kind.index]
                        SfxSample(
                            samples = samples,
                            channels = ASSET_CHANNELS,
                            loopStartFrame = if (loop == null) 0 else (loop.first.toLong() * sampleRate / ASSET_RATE).toInt(),
                            loopEndFrame = if (loop == null) 0 else (loop.second.toLong() * sampleRate / ASSET_RATE).toInt(),
                        )
                    }
                    loaded[kind] = sample
                } catch (error: Throwable) {
                    Log.w(TAG, "Unable to load cue ${kind.index}", error)
                }
            }
            return ChartSfxSampleBank(sampleRate, loaded)
        }

        // Loop ranges from the reference sfx/voices sample metadata (48 kHz frames).
        private val LOOPS = mapOf(
            3 to (139_429 to 180_563),
            5 to (139_429 to 180_563),
            12 to (178_265 to 262_589),
        )

        private fun resample(samples: ShortArray, channels: Int, from: Int, to: Int): ShortArray {
            if (from == to || samples.isEmpty()) return samples
            val inFrames = samples.size / channels
            val outFrames = (inFrames.toLong() * to / from).toInt().coerceAtLeast(1)
            val out = ShortArray(outFrames * channels)
            val step = from.toDouble() / to
            for (frame in 0 until outFrames) {
                val position = frame * step
                val left = position.toInt().coerceIn(0, inFrames - 1)
                val right = (left + 1).coerceAtMost(inFrames - 1)
                val fraction = position - left
                for (channel in 0 until channels) {
                    val value = samples[left * channels + channel] * (1.0 - fraction) +
                        samples[right * channels + channel] * fraction
                    out[frame * channels + channel] = value.roundToInt().coerceIn(-32768, 32767).toShort()
                }
            }
            return out
        }
    }
}
