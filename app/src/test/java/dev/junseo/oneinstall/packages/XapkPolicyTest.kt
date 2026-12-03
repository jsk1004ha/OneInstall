package dev.junseo.oneinstall.packages

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class XapkPolicyTest {
    private val pkg = "dev.example.game"

    @Test fun oldExpansionVersionIsPreservedAndRootFilesCanBeMapped() {
        val name = "main.12.$pkg.obb"
        val metadata = JSONObject("""{"package_name":"$pkg","version_code":58,"expansions":[{"file":"$name","install_location":"EXTERNAL_STORAGE","install_path":"Android/obb/$pkg/$name"}]}""")
        XapkPolicy.validateIdentity(metadata, pkg, 58, setOf("base.apk"))
        val result = XapkPolicy.resolveObbs(File("source.zip"), listOf(entry(name, 100)), metadata, pkg)
        assertEquals(name, result.single().fileName)
        assertEquals(100L, result.single().size)
    }

    @Test fun canonicalDataNeedsNoJsonAndKeepsMainAndPatchSeparate() {
        val result = XapkPolicy.resolveObbs(File("source.zip"),
            listOf(entry("Android/obb/$pkg/main.12.$pkg.obb", 10), entry("Android/obb/$pkg/patch.57.$pkg.obb", 20)), null, pkg)
        assertEquals(listOf(10L, 20L), result.map { it.size })
    }

    @Test fun crossPackageTargetsMissingEntriesAndUnknownLocationsFailBeforeInstall() {
        val name = "main.12.$pkg.obb"
        val entries = listOf(entry(name, 100))
        val bad = listOf(
            """{"expansions":[{"file":"$name","install_path":"Android/obb/other.app/$name"}]}""",
            """{"expansions":[{"file":"missing.obb","install_path":"Android/obb/$pkg/$name"}]}""",
            """{"expansions":[{"file":"$name","install_path":"Android/obb/$pkg/$name","install_location":"INTERNAL_STORAGE"}]}""",
            """{"expansions":[]} """,
            """{"expansions":"unexpected"} """,
        )
        bad.forEach { json -> assertThrows(PackageImportException::class.java) {
            XapkPolicy.resolveObbs(File("source.zip"), entries, JSONObject(json), pkg)
        } }
    }

    @Test fun extraMainVersionForeignPackageAndTraversalAreRejected() {
        assertThrows(PackageImportException::class.java) {
            XapkPolicy.resolveObbs(File("source.zip"), listOf(entry("main.1.$pkg.obb", 1), entry("main.2.$pkg.obb", 1)), null, pkg)
        }
        assertThrows(PackageImportException::class.java) {
            XapkPolicy.resolveObbs(File("source.zip"), listOf(entry("main.1.other.game.obb", 1)), null, pkg)
        }
        assertThrows(IOException::class.java) {
            XapkPolicy.resolveObbs(File("source.zip"), listOf(entry("../main.1.$pkg.obb", 1)), null, pkg)
        }
    }

    @Test fun unsignedJsonDoesNotOverrideSignedPackageVersionOrSplitList() {
        assertThrows(PackageImportException::class.java) {
            XapkPolicy.validateIdentity(JSONObject("""{"package_name":"other.app"}"""), pkg, 1, setOf("base.apk"))
        }
        assertThrows(PackageImportException::class.java) {
            XapkPolicy.validateIdentity(JSONObject("""{"version_code":2}"""), pkg, 1, setOf("base.apk"))
        }
        assertThrows(PackageImportException::class.java) {
            XapkPolicy.validateIdentity(JSONObject("""{"split_apks":[{"file":"base.apk"}]}"""), pkg, 1, setOf("base.apk", "config.ko.apk"))
        }
        assertThrows(PackageImportException::class.java) {
            XapkPolicy.validateIdentity(JSONObject("""{"split_apks":[{"file":"base.apk"},{"file":"base.apk"}]}"""), pkg, 1, setOf("base.apk"))
        }
    }

    @Test fun streamChecksActualCrcAndDoesNotUnpackTheObb() {
        val file = zipFixture()
        try {
            val part = ZipFile(file).use { zip ->
                val e = zip.getEntry("main.1.$pkg.obb")
                ObbPart(file, e.name, e.name, e.size, e.crc)
            }
            assertArrayEquals(ByteArray(2048) { (it * 31).toByte() }, part.openInputStream().use { it.readBytes() })
            assertThrows(IOException::class.java) { part.copy(size = part.size + 1).openInputStream().close() }
            val bytes = file.readBytes()
            val central = findSignature(bytes, 0x02014b50)
            val wrongCrc = part.crc xor 1L
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(central + 16, wrongCrc.toInt())
            file.writeBytes(bytes)
            assertThrows(IOException::class.java) {
                part.copy(crc = wrongCrc).openInputStream().use { it.readBytes() }
            }
        } finally { file.delete() }
    }

    @Test fun symlinkAndEncryptedEntriesAreRejectedBeforeExtraction() {
        val file = zipFixture()
        try {
            ZipDirectoryPolicy.validate(file)
            val original = file.readBytes()
            val central = findSignature(original, 0x02014b50)
            val symlink = original.clone()
            ByteBuffer.wrap(symlink).order(ByteOrder.LITTLE_ENDIAN).putInt(central + 38, 0xa1ff shl 16)
            file.writeBytes(symlink)
            assertThrows(IOException::class.java) { ZipDirectoryPolicy.validate(file) }
            val encrypted = original.clone()
            encrypted[central + 8] = (encrypted[central + 8].toInt() or 1).toByte()
            file.writeBytes(encrypted)
            assertThrows(IOException::class.java) { ZipDirectoryPolicy.validate(file) }
        } finally { file.delete() }
    }

    @Test fun zip64DirectoryIsAcceptedAndTruncationIsRejected() {
        val file = zipFixture()
        try {
            val original = file.readBytes()
            val end = original.size - 22
            val old = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN)
            val directorySize = old.getInt(end + 12).toLong() and 0xffffffffL
            val directoryOffset = old.getInt(end + 16).toLong() and 0xffffffffL
            val extra = ByteBuffer.allocate(56 + 20 + 22).order(ByteOrder.LITTLE_ENDIAN)
            extra.putInt(0x06064b50); extra.putLong(44); extra.putShort(45); extra.putShort(45)
            extra.putInt(0); extra.putInt(0); extra.putLong(1); extra.putLong(1)
            extra.putLong(directorySize); extra.putLong(directoryOffset)
            extra.putInt(0x07064b50); extra.putInt(0); extra.putLong(end.toLong()); extra.putInt(1)
            extra.putInt(0x06054b50); extra.putShort(0); extra.putShort(0); extra.putShort(-1); extra.putShort(-1)
            extra.putInt(-1); extra.putInt(-1); extra.putShort(0)
            file.writeBytes(original.copyOf(end) + extra.array())
            ZipDirectoryPolicy.validate(file)
            file.writeBytes(file.readBytes().dropLast(4).toByteArray())
            assertThrows(IOException::class.java) { ZipDirectoryPolicy.validate(file) }
        } finally { file.delete() }
    }

    @Test fun longByteBudgetCannotOverflow() {
        assertEquals(6L * 1024 * 1024 * 1024, ArchivePolicy.addWithinBudget(3L * 1024 * 1024 * 1024, 3L * 1024 * 1024 * 1024, ArchivePolicy.MAX_EXPANDED_BYTES))
        assertThrows(IOException::class.java) { ArchivePolicy.addWithinBudget(Long.MAX_VALUE - 1, 5, Long.MAX_VALUE) }
        assertThrows(IOException::class.java) { ArchivePolicy.addWithinBudget(0, -1, 100) }
    }

    private fun entry(name: String, size: Long) = ZipEntry(name).apply { this.size = size }
    private fun zipFixture(): File = File.createTempFile("oneinstall-xapk-", ".zip").apply {
        ZipOutputStream(outputStream()).use {
            it.putNextEntry(ZipEntry("main.1.$pkg.obb"))
            it.write(ByteArray(2048) { (it * 31).toByte() }); it.closeEntry()
        }
    }
    private fun findSignature(bytes: ByteArray, signature: Int): Int {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return (0..bytes.size - 4).first { b.getInt(it) == signature }
    }
}
