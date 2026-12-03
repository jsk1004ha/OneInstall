package dev.junseo.oneinstall.adb

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class AdbCommandPolicyTest {
    private val token = "3d243c47-9bfd-41c1-bfcb-1ab2cb9da9d2"

    @Test fun defaultInstallDoesNotGrantPermissionsOrAllowTestApks() {
        val command = AdbCommandPolicy.installCreate(5_000_000_000L, 10, AdbInstallOptions(), 36)
        assertTrue(command.contains("--user 10"))
        assertTrue(command.contains("-S 5000000000"))
        assertFalse(command.split(' ').contains("-g"))
        assertFalse(command.split(' ').contains("-t"))
        assertFalse(command.contains("--bypass-low-target-sdk-block"))
    }

    @Test fun runtimeGrantRequiresExplicitOption() {
        val command = AdbCommandPolicy.installCreate(100L, 0, AdbInstallOptions(grantRuntimePermissions = true), 30)
        assertTrue(command.split(' ').contains("-g"))
        assertFalse(command.contains("skip-verification"))
    }

    @Test fun oldTargetOptionRejectsUnsupportedAndroid() {
        assertThrows(IllegalArgumentException::class.java) {
            AdbCommandPolicy.installCreate(100L, 0, AdbInstallOptions(bypassLowTargetSdkBlock = true), 33)
        }
        assertTrue(AdbCommandPolicy.installCreate(100L, 0,
            AdbInstallOptions(bypassLowTargetSdkBlock = true), 34).contains("--bypass-low-target-sdk-block"))
    }

    @Test fun obbDestinationRejectsDifferentPackageAndShellMetacharacters() {
        for (name in listOf("main.1.com.other.game.obb", "../../file", "main.1.com.example.game.obb;id", "main.1.com.example.game.obb\n")) {
            assertThrows(IllegalArgumentException::class.java) {
                AdbCommandPolicy.obbPaths(0, "com.example.game", name, token)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            AdbCommandPolicy.obbDirectory(0, "com.example.game;id")
        }
    }

    @Test fun oldExpansionVersionRemainsValidAndUserIsExplicit() {
        val paths = AdbCommandPolicy.obbPaths(12, "com.example.game", "patch.7.com.example.game.obb", token)
        assertEquals("/storage/emulated/12/Android/obb/com.example.game/patch.7.com.example.game.obb", paths.target)
        assertTrue(AdbCommandPolicy.isOwnedTemporaryPath(paths.temporary))
        assertFalse(AdbCommandPolicy.isOwnedTemporaryPath(paths.target))
        assertFalse(AdbCommandPolicy.isOwnedTemporaryPath(paths.temporary.replace("/Android/obb/", "/Android/data/")))
    }

    @Test fun pathTraversalAndNulInArchiveEntryAreRejected() {
        for (name in listOf("/main.1.com.example.game.obb", "Android/obb/../x", "C:/x", "Android\\obb\\x", "Android/./obb/x", "abc\u0000def")) {
            assertThrows(IllegalArgumentException::class.java) { AdbCommandPolicy.validateArchiveEntry(name) }
        }
    }

    @Test fun spaceAndLengthResponsesMustBeExactAndCannotOverflow() {
        assertEquals(8_192_000L, AdbCommandPolicy.availableBytes("ONEINSTALL_SPACE:2000:4096"))
        assertThrows(IOException::class.java) { AdbCommandPolicy.availableBytes("Permission denied") }
        assertThrows(IOException::class.java) { AdbCommandPolicy.availableBytes("ONEINSTALL_SPACE:9223372036854775807:4096") }
        assertEquals(5_000_000_000L, AdbCommandPolicy.receivedBytes("ONEINSTALL_BYTES:5000000000"))
        assertNull(AdbCommandPolicy.receivedBytes("Failure ONEINSTALL_BYTES:10"))
    }

    @Test fun recoveredPackageMatchDoesNotAcceptAnotherPackageOrTruncateLongVersion() {
        val output = "package:com.example.game.extra versionCode:8\npackage:com.example.game versionCode:4294967300"
        assertEquals(4_294_967_300L, AdbCommandPolicy.installedVersion(output, "com.example.game"))
        assertNull(AdbCommandPolicy.installedVersion("package:com.example.game.extra versionCode:8", "com.example.game"))
    }
}
