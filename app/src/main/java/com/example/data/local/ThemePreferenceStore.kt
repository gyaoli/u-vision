package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.PlayerPicturePreset
import com.example.ui.theme.CinemaThemePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.themePrefDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "starcine_theme_preferences",
)

/**
 * Persists the user's selected TV color scheme preset and player picture preset across restarts.
 */
class ThemePreferenceStore(private val context: Context) {

    val themePresetFlow: Flow<CinemaThemePreset> = context.themePrefDataStore.data.map { prefs ->
        CinemaThemePreset.fromId(prefs[KEY_THEME_PRESET])
    }

    val picturePresetFlow: Flow<PlayerPicturePreset> = context.themePrefDataStore.data.map { prefs ->
        PlayerPicturePreset.fromId(prefs[KEY_PICTURE_PRESET])
    }

    suspend fun setThemePreset(preset: CinemaThemePreset) {
        context.themePrefDataStore.edit { prefs ->
            prefs[KEY_THEME_PRESET] = preset.id
        }
    }

    suspend fun setPicturePreset(preset: PlayerPicturePreset) {
        context.themePrefDataStore.edit { prefs ->
            prefs[KEY_PICTURE_PRESET] = preset.id
        }
    }

    companion object {
        private val KEY_THEME_PRESET = stringPreferencesKey("theme_preset_id")
        private val KEY_PICTURE_PRESET = stringPreferencesKey("player_picture_preset_id")
    }
}
