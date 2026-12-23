package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ThemeScheduleMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.halamanDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "halaman_reader_prefs"
)

class ReaderPreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DAY_START_HOUR = intPreferencesKey("day_start_hour")
        val NIGHT_START_HOUR = intPreferencesKey("night_start_hour")
        val READER_FONT_SIZE = floatPreferencesKey("reader_font_size")
        val READER_SURFACE = stringPreferencesKey("reader_surface")
        val HIDE_CONTROLS_ON_SCROLL = booleanPreferencesKey("hide_controls_on_scroll")
    }

    val preferencesFlow: Flow<ReaderPreferences> = context.halamanDataStore.data.map { prefs ->
        ReaderPreferences(
            themeMode = ThemeScheduleMode.fromRaw(prefs[Keys.THEME_MODE]),
            dayStartHour = prefs[Keys.DAY_START_HOUR] ?: 6,
            nightStartHour = prefs[Keys.NIGHT_START_HOUR] ?: 18,
            readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE] ?: 17f).coerceIn(14f, 28f),
            readerSurfaceMode = ReaderSurfaceMode.fromRaw(prefs[Keys.READER_SURFACE]),
            hideControlsOnScroll = prefs[Keys.HIDE_CONTROLS_ON_SCROLL] ?: true
        )
    }

    suspend fun setThemeMode(mode: ThemeScheduleMode) {
        context.halamanDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setScheduleHours(dayStart: Int, nightStart: Int) {
        context.halamanDataStore.edit {
            it[Keys.DAY_START_HOUR] = dayStart.coerceIn(4, 11)
            it[Keys.NIGHT_START_HOUR] = nightStart.coerceIn(15, 23)
        }
    }

    suspend fun setFontSize(sizeSp: Float) {
        context.halamanDataStore.edit {
            it[Keys.READER_FONT_SIZE] = sizeSp.coerceIn(14f, 28f)
        }
    }

    suspend fun setReaderSurface(mode: ReaderSurfaceMode) {
        context.halamanDataStore.edit { it[Keys.READER_SURFACE] = mode.name }
    }

    suspend fun setHideControlsOnScroll(enabled: Boolean) {
        context.halamanDataStore.edit { it[Keys.HIDE_CONTROLS_ON_SCROLL] = enabled }
    }
}
