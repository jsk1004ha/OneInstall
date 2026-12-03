package dev.junseo.oneinstall.packages

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PackagePoliciesTest {
    @Test fun pathTraversalAndAbsolutePathsAreRejected() {
        listOf("../bad.apk", "x/../../bad.apk", "/bad.apk", "C:\\bad.apk", "x\\..\\bad.apk", "a\u0000.apk").forEach {
            assertThrows(IOException::class.java) { ArchivePolicy.validateEntryName(it) }
        }
        ArchivePolicy.validateEntryName("splits/base-master.apk")
    }

    @Test fun copyLimitUsesActualBytesAndStopsBeforeWritingExtra() {
        val out = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            ArchivePolicy.copyBounded(ByteArrayInputStream(ByteArray(100)), out, 99)
        }
        assertTrue(out.size() <= 99)
        val good = ByteArrayOutputStream()
        assertEquals(100L, ArchivePolicy.copyBounded(ByteArrayInputStream(ByteArray(100)), good, 100))
        assertEquals(100, good.size())
    }

    @Test fun cancellationStopsAReadBeforeAnyBytesAreWritten() {
        val out = ByteArrayOutputStream()
        assertThrows(InterruptedException::class.java) {
            ArchivePolicy.copyBounded(ByteArrayInputStream(byteArrayOf(1, 2)), out, 20,
                checkActive = { throw InterruptedException("cancel") })
        }
        assertEquals(0, out.size())
    }

    @Test fun compatibleAbiDensityAndLanguagesAreSelected() {
        val source = listOf(part(null), part("config.arm64_v8a"), part("config.armeabi_v7a"),
            part("config.x86_64"), part("config.hdpi"), part("config.xxhdpi"), part("config.ko"),
            part("config.en"), part("config.fr"), part("camera_feature", feature = true))
        val result = SplitSelector.select(source, listOf("arm64-v8a", "armeabi-v7a"), 480, listOf("ko-KR"))
        assertEquals(setOf(null, "config.arm64_v8a", "config.xxhdpi", "config.ko", "config.en", "camera_feature"),
            result.map { it.manifest.splitName }.toSet())
        assertNull(result.first().manifest.splitName)
    }

    @Test fun incompatibleAbiIsNotSilentlyOmitted() {
        assertThrows(PackageImportException::class.java) {
            SplitSelector.select(listOf(part(null), part("config.x86_64")), listOf("arm64-v8a"), 320, listOf("ko-KR"))
        }
    }

    @Test fun mixedSignersMixedVersionsAndMultipleBasesAreRejected() {
        val base = part(null)
        assertThrows(PackageImportException::class.java) { select(listOf(base, part("config.ko", signer = "other"))) }
        assertThrows(PackageImportException::class.java) { select(listOf(base, part("config.ko", version = 2))) }
        assertThrows(PackageImportException::class.java) { select(listOf(base, part(null))) }
    }

    @Test fun missingFeatureDependencyIsRejected() {
        val config = part("camera.config.ko").let { it.copy(manifest = it.manifest.copy(configForSplit = "camera")) }
        assertThrows(PackageImportException::class.java) { select(listOf(part(null), config)) }
    }

    @Test fun unknownConfigDimensionIsPreserved() {
        val result = select(listOf(part(null), part("config.texture_astc")))
        assertEquals(2, result.size)
    }

    @Test fun requiredSplitTypesMustBeSatisfiedAfterDeviceSelection() {
        val base = part(null).let { it.copy(manifest = it.manifest.copy(requiredSplitTypes = setOf("base__abi", "base__density"))) }
        val abi = part("config.arm64_v8a").let { it.copy(manifest = it.manifest.copy(splitTypes = setOf("base__abi"))) }
        val density = part("config.xhdpi").let { it.copy(manifest = it.manifest.copy(splitTypes = setOf("base__density"))) }
        assertThrows(PackageImportException::class.java) { select(listOf(base, abi)) }
        assertEquals(3, select(listOf(base, abi, density)).size)
    }

    @Test fun binaryManifestReadsIdentityAndVersion() {
        val identity = BinaryManifest.parse(minimalManifest())
        assertEquals("dev.example.app", identity.packageName)
        assertEquals(17L, identity.versionCode)
        assertEquals("config.ko", identity.splitName)
        assertEquals(setOf("base__abi", "base__density"), identity.requiredSplitTypes)
        assertEquals(setOf("base__abi"), identity.splitTypes)
    }

    @Test fun binaryManifestRejectsTruncatedAndForgedLengths() {
        val manifest = minimalManifest()
        assertThrows(IOException::class.java) { BinaryManifest.parse(manifest.copyOf(10)) }
        val forged = manifest.clone()
        ByteBuffer.wrap(forged).order(ByteOrder.LITTLE_ENDIAN).putInt(12, Int.MAX_VALUE)
        assertThrows(IOException::class.java) { BinaryManifest.parse(forged) }
    }

    @Test fun errorsKeepSecurityBlockingAndSignatureConflictsDistinct() {
        assertTrue(InstallErrors.describe("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]").contains("서명"))
        assertTrue(InstallErrors.describe("Failure [INSTALL_FAILED_USER_RESTRICTED]").contains("정책"))
        assertTrue(InstallErrors.describe("Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]").contains("저장 공간"))
        assertEquals("설치가 취소됐어요.", InstallErrors.describe(null, 3))
    }

    private fun part(split: String?, signer: String = "cert", version: Long = 1, feature: Boolean = false) = InspectedApk(
        File("unused-${split ?: "base"}.apk"), ManifestIdentity("dev.example.app", split, version, "1.0", 30, 36,
            null, feature, emptyList(), emptyList(), emptyList()), listOf(signer), emptySet())
    private fun select(parts: List<InspectedApk>) = SplitSelector.select(parts, listOf("arm64-v8a"), 320, listOf("ko-KR"))

    private fun minimalManifest(): ByteArray {
        val strings = listOf("manifest", "package", "dev.example.app", "versionCode", "split", "config.ko",
            "requiredSplitTypes", "base__abi,base__density", "splitTypes", "base__abi")
        val data = ByteArrayOutputStream()
        val offsets = strings.map { s ->
            val offset = data.size()
            val bytes = s.toByteArray()
            data.write(bytes.size); data.write(bytes.size); data.write(bytes); data.write(0)
            offset
        }
        while (data.size() % 4 != 0) data.write(0)
        val stringStart = 28 + strings.size * 4
        val stringSize = stringStart + data.size()
        val elementSize = 36 + 5 * 20
        val b = ByteBuffer.allocate(8 + stringSize + elementSize).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(3); b.putShort(8); b.putInt(b.capacity())
        b.putShort(1); b.putShort(28); b.putInt(stringSize)
        b.putInt(strings.size); b.putInt(0); b.putInt(0x100); b.putInt(stringStart); b.putInt(0)
        offsets.forEach { b.putInt(it) }; b.put(data.toByteArray())
        b.putShort(0x0102); b.putShort(16); b.putInt(elementSize); b.putInt(1); b.putInt(-1)
        b.putInt(-1); b.putInt(0); b.putShort(20); b.putShort(20); b.putShort(5)
        b.putShort(0); b.putShort(0); b.putShort(0)
        fun attribute(name: Int, raw: Int, type: Int, value: Int) {
            b.putInt(-1); b.putInt(name); b.putInt(raw); b.putShort(8); b.put(0); b.put(type.toByte()); b.putInt(value)
        }
        attribute(1, 2, 3, 2); attribute(3, -1, 0x10, 17); attribute(4, 5, 3, 5)
        attribute(6, 7, 3, 7); attribute(8, 9, 3, 9)
        return b.array()
    }
}
