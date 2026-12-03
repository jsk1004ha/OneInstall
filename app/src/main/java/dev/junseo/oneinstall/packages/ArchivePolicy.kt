package dev.junseo.oneinstall.packages

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Bounds apply to bytes actually read, not just ZIP metadata. */
internal object ArchivePolicy {
    const val MAX_SOURCE_BYTES = 16L * 1024 * 1024 * 1024
    const val MAX_APK_BYTES = 2L * 1024 * 1024 * 1024
    const val MAX_APK_TOTAL_BYTES = 8L * 1024 * 1024 * 1024
    const val MAX_EXPANDED_BYTES = 16L * 1024 * 1024 * 1024
    const val MAX_OBB_BYTES = 4L * 1024 * 1024 * 1024
    const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
    const val MAX_APK_COUNT = 128
    const val MAX_ENTRY_COUNT = 2048
    const val COPY_BUFFER = 64 * 1024

    /** One bounded buffer per transfer; never scales with the size of an archive. */
    fun bufferSize(expectedBytes: Long): Int = when {
        expectedBytes >= 256L * 1024 * 1024 -> 512 * 1024
        expectedBytes >= 16L * 1024 * 1024 -> 256 * 1024
        else -> COPY_BUFFER
    }

    fun validateEntryName(name: String) {
        val normalized = name.replace('\\', '/')
        if (normalized.isBlank() || normalized.length > 1024 || normalized.startsWith('/') ||
            normalized.any { it.code < 32 || it.code == 127 } || name.contains('\\') ||
            Regex("^[A-Za-z]:").containsMatchIn(normalized) || normalized.trimEnd('/').split('/').any { it == ".." || it == "." || it.isEmpty() }) {
            throw IOException("압축 파일에 잘못된 경로가 들어 있어요.")
        }
    }

    fun addWithinBudget(total: Long, size: Long, limit: Long): Long {
        if (size < 0 || total < 0 || total > limit || size > limit - total)
            throw IOException("파일이 허용 크기를 넘어요.")
        return total + size
    }

    fun copyBounded(
        input: InputStream,
        output: OutputStream,
        limit: Long,
        checkActive: () -> Unit = {},
        expectedBytes: Long = limit,
        onBytes: (Long) -> Unit = {},
    ): Long {
        val buffer = ByteArray(bufferSize(expectedBytes))
        var total = 0L
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count.toLong() > limit - total) throw IOException("파일이 허용 크기를 넘어요.")
            output.write(buffer, 0, count)
            total += count
            onBytes(total)
        }
        return total
    }
}
