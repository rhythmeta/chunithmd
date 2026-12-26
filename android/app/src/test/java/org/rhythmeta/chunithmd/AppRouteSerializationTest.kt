package org.rhythmeta.chunithmd

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The navigation back stack is persisted through kotlinx.serialization as a polymorphic
 * [AppRoute] list. A route property named "type" collides with the JSON class discriminator;
 * saving then throws while the app goes to the background and the next launch falls back home.
 */
class AppRouteSerializationTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(AppRoute.serializer())

    @Test fun chartPreviewRouteRoundTripsInsideBackStack() {
        val stack = listOf(
            AppRoute.Home,
            AppRoute.SongDetail("2999"),
            AppRoute.ChartPreview(songId = "2999", chartType = "std"),
        )
        val encoded = json.encodeToString(serializer, stack)
        val decoded = json.decodeFromString(serializer, encoded)
        assertEquals(stack, decoded)
    }

    @Test fun everyRouteRoundTrips() {
        val stack = listOf(
            AppRoute.Home,
            AppRoute.Theme,
            AppRoute.Dan,
            AppRoute.DanDetail("Mate", "CLASS ∞"),
            AppRoute.OtogameLogin,
            AppRoute.OverPowerLevel("15", true),
            AppRoute.CollectionDetail("favorites"),
            AppRoute.CatalogSongDetail("2999", "transition-1"),
            AppRoute.ChartPreview(songId = "2999", chartType = "we"),
        )
        assertEquals(stack, json.decodeFromString(serializer, json.encodeToString(serializer, stack)))
    }
}
