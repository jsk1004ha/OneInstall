package dev.junseo.oneinstall

import android.content.Context
import dev.junseo.oneinstall.ui.UiEngine
import dev.junseo.oneinstall.ui.UiHistory
import org.json.JSONArray
import org.json.JSONObject

/** Bounded local history. It contains no URI grants, pairing codes, or private keys. */
class HistoryStore(context: Context) {
    private val preferences = context.getSharedPreferences("history", Context.MODE_PRIVATE)

    fun read(): List<UiHistory> = runCatching {
        val values = JSONArray(preferences.getString("entries", "[]"))
        (0 until values.length()).map { index -> fromJson(values.getJSONObject(index)) }
    }.getOrDefault(emptyList())

    fun add(entry: UiHistory): List<UiHistory> = (listOf(entry) + read())
        .distinctBy { it.id }.take(100).also { save(it) }

    fun clear() { preferences.edit().remove("entries").apply() }

    private fun save(entries: List<UiHistory>) {
        val json = JSONArray()
        entries.forEach { json.put(toJson(it)) }
        preferences.edit().putString("entries", json.toString()).apply()
    }

    companion object {
        fun toJson(entry: UiHistory) = JSONObject().apply {
            put("id", entry.id); put("label", entry.label); put("package", entry.packageName)
            put("version", entry.versionName); put("time", entry.timestampMillis)
            put("success", entry.success); put("engine", entry.engine.name); put("detail", entry.detail)
            put("partial", entry.partial)
        }
        fun fromJson(value: JSONObject) = UiHistory(
            id = value.getString("id"), label = value.getString("label"),
            packageName = value.getString("package"), versionName = value.optString("version"),
            timestampMillis = value.getLong("time"), success = value.optBoolean("success"),
            engine = runCatching { UiEngine.valueOf(value.getString("engine")) }.getOrDefault(UiEngine.SYSTEM),
            detail = value.optString("detail"),
            partial = value.optBoolean("partial", false),
        )
    }
}
