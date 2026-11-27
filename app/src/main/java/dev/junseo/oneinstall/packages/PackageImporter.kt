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
            if (declaredSize > ArchivePolicy.MAX_SOURCE_BYTES) throw PackageImportException("2GB 이하의 앱 파일을 골라 주세요.")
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
            val files = ZipFile(source).use { zip ->
                if (zip.getEntry("AndroidManifest.xml") != null) listOf(source)
                else extractContainer(zip, work) { job.ensureActive() }
            }
            if (files.firstOrNull() != source) source.delete()
            val inspected = ArrayList<InspectedApk>(files.size)
            for ((index, file) in files.withIndex()) {
                job.ensureActive()
                val manifest = BinaryManifest.fromApk(file)
                val verify = ApkVerifier.Builder(file)
                    .setMinCheckedPlatformVersion(Build.VERSION.SDK_INT)
                    .setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT).build().verify()
                if (!verify.isVerified || verify.signerCertificates.isEmpty()) {
                    throw PackageImportException("APK 서명을 확인하지 못했어요. 파일이 손상됐거나 현재 Android에서 지원하지 않는 서명이에요.")
                }
                val hashes = verify.signerCertificates.map { cert ->
                    MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
                }.sorted()
                val nativeAbis = ZipFile(file).use { apk ->
                    apk.entries().asSequence().map { it.name }.filter { it.startsWith("lib/") && it.endsWith(".so") }
                        .map { it.split('/').getOrNull(1) }.filterNotNull().toSet()
                }
                inspected += InspectedApk(file, manifest, hashes, nativeAbis)
                progress.report(0.4f + 0.55f * (index + 1).toFloat() / files.size)
            }
            val localeList = app.resources.configuration.locales
            val selected = SplitSelector.select(inspected, Build.SUPPORTED_ABIS.toList(),
                app.resources.displayMetrics.densityDpi, (0 until localeList.size()).map { localeList[it].toLanguageTag() })
            val base = selected.first()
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
                installed?.versionName, true)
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

    private fun extractContainer(zip: ZipFile, work: File, active: () -> Unit): List<File> {
        zip.getEntry("manifest.json")?.let { manifest ->
            if (manifest.size > 1024 * 1024) throw PackageImportException("묶음의 앱 정보가 너무 커요.")
            val buffer = java.io.ByteArrayOutputStream()
            zip.getInputStream(manifest).use { ArchivePolicy.copyBounded(it, buffer, 1024 * 1024L, active) }
            val metadata = runCatching { JSONObject(buffer.toString(Charsets.UTF_8.name())) }.getOrNull()
            if ((metadata?.optJSONArray("expansions")?.length() ?: 0) > 0)
                throw PackageImportException("OBB 추가 데이터가 필요한 XAPK예요. 이 버전은 APK만 설치할 수 있어요.")
        }
        val entries = ArrayList<java.util.zip.ZipEntry>()
        val iterator = zip.entries()
        var count = 0
        while (iterator.hasMoreElements()) {
            active()
            val entry = iterator.nextElement()
            if (++count > ArchivePolicy.MAX_ENTRY_COUNT) throw PackageImportException("압축 파일에 항목이 너무 많아요.")
            ArchivePolicy.validateEntryName(entry.name)
            if (entry.name.lowercase(Locale.ROOT).endsWith(".obb"))
                throw PackageImportException("OBB 추가 데이터가 필요한 XAPK예요. 이 버전은 APK만 설치할 수 있어요.")
            if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".apk")) entries += entry
        }
        if (entries.isEmpty()) throw PackageImportException("APK가 들어 있지 않아요. APK·APKS·APKM·XAPK 파일을 골라 주세요.")
        if (entries.size > ArchivePolicy.MAX_APK_COUNT) throw PackageImportException("분할 APK는 한 번에 ${ArchivePolicy.MAX_APK_COUNT}개까지 열 수 있어요.")
        if (entries.any { it.name.startsWith("standalones/") } && entries.size > 1)
            throw PackageImportException("여러 기기용 APK가 들어 있어요. 이 기기용으로 내보낸 APK 묶음이나 universal.apk를 골라 주세요.")
        var declaredTotal = 0L
        for (entry in entries) {
            if (entry.size > ArchivePolicy.MAX_SOURCE_BYTES) throw PackageImportException("분할 APK 하나의 크기가 2GB를 넘어요.")
            if (entry.size > 0) declaredTotal += entry.size
            if (declaredTotal > ArchivePolicy.MAX_EXPANDED_BYTES) throw PackageImportException("압축을 풀면 파일이 4GB를 넘어요.")
            if (entry.size > 1024 * 1024 && entry.compressedSize > 0 && entry.size / entry.compressedSize > 200)
                throw PackageImportException("압축률이 비정상적으로 큰 파일이에요.")
        }
        if (declaredTotal + 64 * 1024 * 1024L > work.usableSpace)
            throw PackageImportException("압축을 풀 저장 공간이 부족해요.")
        var total = 0L
        return entries.mapIndexed { index, entry ->
            active()
            val file = File(work, "part_$index.apk") // Never trust archive paths as output paths.
            val before = total
            zip.getInputStream(entry).use { input -> file.outputStream().use { output ->
                val limit = minOf(ArchivePolicy.MAX_SOURCE_BYTES, ArchivePolicy.MAX_EXPANDED_BYTES - before)
                total += ArchivePolicy.copyBounded(input, output, limit, active)
            } }
            if (entry.size >= 0 && file.length() != entry.size) throw PackageImportException("압축된 APK가 잘렸어요.")
            file
        }
    }

    fun cleanup(prepared: PreparedPackage) {
        // The identifier is generated here, never taken from an external filename.
        if (prepared.id.matches(Regex("[0-9a-f-]{36}"))) File(cacheRoot, prepared.id).deleteRecursively()
    }

    fun clearCache() { cacheRoot.deleteRecursively() }

    fun cacheBytes(): Long = cacheRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Call at startup; preserve live imports in this process. */
    fun pruneOldCache(maxAgeMillis: Long = 24 * 60 * 60 * 1000L) {
        val deadline = System.currentTimeMillis() - maxAgeMillis
        cacheRoot.listFiles()?.filter { it.lastModified() < deadline }?.forEach { it.deleteRecursively() }
    }
}
