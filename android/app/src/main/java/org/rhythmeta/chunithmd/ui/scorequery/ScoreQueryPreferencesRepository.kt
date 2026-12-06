package org.rhythmeta.chunithmd.ui.scorequery

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import org.rhythmeta.chunithmd.shared.ScoreQueryDimension
import org.rhythmeta.chunithmd.shared.ScoreQueryFilterSettings
import org.rhythmeta.chunithmd.shared.ScoreQueryPreferences
import org.rhythmeta.chunithmd.shared.ScoreQuerySettingsBackup

private val Context.scoreQueryDataStore by preferencesDataStore("score_query_preferences")

internal class ScoreQueryPreferencesRepository(context: Context) {
    private val store = context.applicationContext.scoreQueryDataStore

    val settings = store.data.map {
        ScoreQueryPreferences(
            ScoreQuerySettingsBackup.decodeFilters(it[Filters]),
            ScoreQuerySettingsBackup.dimension(it[Dimension]),
        )
    }

    suspend fun setFilters(value: ScoreQueryFilterSettings) {
        store.edit { it[Filters] = ScoreQuerySettingsBackup.encodeFilters(value) }
    }

    suspend fun setDimension(value: ScoreQueryDimension) {
        store.edit { it[Dimension] = value.name }
    }

    suspend fun replace(value: ScoreQueryPreferences) {
        store.edit {
            it[Filters] = ScoreQuerySettingsBackup.encodeFilters(value.filters)
            it[Dimension] = value.dimension.name
        }
    }

    private companion object {
        val Filters = stringPreferencesKey("filters")
        val Dimension = stringPreferencesKey("dimension")
    }
}
