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
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

class PackageImporter(context: Context) {
    private val app = context.applicationContext
    private val cacheRoot = File(app.cacheDir, "install-imports")

    suspend fun prepare(uri: Uri, onProgress: (Float) -> Unit = {}): PreparedPackage = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        val active = { job.ensureActive() }
        val progress = ProgressReporter(onProgress)
        progress.report(0f)
        val id = UUID.randomUUID().toString()
        val work = File(cacheRoot, id)
        check(work.mkdirs()) { "임시 파일을 준비하지 못했어요." }
        var direct: SeekableImportSource? = null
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
            direct = SeekableImportSource.open(app.contentResolver, uri)
            var copiedBytes = 0L
            var maxBufferBytes = ArchivePolicy.COPY_BUFFER
            var source = direct?.file ?: File(work, "source.apk").also { target ->
                requireSpace(work, declaredSize)
                maxBufferBytes = maxOf(maxBufferBytes, ArchivePolicy.bufferSize(declaredSize))
                app.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output ->
                    copiedBytes = ArchivePolicy.copyBounded(input, output, ArchivePolicy.MAX_SOURCE_BYTES, active,
                        expectedBytes = declaredSize) { count ->
                        if (declaredSize > 0) progress.report((count.toFloat() / declaredSize * 0.25f).coerceIn(0f, 0.25f))
                    }
                } } ?: throw PackageImportException("파일을 열 수 없어요. 파일 앱에서 다시 선택해 주세요.")
            }
            if (source.length() !in 1..ArchivePolicy.MAX_SOURCE_BYTES) throw PackageImportException("설치 파일이 비어 있거나 16GiB를 넘어요.")
            var outer = ArchiveMetadata(FileArchiveRange(source), 100_000, active)
            val isApk = outer.entries.any { it.name == "AndroidManifest.xml" }
            // A standalone APK needs owned bytes for installation; OBB needs a durable source for retry.
            val retainSource = isApk || outer.entries.any { it.name.lowercase(Locale.ROOT).endsWith(".obb") }
            if (direct != null && retainSource) {
                requireSpace(work, source.length())
                maxBufferBytes = maxOf(maxBufferBytes, ArchivePolicy.bufferSize(source.length()))
                val target = File(work, "source.apk")
                source.inputStream().use { input -> target.outputStream().use { output ->
                    copiedBytes = ArchivePolicy.copyBounded(input, output, ArchivePolicy.MAX_SOURCE_BYTES, active,
                        expectedBytes = source.length())
                } }
                source = target
                outer = ArchiveMetadata(FileArchiveRange(source), 100_000, active)
                if (isApk != outer.entries.any { it.name == "AndroidManifest.xml" }) throw IOException("원본 파일이 바뀌었어요. 다시 선택해 주세요.")
            }
            val sourceBytes = source.length()
            progress.report(0.25f)
            val selection = ZipFile(source).use { zip ->
                val container = if (isApk) {
                    if (sourceBytes > ArchivePolicy.MAX_APK_BYTES) throw PackageImportException("단일 APK는 2GiB 이하까지 지원해요.")
                    ContainerInfo(emptyList())
                } else inspectContainer(zip, active)
                if (container.obbs.isNotEmpty() && source.parentFile != work)
                    throw IOException("원본 파일이 바뀌었어요. 다시 선택해 주세요.")
                for (entry in container.obbs) {
                    val record = outer.entries.firstOrNull { it.name == entry.name }
                    if (record == null || record.size != entry.size || record.compressedSize != entry.compressedSize ||
                        record.crc != entry.crc || record.method != entry.method)
                        throw IOException("추가 데이터 정보가 바뀌었어요. 다시 선택해 주세요.")
                }
                val inspected = if (isApk) listOf(InspectedApk(source, outer.manifest(), emptyList(), outer.nativeAbis(), displayName, sourceBytes))
                else container.apks.mapIndexed { index, entry ->
                    active()
                    val record = outer.entries.firstOrNull { it.name == entry.name } ?: throw IOException("압축 파일 목록이 바뀌었어요.")
                    if (record.size != entry.size || record.compressedSize != entry.compressedSize || record.crc != entry.crc || record.method != entry.method)
                        throw IOException("압축 파일 목록이 일치하지 않아요.")
                    val nested: ArchiveRange = if (entry.method == ZipEntry.STORED) {
                        FileArchiveRange(source).slice(outer.dataOffset(record), entry.size)
                    } else {
                        maxBufferBytes = maxOf(maxBufferBytes, ArchivePolicy.bufferSize(entry.size))
                        StreamingArchiveRange.inspect(zip, entry, active)
                    }
                    val metadata = ArchiveMetadata(nested, 100_000, active)
                    val candidate = InspectedApk(File(work, "part_$index.apk"), metadata.manifest(), emptyList(), metadata.nativeAbis(), entry.name, entry.size)
                    progress.report(0.25f + 0.3f * (index + 1) / container.apks.size)
                    candidate
                }
                val locales = app.resources.configuration.locales
                val chosen = SplitSelector.analyze(inspected, Build.SUPPORTED_ABIS.toList(), app.resources.displayMetrics.densityDpi,
                    (0 until locales.size()).map { locales[it].toLanguageTag() })
                if (!isApk) {
                    val bytes = chosen.selected.sumOf { it.sizeBytes }
                    requireSpace(work, bytes)
                    var written = 0L
                    for (candidate in chosen.selected) {
                        active()
                        val entry = container.apks.first { it.name == candidate.sourceName }
                        val checksum = CRC32()
                        maxBufferBytes = maxOf(maxBufferBytes, ArchivePolicy.bufferSize(entry.size))
                        CheckedInputStream(zip.getInputStream(entry), checksum).use { input -> candidate.file.outputStream().use { output ->
                            ArchivePolicy.copyBounded(input, output, entry.size, active) { count ->
                                progress.report(0.55f + 0.15f * (written + count).toFloat() / bytes.coerceAtLeast(1))
                            }
                        } }
                        if (candidate.file.length() != entry.size || entry.crc >= 0 && checksum.value != entry.crc)
                            throw IOException("압축된 APK가 손상됐어요. 파일을 다시 내려받아 주세요.")
                        written += entry.size
                        // Detect source mutation and inconsistencies before signature verification.
                        val actual = ArchiveMetadata(FileArchiveRange(candidate.file), 100_000, active)
                        if (actual.manifest() != candidate.manifest || actual.nativeAbis() != candidate.nativeAbis)
                            throw IOException("분석 중 APK 정보가 바뀌었어요. 다시 선택해 주세요.")
                    }
                }
                SelectedContainer(chosen, container)
            }
            val candidates = selection.selection.selected
            val selected = candidates.mapIndexed { index, candidate ->
                active()
                val verify = ApkVerifier.Builder(candidate.file)
                    .setMinCheckedPlatformVersion(Build.VERSION.SDK_INT)
                    .setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT).build().verify()
                if (!verify.isVerified || verify.signerCertificates.isEmpty())
                    throw PackageImportException("APK 서명을 확인하지 못했어요. 파일이 손상됐거나 현재 Android에서 지원하지 않는 서명이에요.")
                val hashes = verify.signerCertificates.map { cert ->
                    MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
                }.sorted()
                progress.report(0.7f + 0.25f * (index + 1) / candidates.size)
                candidate.copy(signers = hashes)
            }
            val base = selected.first()
            if (selected.any { it.signers != base.signers }) throw PackageImportException("설치할 분할 APK의 서명이 서로 달라요. 같은 배포본을 다시 받아 주세요.")
            val container = selection.container
            XapkPolicy.validateIdentity(container.metadata, base.manifest.packageName, base.manifest.versionCode, container.apks.map { it.name }.toSet())
            val obbs = XapkPolicy.resolveObbs(source, container.obbs, container.metadata, base.manifest.packageName)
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
            val label = runCatching { application?.loadLabel(pm)?.toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: base.manifest.packageName
            val icon = runCatching { application?.loadIcon(pm) }.getOrNull()
            val installed = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(base.manifest.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }.getOrNull()
            val warnings = ArrayList<String>()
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
            if (!isApk && obbs.isEmpty() && source.parentFile == work) source.delete()
            val parts = selected.map { ApkPart(it.file, it.manifest.splitName) }
            val apkBytes = parts.sumOf { it.size }
            val compatibility = CompatibilityAnalyzer.analyze(app, selected, installed, apkBytes, obbs.sumOf { it.size }, checkActive = active)
            val report = selection.selection.report
            val preparation = PreparationReport(sourceBytes, copiedBytes, if (isApk) 0 else apkBytes,
                if (isApk) 0 else report.savedBytes, directSourceRead = copiedBytes == 0L && direct != null,
                bufferBytes = maxBufferBytes)
            progress.report(1f)
            PreparedPackage(id, displayName.take(160), label, base.manifest.packageName,
                info?.versionName ?: base.manifest.versionName ?: base.manifest.versionCode.toString(), base.manifest.versionCode,
                minSdk, application?.targetSdkVersion ?: base.manifest.targetSdk, apkBytes, parts,
                selected.flatMap { it.manifest.permissions }.distinct().sorted(), base.signers, warnings, icon,
                installed?.versionName, true, obbParts = obbs, analysis = PackageAnalysis(report, compatibility, preparation))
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
        } finally { runCatching { direct?.close() } }
    }

    private data class ContainerInfo(val apks: List<ZipEntry>, val obbs: List<ZipEntry> = emptyList(), val metadata: JSONObject? = null)
    private data class SelectedContainer(val selection: SplitSelection, val container: ContainerInfo)

    private fun inspectContainer(zip: ZipFile, active: () -> Unit): ContainerInfo {
        val entries = ArrayList<ZipEntry>()
        val obbs = ArrayList<ZipEntry>()
        val seenNames = HashSet<String>()
        var count = 0
        var expanded = 0L
        val iterator = zip.entries()
        while (iterator.hasMoreElements()) {
            active()
            val entry = iterator.nextElement()
            if (++count > ArchivePolicy.MAX_ENTRY_COUNT) throw PackageImportException("압축 파일에 항목이 너무 많아요.")
            ArchivePolicy.validateEntryName(entry.name)
            if (!seenNames.add(entry.name)) throw PackageImportException("압축 파일에 같은 경로가 두 번 들어 있어요.")
            val lower = entry.name.lowercase(Locale.ROOT)
            if (lower == "android/data" || lower.startsWith("android/data/")) throw PackageImportException("Android/data에 별도 파일을 넣어야 하는 묶음은 지원하지 않아요.")
            if (entry.isDirectory) continue
            if (lower.endsWith(".apk")) entries += entry
            if (lower.endsWith(".obb")) obbs += entry
            if (lower.endsWith(".apk") || lower.endsWith(".obb")) {
                val limit = if (lower.endsWith(".obb")) ArchivePolicy.MAX_OBB_BYTES else ArchivePolicy.MAX_APK_BYTES
                if (entry.size !in 1L..limit) throw PackageImportException("묶음 안의 파일 크기가 올바르지 않거나 지원 한도를 넘어요.")
                expanded = ArchivePolicy.addWithinBudget(expanded, entry.size, ArchivePolicy.MAX_EXPANDED_BYTES)
                if (entry.size > 1024 * 1024 && (entry.compressedSize <= 0 || entry.size / entry.compressedSize > 200))
                    throw PackageImportException("압축률이 비정상적으로 큰 파일이에요.")
            }
        }
        if (entries.isEmpty()) throw PackageImportException("APK가 들어 있지 않아요. APK·APKS·APKM·XAPK 파일을 골라 주세요.")
        if (entries.size > ArchivePolicy.MAX_APK_COUNT) throw PackageImportException("분할 APK는 한 번에 ${ArchivePolicy.MAX_APK_COUNT}개까지 열 수 있어요.")
        if (entries.sumOf { it.size } > ArchivePolicy.MAX_APK_TOTAL_BYTES) throw PackageImportException("묶음 안의 APK 용량 합계는 8GiB 이하까지 지원해요.")
        if (obbs.size > 2) throw PackageImportException("추가 데이터는 main과 patch 파일을 하나씩만 지원해요.")
        if (entries.any { it.name.startsWith("standalones/") } && entries.size > 1)
            throw PackageImportException("여러 기기용 APK가 들어 있어요. 이 기기용으로 내보낸 APK 묶음이나 universal.apk를 골라 주세요.")
        val metadata = zip.getEntry("manifest.json")?.let { entry ->
            if (entry.isDirectory || entry.size > 1024 * 1024) throw PackageImportException("묶음의 앱 정보가 너무 커요.")
            val buffer = java.io.ByteArrayOutputStream()
            zip.getInputStream(entry).use { ArchivePolicy.copyBounded(it, buffer, 1024 * 1024L, active) }
            try { JSONObject(buffer.toString(Charsets.UTF_8.name())) }
            catch (error: org.json.JSONException) { throw PackageImportException("XAPK의 앱 정보가 손상됐어요.", error) }
        }
        return ContainerInfo(entries, obbs, metadata)
    }

    private fun requireSpace(work: File, bytes: Long) {
        if (bytes > 0 && bytes + 64L * 1024 * 1024 > work.usableSpace) throw PackageImportException("설치 파일을 준비할 저장 공간이 부족해요.")
    }
    fun cleanup(prepared: PreparedPackage) {
        if (prepared.id.matches(Regex("[0-9a-f-]{36}"))) File(cacheRoot, prepared.id).deleteRecursively()
    }
    fun clearCache() { cacheRoot.deleteRecursively() }
    fun cacheBytes(): Long = cacheRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    fun pruneOldCache(maxAgeMillis: Long = 24 * 60 * 60 * 1000L, retainedIds: Set<String> = emptySet()) {
        val deadline = System.currentTimeMillis() - maxAgeMillis
        cacheRoot.listFiles()?.filter { it.name !in retainedIds && it.lastModified() < deadline }?.forEach { it.deleteRecursively() }
    }
}
