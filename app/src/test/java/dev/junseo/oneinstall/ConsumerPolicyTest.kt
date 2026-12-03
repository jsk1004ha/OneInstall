package dev.junseo.oneinstall

import dev.junseo.oneinstall.ui.UiEngine
import dev.junseo.oneinstall.ui.UiSettings
import org.junit.Assert.*
import org.junit.Test

class ConsumerPolicyTest {
    @Test fun turningAdvancedOffMakesStalePermissionAndBypassFlagsIneffective() {
        val old = UiSettings(advancedMode = false, grantRuntimePermissions = true, bypassLowTargetSdkBlock = true)
        val effective = InstallPolicy.effective(old, 36)
        assertFalse(effective.grantRuntimePermissions)
        assertFalse(effective.bypassLowTargetSdkBlock)
        assertEquals(UiEngine.SYSTEM, InstallPolicy.engine(UiEngine.ADB, effective, false, false))
    }

    @Test fun permissionsNeedAdbEvenIfTheStoredPreferenceIsSystem() {
        val s = InstallPolicy.effective(UiSettings(advancedMode = true, grantRuntimePermissions = true), 36)
        assertEquals(UiEngine.ADB, InstallPolicy.engine(UiEngine.SYSTEM, s, false, false))
    }

    @Test fun consumerDefaultUsesSystemWithoutPairingAndReusesAnActiveConnection() {
        assertEquals(UiEngine.SYSTEM, InstallPolicy.engine(UiEngine.AUTO, UiSettings(), false, false))
        assertEquals(UiEngine.ADB, InstallPolicy.engine(UiEngine.AUTO, UiSettings(), false, true))
        assertEquals(UiEngine.ADB, InstallPolicy.engine(UiEngine.AUTO, UiSettings(), true, false))
    }

    @Test fun unsupportedPlatformNeverReceivesLowTargetOption() {
        val s = InstallPolicy.effective(UiSettings(advancedMode = true, bypassLowTargetSdkBlock = true), 33)
        assertFalse(s.bypassLowTargetSdkBlock)
        assertEquals(UiEngine.SYSTEM, InstallPolicy.engine(UiEngine.AUTO, s, false, false))
    }

    @Test fun logsRemoveCredentialsAndDocumentPathsButKeepUsefulErrorCodes() {
        val text = DiagnosticSanitizer.clean("INSTALL_FAILED_UPDATE_INCOMPATIBLE token=CANARY_SECRET pairing_code=123456 content://private/path/file.apk /storage/emulated/0/Download/secret.apk")
        assertTrue(text.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"))
        for (secret in listOf("CANARY_SECRET", "123456", "private/path", "secret.apk")) assertFalse(text.contains(secret))
    }

    @Test fun oversizedOrPrivateKeyDiagnosticsStayBounded() {
        val text = DiagnosticSanitizer.clean("-----BEGIN RSA PRIVATE KEY-----\nPRIVATE_CANARY\n-----END RSA PRIVATE KEY-----\n" + "x".repeat(10_000))
        assertFalse(text.contains("PRIVATE_CANARY"))
        assertTrue(text.length <= 6000)
    }
}
