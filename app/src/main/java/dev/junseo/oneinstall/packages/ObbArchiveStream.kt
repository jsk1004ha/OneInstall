package dev.junseo.oneinstall.packages

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipFile

/** Owns the ZipFile and validates the actual bytes, including ZIP entries with forged sizes. */
internal object ObbArchiveStream {
    fun open(part: ObbPart): InputStream {
        val zip = ZipFile(part.archive)
        try {
            val entry = zip.getEntry(part.entryName) ?: throw IOException("추가 데이터 파일을 찾을 수 없어요.")
            if (entry.isDirectory || entry.size != part.size || part.size !in 1..ArchivePolicy.MAX_OBB_BYTES ||
                (part.crc >= 0 && entry.crc != part.crc)) throw IOException("추가 데이터 정보가 바뀌었어요. 파일을 다시 선택해 주세요.")
            val expectedCrc = if (part.crc >= 0) part.crc else entry.crc
            val input = zip.getInputStream(entry)
            return object : FilterInputStream(input) {
                private val checksum = CRC32()
                private var count = 0L
                private var closed = false
                private fun verify() {
                    if (count != part.size || (expectedCrc >= 0 && checksum.value != expectedCrc))
                        throw IOException("추가 데이터가 손상됐어요. 파일을 다시 내려받아 주세요.")
                }
                override fun read(): Int {
                    val value = `in`.read()
                    if (value < 0) verify() else {
                        if (count >= part.size) throw IOException("추가 데이터가 허용 크기를 넘어요.")
                        checksum.update(value); count++
                        if (count == part.size) verify()
                    }
                    return value
                }
                override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                    val n = `in`.read(bytes, offset, length)
                    if (n < 0) verify() else if (n > 0) {
                        if (n.toLong() > part.size - count) throw IOException("추가 데이터가 허용 크기를 넘어요.")
                        checksum.update(bytes, offset, n); count += n
                        if (count == part.size) verify()
                    }
                    return n
                }
                override fun skip(n: Long): Long {
                    if (n <= 0) return 0
                    val buffer = ByteArray(minOf(n, ArchivePolicy.COPY_BUFFER.toLong()).toInt())
                    var skipped = 0L
                    while (skipped < n) {
                        val r = read(buffer, 0, minOf(buffer.size.toLong(), n - skipped).toInt())
                        if (r < 0) break
                        skipped += r
                    }
                    return skipped
                }
                override fun markSupported() = false
                override fun close() {
                    if (!closed) {
                        closed = true
                        try { super.close() } finally { zip.close() }
                    }
                }
            }
        } catch (error: Exception) {
            zip.close()
            throw error
        }
    }
}
