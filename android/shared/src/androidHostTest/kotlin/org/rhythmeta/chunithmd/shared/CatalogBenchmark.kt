package org.rhythmeta.chunithmd.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.measureTime

// Run :shared:testAndroidHostTest --tests "*CatalogBenchmark" and inspect the test XML.
// Report timings separately from correctness checks so host load cannot fail CI.
class CatalogBenchmark {
    @Test
    fun catalogQueries() {
        val songs = List(2011) { i ->
            val id = (i * 971 % 2011).toString()
            CatalogSong(id, "華天月兎 $id", "Artist ${i % 100}", sheets = listOf("basic", "advanced", "expert", "master").map {
                CatalogSheet("std", it, "13", 13.0, mapOf("jp" to true))
            })
        }
        val bundle = CatalogBundle(1, Catalog(songs = songs), songs.associate {
            it.songId to listOf("别名 ${it.songId}", "alias ${it.songId}")
        })
        for ((name, sort, prefix) in listOf(
            Triple("search", CatalogSort.Default, "alias "),
            Triple("title", CatalogSort.Title, ""),
            Triple("searchTitle", CatalogSort.Title, "华")
        )) {
            var count = 0
            val times = List(21) { i ->
                val query = if (sort == CatalogSort.Default) prefix + i else prefix
                measureTime { count += CatalogQuery.filterAndSort(bundle, query, sort, i % 2 == 0).size }
            }
            assertEquals(if (sort == CatalogSort.Default) 3143 else songs.size * times.size, count)
            println("$name first=${times.first()} median=${times.drop(6).sorted()[7]} count=$count")
        }
    }
}
