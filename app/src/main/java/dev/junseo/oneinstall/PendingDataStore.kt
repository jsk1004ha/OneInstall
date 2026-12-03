package dev.junseo.oneinstall

import android.content.Context
import dev.junseo.oneinstall.packages.ApkPart
import dev.junseo.oneinstall.packages.ObbPart
import dev.junseo.oneinstall.packages.PreparedPackage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Journal only packages whose APK installation has already reported success. */
internal class PendingDataStore(context: Context) {
    private val prefs = context.getSharedPreferences("pending_expansion_data", Context.MODE_PRIVATE)
    private val cacheRoot = File(context.cacheDir, "install-imports").canonicalFile

    fun save(pkg: PreparedPackage) {
        val value = JSONObject().apply {
            put("id", pkg.id); put("source", pkg.sourceName); put("label", pkg.label)
            put("package", pkg.packageName); put("version", pkg.versionName); put("versionCode", pkg.versionCode)
            put("minSdk", pkg.minSdk); put("targetSdk", pkg.targetSdk); put("totalBytes", pkg.totalBytes)
            put("permissions", JSONArray(pkg.permissions)); put("signers", JSONArray(pkg.signerSha256)); put("warnings", JSONArray(pkg.warnings))
            put("parts", JSONArray().apply { pkg.parts.forEach { p -> put(JSONObject().apply {
                put("path", relative(p.file)); put("split", p.splitName ?: JSONObject.NULL); put("size", p.size)
            }) } })
            put("obb", JSONArray().apply { pkg.obbParts.forEach { p -> put(JSONObject().apply {
                put("archive", relative(p.archive)); put("entry", p.entryName); put("file", p.fileName); put("size", p.size); put("crc", p.crc)
            }) } })
        }
        // Committing this tiny journal before OBB I/O makes process-death recovery explicit.
        check(prefs.edit().putString(pkg.id, value.toString()).commit()) { "추가 데이터 복구 정보를 저장하지 못했어요." }
    }

    fun remove(id: String) { prefs.edit().remove(id).apply() }
    fun clear() { prefs.edit().clear().apply() }

    /** Only successful size/hash verification followed by a rename creates a checkpoint. */
    fun markObbComplete(pkg: PreparedPackage, fileName: String, sha256: String) {
        require(pkg.obbParts.any { it.fileName == fileName })
        require(sha256.matches(Regex("[0-9a-f]{64}")))
        val value = JSONObject(prefs.getString(pkg.id, null) ?: error("추가 데이터 복구 정보가 없어요."))
        require(value.getString("package") == pkg.packageName && value.getLong("versionCode") == pkg.versionCode)
        val completed = value.optJSONObject("completedObbs") ?: JSONObject()
        completed.put(fileName, sha256)
        value.put("completedObbs", completed)
        check(prefs.edit().putString(pkg.id, value.toString()).commit()) { "완료한 추가 데이터 정보를 저장하지 못했어요." }
    }

    fun completedObbs(pkg: PreparedPackage): Map<String, String> = runCatching {
        val value = JSONObject(prefs.getString(pkg.id, null) ?: return emptyMap())
        require(value.getString("package") == pkg.packageName && value.getLong("versionCode") == pkg.versionCode)
        val completed = value.optJSONObject("completedObbs") ?: return emptyMap()
        pkg.obbParts.mapNotNull { part ->
            completed.optString(part.fileName).takeIf { it.matches(Regex("[0-9a-f]{64}")) }?.let { part.fileName to it }
        }.toMap()
    }.getOrDefault(emptyMap())

    fun read(): List<PreparedPackage> = prefs.all.mapNotNull { (id, raw) ->
        runCatching {
            require(id.matches(Regex("[0-9a-f-]{36}")))
            val v = JSONObject(raw as String)
            require(v.getString("id") == id)
            val apks = v.getJSONArray("parts")
            val data = v.getJSONArray("obb")
            require(data.length() in 1..2 && apks.length() in 1..128)
            val parts = (0 until apks.length()).map { i -> apks.getJSONObject(i).let { p ->
                val file = safeFile(p.getString("path"), id)
                require(file.length() == p.getLong("size"))
                ApkPart(file, if (p.isNull("split")) null else p.getString("split"))
            } }
            val obbs = (0 until data.length()).map { i -> data.getJSONObject(i).let { p ->
                ObbPart(safeFile(p.getString("archive"), id), p.getString("entry"), p.getString("file"), p.getLong("size"), p.optLong("crc", -1))
            } }
            fun strings(key: String) = v.getJSONArray(key).let { a -> (0 until a.length()).map(a::getString) }
            PreparedPackage(id, v.getString("source"), v.getString("label"), v.getString("package"),
                v.getString("version"), v.getLong("versionCode"), v.getInt("minSdk"), v.getInt("targetSdk"),
                v.getLong("totalBytes"), parts, strings("permissions"), strings("signers"), strings("warnings"), obbParts = obbs)
        }.onFailure { remove(id) }.getOrNull()
    }

    private fun relative(file: File): String {
        require(file.canonicalFile.toPath().startsWith(cacheRoot.toPath()))
        return file.canonicalFile.relativeTo(cacheRoot).invariantSeparatorsPath
    }

    private fun safeFile(path: String, id: String): File {
        val file = File(cacheRoot, path).canonicalFile
        require(file.toPath().startsWith(File(cacheRoot, id).toPath()) && file.isFile)
        return file
    }
}
