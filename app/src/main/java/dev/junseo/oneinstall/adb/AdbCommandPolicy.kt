package dev.junseo.oneinstall.adb

import java.io.IOException

/** Narrow command grammar. Neither an archive path nor a display label becomes executable input. */
internal object AdbCommandPolicy {
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val uuidPattern = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    private val hashPattern = Regex("[0-9a-f]{64}")

    data class ObbPaths(val root: String, val directory: String, val target: String, val temporary: String)

    fun installCreate(total: Long, userId: Int, options: AdbInstallOptions, sdk: Int): String {
        require(total in 1..MAX_APK_BYTES) { "설치할 APK의 크기가 올바르지 않아요" }
        validateUser(userId)
        require(!options.bypassLowTargetSdkBlock || sdk >= 34) { "이 옵션은 Android 14 이상에서 사용할 수 있어요" }
        return buildString {
            append("cmd package install-create -r --user $userId -S $total")
            if (options.grantRuntimePermissions) append(" -g")
            if (options.bypassLowTargetSdkBlock) append(" --bypass-low-target-sdk-block")
        }
    }

    fun validatePackage(packageName: String) {
        require(packageName.length <= 255 && packagePattern.matches(packageName)) { "추가 데이터의 앱 식별자가 올바르지 않아요" }
    }

    private fun validateUser(userId: Int) { require(userId in 0..21474) { "Android 사용자 정보를 확인하지 못했어요" } }

    fun obbDirectory(userId: Int, packageName: String): String {
        validateUser(userId); validatePackage(packageName)
        return "/storage/emulated/$userId/Android/obb/$packageName"
    }

    fun obbPaths(userId: Int, packageName: String, fileName: String, token: String): ObbPaths {
        val directory = obbDirectory(userId, packageName)
        require(fileName.length <= 320 && Regex("(?:main|patch)\\.[0-9]{1,20}\\.${Regex.escape(packageName)}\\.obb").matches(fileName)) {
            "추가 데이터 파일이 선택한 앱과 일치하지 않아요"
        }
        require(uuidPattern.matches(token)) { "추가 데이터 작업 식별자가 올바르지 않아요" }
        return ObbPaths(directory.substringBeforeLast('/'), directory, "$directory/$fileName", "$directory/.oneinstall-$token.part")
    }

    fun validateArchiveEntry(entryName: String) {
        require(entryName.length in 1..2048 && !entryName.startsWith('/') && !entryName.contains('\\') &&
            !entryName.contains('\u0000') && entryName.split('/').none { it == ".." || it == "." } &&
            !Regex("^[A-Za-z]:").containsMatchIn(entryName)) { "추가 데이터의 압축 경로가 올바르지 않아요" }
    }

    fun isOwnedTemporaryPath(path: String): Boolean {
        val match = Regex("^/storage/emulated/([0-9]{1,5})/Android/obb/([^/]+)/\\.oneinstall-([^/]+)\\.part$").matchEntire(path) ?: return false
        return runCatching {
            validateUser(match.groupValues[1].toInt())
            validatePackage(match.groupValues[2])
            uuidPattern.matches(match.groupValues[3])
        }.getOrDefault(false)
    }

    fun shell(script: String): String = "sh -c " + quote(script)
    private fun quote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    private fun guards(paths: ObbPaths): String =
        "[ ! -L ${quote(paths.root)} ] && [ ! -L ${quote(paths.directory)} ] && [ -d ${quote(paths.directory)} ]"

    fun probeScript(directory: String, token: String): String {
        val match = Regex("^/storage/emulated/([0-9]{1,5})/Android/obb/([^/]+)$").matchEntire(directory)
            ?: throw IllegalArgumentException("추가 데이터 경로가 올바르지 않아요")
        require(obbDirectory(match.groupValues[1].toInt(), match.groupValues[2]) == directory && uuidPattern.matches(token))
        val root = directory.substringBeforeLast('/')
        val temporary = "$directory/.oneinstall-$token.part"
        return "set -e\n[ ! -L ${quote(root)} ]\n[ ! -L ${quote(directory)} ]\n" +
            "mkdir -p ${quote(directory)}\n" +
            "(set -C; : > ${quote(temporary)})\nrm -f ${quote(temporary)}\n" +
            "toybox head -c 0 /dev/null > /dev/null\ntoybox sha256sum /dev/null > /dev/null\n" +
            "toybox stat -f -c 'ONEINSTALL_SPACE:%a:%S' ${quote(directory)}"
    }

    /** head consumes exactly N bytes, so the duplex ADB stream can return a result without half-close. */
    fun receiveScript(paths: ObbPaths, size: Long): String {
        require(size in 1..MAX_OBB_BYTES)
        require(isOwnedTemporaryPath(paths.temporary))
        return "set -e\n${guards(paths)}\n[ ! -L ${quote(paths.target)} ]\n[ ! -d ${quote(paths.target)} ]\n" +
            "(set -C; exec 3> ${quote(paths.temporary)}; toybox head -c $size >&3; exec 3>&-)\n" +
            "toybox stat -c 'ONEINSTALL_BYTES:%s' ${quote(paths.temporary)}"
    }

    /** Existing data is replaced only after both size and SHA-256 match. No directory-wide cleanup. */
    fun publishScript(paths: ObbPaths, size: Long, sha256: String): String {
        require(size in 1..MAX_OBB_BYTES && hashPattern.matches(sha256) && isOwnedTemporaryPath(paths.temporary))
        return "set -e\n${guards(paths)}\n[ ! -L ${quote(paths.target)} ]\n[ ! -d ${quote(paths.target)} ]\n[ ! -L ${quote(paths.temporary)} ]\n" +
            "[ -f ${quote(paths.temporary)} ]\n" +
            "actual_size=\$(toybox stat -c '%s' ${quote(paths.temporary)})\n[ \"\$actual_size\" = '$size' ]\n" +
            "actual_hash=\$(toybox sha256sum ${quote(paths.temporary)})\n" +
            "[ \"\${actual_hash%% *}\" = '$sha256' ]\n" +
            "toybox chmod 664 ${quote(paths.temporary)}\n" +
            "toybox mv -f ${quote(paths.temporary)} ${quote(paths.target)}\n" +
            "[ -f ${quote(paths.target)} ]\n[ ! -e ${quote(paths.temporary)} ]\n" +
            "printf 'ONEINSTALL_OBB_READY\\n'"
    }

    /** A journal entry is only a hint. Re-check the destination before skipping a transfer. */
    fun verifiedTargetScript(paths: ObbPaths, size: Long, sha256: String): String {
        require(size in 1..MAX_OBB_BYTES && hashPattern.matches(sha256) && isOwnedTemporaryPath(paths.temporary))
        return "if ${guards(paths)} && [ ! -L ${quote(paths.target)} ] && [ -f ${quote(paths.target)} ]; then\n" +
            "actual_size=\$(toybox stat -c '%s' ${quote(paths.target)}) || exit 1\n" +
            "if [ \"\$actual_size\" = '$size' ]; then\n" +
            "actual_hash=\$(toybox sha256sum ${quote(paths.target)}) || exit 1\n" +
            "if [ \"\${actual_hash%% *}\" = '$sha256' ]; then printf 'ONEINSTALL_OBB_MATCH\\n'; exit 0; fi\n" +
            "fi\nfi\nprintf 'ONEINSTALL_OBB_MISSING\\n'"
    }

    fun cleanupScript(path: String): String {
        require(isOwnedTemporaryPath(path))
        return "rm -f " + quote(path)
    }

    fun availableBytes(response: String): Long {
        val values = Regex("(?m)^ONEINSTALL_SPACE:([0-9]+):([0-9]+)$").find(response.trim())
            ?: throw IOException("추가 데이터 공간을 확인하지 못했어요. 이 기기의 무선 연결 또는 저장소 접근을 확인해 주세요.")
        return try { Math.multiplyExact(values.groupValues[1].toLong(), values.groupValues[2].toLong()) }
        catch (error: ArithmeticException) { throw IOException("저장 공간 정보가 올바르지 않아요", error) }
        catch (error: NumberFormatException) { throw IOException("저장 공간 정보가 올바르지 않아요", error) }
    }

    fun receivedBytes(response: String): Long? = Regex("(?m)^ONEINSTALL_BYTES:([0-9]+)$")
        .find(response.trim())?.groupValues?.get(1)?.toLongOrNull()

    fun installedVersion(response: String, packageName: String): Long? {
        validatePackage(packageName)
        return Regex("(?m)^package:${Regex.escape(packageName)} versionCode:([0-9]+)$")
            .find(response.trim())?.groupValues?.get(1)?.toLongOrNull()
    }

    const val MAX_APK_BYTES = 8L * 1024 * 1024 * 1024
    const val MAX_OBB_BYTES = 16L * 1024 * 1024 * 1024
}
