package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.UsbMediaFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.playbackMemoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "starcine_playback_memory",
)

data class LastPlaybackMemory(
    val uriString: String,
    val originalFileName: String,
    val displayTitle: String,
    val folderPath: String,
    val folderName: String,
    val positionMs: Long,
    val durationMs: Long,
    val savedAtMs: Long,
) {
    val isMeaningfulResume: Boolean
        get() {
            if (positionMs < 5_000L) return false
            if (durationMs > 0L && positionMs >= (durationMs * 0.97).toLong()) return false
            return true
        }
}

/**
 * Durable DataStore-backed playback memory that survives TV power-off, app termination,
 * and USB drive re-mounting so the user can resume exactly where they left off.
 */
class PlaybackMemoryStore(private val context: Context) {

    val lastPlaybackFlow: Flow<LastPlaybackMemory?> = context.playbackMemoryDataStore.data.map { prefs ->
        val uri = prefs[KEY_URI] ?: return@map null
        val position = prefs[KEY_POSITION_MS] ?: 0L
        if (uri.isBlank() || position < 3_000L) return@map null
        LastPlaybackMemory(
            uriString = uri,
            originalFileName = prefs[KEY_ORIGINAL_FILE_NAME].orEmpty(),
            displayTitle = prefs[KEY_DISPLAY_TITLE].orEmpty(),
            folderPath = prefs[KEY_FOLDER_PATH].orEmpty(),
            folderName = prefs[KEY_FOLDER_NAME].orEmpty(),
            positionMs = position,
            durationMs = prefs[KEY_DURATION_MS] ?: 0L,
            savedAtMs = prefs[KEY_SAVED_AT_MS] ?: 0L,
        )
    }

    suspend fun saveLastPlayback(
        movie: UsbMediaFile,
        positionMs: Long,
        durationMs: Long,
    ) {
        val safePosition = positionMs.coerceAtLeast(0L)
        val safeDuration = durationMs.coerceAtLeast(movie.durationMs)
        context.playbackMemoryDataStore.edit { prefs ->
            // Clear resume prompt if playback reached the very end (>= 97%)
            if (safeDuration > 0L && safePosition >= (safeDuration * 0.97).toLong()) {
                prefs.remove(KEY_URI)
                prefs.remove(KEY_POSITION_MS)
                return@edit
            }
            if (safePosition >= 3_000L) {
                prefs[KEY_URI] = movie.uriString
                prefs[KEY_ORIGINAL_FILE_NAME] = movie.originalFileName
                prefs[KEY_DISPLAY_TITLE] = movie.displayTitle
                prefs[KEY_FOLDER_PATH] = movie.folderPath
                prefs[KEY_FOLDER_NAME] = movie.folderName
                prefs[KEY_POSITION_MS] = safePosition
                prefs[KEY_DURATION_MS] = safeDuration
                prefs[KEY_SAVED_AT_MS] = System.currentTimeMillis()
            }
        }
    }

    suspend fun clearLastPlayback() {
        context.playbackMemoryDataStore.edit { prefs ->
            prefs.remove(KEY_URI)
            prefs.remove(KEY_ORIGINAL_FILE_NAME)
            prefs.remove(KEY_DISPLAY_TITLE)
            prefs.remove(KEY_FOLDER_PATH)
            prefs.remove(KEY_FOLDER_NAME)
            prefs.remove(KEY_POSITION_MS)
            prefs.remove(KEY_DURATION_MS)
            prefs.remove(KEY_SAVED_AT_MS)
        }
    }

    companion object {
        private val KEY_URI = stringPreferencesKey("last_uri")
        private val KEY_ORIGINAL_FILE_NAME = stringPreferencesKey("last_original_file_name")
        private val KEY_DISPLAY_TITLE = stringPreferencesKey("last_display_title")
        private val KEY_FOLDER_PATH = stringPreferencesKey("last_folder_path")
        private val KEY_FOLDER_NAME = stringPreferencesKey("last_folder_name")
        private val KEY_POSITION_MS = longPreferencesKey("last_position_ms")
        private val KEY_DURATION_MS = longPreferencesKey("last_duration_ms")
        private val KEY_SAVED_AT_MS = longPreferencesKey("last_saved_at_ms")
    }
}
