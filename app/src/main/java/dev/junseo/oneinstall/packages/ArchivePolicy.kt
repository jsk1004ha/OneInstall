package dev.junseo.oneinstall.packages

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Bounds apply to bytes actually read, not just ZIP metadata. */
internal object ArchivePolicy {
    const val MAX_SOURCE_BYTES = 2L * 1024 * 1024 * 1024
    const val MAX_EXPANDED_BYTES = 4L * 1024 * 1024 * 1024
    const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
    const val MAX_APK_COUNT = 128
    const val MAX_ENTRY_COUNT = 2048
    const val COPY_BUFFER = 64 * 1024

    fun validateEntryName(name: String) {
        val normalized = name.replace('\\', '/')
        if (normalized.isBlank() || normalized.startsWith('/') || normalized.contains('\u0000') ||
            Regex("^[A-Za-z]:").containsMatchIn(normalized) || normalized.split('/').any { it == ".." }) {
            throw IOException("압축 파일에 잘못된 경로가 들어 있어요.")
        }
    }

    fun copyBounded(
        input: InputStream,
        output: OutputStream,
        limit: Long,
        checkActive: () -> Unit = {},
        onBytes: (Long) -> Unit = {},
    ): Long {
        val buffer = ByteArray(COPY_BUFFER)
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
