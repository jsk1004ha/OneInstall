package dev.junseo.oneinstall.packages

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ArchiveMetadataTest {
    @Test fun storedNestedApkInspectionReadsMetadataWithoutFullPayload() = withFiles { dir ->
        val apk = makeApk(File(dir, "nested.apk"), 4 * 1024 * 1024)
        val outer = makeOuter(File(dir, "stored.apks"), apk, true)
        val outerRange = FileArchiveRange(outer)
        val index = ArchiveMetadata(outerRange, 100)
        val entry = index.entries.single()
        val range = CountingRange(outerRange.slice(index.dataOffset(entry), entry.size))
        val metadata = ArchiveMetadata(range, 100)
        assertEquals("dev.example.app", metadata.manifest().packageName)
        assertEquals(setOf("arm64-v8a"), metadata.nativeAbis())
        assertTrue("Reads were ${range.bytesRead}", range.bytesRead < apk.length() / 4)
        assertEquals(2, dir.listFiles()!!.size)
    }
    @Test fun deflatedNestedApkWrapsBoundedTailAndReadsEarlyManifest() = withFiles { dir ->
        val apk = makeApk(File(dir, "nested.apk"), 18 * 1024 * 1024)
        val outer = makeOuter(File(dir, "deflated.apks"), apk, false)
        ZipFile(outer).use { zip ->
            val entry = zip.getEntry("base.apk")
            val range = StreamingArchiveRange.inspect(zip, entry) {}
            val metadata = ArchiveMetadata(range, 100)
            assertEquals("dev.example.app", metadata.manifest().packageName)
            assertEquals(setOf("arm64-v8a"), metadata.nativeAbis())
        }
        assertEquals(2, dir.listFiles()!!.size)
    }
    @Test fun cancelledMetadataScanStopsBeforePayloadRead() = withFiles { dir ->
        val apk = makeApk(File(dir, "nested.apk"), 1024)
        val outer = makeOuter(File(dir, "deflated.apks"), apk, false)
        ZipFile(outer).use { zip ->
            assertThrows(InterruptedException::class.java) {
                StreamingArchiveRange.inspect(zip, zip.getEntry("base.apk")) { throw InterruptedException("cancel") }
            }
        }
    }
    @Test fun traversalAndCorruptManifestCrcAreRejected() = withFiles { dir ->
        val traversal = File(dir, "traversal.zip")
        ZipOutputStream(traversal.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("../base.apk")); zip.write(byteArrayOf(1)); zip.closeEntry()
        }
        assertThrows(IOException::class.java) { ArchiveMetadata(FileArchiveRange(traversal), 10) }
        val apk = makeApk(File(dir, "bad-crc.apk"), 16)
        val bytes = apk.readBytes()
        val marker = byteArrayOf(0x50, 0x4b, 0x01, 0x02)
        val at = (0..bytes.size - 4).first { bytes.copyOfRange(it, it + 4).contentEquals(marker) }
        bytes[at + 16] = (bytes[at + 16].toInt() xor 1).toByte()
        apk.writeBytes(bytes)
        assertThrows(IOException::class.java) { ArchiveMetadata(FileArchiveRange(apk), 100).manifest() }
    }

    @Test fun zip64DirectoryIsAcceptedAndForgedOffsetsAreRejected() = withFiles { dir ->
        val file = makeApk(File(dir, "zip64.apk"), 16)
        val original = file.readBytes()
        val end = original.size - 22
        val old = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN)
        val count = old.getShort(end + 10).toInt() and 65535
        val directorySize = old.getInt(end + 12).toLong() and 0xffffffffL
        val directoryOffset = old.getInt(end + 16).toLong() and 0xffffffffL
        val record = ByteBuffer.allocate(76).order(ByteOrder.LITTLE_ENDIAN)
        record.putInt(0x06064b50); record.putLong(44); record.putShort(45); record.putShort(45)
        record.putInt(0); record.putInt(0); record.putLong(count.toLong()); record.putLong(count.toLong())
        record.putLong(directorySize); record.putLong(directoryOffset)
        record.putInt(0x07064b50); record.putInt(0); record.putLong(end.toLong()); record.putInt(1)
        val eocd = original.copyOfRange(end, original.size)
        ByteBuffer.wrap(eocd).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(8, (-1).toShort()); putShort(10, (-1).toShort()); putInt(12, -1); putInt(16, -1)
        }
        val bytes = original.copyOfRange(0, end) + record.array() + eocd
        file.writeBytes(bytes)
        assertEquals("dev.example.app", ArchiveMetadata(FileArchiveRange(file), 100).manifest().packageName)
        val badLocator = bytes.clone()
        ByteBuffer.wrap(badLocator).order(ByteOrder.LITTLE_ENDIAN).putLong(end + 64, -1)
        file.writeBytes(badLocator)
        assertThrows(IOException::class.java) { ArchiveMetadata(FileArchiveRange(file), 100) }
        val oversized = bytes.clone()
        ByteBuffer.wrap(oversized).order(ByteOrder.LITTLE_ENDIAN).putLong(end + 40, Long.MAX_VALUE)
        file.writeBytes(oversized)
        assertThrows(IOException::class.java) { ArchiveMetadata(FileArchiveRange(file), 100) }
    }
    @Test fun localAndCentralManifestNamesMustMatch() = withFiles { dir ->
        val file = makeApk(File(dir, "mismatch.apk"), 16)
        val bytes = file.readBytes()
        bytes[30] = 'X'.code.toByte()
        file.writeBytes(bytes)
        assertThrows(IOException::class.java) { ArchiveMetadata(FileArchiveRange(file), 100).manifest() }
    }

    private class CountingRange(private val delegate: ArchiveRange) : ArchiveRange {
        var bytesRead = 0L
        override val length get() = delegate.length
        override fun read(offset: Long, count: Int): ByteArray { bytesRead += count; return delegate.read(offset, count) }
        override fun open(offset: Long, count: Long): InputStream { bytesRead += count; return delegate.open(offset, count) }
    }
    private fun withFiles(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("oneinstall-metadata-").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }
    private fun makeApk(file: File, payloadSize: Int): File {
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml")); zip.write(manifest()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("lib/arm64-v8a/libfixture.so")); zip.write(byteArrayOf(1, 2, 3)); zip.closeEntry()
            val crc = CRC32()
            val random = java.util.Random(7)
            val chunk = ByteArray(64 * 1024)
            var remaining = payloadSize
            while (remaining > 0) {
                random.nextBytes(chunk); val count = minOf(remaining, chunk.size); crc.update(chunk, 0, count); remaining -= count
            }
            zip.putNextEntry(ZipEntry("assets/large.bin").apply {
                method = ZipEntry.STORED; size = payloadSize.toLong(); compressedSize = size; this.crc = crc.value
            })
            random.setSeed(7); remaining = payloadSize
            while (remaining > 0) {
                random.nextBytes(chunk); val count = minOf(remaining, chunk.size); zip.write(chunk, 0, count); remaining -= count
            }
            zip.closeEntry()
        }
        return file
    }
    private fun makeOuter(file: File, apk: File, stored: Boolean): File {
        ZipOutputStream(file.outputStream()).use { zip ->
            val crc = CRC32()
            apk.inputStream().use { input -> val buffer = ByteArray(65536); while (true) {
                val n = input.read(buffer); if (n < 0) break; crc.update(buffer, 0, n)
            } }
            zip.putNextEntry(ZipEntry("base.apk").apply { if (stored) {
                method = ZipEntry.STORED; size = apk.length(); compressedSize = size; this.crc = crc.value
            } })
            apk.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
        }
        return file
    }
    private fun manifest(): ByteArray {
        val strings = listOf("manifest", "package", "dev.example.app", "versionCode")
        val content = ByteArrayOutputStream()
        val offsets = strings.map { value -> val offset = content.size(); val bytes = value.toByteArray()
            content.write(bytes.size); content.write(bytes.size); content.write(bytes); content.write(0); offset }
        while (content.size() % 4 != 0) content.write(0)
        val stringStart = 28 + strings.size * 4
        val stringSize = stringStart + content.size()
        val elementSize = 36 + 2 * 20
        val b = ByteBuffer.allocate(8 + stringSize + elementSize).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(3); b.putShort(8); b.putInt(b.capacity())
        b.putShort(1); b.putShort(28); b.putInt(stringSize)
        b.putInt(strings.size); b.putInt(0); b.putInt(0x100); b.putInt(stringStart); b.putInt(0)
        offsets.forEach { b.putInt(it) }; b.put(content.toByteArray())
        b.putShort(0x0102); b.putShort(16); b.putInt(elementSize); b.putInt(1); b.putInt(-1)
        b.putInt(-1); b.putInt(0); b.putShort(20); b.putShort(20); b.putShort(2)
        b.putShort(0); b.putShort(0); b.putShort(0)
        fun attribute(name: Int, raw: Int, type: Int, value: Int) {
            b.putInt(-1); b.putInt(name); b.putInt(raw); b.putShort(8); b.put(0); b.put(type.toByte()); b.putInt(value)
        }
        attribute(1, 2, 3, 2); attribute(3, -1, 0x10, 1)
        return b.array()
    }
}
