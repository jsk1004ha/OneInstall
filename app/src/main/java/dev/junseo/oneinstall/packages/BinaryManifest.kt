package dev.junseo.oneinstall.packages

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** Small bounded reader of the public Android binary-resource format.
 * Format reference: AOSP androidfw/ResourceTypes.h. This is original parser code.
 */
internal object BinaryManifest {
    fun fromApk(file: File): ManifestIdentity = ZipFile(file).use { zip ->
        val entry = zip.getEntry("AndroidManifest.xml") ?: throw IOException("APK에 AndroidManifest.xml이 없어요.")
        if (entry.size > ArchivePolicy.MAX_MANIFEST_BYTES) throw IOException("앱 정보 파일이 너무 커요.")
        val bytes = zip.getInputStream(entry).use { input ->
            val out = java.io.ByteArrayOutputStream()
            ArchivePolicy.copyBounded(input, out, ArchivePolicy.MAX_MANIFEST_BYTES.toLong())
            out.toByteArray()
        }
        parse(bytes)
    }

    fun parse(bytes: ByteArray): ManifestIdentity {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun need(p: Int, n: Int) {
            if (p < 0 || n < 0 || p.toLong() + n > bytes.size) throw IOException("앱 정보가 손상됐어요.")
        }
        fun u16(p: Int): Int { need(p, 2); return b.getShort(p).toInt() and 0xffff }
        fun i32(p: Int): Int { need(p, 4); return b.getInt(p) }
        if (bytes.size < 8 || u16(0) != 0x0003) throw IOException("Android APK 형식의 앱 정보가 아니에요.")
        val declared = i32(4)
        if (declared < 8 || declared > bytes.size) throw IOException("앱 정보 크기가 올바르지 않아요.")
        var strings: List<String> = emptyList()
        fun str(index: Int): String? = if (index == -1) null else strings.getOrNull(index)
        var pkg: String? = null
        var split: String? = null
        var config: String? = null
        var version = 0L
        var major = 0L
        var versionName: String? = null
        var min = 1
        var target = 1
        var minCodename: String? = null
        var targetCodename: String? = null
        var feature = false
        val usesSplits = linkedSetOf<String>()
        val permissions = linkedSetOf<String>()
        val servicePermissions = linkedSetOf<String>()
        val requiredSplitTypes = linkedSetOf<String>()
        val splitTypes = linkedSetOf<String>()
        val requiredFeatures = arrayListOf<ManifestFeature>()
        var p = u16(2)
        while (p < declared) {
            need(p, 8)
            val type = u16(p)
            val header = u16(p + 2)
            val size = i32(p + 4)
            if (header < 8 || size < header || p.toLong() + size > declared) throw IOException("앱 정보 청크가 손상됐어요.")
            when (type) {
                0x0001 -> {
                    if (header < 28) throw IOException("앱 문자열 정보가 손상됐어요.")
                    val count = i32(p + 8)
                    val flags = i32(p + 16)
                    val start = i32(p + 20)
                    if (count !in 0..100_000 || start < header || start >= size || header.toLong() + count * 4L > size) throw IOException("앱 문자열 크기가 올바르지 않아요.")
                    val end = p + size
                    fun len8(at: Int): Pair<Int, Int> {
                        if (at >= end) throw IOException("앱 문자열이 잘렸어요.")
                        val first = bytes[at].toInt() and 255
                        return if (first and 128 != 0) {
                            if (at + 1 >= end) throw IOException("앱 문자열이 잘렸어요.")
                            (((first and 127) shl 8) or (bytes[at + 1].toInt() and 255)) to (at + 2)
                        } else first to (at + 1)
                    }
                    fun len16(at: Int): Pair<Int, Int> {
                        if (at + 2 > end) throw IOException("앱 문자열이 잘렸어요.")
                        val first = u16(at)
                        return if (first and 0x8000 != 0) {
                            if (at + 4 > end) throw IOException("앱 문자열이 잘렸어요.")
                            (((first and 0x7fff) shl 16) or u16(at + 2)) to (at + 4)
                        } else first to (at + 2)
                    }
                    var decodedBytes = 0L
                    strings = List(count) { n ->
                        val offset = i32(p + header + n * 4)
                        val atLong = p.toLong() + start + offset
                        if (offset < 0 || atLong < p + start || atLong >= end) throw IOException("앱 문자열 위치가 올바르지 않아요.")
                        val at = atLong.toInt()
                        if (flags and 0x100 != 0) {
                            val (_, afterChars) = len8(at)
                            val (len, valueStart) = len8(afterChars)
                            if (valueStart.toLong() + len >= end) throw IOException("앱 문자열이 잘렸어요.")
                            decodedBytes += len
                            if (decodedBytes > 8L * 1024 * 1024) throw IOException("앱 문자열 정보가 너무 커요.")
                            String(bytes, valueStart, len, Charsets.UTF_8)
                        } else {
                            val (len, valueStart) = len16(at)
                            if (len < 0 || valueStart.toLong() + len * 2L + 2 > end) throw IOException("앱 문자열이 잘렸어요.")
                            decodedBytes += len * 2L
                            if (decodedBytes > 8L * 1024 * 1024) throw IOException("앱 문자열 정보가 너무 커요.")
                            String(bytes, valueStart, len * 2, Charsets.UTF_16LE)
                        }
                    }
                }
                0x0102 -> {
                    if (header < 16 || size < 36) throw IOException("앱 속성 정보가 손상됐어요.")
                    val tag = str(i32(p + 20))
                    val attrStart = u16(p + 24)
                    val attrSize = u16(p + 26)
                    val attrCount = u16(p + 28)
                    val first = p.toLong() + 16 + attrStart
                    if (attrStart < 20 || attrSize < 20 || first + attrSize.toLong() * attrCount > p.toLong() + size) throw IOException("앱 속성 범위가 올바르지 않아요.")
                    val attrs = HashMap<String, Any>()
                    val androidAttrs = HashMap<String, Any>()
                    repeat(attrCount) { n ->
                        val at = first.toInt() + attrSize * n
                        val namespace = str(i32(at))
                        if (namespace != null && namespace != "http://schemas.android.com/apk/res/android") return@repeat
                        val name = str(i32(at + 4)) ?: return@repeat
                        val raw = str(i32(at + 8))
                        val dataType = bytes[at + 15].toInt() and 255
                        val data = i32(at + 16)
                        val value: Any? = raw ?: when (dataType) {
                            3 -> str(data)
                            0x10, 0x11 -> data
                            0x12 -> (data != 0)
                            else -> null
                        }
                        if (value != null) {
                            attrs[name] = value
                            if (namespace == "http://schemas.android.com/apk/res/android") androidAttrs[name] = value
                        }
                    }
                    fun s(name: String) = attrs[name] as? String
                    fun number(value: Any?): Int? = when (value) {
                        is Int -> value
                        is String -> value.toIntOrNull() ?: value.removePrefix("0x").takeIf { value.startsWith("0x") }
                            ?.toLongOrNull(16)?.takeIf { it <= 0xffffffffL }?.toInt()
                        else -> null
                    }
                    fun num(name: String) = number(attrs[name])
                    when (tag) {
                        "manifest" -> {
                            pkg = s("package")
                            split = s("split")?.takeIf { it.isNotBlank() }
                            config = s("configForSplit")?.takeIf { it.isNotBlank() }
                            version = num("versionCode")?.toLong()?.and(0xffffffffL) ?: 0L
                            major = num("versionCodeMajor")?.toLong()?.and(0xffffffffL) ?: 0L
                            versionName = s("versionName")
                            feature = attrs["isFeatureSplit"] == true
                            fun types(name: String): List<String> = s(name)?.split(',')?.map { it.trim() }
                                ?.filter { it.isNotEmpty() }?.also { values ->
                                    if (values.size > 128 || values.any { it.length > 255 || !it.matches(Regex("[A-Za-z0-9_.]+")) })
                                        throw IOException("분할 APK 종류 정보가 올바르지 않아요.")
                                }.orEmpty()
                            requiredSplitTypes += types("requiredSplitTypes")
                            splitTypes += types("splitTypes")
                        }
                        "uses-sdk" -> {
                            min = num("minSdkVersion") ?: 1
                            target = num("targetSdkVersion") ?: min
                            minCodename = s("minSdkVersion")?.takeIf { number(it) == null }
                            targetCodename = if ("targetSdkVersion" !in attrs) minCodename
                                else s("targetSdkVersion")?.takeIf { number(it) == null }
                        }
                        "uses-feature" -> {
                            if (requiredFeatures.size >= 256) throw IOException("앱에 기기 기능 선언이 너무 많아요.")
                            // Feature attributes belong to the Android namespace. Unqualified look-alikes
                            // must not turn a required feature into an optional one in this report.
                            val name = (androidAttrs["name"] as? String)?.takeIf { it.isNotBlank() }
                            val required = when (val value = androidAttrs["required"]) {
                                is Boolean -> value
                                is Int -> value != 0
                                is String -> !value.equals("false", ignoreCase = true) && value != "0"
                                else -> true
                            }
                            val version = number(androidAttrs["version"]) ?: 0
                            val glEs = if (name == null) number(androidAttrs["glEsVersion"]) ?: 0 else 0
                            if (version < 0) throw IOException("앱의 기기 기능 버전이 올바르지 않아요.")
                            if (name != null || glEs != 0) requiredFeatures += ManifestFeature(name, version, required, glEs)
                        }
                        "uses-split" -> s("name")?.let(usesSplits::add)
                        "uses-permission", "uses-permission-sdk-23" -> s("name")?.let(permissions::add)
                        "service" -> s("permission")?.let(servicePermissions::add)
                    }
                }
            }
            p += size
        }
        val packageName = pkg?.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) }
            ?: throw IOException("앱 패키지 이름을 읽을 수 없어요.")
        return ManifestIdentity(packageName, split, (major shl 32) or version, versionName, min, target,
            config, feature, usesSplits.toList(), permissions.toList(), servicePermissions.toList(),
            requiredSplitTypes, splitTypes, requiredFeatures, minCodename, targetCodename)
    }
}
