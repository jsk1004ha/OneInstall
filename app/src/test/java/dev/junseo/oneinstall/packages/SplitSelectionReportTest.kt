package dev.junseo.oneinstall.packages

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SplitSelectionReportTest {
    @Test fun allFeatureGroupsUseOneCommonAbi() {
        val source = listOf(part(null), part("config.arm64_v8a"), part("config.armeabi_v7a"),
            part("camera"), part("camera.config.armeabi_v7a", parent = "camera"))
        val result = SplitSelector.analyze(source, listOf("arm64-v8a", "armeabi-v7a"), 320, listOf("ko-KR"))
        assertEquals("armeabi-v7a", result.report.selectedAbi)
        assertEquals(setOf(null, "config.armeabi_v7a", "camera", "camera.config.armeabi_v7a"), result.selected.map { it.manifest.splitName }.toSet())
    }
    @Test fun incompatibleFeatureAbiCombinationIsRejected() {
        val source = listOf(part(null), part("config.arm64_v8a"), part("camera"), part("camera.config.armeabi_v7a", parent = "camera"))
        assertThrows(PackageImportException::class.java) {
            SplitSelector.analyze(source, listOf("arm64-v8a", "armeabi-v7a"), 320, listOf("ko-KR"))
        }
    }
    @Test fun everyOriginalPartGetsDecisionAndSavingsAreExact() {
        val result = SplitSelector.analyze(listOf(part(null, bytes = 500), part("config.arm64_v8a", bytes = 200),
            part("config.x86_64", bytes = 300), part("config.fr", bytes = 100)), listOf("arm64-v8a"), 320, listOf("ko-KR"))
        assertEquals(4, result.report.totalCount)
        assertEquals(2, result.report.selectedCount)
        assertEquals(1100L, result.report.totalBytes)
        assertEquals(700L, result.report.selectedBytes)
        assertEquals(400L, result.report.savedBytes)
        assertTrue(result.report.decisions.all { it.reason.isNotBlank() && it.name.endsWith(".apk") })
    }
    @Test fun discardedLanguageNativeLibrariesDoNotConstrainSelectedAbi() {
        val result = SplitSelector.analyze(listOf(part(null), part("config.en", natives = setOf("arm64-v8a")),
            part("config.fr", natives = setOf("x86"))), listOf("arm64-v8a"), 320, listOf("en-US"))
        assertEquals("arm64-v8a", result.report.selectedAbi)
        assertEquals(setOf(null, "config.en"), result.selected.map { it.manifest.splitName }.toSet())
    }
    @Test fun carModeAndUnknownQualifiersAreNotTreatedAsLanguages() {
        val result = SplitSelector.analyze(listOf(part(null), part("config.car"), part("config.xyz"),
            part("config.texture_astc")), listOf("arm64-v8a"), 320, listOf("ko-KR"))
        assertEquals(4, result.selected.size)
    }
    @Test fun adaptiveBufferRemainsBoundedForUnknownAndHugeInputs() {
        assertEquals(64 * 1024, ArchivePolicy.bufferSize(-1))
        assertEquals(64 * 1024, ArchivePolicy.bufferSize(1024))
        assertEquals(256 * 1024, ArchivePolicy.bufferSize(16L * 1024 * 1024))
        assertEquals(512 * 1024, ArchivePolicy.bufferSize(Long.MAX_VALUE))
    }
    private fun part(split: String?, parent: String? = null, bytes: Long = 100, natives: Set<String> = emptySet()) = InspectedApk(
        File("${split ?: "base"}.apk"), ManifestIdentity("dev.example.app", split, 1, "1", 30, 36,
            parent, split == "camera", emptyList(), emptyList(), emptyList()), listOf("cert"), natives,
        sourceName = "${split ?: "base"}.apk", sizeBytes = bytes)
}
