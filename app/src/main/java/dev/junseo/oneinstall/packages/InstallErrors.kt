package dev.junseo.oneinstall.packages

object InstallErrors {
    fun describe(raw: String?, status: Int? = null): String {
        val text = raw.orEmpty()
        return when {
            text.contains("VERSION_DOWNGRADE", true) -> "설치된 앱보다 이전 버전이에요. 더 최신 APK를 선택해 주세요."
            text.contains("UPDATE_INCOMPATIBLE", true) || text.contains("INCONSISTENT_CERTIFICATES", true) -> "기존 앱과 서명이 달라 업데이트할 수 없어요. 같은 개발자가 서명한 APK를 선택해 주세요."
            text.contains("NO_MATCHING_ABIS", true) || text.contains("CPU_ABI_INCOMPATIBLE", true) -> "이 기기의 CPU와 맞지 않는 APK예요. 기기에 맞는 배포본을 선택해 주세요."
            text.contains("MISSING_SPLIT", true) || text.contains("MISSING_SHARED_LIBRARY", true) -> "필수 분할 APK나 시스템 라이브러리가 빠져 있어요. 전체 APK 묶음을 선택해 주세요."
            text.contains("INSUFFICIENT_STORAGE", true) || status == 6 -> "기기의 저장 공간이 부족해요. 공간을 확보한 뒤 다시 설치해 주세요."
            text.contains("USER_RESTRICTED", true) || text.contains("VERIFICATION_FAILURE", true) || status == 2 -> "기기의 보안 설정이나 관리 정책에서 설치를 차단했어요. Android에 표시된 사유를 확인해 주세요."
            text.contains("OLDER_SDK", true) -> "현재 Android 버전에서 설치할 수 없는 앱이에요."
            text.contains("DEPRECATED_SDK_VERSION", true) -> "너무 오래된 Android를 대상으로 만든 앱이에요. 개발자가 제공한 최신 버전을 선택해 주세요."
            text.contains("ALREADY_EXISTS", true) -> "이미 설치된 앱이에요. 같은 서명의 업데이트 파일인지 확인해 주세요."
            text.contains("INVALID_APK", true) || text.contains("PARSE_FAILED", true) || status == 4 -> "APK 파일이 손상됐거나 올바른 설치 파일이 아니에요. 다시 받아 주세요."
            text.contains("ABORTED", true) || status == 3 -> "설치가 취소됐어요."
            status == 5 -> "기존 앱이나 다른 설치 작업과 충돌했어요. 진행 중인 설치가 끝나면 다시 시도해 주세요."
            status == 7 -> "이 기기와 호환되지 않는 앱이에요. Android 버전과 CPU 종류를 확인해 주세요."
            text.isNotBlank() -> text.take(600)
            else -> "설치하지 못했어요. 파일과 기기의 설치 설정을 확인해 주세요."
        }
    }
}
