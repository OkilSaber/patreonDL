package com.patreondl.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

private val Context.settingsStore by preferencesDataStore("settings")

enum class SortOrder(val label: String, val apiValue: String) {
    NEWEST("Plus récents", "-published_at"),
    OLDEST("Plus anciens", "published_at"),
}

enum class ArchiveDisplay { FLAT, FOLDER }

data class Settings(
    val autoCheckUpdates: Boolean = true,
    val autoDownloadUpdates: Boolean = false,
    val sort: SortOrder = SortOrder.NEWEST,
    val archiveDisplay: ArchiveDisplay = ArchiveDisplay.FOLDER,
    val keepArchives: Boolean = true,
)

/** Préférences de l'app, conservées après une déconnexion. */
class AppSettings(private val context: Context) {
    private val _state = MutableStateFlow(Settings())
    val state: StateFlow<Settings> = _state

    suspend fun load() {
        _state.value = read(context.settingsStore.data.first())
    }

    suspend fun update(change: (Settings) -> Settings) {
        val preferences = context.settingsStore.edit { stored ->
            val next = change(read(stored))
            stored[AUTO_CHECK] = next.autoCheckUpdates
            stored[AUTO_DOWNLOAD] = next.autoDownloadUpdates
            stored[SORT] = next.sort.name
            stored[ARCHIVES] = next.archiveDisplay.name
            stored[KEEP_ARCHIVES] = next.keepArchives
        }
        _state.value = read(preferences)
    }

    private fun read(stored: Preferences): Settings {
        val default = Settings()
        return Settings(
            autoCheckUpdates = stored[AUTO_CHECK] ?: default.autoCheckUpdates,
            autoDownloadUpdates = stored[AUTO_DOWNLOAD] ?: default.autoDownloadUpdates,
            sort = SortOrder.entries.firstOrNull { it.name == stored[SORT] } ?: default.sort,
            archiveDisplay = ArchiveDisplay.entries.firstOrNull { it.name == stored[ARCHIVES] } ?: default.archiveDisplay,
            keepArchives = stored[KEEP_ARCHIVES] ?: default.keepArchives,
        )
    }

    private companion object {
        val AUTO_CHECK = booleanPreferencesKey("auto_check_updates")
        val AUTO_DOWNLOAD = booleanPreferencesKey("auto_download_updates")
        val SORT = stringPreferencesKey("gallery_sort")
        val ARCHIVES = stringPreferencesKey("archive_display")
        val KEEP_ARCHIVES = booleanPreferencesKey("keep_archives")
    }
}
