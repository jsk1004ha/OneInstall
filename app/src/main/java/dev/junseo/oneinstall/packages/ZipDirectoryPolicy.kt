package dev.junseo.oneinstall.packages

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bounded central-directory inspection for attributes not exposed by java.util.zip.ZipEntry. */
internal object ZipDirectoryPolicy {
    fun validate(file: File, maxEntries: Int = ArchivePolicy.MAX_ENTRY_COUNT, active: () -> Unit = {}) = RandomAccessFile(file, "r").use { input ->
        val length = input.length()
        if (length < 22) throw IOException("압축 파일이 잘렸어요.")
        val tailSize = minOf(length, 65557L).toInt()
        val tail = ByteArray(tailSize)
        input.seek(length - tailSize); input.readFully(tail)
        val endOffset = (tailSize - 22 downTo 0).firstOrNull {
            u32(tail, it) == 0x06054b50L && it + 22 + u16(tail, it + 20) == tailSize
        } ?: throw IOException("압축 파일의 끝 정보를 읽을 수 없어요.")
        if (u16(tail, endOffset + 4) != 0 || u16(tail, endOffset + 6) != 0)
            throw IOException("여러 조각으로 나뉜 압축 파일은 지원하지 않아요.")
        var count = u16(tail, endOffset + 10).toLong()
        var directorySize = u32(tail, endOffset + 12)
        var directoryOffset = u32(tail, endOffset + 16)
        val eocd = length - tailSize + endOffset
        if (count == 0xffffL || directorySize == 0xffffffffL || directoryOffset == 0xffffffffL) {
            if (eocd < 20) throw IOException("ZIP64 정보가 잘렸어요.")
            val locator = ByteArray(20)
            input.seek(eocd - 20); input.readFully(locator)
            if (u32(locator, 0) != 0x07064b50L || u32(locator, 4) != 0L || u32(locator, 16) != 1L)
                throw IOException("ZIP64 분할 압축 파일은 지원하지 않아요.")
            val zip64Offset = i64(locator, 8)
            if (zip64Offset < 0 || zip64Offset > eocd - 20 - 56) throw IOException("ZIP64 위치가 올바르지 않아요.")
            val zip64 = ByteArray(56)
            input.seek(zip64Offset); input.readFully(zip64)
            val recordSize = i64(zip64, 4)
            if (u32(zip64, 0) != 0x06064b50L || recordSize < 44 || recordSize > eocd - 20 - zip64Offset - 12 ||
                u32(zip64, 16) != 0L || u32(zip64, 20) != 0L)
                throw IOException("ZIP64 정보가 올바르지 않아요.")
            count = i64(zip64, 32)
            if (i64(zip64, 24) != count) throw IOException("ZIP64 파일 개수가 일치하지 않아요.")
            directorySize = i64(zip64, 40); directoryOffset = i64(zip64, 48)
        } else if (u16(tail, endOffset + 8).toLong() != count) {
            throw IOException("압축 파일 개수가 일치하지 않아요.")
        }
        if (count !in 1L..maxEntries.toLong() || directorySize !in 1L..16L * 1024 * 1024 ||
            directoryOffset < 0 || directoryOffset > eocd || directorySize > eocd - directoryOffset)
            throw IOException("압축 파일 목록이 너무 크거나 손상됐어요.")
        input.seek(directoryOffset)
        val end = directoryOffset + directorySize
        val header = ByteArray(46)
        repeat(count.toInt()) {
            active()
            if (input.filePointer > end - header.size) throw IOException("압축 파일 목록이 잘렸어요.")
            input.readFully(header)
            if (u32(header, 0) != 0x02014b50L) throw IOException("압축 파일 목록 형식이 올바르지 않아요.")
            if (u16(header, 8) and 1 != 0) throw IOException("암호화된 압축 파일은 지원하지 않아요.")
            if (u16(header, 10) !in listOf(0, 8)) throw IOException("이 압축 방식은 지원하지 않아요.")
            val unixType = ((u32(header, 38) ushr 16) and 0xf000).toInt()
            if (unixType != 0 && unixType != 0x8000 && unixType != 0x4000)
                throw IOException("링크나 특수 파일이 들어 있는 압축 파일은 지원하지 않아요.")
            val following = u16(header, 28).toLong() + u16(header, 30) + u16(header, 32)
            if (following > end - input.filePointer) throw IOException("압축 파일 이름 정보가 잘렸어요.")
            input.seek(input.filePointer + following)
        }
        if (input.filePointer != end) throw IOException("압축 파일 목록 크기가 일치하지 않아요.")
    }
    private fun u16(bytes: ByteArray, at: Int): Int = (bytes[at].toInt() and 255) or ((bytes[at + 1].toInt() and 255) shl 8)
    private fun u32(bytes: ByteArray, at: Int): Long = ByteBuffer.wrap(bytes, at, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
    private fun i64(bytes: ByteArray, at: Int): Long = ByteBuffer.wrap(bytes, at, 8).order(ByteOrder.LITTLE_ENDIAN).long
}
