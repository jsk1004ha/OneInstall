package dev.junseo.oneinstall.packages

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Seekable ranges allow inspecting an uncompressed nested APK without writing it to disk. */
internal interface ArchiveRange {
    val length: Long
    fun read(offset: Long, count: Int): ByteArray
    fun open(offset: Long, count: Long): InputStream
}

internal class FileArchiveRange(
    private val file: File,
    private val start: Long = 0,
    override val length: Long = file.length(),
) : ArchiveRange {
    override fun read(offset: Long, count: Int): ByteArray {
        checkRange(offset, count.toLong(), length)
        return RandomAccessFile(file, "r").use { input ->
            input.seek(start + offset)
            ByteArray(count).also(input::readFully)
        }
    }
    override fun open(offset: Long, count: Long): InputStream {
        checkRange(offset, count, length)
        val input = FileInputStream(file)
        try {
            input.channel.position(start + offset)
            return LimitedInputStream(input, count)
        } catch (error: Exception) { input.close(); throw error }
    }
    fun slice(offset: Long, count: Long): FileArchiveRange {
        checkRange(offset, count, length)
        return FileArchiveRange(file, start + offset, count)
    }
}

private fun checkRange(offset: Long, count: Long, length: Long) {
    if (offset < 0 || count < 0 || offset > length || count > length - offset)
        throw IOException("압축 파일 범위가 올바르지 않아요.")
}

private class LimitedInputStream(private val source: InputStream, private var remaining: Long) : InputStream() {
    override fun read(): Int {
        if (remaining == 0L) return -1
        val value = source.read()
        if (value < 0) throw IOException("압축 파일이 잘렸어요.")
        remaining--
        return value
    }
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return -1
        val count = source.read(bytes, offset, minOf(length.toLong(), remaining).toInt())
        if (count < 0) throw IOException("압축 파일이 잘렸어요.")
        remaining -= count
        return count
    }
    override fun close() = source.close()
}

/** The only retained data from a deflated APK is a bounded ZIP-directory tail, at most 16 MiB + EOCD. */
internal class StreamingArchiveRange private constructor(
    override val length: Long,
    private val tail: ByteArray,
    private val opener: () -> InputStream,
    private val active: () -> Unit,
) : ArchiveRange {
    private val tailStart = length - tail.size
    override fun read(offset: Long, count: Int): ByteArray {
        checkRange(offset, count.toLong(), length)
        if (offset >= tailStart) return tail.copyOfRange((offset - tailStart).toInt(), (offset - tailStart).toInt() + count)
        return open(offset, count.toLong()).use { input ->
            ByteArray(count).also { bytes ->
                var read = 0
                while (read < bytes.size) {
                    active()
                    val n = input.read(bytes, read, bytes.size - read)
                    if (n < 0) throw IOException("APK 정보가 잘렸어요.")
                    read += n
                }
            }
        }
    }
    override fun open(offset: Long, count: Long): InputStream {
        checkRange(offset, count, length)
        val input = opener()
        try {
            // InputStream.skip on ZIP streams still inflates bytes; use a bounded reusable buffer.
            val scratch = ByteArray(ArchivePolicy.bufferSize(offset))
            var remaining = offset
            while (remaining > 0) {
                active()
                val n = input.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (n < 0) throw IOException("APK 정보가 잘렸어요.")
                remaining -= n
            }
            return LimitedInputStream(input, count)
        } catch (error: Exception) { input.close(); throw error }
    }
    companion object {
        private const val MAX_TAIL = 16 * 1024 * 1024 + 65557 + 76
        fun inspect(zip: ZipFile, entry: ZipEntry, active: () -> Unit): StreamingArchiveRange {
            if (entry.size !in 1..ArchivePolicy.MAX_APK_BYTES) throw IOException("APK 크기가 올바르지 않아요.")
            val ring = ByteArray(minOf(entry.size, MAX_TAIL.toLong()).toInt())
            val buffer = ByteArray(ArchivePolicy.bufferSize(entry.size))
            val checksum = CRC32()
            var count = 0L
            var position = 0
            zip.getInputStream(entry).use { input ->
                while (true) {
                    active()
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n.toLong() > entry.size - count) throw IOException("APK가 표시된 크기를 넘어요.")
                    checksum.update(buffer, 0, n)
                    var from = 0
                    while (from < n) {
                        val part = minOf(n - from, ring.size - position)
                        buffer.copyInto(ring, position, from, from + part)
                        position = (position + part) % ring.size
                        from += part
                    }
                    count += n
                }
            }
            if (count != entry.size || entry.crc >= 0 && checksum.value != entry.crc)
                throw IOException("압축된 APK가 손상됐어요.")
            val tail = if (position == 0) ring else ByteArray(ring.size).also {
                ring.copyInto(it, 0, position)
                ring.copyInto(it, ring.size - position, 0, position)
            }
            return StreamingArchiveRange(count, tail, { zip.getInputStream(entry) }, active)
        }
    }
}

internal data class ArchiveRecord(
    val name: String,
    val method: Int,
    val size: Long,
    val compressedSize: Long,
    val crc: Long,
    val localOffset: Long,
    val flags: Int,
)

/** Reads only a bounded directory and a bounded manifest; selected APKs still undergo apksig verification. */
internal class ArchiveMetadata(private val source: ArchiveRange, maxEntries: Int, private val active: () -> Unit = {}) {
    val entries: List<ArchiveRecord>
    private val directoryOffset: Long
    init {
        if (source.length < 22) throw IOException("압축 파일이 잘렸어요.")
        val tailSize = minOf(source.length, 65557L).toInt()
        val tail = source.read(source.length - tailSize, tailSize)
        val end = (tail.size - 22 downTo 0).firstOrNull {
            u32(tail, it) == 0x06054b50L && it + 22 + u16(tail, it + 20) == tail.size
        } ?: throw IOException("압축 파일의 끝 정보를 읽을 수 없어요.")
        if (u16(tail, end + 4) != 0 || u16(tail, end + 6) != 0) throw IOException("분할 ZIP은 지원하지 않아요.")
        var count = u16(tail, end + 10).toLong()
        var size = u32(tail, end + 12)
        var offset = u32(tail, end + 16)
        val eocd = source.length - tailSize + end
        if (count == 0xffffL || size == 0xffffffffL || offset == 0xffffffffL) {
            if (eocd < 20) throw IOException("ZIP64 정보가 잘렸어요.")
            val locator = source.read(eocd - 20, 20)
            if (u32(locator, 0) != 0x07064b50L || u32(locator, 4) != 0L || u32(locator, 16) != 1L)
                throw IOException("ZIP64 분할 압축 파일은 지원하지 않아요.")
            val recordOffset = i64(locator, 8)
            if (recordOffset < 0 || recordOffset > eocd - 76) throw IOException("ZIP64 위치가 올바르지 않아요.")
            val record = source.read(recordOffset, 56)
            val recordSize = i64(record, 4)
            if (u32(record, 0) != 0x06064b50L || recordSize < 44 || recordSize > eocd - 32 - recordOffset ||
                u32(record, 16) != 0L || u32(record, 20) != 0L) throw IOException("ZIP64 정보가 올바르지 않아요.")
            count = i64(record, 32)
            if (i64(record, 24) != count) throw IOException("ZIP64 파일 개수가 일치하지 않아요.")
            size = i64(record, 40)
            offset = i64(record, 48)
        } else if (u16(tail, end + 8).toLong() != count) throw IOException("압축 파일 개수가 일치하지 않아요.")
        if (count !in 1L..maxEntries.toLong() || size !in 1L..16L * 1024 * 1024 || offset < 0 ||
            offset > eocd || size > eocd - offset) throw IOException("압축 파일 목록이 너무 크거나 손상됐어요.")
        directoryOffset = offset
        val data = source.read(offset, size.toInt())
        val result = ArrayList<ArchiveRecord>(count.toInt())
        val names = HashSet<String>()
        var p = 0
        repeat(count.toInt()) {
            active()
            if (p > data.size - 46 || u32(data, p) != 0x02014b50L) throw IOException("압축 파일 목록이 잘렸어요.")
            val flags = u16(data, p + 8)
            val method = u16(data, p + 10)
            if (flags and (1 or 64) != 0 || method !in listOf(0, 8)) throw IOException("지원하지 않는 압축 방식이에요.")
            val unixType = ((u32(data, p + 38) ushr 16) and 0xf000).toInt()
            if (unixType !in listOf(0, 0x8000, 0x4000)) throw IOException("링크나 특수 파일은 지원하지 않아요.")
            val nameLength = u16(data, p + 28)
            val extraLength = u16(data, p + 30)
            val commentLength = u16(data, p + 32)
            val following = nameLength.toLong() + extraLength + commentLength
            if (following > data.size - p - 46L) throw IOException("압축 파일 이름 정보가 잘렸어요.")
            val name = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data, p + 46, nameLength)).toString()
            ArchivePolicy.validateEntryName(name)
            if (!names.add(name)) throw IOException("압축 파일에 같은 경로가 두 번 들어 있어요.")
            var expanded = u32(data, p + 24)
            var compressed = u32(data, p + 20)
            var local = u32(data, p + 42)
            var disk = u16(data, p + 34).toLong()
            if (expanded == 0xffffffffL || compressed == 0xffffffffL || local == 0xffffffffL || disk == 0xffffL) {
                var q = p + 46 + nameLength
                val extraEnd = q + extraLength
                var found = false
                while (q + 4 <= extraEnd) {
                    val tag = u16(data, q)
                    val n = u16(data, q + 2)
                    if (n > extraEnd - q - 4) throw IOException("ZIP64 크기 정보가 잘렸어요.")
                    if (tag == 1) {
                        var v = q + 4
                        fun longValue(): Long {
                            if (v + 8 > q + 4 + n) throw IOException("ZIP64 크기 정보가 잘렸어요.")
                            return i64(data, v).also { v += 8 }
                        }
                        if (expanded == 0xffffffffL) expanded = longValue()
                        if (compressed == 0xffffffffL) compressed = longValue()
                        if (local == 0xffffffffL) local = longValue()
                        if (disk == 0xffffL) {
                            if (v + 4 > q + 4 + n) throw IOException("ZIP64 디스크 정보가 잘렸어요.")
                            disk = u32(data, v)
                        }
                        found = true
                        break
                    }
                    q += 4 + n
                }
                if (!found) throw IOException("ZIP64 크기 정보가 없어요.")
            }
            if (expanded < 0 || compressed < 0 || local < 0 || local > offset - 30 || disk != 0L ||
                compressed > offset - local - 30 || method == 0 && expanded != compressed)
                throw IOException("압축 항목의 범위가 올바르지 않아요.")
            result += ArchiveRecord(name, method, expanded, compressed, u32(data, p + 16), local, flags)
            p += 46 + following.toInt()
        }
        if (p != data.size) throw IOException("압축 파일 목록 크기가 일치하지 않아요.")
        entries = result
    }

    fun dataOffset(record: ArchiveRecord): Long {
        val header = source.read(record.localOffset, 30)
        if (u32(header, 0) != 0x04034b50L || u16(header, 6) != record.flags || u16(header, 8) != record.method)
            throw IOException("압축 항목의 정보가 일치하지 않아요.")
        val nameLength = u16(header, 26)
        val extraLength = u16(header, 28)
        val start = record.localOffset + 30 + nameLength + extraLength
        if (start > directoryOffset || record.compressedSize > directoryOffset - start) throw IOException("압축 데이터 범위가 올바르지 않아요.")
        val name = source.read(record.localOffset + 30, nameLength).toString(Charsets.UTF_8)
        if (name != record.name) throw IOException("압축 파일 이름이 일치하지 않아요.")
        return start
    }

    fun manifest(): ManifestIdentity {
        val record = entries.firstOrNull { it.name == "AndroidManifest.xml" } ?: throw IOException("APK에 AndroidManifest.xml이 없어요.")
        if (record.size !in 1L..ArchivePolicy.MAX_MANIFEST_BYTES.toLong() || record.compressedSize > ArchivePolicy.MAX_MANIFEST_BYTES + 65536L)
            throw IOException("앱 정보 파일이 너무 커요.")
        val start = dataOffset(record)
        val inflater = if (record.method == 8) Inflater(true) else null
        try {
            source.open(start, record.compressedSize).use { compressed ->
                val input = if (inflater != null) InflaterInputStream(compressed, inflater) else compressed
                val out = ByteArrayOutputStream()
                input.use { ArchivePolicy.copyBounded(it, out, record.size, active) }
                val bytes = out.toByteArray()
                val crc = CRC32().apply { update(bytes) }.value
                if (bytes.size.toLong() != record.size || crc != record.crc || inflater != null && !inflater.finished())
                    throw IOException("앱 정보 파일이 손상됐어요.")
                return BinaryManifest.parse(bytes)
            }
        } finally { inflater?.end() }
    }

    fun nativeAbis(): Set<String> = entries.asSequence().map { it.name.split('/') }
        .filter { it.size == 3 && it[0] == "lib" && it[1].isNotEmpty() && it[2].endsWith(".so") && it[2].length > 3 }
        .map { it[1] }.toSet()

    companion object {
        private fun u16(b: ByteArray, p: Int): Int = (b[p].toInt() and 255) or ((b[p + 1].toInt() and 255) shl 8)
        private fun u32(b: ByteArray, p: Int): Long = ByteBuffer.wrap(b, p, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
        private fun i64(b: ByteArray, p: Int): Long = ByteBuffer.wrap(b, p, 8).order(ByteOrder.LITTLE_ENDIAN).long
    }
}
