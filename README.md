# OneInstall

**파일을 고르고, 확인하고, 설치하는 단일 Android 앱입니다.** 일반 설치와 기기 내부의 무선 ADB 설치를 한 화면에서 선택할 수 있습니다. Shizuku, 별도의 ADB 터미널, PC는 필요하지 않습니다.

- 버전: **0.1.0-alpha**
- 지원: **Android 11 이상**, 대상 SDK 36
- 패키지명: `dev.junseo.oneinstall`
- 화면: **설치 · 연결 · 기록**, 시스템 밝은/어두운 테마, 휴대전화와 태블릿 배치

## 화면과 기능

토스 공개 디자인 시스템의 명확한 글자 위계, 중요한 버튼과 보조 버튼의 구분, 여백 중심의 구성 방식을 참고했습니다. 앱 고유의 보라색 `#6D4AFF`를 적용했으며, Kotlin과 Jetpack Compose로 구현한 독립적인 Android UI입니다. 토스의 앱이나 공식 TDS Android SDK를 포함한 제품은 아닙니다.

**설치**에서 APK를 선택하면 앱 이름, 버전, 용량, 분할 APK 수, 요청 권한과 서명 인증서 정보를 확인할 수 있습니다. APK 서명은 실제 무결성 검증을 거칩니다. 서명 검증 결과가 앱 내용의 안전성을 보장하는 것은 아닙니다.

**연결**에서는 최초 등록부터 재연결까지 안내합니다. 설정 화면의 6자리 코드를 알림에서 입력하고, 자동 탐색이 어려운 기기에서는 포트를 직접 입력할 수 있습니다. **기록**에는 설치 결과, 시각, 버전, 사용한 설치 방식과 오류 사유를 최근 100개까지 기기에 저장합니다.

여러 파일은 한 번에 최대 20개를 선택할 수 있습니다. 각각의 앱을 차례로 설치하며, 같은 패키지를 다시 선택하면 준비 목록의 이전 파일을 교체합니다. GitHub 연동, 개발 프로젝트 관리, 회원가입, 광고와 원격 분석 기능은 없습니다.

## 처음 사용하기

### 일반 설치

1. OneInstall에서 **파일 선택하기**를 누르고 APK 또는 지원되는 묶음 파일을 선택합니다.
2. 앱 정보를 확인한 뒤 설치 방식을 **일반 설치**로 선택합니다.
3. 처음 요청되는 경우 Android의 **알 수 없는 앱 설치 → 이 출처 허용**에서 OneInstall을 허용합니다.
4. Android가 표시하는 설치 확인 화면을 완료합니다.

일반 설치를 선택했을 때 필요한 허용입니다. ADB 등록 과정과는 별개입니다. 파일 관리자에서 APK를 열거나 공유할 때 OneInstall로 전달할 수도 있습니다.

### ADB 설치를 위한 첫 등록

Android 11 이상의 **무선 디버깅**을 사용합니다. 처음에는 사용자가 개발자 옵션과 무선 디버깅을 켜야 합니다.

1. 기기를 Wi-Fi에 연결합니다.
2. 삼성 기기에서는 **설정 → 태블릿 정보/휴대전화 정보 → 소프트웨어 정보 → 빌드 번호**를 7회 누릅니다. 필요한 경우 잠금 해제를 완료합니다. 다른 제조사는 메뉴 위치가 다를 수 있습니다.
3. OneInstall의 **연결** 화면에서 **무선 디버깅 설정**을 눌러 개발자 옵션으로 이동한 뒤 **무선 디버깅**을 켭니다. 현재 네트워크 허용 확인창이 나타나면 내용을 확인하고 진행합니다.
4. OneInstall에서 **알림으로 코드 입력**을 누릅니다. Android 13 이상에서 알림 권한을 요청하면 허용합니다.
5. 설정의 **무선 디버깅 → 페어링 코드로 기기 페어링**을 엽니다. 이 창에 6자리 코드와 페어링 포트가 표시됩니다.
6. **페어링 창을 닫지 않은 채** 알림창을 내려 OneInstall의 **코드 입력**에 6자리 숫자를 입력합니다. 앱이 이 기기의 페어링 서비스를 찾고 등록을 진행합니다.
7. 연결이 완료되면 설치 화면에서 **ADB 설치**를 선택하고 설치합니다.

코드를 입력하는 동안 설정의 페어링 창을 유지하는 것이 핵심입니다. 화면을 닫으면 코드나 포트가 더 이상 유효하지 않을 수 있습니다. 알림 입력을 사용할 수 없다면 태블릿의 분할 화면으로 설정과 OneInstall을 함께 띄우고 **코드 직접 입력**을 이용할 수 있습니다.

### 포트를 직접 입력할 때

| 값 | 어디에서 확인하나요? | 어디에 입력하나요? |
| --- | --- | --- |
| 6자리 페어링 코드 | **페어링 코드로 기기 페어링** 창 | **6자리 페어링 코드** |
| 페어링 포트 | 같은 페어링 창의 `IP 주소:포트` 중 마지막 숫자 | **페어링 포트** |
| 연결 포트 | **무선 디버깅 첫 화면**의 `IP 주소:포트` 중 마지막 숫자 | **연결 포트** |

**페어링 포트와 연결 포트는 서로 다릅니다.** IP 주소를 직접 입력하지 않으며, 앱의 ADB 연결은 현재 기기 내부로 제한됩니다.

등록 뒤에는 저장된 인증 정보와 마지막 연결 포트를 재사용합니다. 포트가 달라지면 필요한 순간에 다시 탐색합니다. 기기 재시작, Wi-Fi 변경 또는 운영체제 정책 때문에 무선 디버깅이 꺼졌다면 다시 켜야 합니다. 등록된 인증을 삭제했다면 새 코드로 다시 등록합니다.

## 지원하는 파일

| 형식 | 현재 구현 |
| --- | --- |
| 단일 `.apk` | 앱 정보·서명 확인 후 설치 |
| `.apks`, `.apkm` | 기본 APK와 호환되는 분할 APK가 들어 있는 일반 ZIP 묶음 지원 |
| `.xapk` | APK만 포함한 묶음 지원 |
| OBB가 필요한 XAPK | 추가 데이터 설치를 지원하지 않아 안내 후 중단 |
| 여러 기기용 APK 변형이 섞인 묶음 | 자동 선택이 모호하면 안내 후 중단. 해당 기기용 묶음이나 단일 APK 필요 |

묶음 안의 APK는 패키지명, 버전, 서명이 일치하는지 확인합니다. 알려진 ABI·화면 밀도·언어 분할은 기기에 맞게 선택하며, 알 수 없는 구성이나 기능 분할은 임의로 버리지 않습니다. 서로 다른 버전이나 서명이 섞인 파일, 필수 분할이 빠진 파일은 설치 준비 단계에서 오류를 표시합니다.

입력 파일 하나는 2 GiB 이하, 풀린 APK의 합계는 4 GiB 이하, 묶음당 APK는 128개까지입니다. 필요한 임시 공간과 Android 설치 공간을 확보해야 합니다.

## 연결·파일·기록 관리

- ADB는 작업할 때 연결하고, 연속 설치에는 같은 연결을 재사용합니다. **30초 동안 사용하지 않으면 연결을 닫습니다.** 앱의 연결 종료와 Android 설정의 무선 디버깅 끄기는 다른 동작입니다.
- 검사와 분할 선택을 위해 앱 전용 임시 파일을 만듭니다. 설치에 성공하거나 준비 목록에서 파일을 제거하면 해당 임시 파일을 정리합니다. 설정의 **임시 파일 비우기**로 준비 목록과 캐시를 정리할 수도 있습니다.
- ADB 전송은 캐시 파일에서 설치 세션으로 64 KiB씩 전달합니다. `/data/local/tmp`에 APK를 한 번 더 복사하지 않지만, 전체 과정이 무복사 방식인 것은 아닙니다.
- 개인 키는 Android Keystore 키로 암호화해 앱 내부에 저장하고, 6자리 코드는 저장하지 않습니다. **연결 정보 지우기**는 앱에 저장된 정보를 지웁니다. Android에 남은 등록 항목은 무선 디버깅의 페어링 기기 목록에서 삭제할 수 있습니다.
- 기록은 기기에만 저장합니다. 기록 지우기는 설치된 앱을 삭제하지 않습니다.

앱은 개발자 옵션이나 무선 디버깅을 스스로 켜지 않습니다. Play Protect와 기기 관리 정책을 자동으로 해제하지 않으며, 모든 설치 차단을 해결한다고 보장하지 않습니다. 차단될 때는 표시된 원인을 확인할 수 있습니다. 증분 설치, 델타 업데이트, 전송이 끊긴 위치부터 이어받기는 이 버전에 포함하지 않았습니다.

## 소스에서 빌드하기

Android Studio 또는 JDK 17 이상, Android SDK Platform 36과 Build Tools 36.0.0을 준비합니다. 프로젝트에는 Gradle 8.13 래퍼가 있습니다. 처음 빌드할 때 Gradle·Android 라이브러리를 받기 위한 인터넷 연결이 필요합니다.

Android Studio에서 이 폴더를 열어 SDK 위치를 지정하거나, 개인 환경에 맞는 `local.properties`를 만듭니다.

```properties
sdk.dir=/your/path/to/Android/Sdk
```

디버그 APK:

```bash
./gradlew :app:assembleDebug
```

결과는 `app/build/outputs/apk/debug/app-debug.apk`입니다. Windows에서는 `gradlew.bat :app:assembleDebug`를 사용할 수 있습니다.

### 릴리스 서명

릴리스에는 자신의 서명 키와 루트의 `signing.properties`가 필요합니다. 예시:

```properties
storeFile=keystore/oneinstall-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=oneinstall
keyPassword=YOUR_KEY_PASSWORD
```

키를 새로 만든다면 `keystore` 폴더를 만들고 다음 명령을 사용할 수 있습니다. 암호는 명령이 요청할 때 입력합니다.

```bash
keytool -genkeypair -keystore keystore/oneinstall-release.jks -alias oneinstall -keyalg RSA -keysize 3072 -validity 10000
./gradlew :app:assembleRelease
```

APK는 `app/build/outputs/apk/release/`에 생성됩니다. 기존에 배포한 앱을 업데이트하려면 **같은 서명 키**를 계속 사용하고 `versionCode`를 올립니다. 다른 키로 빌드한 APK는 기존 설치본을 그대로 업데이트할 수 없습니다. 서명 키와 암호를 소스 공개 저장소에 포함하지 않습니다.

## 검증과 구조

실제로 수행한 검증과 아직 확인하지 못한 환경은 [docs/VALIDATION.md](docs/VALIDATION.md)에 정리합니다. 단위 테스트는 `./gradlew :app:testDebugUnitTest`, 연결한 테스트 기기에서의 계측 테스트는 `./gradlew :app:connectedDebugAndroidTest`로 실행합니다. 이 문서에는 측정하지 않은 설치 속도나 메모리 수치를 성능 결과로 기재하지 않았습니다.

내부 구성은 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), ADB 의존성과 수정 내역은 [docs/adb-notes.md](docs/adb-notes.md)를 참고하세요.

## 참고 자료와 크레딧

- [Toss Design System: Colors](https://tossmini-docs.toss.im/tds-mobile/foundation/colors/), [Typography](https://tossmini-docs.toss.im/tds-mobile/foundation/typography/), [Button](https://tossmini-docs.toss.im/tds-mobile/components/button/)
- [Android: 무선 디버깅](https://developer.android.com/tools/adb#connect-to-a-device-over-wi-fi), [PackageInstaller.Session](https://developer.android.com/reference/android/content/pm/PackageInstaller.Session), [Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider)
- [LibADB Android](https://github.com/MuntashirAkon/libadb-android), [SPAKE2 Android](https://github.com/MuntashirAkon/spake2-java), [Conscrypt](https://github.com/google/conscrypt), [Bouncy Castle](https://www.bouncycastle.org/)
- [Android apksig](https://android.googlesource.com/platform/tools/apksig/), [AOSP 바이너리 리소스 형식](https://android.googlesource.com/platform/frameworks/base/+/master/libs/androidfw/include/androidfw/ResourceTypes.h)

마지막으로 선택한 일반 설치/ADB 설치 방식은 다음 앱 실행 때도 유지됩니다.
