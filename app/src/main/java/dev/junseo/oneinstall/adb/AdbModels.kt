package dev.junseo.oneinstall.adb

import java.io.File

enum class AdbPhase { OFFLINE, DISCOVERING, PAIRING, CONNECTING, READY, INSTALLING, ERROR }

data class AdbState(
    val phase: AdbPhase = AdbPhase.OFFLINE,
    val detail: String = "필요할 때 연결해요",
    val pairingPort: Int? = null,
    val connectPort: Int? = null,
    val paired: Boolean = false,
)

data class AdbApk(val file: File, val name: String = file.name)

/** Only runtime permissions are covered by -g; Android special app access is not granted. */
data class AdbInstallOptions(
    val grantRuntimePermissions: Boolean = false,
    val bypassLowTargetSdkBlock: Boolean = false,
)

/** A single validated expansion file kept inside the installer's private source archive. */
data class AdbObb(
    val archive: File,
    val entryName: String,
    val fileName: String,
    val size: Long,
    val crc: Long = -1L,
)
