package org.rhythmeta.chunithmd.ui.chart.audio

import android.content.Context
import android.util.Log
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Loads the CHUNPACK cue samples into memory for the PCM mixer.
 *
 * The APK carries the original FLAC assets; the first chart preview decodes them alongside the
 * music into the persistent [ChartSfxCache]. Subsequent previews read cached stereo PCM16
 * directly. Cues are resampled with linear interpolation when the music rate is not 48 kHz.
 */
class ChartSfxSampleBank private constructor(
    override val sampleRate: Int,
    private val samples: Map<ChartSfxKind, SfxSample>,
) : SfxSampleBank {
    override fun sample(kind: ChartSfxKind): SfxSample? = samples[kind]

    /** Returns the bank at another output rate, preserving loop regions in frame units. */
    fun resampledTo(targetRate: Int): ChartSfxSampleBank {
        if (targetRate == sampleRate) return this
        val converted = HashMap<ChartSfxKind, SfxSample>(samples.size)
        for ((kind, sample) in samples) {
            val resampled = resample(sample.samples, sample.channels, sampleRate, targetRate)
            val frames = resampled.size / sample.channels
            val hasLoop = sample.loopEndFrame > sample.loopStartFrame
            val loopStart = if (hasLoop) {
                (sample.loopStartFrame.toLong() * targetRate / sampleRate).toInt().coerceIn(0, frames)
            } else {
                0
            }
            val loopEnd = if (hasLoop) {
                (sample.loopEndFrame.toLong() * targetRate / sampleRate).toInt()
                    .coerceIn(loopStart + 1, frames)
            } else {
                0
            }
            converted[kind] = SfxSample(resampled, sample.channels, loopStart, loopEnd)
        }
        return ChartSfxSampleBank(targetRate, converted)
    }

    companion object {
        private const val TAG = "ChartSfxSampleBank"
        const val ASSET_RATE = 48_000
        private const val ASSET_CHANNELS = 2

        /**
         * Prepares the persistent FLAC -> PCM cache at 48 kHz and loads the bank at [sampleRate].
         * Cancellation while converting propagates so leaving the preview stops work promptly;
         * other conversion failures degrade to an empty bank (the music still plays).
         */
        suspend fun load(context: Context, sampleRate: Int = ASSET_RATE): ChartSfxSampleBank =
            withContext(Dispatchers.IO) {
                val workerContext = coroutineContext
                val directory = ChartSfxCache.directory(context)
                try {
                    ChartSfxCache.ensure(
                        directory = directory,
                        openAsset = { path -> context.assets.open(path) },
                        isActive = {
                            workerContext.ensureActive()
                            true
                        },
                    )
                    loadFromCacheDirectory(directory, sampleRate)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Throwable) {
                    Log.w(TAG, "Unable to prepare PCM cue cache", error)
                    ChartSfxSampleBank(sampleRate, emptyMap())
                }
            }

        /** Loads already converted PCM files from [directory]; missing cues are skipped. */
        internal fun loadFromCacheDirectory(
            directory: File,
            sampleRate: Int = ASSET_RATE,
        ): ChartSfxSampleBank {
            val loaded = HashMap<ChartSfxKind, SfxSample>()
            val byIndex = HashMap<Int, SfxSample>()
            for (kind in ChartSfxKind.entries) {
                try {
                    val sample = byIndex.getOrPut(kind.index) {
                        val shorts = ChartSfxCache.readPcm(directory, kind.index)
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
