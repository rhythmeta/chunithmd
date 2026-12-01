package org.rhythmeta.chunithmd.ui.constanttable

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.rhythmeta.chunithmd.shared.CatalogFilters
import org.rhythmeta.chunithmd.shared.ChunithmConstantTableRange
import org.rhythmeta.chunithmd.shared.ConstantTableSettings

internal val Context.constantTablePreferencesDataStore by preferencesDataStore(name = "constant_table_preferences")

/** Persists the two-slider range and the score-badge toggle for the Android constant table. */
class ConstantTablePreferencesRepository(context: Context) {
    private val store = context.applicationContext.constantTablePreferencesDataStore

    val settings: Flow<ConstantTableSettings> = store.data.map { values ->
        ConstantTableSettings(
            minConstant = values[MinKey] ?: 15.0,
            maxConstant = values[MaxKey] ?: 16.0,
            includeScores = values[IncludeKey] ?: false,
            worldsEnd = values[WorldsEndKey] ?: false,
            filterCategories = values[FilterCategoriesKey].orEmpty().sorted(),
            filterVersions = values[FilterVersionsKey].orEmpty().sorted(),
            filterPlayableOnly = values[FilterPlayableOnlyKey] ?: false,
            filterHideDeleted = values[FilterHideDeletedKey] ?: false,
            filterFavoritesOnly = values[FilterFavoritesOnlyKey] ?: false,
        ).normalized()
    }

    val filters: Flow<CatalogFilters> = settings.map(ConstantTableSettings::toCatalogFilters)

    suspend fun setRange(minConstant: Double, maxConstant: Double) {
        val range = ChunithmConstantTableRange.normalized(minConstant, maxConstant)
        store.edit { values ->
            values[MinKey] = range.minimum
            values[MaxKey] = range.maximum
        }
    }

    suspend fun setIncludeScores(value: Boolean) {
        store.edit { values -> values[IncludeKey] = value }
    }

    suspend fun setFilters(filters: CatalogFilters) {
        store.edit { values ->
            values[FilterCategoriesKey] = filters.categories
            values[FilterVersionsKey] = filters.versions
            values[FilterPlayableOnlyKey] = filters.playableOnly
            values[FilterHideDeletedKey] = filters.hideDeleted
            values[FilterFavoritesOnlyKey] = filters.favoritesOnly
        }
    }

    suspend fun setWorldsEnd(value: Boolean) {
        store.edit { values ->
            values[WorldsEndKey] = value
        }
    }

    /** Applies a restored snapshot; the caller has already validated the values. */
    suspend fun replace(settings: ConstantTableSettings) {
        val normalized = settings.normalized()
        store.edit { values ->
            values[MinKey] = normalized.minConstant
            values[MaxKey] = normalized.maxConstant
            values[IncludeKey] = normalized.includeScores
            values[WorldsEndKey] = normalized.worldsEnd
            values[FilterCategoriesKey] = normalized.filterCategories.toSet()
            values[FilterVersionsKey] = normalized.filterVersions.toSet()
            values[FilterPlayableOnlyKey] = normalized.filterPlayableOnly
            values[FilterHideDeletedKey] = normalized.filterHideDeleted
            values[FilterFavoritesOnlyKey] = normalized.filterFavoritesOnly
        }
    }

    private companion object {
        val MinKey = doublePreferencesKey("min_constant")
        val MaxKey = doublePreferencesKey("max_constant")
        val IncludeKey = booleanPreferencesKey("include_scores")
        val WorldsEndKey = booleanPreferencesKey("worlds_end")
        val FilterCategoriesKey = stringSetPreferencesKey("filter_categories")
        val FilterVersionsKey = stringSetPreferencesKey("filter_versions")
        val FilterPlayableOnlyKey = booleanPreferencesKey("filter_playable_only")
        val FilterHideDeletedKey = booleanPreferencesKey("filter_hide_deleted")
        val FilterFavoritesOnlyKey = booleanPreferencesKey("filter_favorites_only")
    }
}
