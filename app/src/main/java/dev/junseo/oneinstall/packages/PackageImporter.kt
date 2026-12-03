package dev.junseo.oneinstall.packages

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.android.apksig.ApkVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipException
import java.util.zip.ZipFile

class PackageImporter(context: Context) {
    private val app = context.applicationContext
    private val cacheRoot = File(app.cacheDir, "install-imports")

    suspend fun prepare(uri: Uri, onProgress: (Float) -> Unit = {}): PreparedPackage = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        val progress = ProgressReporter(onProgress)
        progress.report(0f)
        val id = UUID.randomUUID().toString()
        val work = File(cacheRoot, id)
        check(work.mkdirs()) { "임시 파일을 준비하지 못했어요." }
        try {
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "앱 파일"
            var declaredSize = -1L
            runCatching {
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameColumn >= 0) displayName = cursor.getString(nameColumn) ?: displayName
                        if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) declaredSize = cursor.getLong(sizeColumn)
                    }
                }
            }
            if (declaredSize > ArchivePolicy.MAX_SOURCE_BYTES) throw PackageImportException("16GiB 이하의 설치 파일을 골라 주세요.")
            if (declaredSize > 0 && declaredSize + 64 * 1024 * 1024L > work.usableSpace)
                throw PackageImportException("앱 파일을 준비할 저장 공간이 부족해요.")
            val source = File(work, "source.apk")
            app.contentResolver.openInputStream(uri)?.use { input ->
                source.outputStream().use { output ->
                    ArchivePolicy.copyBounded(input, output, ArchivePolicy.MAX_SOURCE_BYTES, { job.ensureActive() }) { count ->
                        if (declaredSize > 0) progress.report((count.toFloat() / declaredSize * 0.4f).coerceIn(0f, 0.4f))
                    }
                }
            } ?: throw PackageImportException("파일을 열 수 없어요. 파일 앱에서 다시 선택해 주세요.")
            if (source.length() == 0L) throw PackageImportException("빈 파일이에요.")
            progress.report(0.4f)
            // Bound the central directory before ZipFile allocates its in-memory entry index.
            ZipDirectoryPolicy.validate(source, maxEntries = 100_000) { job.ensureActive() }
            val container = ZipFile(source).use { zip ->
                if (zip.getEntry("AndroidManifest.xml") != null) {
                    if (source.length() > ArchivePolicy.MAX_APK_BYTES) throw PackageImportException("단일 APK는 2GiB 이하까지 지원해요.")
                    ExtractedContainer(listOf(source))
                } else {
                    ZipDirectoryPolicy.validate(source) { job.ensureActive() }
                    extractContainer(zip, work) { job.ensureActive() }
                }
            }
            val files = container.files
            if (files.firstOrNull() != source && container.obbEntries.isEmpty()) source.delete()
            val inspected = ArrayList<InspectedApk>(files.size)
            for ((index, file) in files.withIndex()) {
                job.ensureActive()
                // A container's bounds do not bound the ZIP directory inside each nested APK.
                if (file != source) ZipDirectoryPolicy.validate(file, maxEntries = 100_000) { job.ensureActive() }
                val manifest = BinaryManifest.fromApk(file)
                val nativeAbis = ZipFile(file).use { apk ->
                    apk.entries().asSequence().map { it.name }.filter { it.startsWith("lib/") && it.endsWith(".so") }
                        .map { it.split('/').getOrNull(1) }.filterNotNull().toSet()
                }
                inspected += InspectedApk(file, manifest, emptyList(), nativeAbis)
                progress.report(0.4f + 0.2f * (index + 1).toFloat() / files.size)
            }
            val localeList = app.resources.configuration.locales
            val candidates = SplitSelector.select(inspected, Build.SUPPORTED_ABIS.toList(),
                app.resources.displayMetrics.densityDpi, (0 until localeList.size()).map { localeList[it].toLanguageTag() })
            // Verify every APK that will be installed; unused language/ABI variants need no full signature pass.
            val selected = candidates.mapIndexed { index, candidate ->
                job.ensureActive()
                val verify = ApkVerifier.Builder(candidate.file)
                    .setMinCheckedPlatformVersion(Build.VERSION.SDK_INT)
                    .setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT).build().verify()
                if (!verify.isVerified || verify.signerCertificates.isEmpty()) {
                    throw PackageImportException("APK 서명을 확인하지 못했어요. 파일이 손상됐거나 현재 Android에서 지원하지 않는 서명이에요.")
                }
                val hashes = verify.signerCertificates.map { cert ->
                    MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
                }.sorted()
                progress.report(0.6f + 0.35f * (index + 1).toFloat() / candidates.size)
                candidate.copy(signers = hashes)
            }
            val base = selected.first()
            if (selected.any { it.signers != base.signers })
                throw PackageImportException("설치할 분할 APK의 서명이 서로 달라요. 같은 배포본을 다시 받아 주세요.")
            XapkPolicy.validateIdentity(container.metadata, base.manifest.packageName, base.manifest.versionCode, container.apkEntryNames)
            val obbs = XapkPolicy.resolveObbs(source, container.obbEntries, container.metadata, base.manifest.packageName)
            val pm = app.packageManager
            @Suppress("DEPRECATION")
            val info = pm.getPackageArchiveInfo(base.file.absolutePath, PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SERVICES)
            if (info != null && (info.packageName != base.manifest.packageName || info.longVersionCode != base.manifest.versionCode))
                throw PackageImportException("앱의 패키지 정보가 일치하지 않아요. 다른 배포본을 선택해 주세요.")
            val application = info?.applicationInfo?.apply {
                sourceDir = base.file.absolutePath
                publicSourceDir = base.file.absolutePath
                if (selected.size > 1) {
                    splitSourceDirs = selected.drop(1).map { it.file.absolutePath }.toTypedArray()
                    splitPublicSourceDirs = splitSourceDirs
                }
            }
            val minSdk = application?.minSdkVersion ?: base.manifest.minSdk
            if (minSdk > Build.VERSION.SDK_INT)
                throw PackageImportException("이 앱은 Android API $minSdk 이상에서 설치할 수 있어요. 현재 기기는 API ${Build.VERSION.SDK_INT}예요.")
            val label = runCatching { application?.loadLabel(pm)?.toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: base.manifest.packageName
            val icon = runCatching { application?.loadIcon(pm) }.getOrNull()
            val installed = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(base.manifest.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }.getOrNull()
            val warnings = ArrayList<String>()
            if (obbs.isNotEmpty()) warnings += "추가 데이터 ${obbs.size}개를 함께 설치해요. 기기 연결이 필요해요."
            if (inspected.size != selected.size) warnings += "기기에 맞는 분할 APK ${selected.size}개를 골랐어요."
            if (installed != null && installed.longVersionCode > base.manifest.versionCode)
                warnings += "설치된 버전보다 이전 버전이에요. Android가 다운그레이드를 거부할 수 있어요."
            if (installed != null) {
                val installedSigners = installed.signingInfo?.apkContentsSigners?.map { signature ->
                    MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString(":") { "%02X".format(it) }
                }?.sorted()
                if (installedSigners != null && installedSigners != base.signers)
                    warnings += "현재 설치된 앱과 서명 인증서가 달라요. 인증서 변경 이력이 없으면 업데이트가 거부돼요."
            }
            val servicePermissions = (selected.flatMap { it.manifest.servicePermissions } + info?.services.orEmpty().mapNotNull { it.permission }).toSet()
            if ("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" in servicePermissions)
                warnings += "알림 접근 기능이 있는 앱이에요. 설치 후 Android 설정에서 직접 허용해야 해요."
            if ("android.permission.BIND_ACCESSIBILITY_SERVICE" in servicePermissions)
                warnings += "접근성 서비스가 있는 앱이에요. 설치 후 Android 설정에서 직접 허용해야 해요."
            val selectedFiles = selected.map { it.file }.toSet()
            inspected.filter { it.file !in selectedFiles }.forEach { it.file.delete() }
            val parts = selected.map { ApkPart(it.file, it.manifest.splitName) }
            progress.report(1f)
            PreparedPackage(id, displayName.take(160), label, base.manifest.packageName,
                info?.versionName ?: base.manifest.versionName ?: base.manifest.versionCode.toString(), base.manifest.versionCode,
                minSdk, application?.targetSdkVersion ?: base.manifest.targetSdk, parts.sumOf { it.size }, parts,
                selected.flatMap { it.manifest.permissions }.distinct().sorted(), base.signers, warnings, icon,
                installed?.versionName, true, obbParts = obbs)
        } catch (error: Exception) {
            work.deleteRecursively()
            when (error) {
                is CancellationException -> throw error
                is PackageImportException -> throw error
                is SecurityException -> throw PackageImportException("파일 읽기 권한이 없어요. 파일 선택 버튼으로 다시 골라 주세요.", error)
                is ZipException -> throw PackageImportException("APK 또는 압축 파일이 손상됐어요. 다시 내려받아 주세요.", error)
                is IOException -> throw PackageImportException(error.message ?: "파일을 읽지 못했어요.", error)
                else -> throw PackageImportException("앱 파일을 분석하지 못했어요. 다른 배포본으로 다시 시도해 주세요.", error)
            }
        }
    }

    private data class ExtractedContainer(
        val files: List<File>,
        val obbEntries: List<java.util.zip.ZipEntry> = emptyList(),
        val metadata: JSONObject? = null,
        val apkEntryNames: Set<String> = emptySet(),
    )

    private fun extractContainer(zip: ZipFile, work: File, active: () -> Unit): ExtractedContainer {
        val entries = ArrayList<java.util.zip.ZipEntry>()
        val obbs = ArrayList<java.util.zip.ZipEntry>()
        val seenNames = HashSet<String>()
        val iterator = zip.entries()
        var count = 0
        var declaredTotal = 0L
        while (iterator.hasMoreElements()) {
            active()
            val entry = iterator.nextElement()
            if (++count > ArchivePolicy.MAX_ENTRY_COUNT) throw PackageImportException("압축 파일에 항목이 너무 많아요.")
            ArchivePolicy.validateEntryName(entry.name)
            if (!seenNames.add(entry.name)) throw PackageImportException("압축 파일에 같은 경로가 두 번 들어 있어요.")
            val lower = entry.name.lowercase(Locale.ROOT)
            if (lower == "android/data" || lower.startsWith("android/data/"))
                throw PackageImportException("Android/data에 별도 파일을 넣어야 하는 묶음은 지원하지 않아요.")
            if (entry.isDirectory) continue
            if (lower.endsWith(".apk")) entries += entry
            if (lower.endsWith(".obb")) obbs += entry
            if (lower.endsWith(".apk") || lower.endsWith(".obb")) {
                val limit = if (lower.endsWith(".obb")) ArchivePolicy.MAX_OBB_BYTES else ArchivePolicy.MAX_APK_BYTES
                if (entry.size !in 1L..limit) throw PackageImportException("묶음 안의 파일 크기가 올바르지 않거나 지원 한도를 넘어요.")
                declaredTotal = ArchivePolicy.addWithinBudget(declaredTotal, entry.size, ArchivePolicy.MAX_EXPANDED_BYTES)
                if (entry.size > 1024 * 1024 && (entry.compressedSize <= 0 || entry.size / entry.compressedSize > 200))
                    throw PackageImportException("압축률이 비정상적으로 큰 파일이에요.")
            }
        }
        if (entries.isEmpty()) throw PackageImportException("APK가 들어 있지 않아요. APK·APKS·APKM·XAPK 파일을 골라 주세요.")
        if (entries.size > ArchivePolicy.MAX_APK_COUNT) throw PackageImportException("분할 APK는 한 번에 ${ArchivePolicy.MAX_APK_COUNT}개까지 열 수 있어요.")
        if (obbs.size > 2) throw PackageImportException("추가 데이터는 main과 patch 파일을 하나씩만 지원해요.")
        if (entries.any { it.name.startsWith("standalones/") } && entries.size > 1)
            throw PackageImportException("여러 기기용 APK가 들어 있어요. 이 기기용으로 내보낸 APK 묶음이나 universal.apk를 골라 주세요.")
        val metadata = zip.getEntry("manifest.json")?.let { manifest ->
            if (manifest.isDirectory || manifest.size > 1024 * 1024) throw PackageImportException("묶음의 앱 정보가 너무 커요.")
            val buffer = java.io.ByteArrayOutputStream()
            zip.getInputStream(manifest).use { ArchivePolicy.copyBounded(it, buffer, 1024 * 1024L, active) }
            try { JSONObject(buffer.toString(Charsets.UTF_8.name())) }
            catch (error: org.json.JSONException) { throw PackageImportException("XAPK의 앱 정보가 손상됐어요.", error) }
        }
        // OBBs are deliberately left in the source ZIP; only APK bytes require local seekable files.
        val apkBytes = entries.sumOf { it.size }
        if (apkBytes > ArchivePolicy.MAX_APK_TOTAL_BYTES)
            throw PackageImportException("묶음 안의 APK 용량 합계는 8GiB 이하까지 지원해요.")
        if (apkBytes + 64 * 1024 * 1024L > work.usableSpace)
            throw PackageImportException("APK를 준비할 저장 공간이 부족해요.")
        var total = 0L
        val files = entries.mapIndexed { index, entry ->
            active()
            val file = File(work, "part_$index.apk")
            val before = total
            val checksum = java.util.zip.CRC32()
            java.util.zip.CheckedInputStream(zip.getInputStream(entry), checksum).use { input -> file.outputStream().use { output ->
                val limit = minOf(ArchivePolicy.MAX_APK_BYTES, ArchivePolicy.MAX_EXPANDED_BYTES - before, entry.size)
                total += ArchivePolicy.copyBounded(input, output, limit, active)
            } }
            if (file.length() != entry.size || (entry.crc >= 0 && checksum.value != entry.crc))
                throw PackageImportException("압축된 APK가 손상됐어요. 파일을 다시 내려받아 주세요.")
            file
        }
        return ExtractedContainer(files, obbs, metadata, entries.map { it.name }.toSet())
    }

    fun cleanup(prepared: PreparedPackage) {
        // The identifier is generated here, never taken from an external filename.
        if (prepared.id.matches(Regex("[0-9a-f-]{36}"))) File(cacheRoot, prepared.id).deleteRecursively()
    }

    fun clearCache() { cacheRoot.deleteRecursively() }

    fun cacheBytes(): Long = cacheRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Call at startup; preserve live imports in this process. */
    fun pruneOldCache(maxAgeMillis: Long = 24 * 60 * 60 * 1000L, retainedIds: Set<String> = emptySet()) {
        val deadline = System.currentTimeMillis() - maxAgeMillis
        cacheRoot.listFiles()?.filter { it.name !in retainedIds && it.lastModified() < deadline }?.forEach { it.deleteRecursively() }
    }
}
