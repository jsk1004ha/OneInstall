# OneInstall v0.2.0 검증 기록

검증 날짜: **2026-12-03 (한국 시간)**

## 배포 파일

`OneInstall-0.2.0.apk`는 코드·리소스 축소를 적용한 서명된 release APK입니다. `versionCode`는 2이며 Android 11(API 30) 이상, 대상 SDK 36입니다.

- 크기: **10,596,333 bytes**
- SHA-256: `33643c18f1605aa206d4edd13b00ab7b5258b5ca94b169477bab230363e00bf1`
- 서명 인증서 SHA-256: `1955da5c647beb2acd686e1c9c57619e8f8429cfb435627b547ac7153620467f`
- v0.1.0-alpha와 인증서가 같고 버전 코드가 높습니다. 기존 배포본 위에 업데이트할 수 있는 서명 조건을 충족합니다. 실제 기기에서의 기존 버전 업데이트 시험은 별도입니다.

최종 파일 정보는 [APK_VERIFICATION.json](validation/v0.2.0/APK_VERIFICATION.json), 서명 결과는 [APK_SIGNATURE.txt](validation/v0.2.0/APK_SIGNATURE.txt)에서 확인할 수 있습니다. 이전 버전 자료인 `docs/APK_VERIFICATION.json`과 `docs/test-results/`는 v0.1.0-alpha의 기록입니다.

## 완료한 검증

| 검사 | 결과 | 확인 범위 |
| --- | --- | --- |
| 최종 release·debug·Android 계측 APK 빌드 | 통과 | Kotlin/Java, R8·리소스 축소, APK 생성. [빌드 로그](validation/v0.2.0/build.txt) |
| JVM 단위 테스트 | **40개 통과, 실패·오류·건너뜀 0개** | 아래 항목별 시험 |
| Android 계측 테스트 | **12개 통과, 실패·건너뜀 0개** | Android 11 x86_64, Compose 흐름 4개 포함. [실행 결과](validation/v0.2.0/ANDROID_TESTS.txt) |
| Android Lint | **오류 0개, 경고 47개** | [텍스트 보고서](validation/v0.2.0/lint-results-debug.txt), [XML](validation/v0.2.0/lint-results-debug.xml) |
| APK 서명 | 통과 | APK Signature Scheme v2, 기존 배포 인증서와 일치 |
| ZIP 정렬 | 통과 | `zipalign -c -P 16 -v 4`. [결과](validation/v0.2.0/ZIP_ALIGNMENT.txt) |
| 네이티브 라이브러리 LOAD 정렬 | 9개 모두 통과 | arm64-v8a·armeabi-v7a·x86_64, 16 KiB 이상 |
| 최종 Manifest | 통과 | 버전/SDK 일치, release debuggable 아님. 전체 저장소·전화 상태·READ_LOGS·QUERY_ALL_PACKAGES 권한 없음 |
| 변경 파일 공백 검사 | 통과 | `git diff --check` |

16 KiB 정렬 검사는 해당 페이지 크기의 실기기 실행 시험을 대신하지 않습니다. APK 서명 검증은 전체 앱에 대한 보안 감사나 악성 동작 판정을 뜻하지 않습니다.

### 단위 테스트 40개

| 테스트 | 수 | 주요 확인 내용 |
| --- | --- | --- |
| ConsumerPolicyTest | 6 | 일반 모드 기본 경로, 숨겨진 옵션 실행 방지, API별 옵션 제한, 로그의 인증 정보·파일 경로 가리기 |
| AdbCommandPolicyTest | 8 | 현재 사용자·패키지·버전 검사, 허용한 설치 옵션, OBB 경로와 명령 입력 검증 |
| AdbObbTransferScriptTest | 3 | 실제 호스트 셸에서 정확한 길이 전송, 틀린 해시일 때 기존 파일 보존, 검증된 파일만 교체 |
| PackagePoliciesTest | 12 | ZIP 경로/실제 바이트 상한/취소, 분할 선택과 의존성, 패키지·버전·서명 혼합, 바이너리 Manifest 경계 |
| XapkPolicyTest | 9 | XAPK 메타데이터와 OBB 매칭, 선언·경로 오류, CRC, 심볼릭 링크·암호화 ZIP·ZIP64 구조 |
| AdbTransportTest | 2 | 루프백 전송에서 응답 끝까지 읽기 및 패킷별 ACK 흐름 제어 |

테스트별 XML은 [검증 자료 폴더](validation/v0.2.0/)에 있습니다. 호스트 셸 시험은 Android FUSE/SELinux, 실제 기기의 OBB 접근 권한 또는 무선 ADB 전송 성공을 검증한 결과가 아닙니다.

## Android 실행 검증

Android 11 x86_64 에뮬레이터를 소프트웨어 CPU 에뮬레이션으로 시작했습니다. 최초 시도는 시스템 초기화가 끝나기 전 PackageManagerInternal이 준비되지 않아 테스트 APK 설치가 실패했습니다. 앱 코드가 실행되기 전의 환경 오류입니다.

시스템 부팅을 확인한 뒤 디버그 앱과 계측 APK 설치가 모두 성공했고, **계측 시험 12개가 전부 통과했습니다.** [전체 출력](validation/v0.2.0/ANDROID_TESTS.txt)과 [실행 범위](validation/v0.2.0/ANDROID_RUN.json)를 보관했습니다. 이는 최종 소스의 debug 빌드 시험이며, 서명된 release APK의 실제 기기 설치·실행 시험은 아닙니다.

실행한 시험은 Compose 흐름 4개, APK·APKS·XAPK 준비 5개, Android Keystore 1개, 네이티브 페어링 암호 처리 2개입니다. 다음과 같이 구분합니다.

- `ConsumerFlowDeviceTest`: 일반 화면의 개발자 옵션 숨김, 설정에서 고급 모드 켜기·끄기, 미등록 XAPK의 연결 안내, 데이터 재시도 콜백
- `PackageImporterDeviceTest`: 실제 APK의 서명·Manifest, APKS·XAPK 준비와 OBB 스트림 검사
- `AdbKeyVaultDeviceTest`: Android Keystore를 이용한 키 저장·복원·변조 거부
- `PairingCryptoDeviceTest`: Android 네이티브 SPAKE2·AES-GCM
- `AdbIntegrationDeviceTest`: 실제 무선 디버깅 등록 정보가 제공될 때 페어링→설치→재연결. 이번 계측 요청에서는 제외했으며 통과 수에 포함하지 않음

계측 종료 후 실제 `MainActivity`를 별도로 실행한 확인에서는 `am start`가 시간 초과를 보고했고 화면에는 에뮬레이터의 **System UI 응답 없음** 대화상자가 나타났습니다. 따라서 이 마지막 앱 전체 시작 확인은 **판정 불가**로 남깁니다. Compose 테스트의 통과를 앱 전체 실행이나 제조사 기기의 사용감 검증으로 확대 해석하지 않습니다.

다음은 별도의 실기기 검증이 필요합니다: 삼성 등 제조사별 무선 디버깅·mDNS·알림 직접 답장, Android 버전별 `-g` 권한 결과, 실제 APK+OBB 설치와 중단 복구, 대용량 OBB, 기기 재부팅, 큰 글씨·태블릿 배치, v0.1.0에서의 업데이트 설치. 실행 시간·최대 메모리·전력·성공률을 측정한 성능 수치는 제시하지 않습니다.

## 남은 정적 분석 경고

47개 경고는 기존 라이브러리의 Android 버전 분기, 새 의존성 안내, 일부 KTX 대체 제안, 저장 공간 조회, 리소스와 화면 크기 조회, ADB의 사용자 지정 인증서 처리 등입니다. 오류를 가리는 lint baseline을 추가하지 않았습니다. 인증서 처리 관련 경고를 포함해 전체 내용은 위 보고서에서 확인할 수 있습니다.

## 재현 방법

JDK 17 이상, Android SDK Platform 36, Build Tools 36.0.0을 준비합니다. release 빌드에는 공개 저장소에 포함하지 않은 서명 설정이 필요합니다.

```sh
./gradlew :app:assembleRelease :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
./gradlew :app:connectedDebugAndroidTest
```

두 번째 명령은 정상적으로 초기화된 Android 기기/에뮬레이터가 필요합니다. 무선 ADB 통합 시험의 입력은 [adb-notes.md](adb-notes.md)를 따릅니다. 앱의 제품 기능에는 테스트 전용 APK 설치 허용 옵션과 앱 추출 메뉴가 없습니다. 저장소의 계측 테스트와 QA 대상은 개발 검증을 위한 코드입니다.
