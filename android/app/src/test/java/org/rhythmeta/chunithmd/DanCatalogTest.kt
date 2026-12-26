package org.rhythmeta.chunithmd

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.rhythmeta.chunithmd.shared.*

class DanCatalogTest {
    private fun bundle(dan: String = "") =
        CatalogJson.decodeBundle("""{"schemaVersion":1,"catalog":{"songs":[]}$dan}""")

    @Test fun absentRecoveryHasNoBadgeLabel() {
        val course = DanCourse("Test", 50, "miss", tracks = emptyList())
        assertNull(course.recoveryLabel())
        assertTrue(course.copy(recovery = DanRecovery("betweenTracks", 10)).recoveryLabel().orEmpty().contains("+10"))
    }

    @Test fun oldCacheAndUpdatedBundle() {
        assertNull(bundle().dan)
        val json = File("../../src/static-bundle/dan.json").readText()
        val updated = bundle(""", "dan":$json""")
        val data = requireNotNull(updated.dan)
        assertEquals(data, CatalogJson.decodeBundle(CatalogJson.encodeBundle(updated)).dan)
        val courses = data.versions.flatMap { it.classes }.flatMap { it.courses }
        assertTrue(courses.isNotEmpty())
        assertTrue(courses.all { it.tracks.size == 3 && it.life > 0 && it.name.isNotBlank() })
        val tracks = courses.flatMap { it.tracks }
        assertTrue(tracks.any { it.title == "]-[|/34<#!" })
        for (track in tracks) {
            if (track.poolId != null) assertNotNull(data.pools.getValue(requireNotNull(track.poolId)).rule)
            else assertTrue(track.title.isNotBlank() && track.difficulty.isNotBlank() && track.level.isNotBlank())
        }
    }

    @Test fun clutterSetMatchesCurlyQuotesToTheCatalogMasterChart() {
        val title = """Little "Sister" Bitch"""
        val song = CatalogSong(title, title, sheets = listOf(CatalogSheet("std", "master", "13+")))
        val json = File("../../src/static-bundle/dan.json").readText()
        val source = bundle(""", "dan":$json""").copy(catalog = Catalog(songs = listOf(song)))
        val course = requireNotNull(source.dan).versions.single { it.name == "Mate" }
            .classes.single { it.name == "CLASS EXTRA" }.courses.single { it.name == "Clutter Set" }
        val poolId = requireNotNull(course.tracks.first().poolId)
        val track = source.danPools("Mate", listOf(course)).getValue(poolId).charts.single { "Sister" in it.title }
        val index = DanSongIndex(listOf(song))
        assertEquals("$title:std:master", index.resolve(track)?.sheetKey)
        assertEquals("$title:std:master", index.resolve(track.copy(title = "Little “Sister” Bitch"))?.sheetKey)
        assertEquals("13+", track.level)
        assertEquals(13.9, requireNotNull(track.constant), 0.0)
    }

    @Test fun historicalPoolsMatchTheOriginalDefinitions() {
        val dir = File("../../src/static-bundle")
        val raw = CatalogJson.codec.parseToJsonElement(dir.resolve("dan-history.json").readText()).jsonObject
        val versions = raw.getValue("versions").jsonArray.map { it.jsonPrimitive.content }
        val archive = raw.getValue("changes").jsonObject.flatMap { (title, sheets) ->
            sheets.jsonObject.map { (difficulty, changes) ->
                ArchivedDanChart(title, difficulty, changes.jsonObject.mapValues { it.value.jsonPrimitive.content })
            }
        }
        val catalog = Catalog(songs = emptyList(), danVersions = versions, danArchive = archive)
        val source = bundle(""", "dan":${dir.resolve("dan.json").readText()}""").copy(catalog = catalog)
        val pools = requireNotNull(source.dan).versions.flatMap { version ->
            source.danPools(version.name, version.classes.flatMap { it.courses }).toList()
        }.toMap()
        // Baseline from 8e20ba3. Include duplicates, ignore display order, and compare each pool separately.
        File("src/test/resources/dan-pools.tsv").forEachLine { line ->
            val (id, count, expected) = line.split('\t')
            val charts = pools.getValue(id).charts
            assertEquals(id, count.toInt(), charts.size)
            val rows = charts.map {
                listOf(it.title, it.difficulty, it.level, it.constant?.toString().orEmpty()).joinToString("\t")
            }.sorted().joinToString("\n")
            val digest = MessageDigest.getInstance("SHA-256").digest(rows.toByteArray())
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            assertEquals(id, expected, digest)
        }
    }

    @Test fun poolsFollowTheUpdatedBundleAndPreserveSheetIdentity() {
        val sheet = CatalogSheet("std", "master", "13+", regions = mapOf("jp" to true), internalLevelValue = 13.8)
        val song = CatalogSong("a", "Test", version = "SUN PLUS", artist = "Test Band", sheets = listOf(
            sheet, sheet.copy(difficulty = "expert"), sheet.copy(type = "we"),
            sheet.copy(difficulty = "advanced", regions = mapOf("intl" to true)),
        ))
        val pools = mapOf(
            "level" to DanPool("Lv 13+", rule = DanPoolRule(levels = setOf("13+"))),
            "theme" to DanPool("theme", rule = DanPoolRule(difficulty = "MASTER", songIds = listOf("a"))),
            "old" to DanPool("Lv 13+", charts = listOf(DanTrack("stale", "MASTER", "13+"))),
        )
        val courses = listOf(DanCourse("Test", 50, "miss", tracks = pools.keys.map { DanTrack(poolId = it) }))
        val versions = listOf("SUN", "SUN PLUS", "LUMINOUS").map { CatalogVersion(it) }
        val data = DanCatalog(listOf(DanVersion("LUMINOUS", emptyList()), DanVersion("SUN", emptyList())), pools)
        fun resolve(current: CatalogSong) = CatalogBundle(
            1, Catalog(versions = versions, songs = listOf(current)),
            dan = data,
        ).danPools("SUN", courses)
        val result = resolve(song)
        val charts = result.getValue("level").charts
        assertEquals(listOf("EXPERT", "MASTER"), charts.map { it.difficulty })
        assertEquals("stale", result.getValue("old").charts.single().title)
        assertEquals("a", result.getValue("theme").charts.single().songId)
        assertEquals("a:std:expert", DanSongIndex(listOf(song)).resolve(charts.first())?.sheetKey)
        val updated = resolve(song.copy(sheets = listOf(sheet.copy(level = "14"))))
        assertTrue(updated.getValue("level").charts.isEmpty())
        assertEquals("14", updated.getValue("theme").charts.single().level)
    }

    @Test fun worldsEndVariantsKeepTheirOwnJacketsAndScores() {
        val modes = (1..6).map { n ->
            CatalogSong("mode$n", "Random", imageName = "$n.png", sheets = listOf(CatalogSheet("we", "【分】", "☆☆☆")))
        }
        val index = DanSongIndex(modes + listOf(
            CatalogSong("normal", "Random", sheets = listOf(CatalogSheet("std", "master", "14"))),
            CatalogSong("other", "Random", sheets = listOf(CatalogSheet("we", "【分】", "☆☆"))),
        ))
        val group = requireNotNull(index.resolve(DanTrack("[分] RANDOM", "WE", "分☆3")))
        assertNull(group.sheetKey)
        assertEquals(6, group.variants.size)
        group.variants.forEachIndexed { i, track ->
            val mode = requireNotNull(index.resolve(track))
            assertEquals(modes[i].imageName, mode.song.imageName)
            assertEquals("mode${i + 1}:we:【分】", mode.sheetKey)
            assertTrue(mode.variants.isEmpty())
        }
        assertEquals("other", index.resolve(DanTrack("Random", "WE", "分☆2"))?.song?.songId)
        assertNull(index.resolve(DanTrack("Random", "WE", "狂☆3")))
        assertNull(index.resolve(DanTrack("Random", "WE", "分☆5")))
    }

    @Test fun matchesChartIdentityAcrossLevelChangesWithoutMixingScores() {
        val normal = CatalogSong("a", "Song!", sheets = listOf(CatalogSheet("std", "master", "14")))
        val special = CatalogSong("b", "Song!", sheets = listOf(CatalogSheet("we", "【狂】", "5")))
        val index = DanSongIndex(listOf(normal, special))
        assertEquals("a:std:master", index.resolve(DanTrack("Song！", "MASTER", "13+"))?.sheetKey)
        assertEquals("b:we:【狂】", index.resolve(DanTrack("Song!", "WE", "狂☆5"))?.sheetKey)
        assertNull(index.resolve(DanTrack("Song!", "WE", "布☆3"))?.sheetKey)
        assertNull(index.resolve(DanTrack("Song!", "EXPERT", "12"))?.sheetKey)
        assertNull(index.resolve(DanTrack(poolId = "random")))
        val duplicate = normal.copy(songId = "c")
        assertNull(DanSongIndex(listOf(normal, duplicate)).resolve(DanTrack("Song!", "MASTER", "14")))
    }
}
