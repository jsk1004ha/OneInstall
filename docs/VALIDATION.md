# OneInstall 0.1.0-alpha 검증 기록

검증 날짜: 2026-11-27

## 배포 상태

Android용 네이티브 앱의 첫 알파 버전입니다. 설치·페어링·암호화·파일 처리 코드를 구현했으며 서명한 APK를 제공합니다. **실제 Android 화면 실행, 기기와의 무선 ADB 페어링, 최종 앱 설치는 이 환경에서 검증을 완료하지 못했습니다.** 이 사실과 아래의 완료한 빌드·호스트 테스트를 구분해야 합니다.

## 완료한 검사

| 검사 | 결과 | 확인 범위 |
| --- | --- | --- |
| Android release 빌드 | 통과 | Kotlin/Java 컴파일, R8 축소, 리소스 축소, release APK 생성 |
| debug 및 Android 계측 테스트 APK 빌드 | 통과 | 계측 테스트 코드를 Android용으로 컴파일 |
| 패키지 정책 JVM 테스트 | 11개 통과 | ZIP 경로, 실제 전송량 한도, 취소, 분할 선택, 서명/버전 혼합, 누락 기능, Manifest 범위, 오류 메시지 |
| ADB 전송 JVM 테스트 | 2개 통과 | 실제 루프백 테스트 피어의 종료/EOF와 패킷별 ACK 흐름 제어 |
| Android Lint | 오류 0개 | 정적 분석. 경고는 별도 보고서 참조 |
| APK 서명 | 통과 | apksigner로 Android APK Signature Scheme v2 검증 |
| APK ZIP 정렬 | 통과 | zipalign -c -P 16 -v 4 |
| 네이티브 라이브러리 정렬 | 9개 모두 통과 | 포함한 세 ABI의 ELF LOAD 정렬 0x4000 이상 |

정적 정렬 검사는 16KB 페이지 기기에서의 실제 실행 시험을 대신하지 않습니다. APK 크기·SHA-256·라이브러리 목록은 `APK_VERIFICATION.json`, 서명 인증서는 `APK_SIGNATURE.txt`에서 확인할 수 있습니다.

## 실행하지 못한 기기 시험

하드웨어 가속을 사용할 수 없는 테스트 환경에서 Android 16 에뮬레이터가 시스템 초기화 단계에 머물렀습니다. 별도 Android 11 이미지도 정상적인 부팅 및 ADB 연결 상태를 얻지 못했습니다. 앱이 실행되기 전에 발생한 환경 문제이므로 앱의 실행 성공이나 실패를 판단하는 근거가 되지 않습니다.

다음 코드는 프로젝트에 들어 있지만 **기기에서 실행하지 않았습니다**.

- `PackageImporterDeviceTest`: 실제 APK 서명/Manifest 분석, APKS 포장, 정리, OBB·가짜 APK 거부
- `AdbKeyVaultDeviceTest`: Android Keystore를 이용한 RSA 정보 암호화·복원·변조 거부
- `PairingCryptoDeviceTest`: 실제 Android 네이티브 SPAKE2와 AES-GCM 처리
- `AdbIntegrationDeviceTest`: 실제 페어링 → 연결 → APK 스트리밍 설치 → 재연결. 유효한 페어링 코드 인자가 있을 때만 실행

따라서 삼성 One UI/Android 16에서의 알림 직접 답장, mDNS 자동 발견, 큰 글씨·태블릿 레이아웃, 실제 설치 성공률·시간·배터리 사용량은 미검증입니다. 앱 크기 외에 성능 수치를 측정값으로 제시하지 않습니다.

## 정적 분석의 남은 경고

41개 경고가 남아 있습니다. 주로 포함한 원본 라이브러리의 오래된 Android 버전 분기, 새 의존성 버전 안내, ADB의 자체 서명 인증서 처리 및 제3자 라이브러리 코드에 관한 경고입니다. 오류를 숨기는 lint baseline은 사용하지 않았습니다. 이 기록은 보안 감사나 안전성 인증이 아닙니다.

## 다른 환경에서 재현

Android SDK 36, Build Tools 36.0.0, JDK 17 이상을 준비하고 프로젝트 루트에서 실행합니다.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug
./gradlew :qa-target:assembleDebug
./gradlew :app:connectedDebugAndroidTest
```

Android 계측 테스트에는 연결된 실제 기기 또는 정상 부팅한 에뮬레이터가 필요합니다. ADB 통합 시험의 추가 인자는 `adb-notes.md`에 설명했습니다. 배포용 APK를 다시 만들 때는 README의 서명 설정을 따라 같은 앱 서명 키를 사용해야 기존 설치를 업데이트할 수 있습니다.

최종 Manifest에서 저장소 전체 접근·저장소 읽기/쓰기·휴대전화 상태 권한이 없는 것을 확인했습니다. 파일 접근은 시스템 파일 선택기가 허용한 URI로 처리합니다.
