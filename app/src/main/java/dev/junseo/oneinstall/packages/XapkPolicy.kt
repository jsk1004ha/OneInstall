package dev.junseo.oneinstall.packages

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry

/** JSON is only a hint. APK identity and canonical OBB names are authoritative. */
internal object XapkPolicy {
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

    fun validateIdentity(metadata: JSONObject?, packageName: String, versionCode: Long, apkEntries: Set<String>) {
        if (metadata == null) return
        if (metadata.has("package_name") && metadata.opt("package_name") != packageName)
            throw PackageImportException("XAPK 정보와 실제 앱의 패키지명이 달라요.")
        if (metadata.has("version_code")) {
            val version = metadata.opt("version_code")?.toString()?.toLongOrNull()
            if (version != versionCode) throw PackageImportException("XAPK 정보와 실제 앱의 버전이 달라요.")
        }
        optionalArray(metadata, "split_apks")?.let { declared ->
            if (declared.length() > ArchivePolicy.MAX_APK_COUNT) throw PackageImportException("분할 APK 목록이 너무 길어요.")
            val names = HashSet<String>()
            for (i in 0 until declared.length()) {
                val item = declared.optJSONObject(i) ?: throw PackageImportException("분할 APK 목록 형식이 올바르지 않아요.")
                val file = requiredString(item, "file")
                ArchivePolicy.validateEntryName(file)
                if (file !in apkEntries || !names.add(file)) throw PackageImportException("XAPK에 선언된 분할 APK가 없거나 중복돼요.")
            }
            if (names.isNotEmpty() && names != apkEntries) throw PackageImportException("XAPK 분할 APK 목록과 실제 파일 구성이 달라요.")
        }
    }

    fun resolveObbs(archive: File, entries: List<ZipEntry>, metadata: JSONObject?, packageName: String): List<ObbPart> {
        if (!packagePattern.matches(packageName)) throw PackageImportException("추가 데이터의 앱 이름을 확인하지 못했어요.")
        if (entries.size > 2) throw PackageImportException("추가 데이터는 main과 patch 파일을 하나씩만 지원해요.")
        val byName = entries.associateBy { it.name }
        val mappings = LinkedHashMap<String, String>()
        optionalArray(metadata, "expansions")?.let { declared ->
            if (declared.length() > 2) throw PackageImportException("추가 데이터 선언이 너무 많아요.")
            for (i in 0 until declared.length()) {
                val item = declared.optJSONObject(i) ?: throw PackageImportException("추가 데이터 목록 형식이 올바르지 않아요.")
                val source = requiredString(item, "file")
                val target = requiredString(item, "install_path")
                ArchivePolicy.validateEntryName(source); ArchivePolicy.validateEntryName(target)
                if (item.has("install_location") && item.opt("install_location") != "EXTERNAL_STORAGE")
                    throw PackageImportException("이 XAPK의 추가 데이터 저장 위치는 지원하지 않아요.")
                if (source !in byName || mappings.put(source, target) != null)
                    throw PackageImportException("XAPK에 선언된 추가 데이터가 없거나 중복돼요.")
            }
            if (mappings.keys != byName.keys) throw PackageImportException("XAPK의 추가 데이터 목록과 실제 파일 구성이 달라요.")
        }
        val kinds = HashSet<String>()
        val destinations = HashSet<String>()
        var bytes = 0L
        return entries.map { entry ->
            ArchivePolicy.validateEntryName(entry.name)
            if (entry.isDirectory || entry.size !in 1..ArchivePolicy.MAX_OBB_BYTES)
                throw PackageImportException("추가 데이터 크기가 올바르지 않거나 4GiB를 넘어요.")
            bytes = ArchivePolicy.addWithinBudget(bytes, entry.size, ArchivePolicy.MAX_EXPANDED_BYTES)
            val name = entry.name.substringAfterLast('/')
            val match = Regex("(main|patch)\\.([0-9]{1,10})\\.${Regex.escape(packageName)}\\.obb").matchEntire(name)
                ?: throw PackageImportException("추가 데이터의 파일명이나 패키지명이 올바르지 않아요.")
            if (match.groupValues[2].toLongOrNull() !in 0L..Int.MAX_VALUE.toLong())
                throw PackageImportException("추가 데이터의 버전 번호가 올바르지 않아요.")
            val expected = "Android/obb/$packageName/$name"
            // Accept canonical paths, or a root file explicitly/implicitly mapped by its full name.
            if (entry.name != name && entry.name != expected)
                throw PackageImportException("이 XAPK의 추가 데이터 경로는 지원하지 않아요.")
            val target = mappings[entry.name] ?: expected
            if (target != expected || !destinations.add(target) || !kinds.add(match.groupValues[1]))
                throw PackageImportException("추가 데이터의 저장 위치가 다른 앱을 가리키거나 중복돼요.")
            ObbPart(archive, entry.name, name, entry.size, entry.crc)
        }.sortedBy { it.fileName }
    }

    private fun optionalArray(objectValue: JSONObject?, key: String): JSONArray? {
        if (objectValue == null || !objectValue.has(key)) return null
        return objectValue.optJSONArray(key) ?: throw PackageImportException("XAPK의 $key 정보 형식이 올바르지 않아요.")
    }
    private fun requiredString(objectValue: JSONObject, key: String): String {
        val value = objectValue.opt(key) as? String
        return value?.takeIf { it.isNotBlank() && it.length <= 1024 }
            ?: throw PackageImportException("XAPK의 $key 정보가 올바르지 않아요.")
    }
}
