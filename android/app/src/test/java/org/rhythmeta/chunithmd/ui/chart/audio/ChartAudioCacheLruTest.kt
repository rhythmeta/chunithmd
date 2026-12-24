package org.rhythmeta.chunithmd.ui.chart.audio

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartAudioCacheLruTest {
    private fun id(index: Int): String = (2999 + index).toString()

    private fun createGroup(directory: File, index: Int, lastModified: Long) {
        val key = id(index)
        listOf(
            "$key.ogg",
            "$key.ogg.part",
            "$key.pcm",
            "$key.meta",
        ).forEach { name ->
            val file = File(directory, name)
            file.writeText("x")
            file.setLastModified(lastModified)
        }
    }

    private fun existingGroups(directory: File): Set<String> =
        directory.listFiles().orEmpty()
            .map { it.name.substringBefore('.') }
            .filter { it.isNotEmpty() }
            .toSet()

    @Test fun keepsOnlyTheFiveMostRecentSongsAndDeletesTheirLeftovers() {
        val directory = Files.createTempDirectory("chart-audio-lru").toFile()
        try {
            repeat(7) { index -> createGroup(directory, index, 1_000L * index) }
            ChartAudioCacheLru.prune(directory, keepKeys = setOf(id(6)))
            assertEquals((2..6).map(::id).toSet(), existingGroups(directory))
            assertFalse(File(directory, "${id(0)}.ogg").exists())
            assertFalse(File(directory, "${id(0)}.ogg.part").exists())
            assertFalse(File(directory, "${id(0)}.pcm").exists())
            assertTrue(File(directory, "${id(6)}.ogg").exists())
            assertTrue(File(directory, "${id(6)}.ogg.part").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun neverDeletesTheSongBeingPreparedEvenIfItIsOldest() {
        val directory = Files.createTempDirectory("chart-audio-lru-keep").toFile()
        try {
            repeat(6) { index -> createGroup(directory, index, 1_000L * index) }
            ChartAudioCacheLru.prune(directory, keepKeys = setOf(id(0)))
            val remaining = existingGroups(directory)
            assertEquals(5, remaining.size)
            assertTrue(id(0) in remaining)
            assertFalse(id(1) in remaining)
            assertTrue(id(5) in remaining)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun purgesLegacyPcmAndMetaButKeepsOgg() {
        val directory = Files.createTempDirectory("chart-audio-legacy").toFile()
        try {
            createGroup(directory, 0, 1_000L)
            ChartAudioCacheLru.purgeLegacyFiles(directory)
            val remaining = directory.listFiles().orEmpty().map { it.name }.toSet()
            assertEquals(setOf("${id(0)}.ogg", "${id(0)}.ogg.part"), remaining)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun doesNothingWhenAtOrBelowTheLimit() {
        val directory = Files.createTempDirectory("chart-audio-lru-limit").toFile()
        try {
            repeat(5) { index -> createGroup(directory, index, 1_000L * index) }
            ChartAudioCacheLru.prune(directory)
            assertEquals(5, existingGroups(directory).size)
        } finally {
            directory.deleteRecursively()
        }
    }
}
