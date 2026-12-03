package dev.junseo.oneinstall.packages

import org.junit.Assert.*
import org.junit.Test

class CompatibilityPolicyTest {
    @Test fun minimumAndroidUsesReleaseNamesAndDoesNotSilentlyAcceptPreviewRequirements() {
        assertEquals(CheckStatus.BLOCKED, CompatibilityPolicy.minimumSdk(35, 34).status)
        assertTrue(CompatibilityPolicy.minimumSdk(35, 34).detail.contains("Android 15"))
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.minimumSdk(35, 35).status)
        assertEquals(CheckStatus.UNKNOWN, CompatibilityPolicy.minimumSdk(1, 36, "FutureAndroid").status)
    }

    @Test fun knownLowTargetFloorsRespectAndroid14To16Boundaries() {
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.targetSdk(22, 33).status)
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.targetSdk(22, 34).status)
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.targetSdk(23, 34).status)
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.targetSdk(23, 35).status)
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.targetSdk(24, 35).status)
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.targetSdk(23, 36).status)
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.targetSdk(24, 36).status)
        assertEquals(CheckStatus.UNKNOWN, CompatibilityPolicy.targetSdk(24, 37).status)
    }

    @Test fun absentRequiredHardwareWarnsButOptionalHardwareDoesNot() {
        val required = ManifestFeature("android.hardware.camera")
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.features(listOf(required), null) { _, _ -> false }.status)
        var queried = false
        val optional = required.copy(required = false)
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.features(listOf(optional), null) { _, _ -> queried = true; false }.status)
        assertFalse(queried)
    }

    @Test fun requiredFeatureVersionsAreComparedAtTheHighestDeclaredVersion() {
        val versions = arrayListOf<Int>()
        val features = listOf(ManifestFeature("android.hardware.vulkan.version", 10),
            ManifestFeature("android.hardware.vulkan.version", 12))
        val result = CompatibilityPolicy.features(features, null) { _, version -> versions += version; version <= 11 }
        assertEquals(listOf(12), versions)
        assertEquals(CheckStatus.WARNING, result.status)
    }

    @Test fun glesChecksHighestRequiredVersionAndUnavailableDeviceInformation() {
        val features = listOf(ManifestFeature(null, glEsVersion = 0x00020000),
            ManifestFeature(null, glEsVersion = 0x00030002))
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.features(features, 0x00030001) { _, _ -> true }.status)
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.features(features, 0x00030002) { _, _ -> true }.status)
        assertEquals(CheckStatus.UNKNOWN, CompatibilityPolicy.features(features, null) { _, _ -> true }.status)
    }

    @Test fun featureQueryFailureIsUnknownRatherThanMissing() {
        val result = CompatibilityPolicy.features(listOf(ManifestFeature("vendor.feature")), null) { _, _ -> null }
        assertEquals(CheckStatus.UNKNOWN, result.status)
    }

    @Test fun selectedNativePartsNeedACommonDeviceAbi() {
        val arm64 = setOf("arm64-v8a")
        val arm32 = setOf("armeabi-v7a")
        assertEquals(CheckStatus.BLOCKED, CompatibilityPolicy.abi(listOf(arm64, arm32), listOf("arm64-v8a", "armeabi-v7a")).status)
        val good = CompatibilityPolicy.abi(listOf(arm64 + arm32, arm32), listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals(CheckStatus.PASS, good.status)
        assertTrue(good.detail.contains("armeabi-v7a"))
    }

    @Test fun packageVisibilityFailureDoesNotClaimTheAppIsUninstalled() {
        val result = CompatibilityPolicy.installedVersion(1, null)
        assertEquals(CheckStatus.UNKNOWN, result.status)
        assertTrue(result.detail.contains("조회"))
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.installedVersion(1, 2).status)
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.installedVersion(2, 1).status)
    }

    @Test fun certificateRotationDoesNotBecomeAHardMismatchAndMultiSignerSetsStayDistinct() {
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.updateSignatures(setOf("A", "B"), setOf("B", "A")).status)
        val rotated = CompatibilityPolicy.updateSignatures(setOf("B"), setOf("A"), setOf("A", "B"))
        assertEquals(CheckStatus.WARNING, rotated.status)
        assertTrue(rotated.detail.contains("이력"))
        val multiple = CompatibilityPolicy.updateSignatures(setOf("B", "C"), setOf("A", "B"), setOf("A", "B", "C"))
        assertEquals(CheckStatus.WARNING, multiple.status)
        assertFalse(multiple.detail.contains("이력"))
        assertEquals(CheckStatus.UNKNOWN, CompatibilityPolicy.updateSignatures(setOf("A"), null).status)
    }

    @Test fun estimateCountsObbOnceAndExcludesAlreadyCreatedCache() {
        val mib = 1024L * 1024
        // Future 2 APK copies + uncompressed native code + OBB once + 64 MiB margin.
        assertEquals(564L * mib, CompatibilityPolicy.estimateInstallBytes(100 * mib, 250 * mib, 50 * mib))
        assertEquals(64L * mib, CompatibilityPolicy.estimateInstallBytes(0, 0))
        assertEquals(1152L * mib, CompatibilityPolicy.estimateInstallBytes(512 * mib, 0))
    }

    @Test fun storageEstimateNeverBlocksAndUnknownIsDifferentFromEmptyStorage() {
        assertEquals(CheckStatus.UNKNOWN, CompatibilityPolicy.storage(100, -1).status)
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.storage(100, 0).status)
        assertEquals(CheckStatus.WARNING, CompatibilityPolicy.storage(100, 99).status)
        assertEquals(CheckStatus.PASS, CompatibilityPolicy.storage(100, 100).status)
        assertEquals(Long.MAX_VALUE, CompatibilityPolicy.estimateInstallBytes(Long.MAX_VALUE, 1, 1))
        assertEquals(Long.MAX_VALUE, CompatibilityPolicy.saturatingSum(-1, 2))
    }
}
