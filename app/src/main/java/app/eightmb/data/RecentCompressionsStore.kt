package app.eightmb.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

data class RecentItem(
    val outPath: String,
    val outBytes: Long,
    val srcBytes: Long,
    val timestamp: Long,
)

object RecentCompressionsStore {
    private val KEY = stringPreferencesKey("recents_json")
    private const val MAX = 12

    fun flow(context: Context): Flow<List<RecentItem>> =
        context.prefsStore.data.map { prefs -> parse(prefs[KEY] ?: "[]") }

    suspend fun add(context: Context, item: RecentItem) {
        context.prefsStore.edit { prefs ->
            val current = parse(prefs[KEY] ?: "[]").toMutableList()
            current.add(0, item)
            val trimmed = current.take(MAX)
            prefs[KEY] = serialize(trimmed)
        }
    }

    suspend fun clear(context: Context) {
        context.prefsStore.edit { it.remove(KEY) }
    }

    private fun parse(json: String): List<RecentItem> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            RecentItem(
                outPath = o.getString("p"),
                outBytes = o.getLong("o"),
                srcBytes = o.getLong("s"),
                timestamp = o.getLong("t"),
            )
        }
    } catch (_: Throwable) { emptyList() }

    private fun serialize(items: List<RecentItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().apply {
                put("p", item.outPath); put("o", item.outBytes)
                put("s", item.srcBytes); put("t", item.timestamp)
            })
        }
        return arr.toString()
    }
}
