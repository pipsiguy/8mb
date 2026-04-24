package app.eightmb.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.prefsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

object TargetSizeStore {
    private val KEY = longPreferencesKey("target_bytes")
    const val DEFAULT_BYTES = 8L * 1000 * 1000

    fun flow(context: Context): Flow<Long> =
        context.prefsStore.data.map { it[KEY] ?: DEFAULT_BYTES }

    suspend fun set(context: Context, bytes: Long) {
        context.prefsStore.edit { it[KEY] = bytes }
    }
}

data class SizePreset(val label: String, val bytes: Long)

val SIZE_PRESETS = listOf(
    SizePreset("8 MB", 8L * 1000 * 1000),
    SizePreset("10 MB", 10L * 1000 * 1000),
    SizePreset("25 MB", 25L * 1000 * 1000),
    SizePreset("50 MB", 50L * 1000 * 1000),
)
