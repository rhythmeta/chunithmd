package org.rhythmeta.chunithmd.ui.chart.audio

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The bundled cues ship as FLAC; the first preview converts them once into persistent PCM. */
class ChartSfxCacheTest {
    private lateinit var cacheDirectory: File

    private fun openAsset(path: String): InputStream = File("src/main/assets", path).inputStream()

    @Before fun createDirectory() {
        cacheDirectory = File(System.getProperty("java.io.tmpdir"), "chunithmd-sfx-cache-${System.nanoTime()}")
    }

    @After fun cleanDirectory() {
        cacheDirectory.deleteRecursively()
    }

    @Test fun shipsFlacAssetsNotPreconvertedPcm() {
        val sfxDir = File("src/main/assets/chart/sfx")
        val files = sfxDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(
            listOf(2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17).map { "$it.flac" }.sorted(),
            files,
        )
        assertTrue("FLAC cues should be the original assets", files.all { File(sfxDir, it).length() > 50_000L })
    }

    @Test fun firstOpenConvertsFlacAndLaterOpensReusePersistentPcmWithoutTouchingFlac() {
        var opens = 0
        val directory = ChartSfxCache.ensure(cacheDirectory, { path ->
            opens++
            openAsset(path)
        })
        assertEquals(directory, cacheDirectory)
        assertEquals(16, opens)
        assertTrue(ChartSfxCache.isValid(cacheDirectory))
        val manifest = File(cacheDirectory, "manifest.txt").readText()
        assertTrue(manifest.startsWith("version=1\nrate=48000\nchannels=2\nbits=16\n"))
        assertTrue(manifest.contains("2=215080"))
        assertTrue(manifest.contains("4=58439"))
        assertTrue(manifest.contains("12=262589"))
        assertEquals(215_080L * 4L, File(cacheDirectory, "2.pcm").length())
        assertEquals(58_439L * 4L, File(cacheDirectory, "4.pcm").length())
        assertEquals(16, cacheDirectory.listFiles()?.count { it.name.endsWith(".pcm") })

        // A second preview opening must not decode or even open the FLAC assets again.
        var reopenedAssets = 0
        ChartSfxCache.ensure(cacheDirectory, { path ->
            reopenedAssets++
            openAsset(path)
        })
        assertEquals(0, reopenedAssets)
        assertTrue(ChartSfxCache.isValid(cacheDirectory))
        assertNotNull(ChartSfxCache.readPcm(cacheDirectory, 2))
        assertTrue(ChartSfxCache.readPcm(cacheDirectory, 2).any { it.toInt() != 0 })
    }

    @Test fun truncatedPcmOrStaleManifestRebuildsTheConvertedCache() {
        ChartSfxCache.ensure(cacheDirectory, ::openAsset)
        // Simulate a directory that was killed mid-write or externally truncated.
        File(cacheDirectory, "4.pcm").outputStream().use { it.write(byteArrayOf(1, 2, 3)) }
        assertFalse(ChartSfxCache.isValid(cacheDirectory))
        var opens = 0
        ChartSfxCache.ensure(cacheDirectory, { path -> opens++; openAsset(path) })
        assertEquals(16, opens)
        assertEquals(58_439L * 4L, File(cacheDirectory, "4.pcm").length())
        assertTrue(ChartSfxCache.isValid(cacheDirectory))

        // A manifest from another cache version is not reused either.
        File(cacheDirectory, "manifest.txt").writeText("version=999\nrate=48000\nchannels=2\nbits=16\n")
        assertFalse(ChartSfxCache.isValid(cacheDirectory))
        opens = 0
        ChartSfxCache.ensure(cacheDirectory, { path -> opens++; openAsset(path) })
        assertEquals(16, opens)
        assertTrue(ChartSfxCache.isValid(cacheDirectory))
    }

    @Test fun cancellationDuringFirstConversionLeavesNoPartialCache() {
        var ticks = 0
        try {
            ChartSfxCache.ensure(
                directory = cacheDirectory,
                openAsset = ::openAsset,
                isActive = {
                    ticks++
                    if (ticks > 6) throw CancellationException("preview left")
                    true
                },
            )
            fail("conversion should have been cancelled")
        } catch (_: CancellationException) {
            // expected
        }
        assertFalse(ChartSfxCache.isValid(cacheDirectory))
        val leftovers = cacheDirectory.listFiles()?.map { it.name }.orEmpty()
        assertTrue("partial cache left behind: $leftovers", leftovers.isEmpty())
        // Next preview converts from scratch and succeeds.
        ChartSfxCache.ensure(cacheDirectory, ::openAsset)
        assertTrue(ChartSfxCache.isValid(cacheDirectory))
    }

    @Test fun undecodableFlacDoesNotPublishManifest() {
        var opens = 0
        try {
            ChartSfxCache.ensure(cacheDirectory, { path ->
                opens++
                if (path.endsWith("/4.flac")) "not a flac".byteInputStream() else openAsset(path)
            })
            fail("corrupt cue should fail conversion")
        } catch (_: Throwable) {
            // expected
        }
        assertFalse(ChartSfxCache.isValid(cacheDirectory))
        assertTrue(cacheDirectory.listFiles()?.isEmpty() ?: true)
    }
}
