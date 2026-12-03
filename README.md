# OneInstall

**파일을 고르고 설치하면, 필요한 설치 방식을 앱이 선택합니다.** APK와 분할 APK 묶음, 추가 데이터가 포함된 XAPK를 설치하는 Android 앱입니다. 일반 사용자의 설치 화면은 간단하게 유지하고, 개발자용 옵션은 설정에서 고급 모드를 켰을 때만 표시합니다.

- 버전: **0.2.1** (`versionCode 3`)
- 지원: **Android 11 이상**, 대상 SDK 36
- 패키지명: `dev.junseo.oneinstall`
- 화면: **설치 · 연결 · 기록**, 시스템 밝은/어두운 테마, 휴대전화와 태블릿 배치
- 사용 시 Shizuku, 별도의 ADB 터미널, PC, 루트 권한이 필요하지 않습니다.

## 다운로드

**[OneInstall-0.2.1.apk 다운로드](https://github.com/jsk1004ha/OneInstall/raw/refs/heads/release/v0.2.1/releases/OneInstall-0.2.1.apk)** — 약 10.7 MB, 서명된 일반 배포용 APK입니다. 기존 OneInstall 릴리스와 같은 인증서를 사용합니다. 설치할 때는 이 파일 하나를 받으면 됩니다.

배포 파일의 SHA-256은 `53ec9d36e72663e2eca224426cb8bfacdede06cdf1aeb534eeb75851f21b1cba`입니다. APK는 별도 `release/v0.2.1` 보관 브랜치에 있습니다. Actions의 기기 검증용 APK에는 임시 테스트 인증서를 사용하므로, 일반 설치에는 위의 배포 파일을 사용하세요.

변경 내용은 [v0.2.1 릴리스 노트](docs/v0.2.1-release-notes.md), 실제 빌드·테스트 결과는 [v0.2.1 검증 기록](docs/v0.2.1-validation.md)을 참고하세요. 이전 버전의 기록은 [v0.2.0 검증 기록](docs/VALIDATION.md)에 보존합니다.

## 일상적인 설치

1. **파일 선택하기**에서 APK·APKS·APKM·XAPK 파일을 고릅니다. 파일 관리자에서 열기나 공유로 전달할 수도 있습니다.
2. 앱 이름, 버전, 용량과 **설치 전 분석** 요약을 확인합니다. 요약을 누르면 호환성, 선택·제외한 분할 파일, 용량과 파일 처리 내역을 볼 수 있습니다. **설치하기**를 누릅니다.
3. Android 설치 화면이 나타나면 확인합니다. 처음 시스템 설치를 사용할 때는 **알 수 없는 앱 설치 → 이 출처 허용**에서 OneInstall을 허용해야 합니다.

기본값은 **자동 선택(AUTO)**입니다. 일반 APK와 추가 데이터 없는 묶음은 무선 ADB가 이미 연결돼 있으면 그 연결을 사용하고, 연결이 준비돼 있지 않으면 Android 시스템 설치를 선택합니다. 일반 APK 설치를 위해 먼저 개발자 옵션을 켜거나 ADB를 등록할 필요는 없습니다.

OBB 추가 데이터가 있는 XAPK는 ADB 연결이 필요합니다. 아직 등록하지 않았다면 **연결하고 설치하기** 버튼에서 연결 안내로 이동합니다. 등록을 마친 뒤 설치 화면으로 돌아와 설치합니다. 연결 이력이 있다는 사실과 현재 연결돼 있다는 상태는 구분해서 표시합니다.

### 기본으로 동작하는 편의 기능

- 기기의 ABI, 화면 밀도, 언어에 맞는 분할 APK를 자동 선택하고 선택·제외 이유를 표시합니다. 기본 앱과 기능 분할은 공통 ABI 하나를 사용합니다.
- 선택 전에 묶음의 메타데이터를 분석하고 **선택된 APK만 추출**합니다. 설치하지 않는 파일은 별도 캐시로 풀지 않습니다.
- 최소 Android 버전, 기기 종류, 필수 분할, 서명, 선언된 필수 기기 기능, 기존 앱 버전·서명, 저장 공간의 검사 결과를 기본 화면에서 확인합니다.
- 설치할 APK의 정보와 서명을 확인하고, 문제가 있으면 설치 전에 이유를 표시합니다.
- 파일을 한 번에 최대 20개 선택해 차례로 설치할 수 있습니다. 순서를 바꾸거나 개별 항목을 제거할 수 있습니다.
- 같은 패키지를 다시 선택하면 준비 목록의 이전 파일을 새 파일로 교체합니다.
- 여러 앱 중 하나가 실패해도 다음 앱을 계속 설치합니다. 설정에서 끌 수 있습니다.
- 설치 완료 후 앱이 만든 임시 복사본을 정리합니다. 설정에서 끌 수 있으며, 원래 선택한 파일은 삭제하지 않습니다.
- XAPK의 추가 데이터 설치가 남으면 **데이터 대기** 상태와 재시도 버튼을 표시합니다.

앱 상세 정보에서 요청 권한을 펼쳐 볼 수 있습니다. API 번호, 서명 인증서 지문과 같은 개발 정보는 고급 모드에서 표시합니다. APK 서명 검증은 파일의 무결성과 서명 일치를 확인하는 절차이며, 앱의 동작 자체가 안전하다는 판정은 아닙니다.

## 설정과 고급 모드

**고급 모드는 기본으로 꺼져 있습니다.** 임시 파일 정리, 설치 순서 변경, 실패 후 다음 앱 설치, 연결 관리 같은 일반 편의 기능은 고급 모드 없이 사용할 수 있습니다.

설정에서 **고급 모드**를 켜면 다음 항목이 나타납니다.

| 고급 기능 | 실제 동작과 범위 |
| --- | --- |
| 설치 방식 선택 | 자동 선택, 일반 설치, ADB 설치를 선택합니다. OBB 또는 아래의 ADB 전용 옵션이 필요하면 ADB를 사용합니다. |
| 요청한 런타임 권한 모두 허용 | ADB 설치에 `-g`를 적용합니다. 앱이 선언한 권한 중 Android가 설치 시 부여할 수 있는 런타임 권한이 대상이며, 기본값은 꺼짐입니다. |
| 오래된 Android용 앱 설치 허용 | Android 14 이상에서 ADB의 `--bypass-low-target-sdk-block`을 적용합니다. 낮은 대상 SDK에 대한 설치 차단 예외이며, 기본값은 꺼짐입니다. |
| 오류·작업 로그 보기 | OneInstall 자체의 설치·연결·오류 기록을 보고 복사하거나 텍스트 파일로 저장하고, 지울 수 있습니다. |

**접근성, 알림 접근, 다른 앱 위에 표시 같은 특별 권한은 런타임 권한 일괄 허용에 포함되지 않습니다.** 해당 기능의 Android 설정에서 사용자가 직접 허용해야 합니다. 서명 권한, 시스템 전용 권한 등도 `-g`로 임의 부여하지 않습니다.

고급 모드를 끄면 설치 방식은 **자동 선택**으로 돌아가고, 런타임 권한 허용과 오래된 앱 설치 옵션도 꺼집니다. 화면에서만 숨기는 것이 아니라 저장된 설정과 설치 실행 정책에도 적용합니다.

진단 로그는 기기에 보관한 **OneInstall 자체 기록**입니다. 다른 앱이나 시스템 전체의 `logcat`을 읽지 않습니다. 로그에 포함될 수 있는 파일 URI·일반적인 로컬 경로·인증 관련 문자열은 저장 전에 제거하거나 가리며, 기록량에 상한을 둡니다. 내보내는 보고서에는 앱 버전, Android API, 기기 제조사·모델과 ABI가 포함됩니다. 자동 업로드는 없으며, 복사하거나 저장할 때는 내용을 확인할 수 있습니다.

앱 추출과 테스트 전용 APK 설치 허용(`-t`) 기능은 이 버전에 포함하지 않습니다.

## XAPK와 지원 파일

| 형식·구성 | 지원 범위 |
| --- | --- |
| 단일 `.apk` | 앱 정보·서명 확인 후 설치 |
| `.apks`, `.apkm` | 기본 APK와 호환되는 분할 APK가 들어 있는 일반 ZIP 묶음 |
| APK만 포함한 `.xapk` | 기본 APK와 분할 APK를 선택해 설치 |
| APK와 OBB가 포함된 `.xapk` | ADB로 APK를 설치한 뒤 해당 앱의 OBB 추가 데이터 배치 |
| 여러 기기용 APK 변형이 섞인 묶음 | 기본 APK나 변형을 명확히 선택할 수 없으면 중단. 해당 기기용 묶음이나 단일 APK 필요 |
| `Android/data`에 별도 파일을 넣는 묶음 | 지원하지 않음 |

확장자만으로 파일을 신뢰하지 않고 실제 ZIP/APK 구조를 확인합니다. 설치할 APK의 패키지명·버전·서명이 일치해야 하며, 필요한 분할이 빠지거나 구성이 모호하면 안내합니다. 알려진 ABI·화면 밀도·언어 분할을 선택하고, 알 수 없는 구성이나 기능 분할은 임의로 버리지 않습니다. `manifest.json`이 있으면 실제 APK 및 추가 데이터 목록과 대조합니다.

### OBB 처리 범위

지원하는 추가 데이터는 선택한 앱에 속하는 `main.<번호>.<패키지명>.obb`, `patch.<번호>.<패키지명>.obb`로, 종류별 하나씩 최대 두 개입니다. 묶음 루트 또는 `Android/obb/<패키지명>/`의 파일을 확인해 해당 Android 사용자의 같은 앱 폴더에 배치합니다. 다른 앱을 가리키는 경로, 중복 파일, 잘못된 경로는 거부합니다.

ADB는 APK 설치 전에 OBB 대상 폴더의 접근 가능 여부와 여유 공간을 확인합니다. APK 설치가 끝난 뒤에도 다시 확인하므로 기기 정책이나 저장 공간 변화에 따라 추가 데이터 단계가 실패할 수 있습니다.

OBB는 보관한 XAPK에서 읽어 목적지의 임시 파일로 전송합니다. 원본의 크기·CRC와 전송한 파일의 크기·SHA-256을 확인한 뒤 **개별 파일 단위로 교체**합니다. 검증이 끝나기 전에는 해당 기존 파일을 교체하지 않습니다. APK와 모든 OBB를 한 번에 되돌릴 수 있는 하나의 트랜잭션은 아니므로, 뒤의 파일이 실패해도 앞서 완료한 APK와 OBB는 남을 수 있습니다.

APK 설치 후 OBB만 실패하거나 취소되면 **앱은 설치됐고 추가 데이터가 남았어요**라고 표시합니다. **추가 데이터 다시 설치**는 APK를 재설치하지 않고 OBB 단계를 다시 수행합니다. 완료한 파일은 기록된 SHA-256과 기기 파일의 크기·SHA-256을 다시 대조하고 일치할 때 재전송을 생략합니다. 누락되거나 바뀐 파일과 중단된 파일은 처음부터 다시 전송합니다. 끊긴 바이트 위치부터 이어받는 기능은 없습니다.

데이터 대기 상태와 원본 캐시가 남아 있으면 앱을 다시 열어 재시도할 수 있습니다. 재시도 전에 설치된 앱의 패키지·버전을 확인하며, Android에서 조회 가능한 경우 서명도 대조합니다. 사용자가 임시 파일을 비우거나 Android가 앱 캐시를 제거해 원본이 사라지면 파일을 다시 선택해야 합니다.

### 파일 한도

| 항목 | 상한 |
| --- | --- |
| 선택한 입력 파일 하나 | 16 GiB |
| 단일 APK 하나 | 2 GiB |
| 묶음 안의 APK 합계 | 8 GiB |
| OBB 하나 | 4 GiB |
| 묶음 안의 APK·OBB 합계 | 16 GiB |
| 묶음당 APK 수 | 128개 |
| 묶음당 전체 ZIP 항목 수 | 2,048개 |

위 값은 입력 제한이며 설치 가능 용량을 보장하지 않습니다. 원본 캐시, 펼친 APK, Android 설치 공간, 기존 OBB를 교체하기 위한 임시 공간이 필요합니다. 비정상적인 압축률이나 ZIP 구조, 실제 데이터 크기 불일치도 검사합니다.

## ADB를 처음 연결할 때

Android 11 이상의 **무선 디버깅**을 사용합니다. 처음에는 사용자가 개발자 옵션과 무선 디버깅을 켜고 기기를 등록해야 합니다.

1. 기기를 Wi-Fi에 연결합니다.
2. Android 설정에서 **빌드 번호**를 7회 눌러 개발자 옵션을 켭니다. 제조사에 따라 메뉴 위치가 다르며 잠금 해제가 필요할 수 있습니다.
3. OneInstall의 **연결** 화면에서 개발자 옵션을 열고 **무선 디버깅**을 켭니다. 현재 네트워크 허용 확인창이 나타나면 확인합니다.
4. OneInstall에서 **알림으로 코드 입력**을 누릅니다. Android 13 이상에서는 알림 권한을 허용해야 알림 입력을 사용할 수 있습니다.
5. Android의 **무선 디버깅 → 페어링 코드로 기기 페어링**을 엽니다.
6. **페어링 창을 닫지 않은 채** 알림창을 내려 OneInstall의 **코드 입력**에 6자리 숫자를 입력합니다. 앱이 현재 기기의 페어링 서비스를 찾아 등록합니다.
7. 연결을 확인하고 OneInstall의 설치 화면으로 돌아가 설치합니다.

페어링 창을 닫으면 코드나 포트가 더 이상 유효하지 않을 수 있습니다. 알림 입력이 어렵다면 설정과 OneInstall을 분할 화면으로 함께 열고 **코드 직접 입력**을 이용할 수 있습니다. 자동 탐색이 어려운 기기에서는 포트를 직접 입력합니다.

| 값 | 확인 위치 | 입력 위치 |
| --- | --- | --- |
| 6자리 페어링 코드 | **페어링 코드로 기기 페어링** 창 | **6자리 페어링 코드** |
| 페어링 포트 | 같은 페어링 창의 `IP 주소:포트` 중 마지막 숫자 | **페어링 포트** |
| 연결 포트 | **무선 디버깅 첫 화면**의 `IP 주소:포트` 중 마지막 숫자 | **연결 포트** |

**페어링 포트와 연결 포트는 다릅니다.** IP 주소는 직접 입력하지 않으며 ADB 연결은 현재 기기 내부로 제한합니다.

등록 후 ADB가 필요한 작업에서는 저장된 인증 정보와 마지막 연결 포트를 재사용합니다. 포트가 달라지면 다시 탐색합니다. 연속 작업에는 같은 연결을 사용하고 **30초 동안 사용하지 않으면 연결을 닫습니다.** 이때 등록 정보까지 삭제되는 것은 아닙니다. 일반 APK는 활성 연결이 없으면 자동으로 시스템 설치를 선택합니다.

기기 재시작이나 Wi-Fi 변경 등으로 무선 디버깅이 꺼졌다면 다시 켜야 합니다. Android에서 등록을 삭제했다면 새 코드로 다시 등록합니다. OneInstall이 개발자 옵션이나 무선 디버깅을 자동으로 켜지는 않습니다.

## 기록·파일·연결 정보 관리

- 설치 기록은 최근 100개를 기기에 보관하며 완료·실패·데이터 대기 상태를 구분합니다. 기록 지우기는 설치된 앱을 삭제하지 않습니다.
- 기본 자동 정리는 성공한 설치의 임시 파일을 지웁니다. 추가 데이터 재시도가 남은 파일은 보관하며, 설정의 **임시 파일 정리**는 준비 목록과 재시도 원본도 지우므로 다시 선택해야 합니다.
- 앱 시작 시 24시간이 지난 임시 폴더를 정리하되, 복구할 추가 데이터 작업의 원본은 제외합니다. 자동 정리 설정을 꺼도 캐시가 영구 보관되는 것은 아닙니다.
- 개인 키는 Android Keystore 키로 암호화해 앱 내부에 저장하고 6자리 페어링 코드는 저장하지 않습니다. **연결 정보 지우기**는 앱에 저장된 인증 정보를 지웁니다. Android에 남은 등록은 무선 디버깅의 페어링 기기 목록에서 삭제할 수 있습니다.

OneInstall은 Play Protect나 기기 관리 정책을 자동으로 해제하지 않습니다. 오래된 앱 옵션도 서명 불일치, 지원하지 않는 ABI, 높은 최소 Android 버전 등의 문제를 해결하지 않습니다. 설치가 거부되면 표시된 사유를 확인해야 합니다. 증분 설치, 델타 업데이트, 앱 추출은 지원하지 않습니다.

## 구현상 성능 개선

v0.2.1은 선택 전 분석과 선택 추출을 적용하고 반복 I/O와 불필요한 화면 갱신을 줄이도록 구현했습니다. 다음은 코드에서 확인할 수 있는 동작이며, 설치 속도나 메모리 개선을 측정한 벤치마크 수치는 없습니다.

- 탐색 가능한 로컬 문서의 APK 묶음은 가져오는 동안 원본을 직접 읽습니다. 파이프·클라우드 등 탐색할 수 없는 입력은 캐시 복사로 전환합니다. 단일 APK는 설치를 위해, OBB 포함 묶음은 복구를 위해 앱 소유 복사본을 보관합니다.
- 압축하지 않고 저장한 APK는 범위 읽기로 메타데이터를 조사합니다. 압축된 APK는 제한된 메모리로 훑은 뒤 선택된 파일만 디스크에 풉니다. 압축 구조에 따라 전체 읽기 자체는 필요할 수 있습니다.
- 기기에 맞는 APK를 고른 뒤 **실제 설치할 APK만 전체 서명 검증**합니다. 선택에서 제외된 ABI·언어 변형의 전체 서명 검증을 반복하지 않습니다.
- 크기에 따라 **64·256·512 KiB의 제한된 버퍼**로 나누어 복사·전송합니다. ADB APK 전송은 설치 세션으로 직접 쓰므로 `/data/local/tmp`에 APK 전체를 한 번 더 복사하지 않습니다.
- OBB는 보관한 XAPK에서 읽어 전송하므로 앱 캐시에 OBB 전체를 별도로 풀어 두지 않습니다. 원본 묶음 캐시와 목적지 임시 파일은 필요합니다.
- 연속 설치에 인증된 ADB 연결을 재사용하고, 유휴 상태에서는 닫습니다.
- 진행률 전달 빈도를 제한하고, 준비한 패키지의 화면 정보와 아이콘을 재사용합니다. 설치 기록과 진단 로그는 필요한 항목을 그리는 `LazyColumn`으로 표시합니다.
- 파일 읽기·검증·정리 등 무거운 작업을 메인 UI 스레드 밖에서 수행하며, 가져오기와 설치의 중복 실행을 막습니다.

관련 구현은 [PackageImporter](app/src/main/java/dev/junseo/oneinstall/packages/PackageImporter.kt), [LocalAdbEngine](app/src/main/java/dev/junseo/oneinstall/adb/LocalAdbEngine.kt), [InstallController](app/src/main/java/dev/junseo/oneinstall/InstallController.kt)에 있습니다.

## 화면 구성

토스 공개 디자인 시스템의 글자 위계, 주요 행동 버튼과 보조 행동의 구분, 여백 중심 구성을 참고했습니다. OneInstall의 보라색 `#6D4AFF`를 사용한 Kotlin·Jetpack Compose UI이며 토스 앱이나 공식 TDS Android SDK를 포함하지 않습니다.

**설치**는 파일 선택과 설치, **연결**은 필요한 기기 등록과 재연결, **기록**은 결과 확인에 집중합니다. 설정 안에 개발자 기능을 모아 일반 설치 화면의 선택지를 줄였습니다. 회원가입, 광고, 원격 분석, GitHub 관리 기능은 없습니다.

## 소스에서 빌드하기

JDK 17 이상, Android SDK Platform 36, Build Tools 36.0.0을 준비합니다. Gradle 8.13 래퍼가 포함돼 있으며 처음 빌드할 때 의존성 다운로드를 위한 인터넷 연결이 필요합니다.

Android Studio에서 이 폴더를 열어 SDK 위치를 지정하거나 환경에 맞는 `local.properties`를 만듭니다.

```properties
sdk.dir=/your/path/to/Android/Sdk
```

디버그 APK:

```bash
./gradlew :app:assembleDebug
```

결과는 `app/build/outputs/apk/debug/app-debug.apk`입니다. Windows에서는 `gradlew.bat :app:assembleDebug`를 사용합니다.

### 릴리스 서명

자신의 서명 키와 프로젝트 루트의 `signing.properties`를 준비합니다.

```properties
storeFile=keystore/oneinstall-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=oneinstall
keyPassword=YOUR_KEY_PASSWORD
```

새 키가 필요하다면 `keystore` 폴더를 만든 뒤 다음 명령을 사용합니다. 암호는 명령이 요청할 때 입력합니다.

```bash
keytool -genkeypair -keystore keystore/oneinstall-release.jks -alias oneinstall -keyalg RSA -keysize 3072 -validity 10000
./gradlew :app:assembleRelease
```

APK는 `app/build/outputs/apk/release/`에 생성됩니다. 기존 배포본을 그대로 업데이트하려면 **같은 서명 키**와 더 높은 `versionCode`가 필요합니다. 키·암호·개인 `signing.properties`를 공개 저장소에 포함하지 않습니다.

## 검증과 구조

현재 버전의 빌드·단위 테스트·Android 계측·서명·정렬 검증 결과와 한계는 [v0.2.1 검증 기록](docs/v0.2.1-validation.md)에 기록합니다. 실제 기기에서의 무선 ADB·OBB 처리량은 별도로 확인해야 합니다.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:connectedDebugAndroidTest
```

계측 테스트에는 Android 기기나 에뮬레이터가 필요합니다. 일부 ADB 통합 검증은 무선 디버깅 및 인증된 ADB 서비스가 준비된 별도의 환경이 필요합니다. 테스트를 빌드하거나 UI 콜백을 확인한 것과 제조사별 무선 등록·OBB 실설치를 확인한 것은 구분합니다.

현재 변경 구조는 [v0.2.1 구조](docs/v0.2.1-architecture.md), 기존 기반 구조는 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), ADB 의존성과 수정 내역은 [docs/adb-notes.md](docs/adb-notes.md)에 정리합니다.

## 참고 자료와 크레딧

- [Toss Design System: Colors](https://tossmini-docs.toss.im/tds-mobile/foundation/colors/), [Typography](https://tossmini-docs.toss.im/tds-mobile/foundation/typography/), [Button](https://tossmini-docs.toss.im/tds-mobile/components/button/)
- [Android: 무선 디버깅](https://developer.android.com/tools/adb#connect-to-a-device-over-wi-fi), [PackageInstaller.Session](https://developer.android.com/reference/android/content/pm/PackageInstaller.Session), [Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider)
- [LibADB Android](https://github.com/MuntashirAkon/libadb-android), [SPAKE2 Android](https://github.com/MuntashirAkon/spake2-java), [Conscrypt](https://github.com/google/conscrypt), [Bouncy Castle](https://www.bouncycastle.org/)
- [Android apksig](https://android.googlesource.com/platform/tools/apksig/), [AOSP 바이너리 리소스 형식](https://android.googlesource.com/platform/frameworks/base/+/master/libs/androidfw/include/androidfw/ResourceTypes.h)

의존성 고지는 [NOTICE.txt](app/src/main/assets/NOTICE.txt), 라이선스 원문은 [docs/licenses](docs/licenses)와 앱의 오픈소스 라이선스 화면에서 확인할 수 있습니다. 저장소에 포함된 의존성 라이선스와 원본·수정 내역을 배포 시 함께 유지하세요.
