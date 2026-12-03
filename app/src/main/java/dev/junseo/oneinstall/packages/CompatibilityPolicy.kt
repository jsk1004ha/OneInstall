package dev.junseo.oneinstall.packages

import java.util.Locale

/** Pure preflight rules; Android remains the authority for installation and runtime behavior. */
internal object CompatibilityPolicy {
    private const val SAFETY_BYTES = 64L * 1024 * 1024

    fun minimumSdk(required: Int, device: Int, codename: String? = null): CompatibilityCheck = when {
        codename != null -> CompatibilityCheck("android", "Android 버전", CheckStatus.UNKNOWN,
            "개발 중인 Android 버전($codename)을 요구해요. 이 기기에서 설치 가능한지는 Android가 확인해요.")
        required > device -> CompatibilityCheck("android", "Android 버전", CheckStatus.BLOCKED,
            "${androidVersion(required)} 이상이 필요해요. 현재 기기는 ${androidVersion(device)}예요.")
        required <= 0 -> CompatibilityCheck("android", "Android 버전", CheckStatus.UNKNOWN,
            "앱이 요구하는 최소 Android 버전을 확인하지 못했어요.")
        else -> CompatibilityCheck("android", "Android 버전", CheckStatus.PASS,
            "${androidVersion(required)} 이상을 요구하며 현재 ${androidVersion(device)}에서 이 조건을 충족해요.")
    }

    fun targetSdk(target: Int, device: Int, codename: String? = null): CompatibilityCheck {
        // This install floor differs from Build.VERSION.MIN_SUPPORTED_TARGET_SDK_INT.
        val floor = when (device) { 34 -> 23; 35, 36 -> 24; else -> null }
        return when {
            codename != null || target <= 0 -> CompatibilityCheck("target_sdk", "구형 앱 설치 제한", CheckStatus.UNKNOWN,
                "앱의 대상 Android 버전을 숫자로 확인하지 못했어요.")
            device > 36 -> CompatibilityCheck("target_sdk", "구형 앱 설치 제한", CheckStatus.UNKNOWN,
                "이 Android 버전의 설치 정책은 설치 단계에서 확인해요.")
            floor != null && target < floor -> CompatibilityCheck("target_sdk", "구형 앱 설치 제한", CheckStatus.WARNING,
                "오래된 Android용 앱이라 일반 설치가 제한될 수 있어요. 개발자용 고급 옵션에서 구형 앱 설치 지원을 선택할 수 있어요.")
            else -> CompatibilityCheck("target_sdk", "구형 앱 설치 제한", CheckStatus.PASS,
                "이 Android 버전에서 알려진 구형 앱 대상 버전 제한에 해당하지 않아요.")
        }
    }

    fun features(
        declarations: List<ManifestFeature>,
        deviceGlEsVersion: Int?,
        hasFeature: (String, Int) -> Boolean?,
    ): CompatibilityCheck {
        val required = declarations.filter { it.required }
        if (required.isEmpty()) return CompatibilityCheck("features", "기기 기능", CheckStatus.PASS,
            "앱이 별도로 선언한 필수 기기 기능이 없어요.")
        val missing = arrayListOf<String>()
        val unknown = arrayListOf<String>()
        required.filter { it.name != null }.groupBy { it.name!! }.forEach { (name, versions) ->
            val version = versions.maxOf { it.version }
            val label = featureLabel(name) + if (version > 0) " (버전 $version 이상)" else ""
            when (hasFeature(name, version)) {
                true -> Unit
                false -> missing += label
                null -> unknown += label
            }
        }
        val glEs = required.filter { it.name == null && it.glEsVersion != 0 }
            .maxOfOrNull { it.glEsVersion.toLong() and 0xffffffffL }
        if (glEs != null) {
            val label = "OpenGL ES ${glEs shr 16}.${glEs and 0xffff}"
            when {
                deviceGlEsVersion == null || deviceGlEsVersion <= 0 -> unknown += label
                (deviceGlEsVersion.toLong() and 0xffffffffL) < glEs -> missing += label
            }
        }
        return when {
            missing.isNotEmpty() -> CompatibilityCheck("features", "기기 기능", CheckStatus.WARNING,
                "앱이 요구하는 ${summarize(missing)} 기능이 기기에 없어요. 설치되더라도 일부 기능이 작동하지 않을 수 있어요." +
                    if (unknown.isNotEmpty()) " ${unknown.size}개 기능은 확인하지 못했어요." else "")
            unknown.isNotEmpty() -> CompatibilityCheck("features", "기기 기능", CheckStatus.UNKNOWN,
                "${summarize(unknown)} 지원 여부를 확인하지 못했어요.")
            else -> CompatibilityCheck("features", "기기 기능", CheckStatus.PASS,
                "앱이 선언한 필수 기기 기능을 지원해요.")
        }
    }

    fun abi(nativeAbiSets: List<Set<String>>, supported: List<String>): CompatibilityCheck {
        val constrained = nativeAbiSets.filter { it.isNotEmpty() }
        if (constrained.isEmpty()) return CompatibilityCheck("abi", "기기 종류", CheckStatus.PASS,
            "선택한 APK에 CPU 종류를 제한하는 네이티브 라이브러리가 없어요.")
        val matching = supported.firstOrNull { abi -> constrained.all { abi in it } }
        return if (matching != null) CompatibilityCheck("abi", "기기 종류", CheckStatus.PASS,
            "기기가 지원하는 $matching 파일을 선택했어요.")
        else CompatibilityCheck("abi", "기기 종류", CheckStatus.BLOCKED,
            "선택한 파일들을 함께 실행할 수 있는 CPU 종류가 없어요. 이 기기용 배포본을 받아 주세요.")
    }

    fun installedVersion(incoming: Long, installed: Long?): CompatibilityCheck = when {
        installed == null -> CompatibilityCheck("installed_version", "기존 앱 버전", CheckStatus.UNKNOWN,
            "기존 앱이 없거나 Android가 앱 정보 조회를 제한했어요. 업데이트 여부는 설치 단계에서 확인해요.")
        incoming < installed -> CompatibilityCheck("installed_version", "기존 앱 버전", CheckStatus.WARNING,
            "설치된 앱보다 이전 버전이에요. Android가 업데이트를 거부할 수 있어요.")
        incoming == installed -> CompatibilityCheck("installed_version", "기존 앱 버전", CheckStatus.PASS,
            "설치된 앱과 같은 버전이에요. 다시 설치할 수 있는지는 Android가 최종 확인해요.")
        else -> CompatibilityCheck("installed_version", "기존 앱 버전", CheckStatus.PASS,
            "현재 설치된 앱보다 새 버전이에요.")
    }

    fun updateSignatures(
        incoming: Set<String>,
        installed: Set<String>?,
        incomingHistory: Set<String> = emptySet(),
    ): CompatibilityCheck = when {
        installed.isNullOrEmpty() || incoming.isEmpty() -> CompatibilityCheck("update_signature", "기존 앱과 서명 비교", CheckStatus.UNKNOWN,
            "기존 앱의 서명을 비교하지 못했어요. Android가 설치할 때 확인해요.")
        incoming == installed -> CompatibilityCheck("update_signature", "기존 앱과 서명 비교", CheckStatus.PASS,
            "현재 설치된 앱과 서명 인증서가 같아요.")
        installed.size == 1 && incoming.size == 1 && installed.first() in incomingHistory ->
            CompatibilityCheck("update_signature", "기존 앱과 서명 비교", CheckStatus.WARNING,
                "서명 인증서가 변경되었고 이전 인증서 이력이 있어요. Android가 이 변경을 허용하는지 최종 확인해요.")
        else -> CompatibilityCheck("update_signature", "기존 앱과 서명 비교", CheckStatus.WARNING,
            "기존 앱과 서명이 달라 업데이트가 거부될 수 있어요. 앱을 지우면 데이터도 사라질 수 있으므로 먼저 확인해 주세요.")
    }

    /** Remaining disk estimate AFTER import: session + installed APK + native extraction + OBB + margin.
     * The already-created source and selected APK cache are intentionally not counted again.
     * Runtime data and ART output cannot be predicted exactly from an APK, so this is not a guarantee.
     */
    fun estimateInstallBytes(apkBytes: Long, obbBytes: Long, nativeBytes: Long = 0): Long =
        saturatingSum(apkBytes, apkBytes, obbBytes, nativeBytes, maxOf(SAFETY_BYTES, apkBytes.coerceAtLeast(0) / 4))

    fun storage(estimated: Long, available: Long): CompatibilityCheck = when {
        available < 0 -> CompatibilityCheck("storage", "저장 공간", CheckStatus.UNKNOWN,
            "남은 저장 공간을 확인하지 못했어요. 설치 단계에서 다시 확인해요.")
        available < estimated -> CompatibilityCheck("storage", "저장 공간", CheckStatus.WARNING,
            "설치 중 추가로 약 ${bytes(estimated)}가 필요할 것으로 예상하지만 현재 ${bytes(available)}가 남아 있어요. 공간을 더 확보해 주세요.")
        else -> CompatibilityCheck("storage", "저장 공간", CheckStatus.PASS,
            "추가 필요 공간은 약 ${bytes(estimated)}, 남은 공간은 ${bytes(available)}예요. 예상치이며 앱 데이터와 시스템 처리에 따라 더 필요할 수 있어요.")
    }

    fun saturatingSum(vararg values: Long): Long {
        var total = 0L
        for (value in values) {
            if (value < 0 || Long.MAX_VALUE - total < value) return Long.MAX_VALUE
            total += value
        }
        return total
    }

    private fun summarize(values: List<String>): String = values.take(4).joinToString(", ") +
        if (values.size > 4) " 외 ${values.size - 4}개" else ""

    private fun featureLabel(name: String): String = when (name) {
        "android.hardware.camera", "android.hardware.camera.any" -> "카메라"
        "android.hardware.camera.front" -> "전면 카메라"
        "android.hardware.camera.autofocus" -> "카메라 자동 초점"
        "android.hardware.telephony" -> "전화 통신"
        "android.hardware.location.gps" -> "GPS"
        "android.hardware.bluetooth", "android.hardware.bluetooth_le" -> "블루투스"
        "android.hardware.nfc" -> "NFC"
        "android.hardware.microphone" -> "마이크"
        "android.hardware.sensor.accelerometer" -> "가속도 센서"
        "android.hardware.sensor.gyroscope" -> "자이로 센서"
        "android.hardware.fingerprint" -> "지문 인식"
        "android.hardware.touchscreen" -> "터치스크린"
        "android.hardware.usb.host" -> "USB 호스트"
        "android.software.leanback" -> "TV 인터페이스"
        else -> name
    }

    private fun androidVersion(api: Int): String = when (api) {
        1, 2 -> "Android 1"
        3 -> "Android 1.5"
        4 -> "Android 1.6"
        in 5..6 -> "Android 2.0"
        7 -> "Android 2.1"
        8 -> "Android 2.2"
        in 9..10 -> "Android 2.3"
        in 11..13 -> "Android 3"
        in 14..15 -> "Android 4.0"
        16 -> "Android 4.1"
        17 -> "Android 4.2"
        18 -> "Android 4.3"
        in 19..20 -> "Android 4.4"
        21 -> "Android 5.0"
        22 -> "Android 5.1"
        23 -> "Android 6"
        24 -> "Android 7.0"
        25 -> "Android 7.1"
        26 -> "Android 8.0"
        27 -> "Android 8.1"
        28 -> "Android 9"
        29 -> "Android 10"
        30 -> "Android 11"
        31 -> "Android 12"
        32 -> "Android 12L"
        33 -> "Android 13"
        34 -> "Android 14"
        35 -> "Android 15"
        36 -> "Android 16"
        else -> "Android API $api"
    }

    private fun bytes(value: Long): String = when {
        value >= 1024L * 1024 * 1024 -> String.format(Locale.KOREA, "%.1f GiB", value.toDouble() / (1024L * 1024 * 1024))
        value >= 1024 * 1024 -> String.format(Locale.KOREA, "%.1f MiB", value.toDouble() / (1024 * 1024))
        value >= 1024 -> String.format(Locale.KOREA, "%.1f KiB", value.toDouble() / 1024)
        else -> "$value B"
    }
}
