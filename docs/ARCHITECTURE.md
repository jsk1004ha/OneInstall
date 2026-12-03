# OneInstall 0.2.0 구현 구조

이 문서는 v0.2.0의 구조 기록입니다. 현재 v0.2.1에서 변경된 파일 준비·호환성 분석·OBB 재시도 구조는 [v0.2.1-architecture.md](v0.2.1-architecture.md)를 기준으로 확인합니다.

이 문서는 `0.2.0`에 구현된 동작과 그 범위를 설명합니다. 최소 Android 버전은 11(API 30), 대상 SDK는 36이며, `versionCode`는 2입니다. 실제 빌드·테스트 실행 결과는 [VALIDATION.md](VALIDATION.md)를 기준으로 확인합니다.

## 화면, 설정과 작업 수명

`MainActivity`는 시스템 파일 선택기, 다른 앱에서 전달된 파일, Android 설정 이동, 알림 권한, 일반 설치 출처 허용, 진단 파일 저장을 연결합니다. `ui/OneInstallApp.kt`는 설치·연결·기록 화면과 설정 시트를 그리고 `UiActions`를 통해 동작을 전달합니다. 보라색 `#6D4AFF`를 중심으로 밝은·어두운 테마를 제공하고, 840dp 이상에서는 넓은 화면 배치를 사용합니다.

일반 모드에서는 파일 선택, 설치, 설치 순서 변경, 요청 권한 확인, 설치 기록, OBB 데이터 재시도를 사용할 수 있습니다. 여러 설치 파일은 최대 20개까지 가져오며, 같은 패키지를 다시 가져오면 앞서 준비한 항목을 교체합니다. `실패해도 다음 앱 계속 설치`와 `설치 후 임시 파일 자동 정리`는 기본으로 켜져 있고 일반 설정에서 바꿀 수 있습니다. 분할 APK 선택, 서명 검사, 연결 재사용과 진행률 갱신 제한은 별도 스위치 없이 적용됩니다.

개발자용 기능은 설정의 **고급 모드**를 켜면 나타납니다. 설치 방식 직접 선택, 요청한 런타임 권한 허용, 낮은 대상 SDK 차단 우회, 오류·작업 로그 보기·복사·저장이 여기에 들어갑니다. 앱 정보의 API 수준, 권한 식별자, 서명 인증서 지문도 고급 모드에서 상세하게 표시합니다. 테스트 전용 APK를 허용하는 `-t` 옵션과 설치된 앱을 추출하는 기능은 제공하지 않습니다.

`InstallPreferences`가 설정을 저장하고 `InstallPolicy`가 실제 설치에 쓸 값을 결정합니다. 고급 모드를 끄면 설치 방식은 `AUTO`로 돌아가고 런타임 권한 허용 및 낮은 대상 SDK 우회도 꺼집니다. 화면에서 옵션만 숨기고 이전 설정을 계속 적용하지 않습니다. 설치 경로의 우선순위는 다음과 같습니다.

| 조건 | 선택하는 경로 |
| --- | --- |
| 설치할 OBB가 있음 | 내장 ADB |
| 고급 모드의 런타임 권한 허용 또는 낮은 대상 SDK 우회가 켜짐 | 내장 ADB |
| 고급 모드에서 설치 방식을 직접 지정함 | 지정한 일반 설치 또는 ADB |
| 그 외 자동 모드 | 연결되어 있으면 ADB, 연결되어 있지 않으면 일반 설치 |

런타임 권한 옵션은 `install-create -g`로 Android가 설치 시 부여할 수 있는 요청 런타임 권한의 허용을 요청합니다. 접근성, 알림 접근, 다른 앱 위에 표시 같은 특수 접근 권한은 Android 설정에서 별도로 허용합니다. 낮은 대상 SDK 옵션은 Android 14(API 34) 이상에서만 `--bypass-low-target-sdk-block`을 전달합니다. 이 옵션이 앱의 실행 호환성을 보장하지는 않습니다.

`OneInstallApplication`이 `InstallController`를 소유합니다. Controller는 한 번에 하나의 가져오기·설치·페어링 작업을 진행하고 `StateFlow<UiState>`로 결과를 전달합니다. 앱 시작 시 보류된 데이터 작업을 먼저 복원한 뒤 새 작업을 받습니다. 화면용 패키지 목록은 스냅샷으로 구성하고 리비전을 확인해 오래된 비동기 갱신이 최신 목록을 덮어쓰지 않게 합니다.

`InstallWorkService`는 작업 동안 포그라운드 알림을 제공합니다. 연결 작업에는 `connectedDevice`, 파일·설치 작업에는 `dataSync` 유형을 사용하고 완료·취소 시 서비스를 종료합니다. 별도의 상시 ADB 서버는 실행하지 않습니다.

관련 코드: [InstallController.kt](../app/src/main/java/dev/junseo/oneinstall/InstallController.kt), [InstallPreferences.kt](../app/src/main/java/dev/junseo/oneinstall/InstallPreferences.kt), [OneInstallApp.kt](../app/src/main/java/dev/junseo/oneinstall/ui/OneInstallApp.kt).

## 파일 준비와 검사 한도

`PackageImporter.prepare()`는 선택한 URI를 앱 전용 캐시 `install-imports/<작업 UUID>`로 복사합니다. APK 분석·서명 검사에 탐색 가능한 실제 파일이 필요하므로 이 준비용 복사본을 유지합니다. 사용자 원본 문서는 수정하지 않으며, 64 KiB 버퍼로 읽어 파일 전체를 메모리에 올리지 않습니다.

단일 APK는 그대로 분석하고, APKS·APKM·XAPK 같은 묶음에서는 APK 항목만 `part_<번호>.apk`라는 내부 파일명으로 풉니다. ZIP 항목 경로를 출력 경로로 사용하지 않습니다. APK만 든 묶음의 원본 캐시는 추출 후 삭제하고, OBB가 있는 묶음의 원본은 데이터 전송과 재시도를 위해 남겨 둡니다. OBB 전체를 별도 캐시 파일로 풀지 않습니다.

`ArchivePolicy`와 `ZipDirectoryPolicy`의 한도는 다음과 같습니다. 크기는 1024 기반 단위입니다.

| 대상 | 한도 |
| --- | --- |
| 선택한 원본 파일 | 16 GiB |
| 단일 APK | 2 GiB |
| 묶음 안 APK 용량 합계 | 8 GiB |
| 설치 대상 APK + OBB 전개 크기 합계 | 16 GiB |
| 단일 OBB | 4 GiB |
| OBB 개수 | main 1개 + patch 1개, 최대 2개 |
| 묶음의 APK 개수 | 128개 |
| 묶음의 ZIP 항목 수 | 2,048개 |
| 각 APK 내부 ZIP 항목 수 | 100,000개 |
| ZIP 중앙 목록 크기 | 16 MiB |
| APK의 바이너리 Manifest | 4 MiB |
| 묶음의 `manifest.json` | 1 MiB |

ZIP 중앙 목록은 `ZipFile`의 항목 인덱스를 만들기 전에 검사합니다. 외부 묶음뿐 아니라 추출한 각 APK에도 적용하며 ZIP64 위치·개수·범위를 확인합니다. 암호화, 분할 디스크, 지원하지 않는 압축 방식, 심볼릭 링크·특수 파일 항목은 거부합니다. 묶음의 항목명은 상위 경로 이동, 절대 경로, 역슬래시, 제어 문자, 중복 경로를 검사합니다. 큰 설치 항목의 비정상 압축률도 제한합니다.

설치할 APK·OBB의 선언 크기와 실제 읽은 바이트를 각각 검사하고, 누적 용량 계산은 정수 넘침을 막습니다. 추출한 APK는 실제 길이와 CRC를 확인합니다. 원본 크기를 알 수 있으면 복사 전에 캐시 공간을 확인하고, APK 추출 전에도 필요한 공간을 검사합니다. 읽기 한도는 실제 스트림에도 적용됩니다. 한도 안에 든다는 것만으로 모든 묶음 구성을 지원하는 것은 아닙니다.

관련 코드: [PackageImporter.kt](../app/src/main/java/dev/junseo/oneinstall/packages/PackageImporter.kt), [ArchivePolicy.kt](../app/src/main/java/dev/junseo/oneinstall/packages/ArchivePolicy.kt), [ZipDirectoryPolicy.kt](../app/src/main/java/dev/junseo/oneinstall/packages/ZipDirectoryPolicy.kt).

## APK 식별, 분할 선택과 서명

`BinaryManifest`는 Android 바이너리 XML에서 패키지·버전·분할명·기능 의존성·요청 권한·서비스 권한과 `requiredSplitTypes`·`splitTypes`를 읽습니다. 청크 범위, 문자열 위치, 문자열 수와 누적 문자열 크기를 제한합니다. 기본 APK의 패키지와 버전은 `PackageManager`가 분석한 정보가 있으면 대조합니다. 알림 접근과 접근성 서비스는 별도 안내 정보로 표시합니다.

`SplitSelector`는 모든 후보의 패키지와 버전이 같은지, 기본 APK가 하나인지, 분할명이 중복되지 않는지 확인합니다. 알려진 ABI·밀도·언어 구성을 기기에 맞게 선택하고, 기능 분할과 알 수 없는 구성은 유지합니다. 선택 결과에서 필수 분할 이름과 필수 분할 종류가 충족되는지 검사합니다. 여러 기기용 기본 APK가 함께 든 묶음은 임의로 선택하지 않고 거부합니다.

후보의 Manifest와 구성을 확인한 다음, **실제로 설치할 APK에 대해** Android `apksig`로 현재 기기 API의 서명을 검증합니다. 선택하지 않은 ABI·언어 APK는 전체 서명 검사를 생략하고 캐시에서 제거합니다. 설치할 모든 분할 APK의 서명 인증서 SHA-256이 같아야 합니다. 지문은 서명 주체를 비교하는 정보이며 앱 동작을 분석하는 악성코드 검사 결과는 아닙니다.

관련 코드: [BinaryManifest.kt](../app/src/main/java/dev/junseo/oneinstall/packages/BinaryManifest.kt), [SplitSelector.kt](../app/src/main/java/dev/junseo/oneinstall/packages/SplitSelector.kt).

## XAPK와 추가 데이터 설치

`XapkPolicy`는 실제 APK에서 확인한 패키지·버전을 기준으로 묶음을 해석합니다. `manifest.json`에 패키지·버전·분할 APK 목록이 있으면 실제 내용과 대조하고, `expansions` 선언은 실제 OBB 항목과 정확히 대응해야 합니다. JSON의 값으로 APK 식별 정보를 덮어쓰지 않습니다.

지원하는 OBB 파일명은 `main.<번호>.<패키지>.obb` 또는 `patch.<번호>.<패키지>.obb`입니다. 원본 ZIP에서는 루트 파일명이나 `Android/obb/<패키지>/<파일명>` 위치를 허용하고, 설치 목적지는 선택한 앱의 표준 OBB 디렉터리로 제한합니다. OBB 번호를 APK의 현재 버전 코드와 같도록 강제하지 않으므로 이전 버전부터 유지한 확장 데이터도 사용할 수 있습니다.

다른 패키지를 가리키는 경로, 중복 목적지, 여러 main 또는 patch, 누락된 선언 파일, 알 수 없는 저장 위치는 거부합니다. `install_location`이 선언되어 있으면 `EXTERNAL_STORAGE`여야 합니다. `Android/data`에 별도 파일을 배치하는 묶음은 지원하지 않습니다.

`PreparedPackage.obbParts`는 원본 캐시 파일·ZIP 항목명·목적 파일명·크기·CRC를 보관합니다. `obbBytes`와 `totalInstallBytes`는 화면 및 공간 확인에 사용하고, OBB가 있으면 `requiresAdb`가 참이 됩니다. 일반 `PackageInstaller` 경로로 OBB를 전달하지 않습니다.

설치 순서는 다음과 같습니다.

1. ADB에서 현재 사용자와 OneInstall 실행 프로필이 같은지 확인합니다. 대상 OBB 디렉터리에 자체 임시 파일을 생성·삭제해 쓰기 가능 여부와 필요한 도구를 확인하고, 기존 데이터를 보존하며 쓸 여유 공간을 검사합니다.
2. APK 세션을 설치하고 **성공한 commit 응답을 확인**합니다. 성공이 확인되면 ADB 엔진의 `onCommitted` 콜백에서 데이터 복구 기록을 저장합니다.
3. OBB 전송 직전에 설치된 패키지와 버전, 공간을 다시 확인합니다. 원본 ZIP을 열어 OBB를 64 KiB씩 읽으며 CRC32와 SHA-256을 계산하고, 해당 앱의 OBB 디렉터리에 `.oneinstall-<UUID>.part`로 직접 전달합니다.
4. 읽은 길이·CRC가 원본 정보와 맞고, 기기에 저장한 임시 파일의 길이·SHA-256까지 일치해야 같은 디렉터리의 최종 파일명으로 이동합니다. 각 파일의 완료 응답을 받은 뒤 전체 성공으로 처리합니다.

기존 OBB는 해당 새 파일의 검증이 끝난 뒤 교체합니다. **원자적 교체의 단위는 개별 파일**입니다. APK·main·patch 전체를 하나의 트랜잭션으로 묶지 않으므로 main 교체 후 patch가 실패할 수 있습니다. 이 경우 앱 설치와 전체 설치 완료를 구분해 추가 데이터 재시도를 표시합니다. 실패 정리는 앱이 기록한 정확한 임시 경로에만 적용하고 OBB 디렉터리 전체를 지우지 않습니다.

관련 코드: [XapkPolicy.kt](../app/src/main/java/dev/junseo/oneinstall/packages/XapkPolicy.kt), [PackageModels.kt](../app/src/main/java/dev/junseo/oneinstall/packages/PackageModels.kt), [ObbArchiveStream.kt](../app/src/main/java/dev/junseo/oneinstall/packages/ObbArchiveStream.kt), [AdbCommandPolicy.kt](../app/src/main/java/dev/junseo/oneinstall/adb/AdbCommandPolicy.kt).

## 데이터 재시도와 복구 범위

`PendingDataStore`는 APK 설치 성공을 확인했지만 OBB 설치가 남은 작업을 앱 내부 설정 저장소에 기록합니다. 패키지·버전·서명 지문, APK 캐시 경로, 원본 묶음과 OBB 항목 정보를 저장하며, 데이터 전송 전에 작은 기록을 동기 `commit()`으로 남깁니다. ADB의 `onCommitted`는 `NonCancellable`에서 실행해 성공 응답을 받은 뒤 메인 코루틴의 취소로 결과가 유실되는 경계를 줄입니다.

시작할 때 기록을 읽고 실제 캐시 파일이 해당 UUID의 작업 디렉터리 안에 있는지와 APK 크기를 확인합니다. 유효한 작업은 추가 데이터만 남은 상태로 복원하고, 오래된 캐시 정리에서 제외합니다. 데이터 재시도에서는 APK 설치를 건너뛰고 OBB를 다시 전송합니다. 바이트 위치를 저장해 이어 보내는 방식은 아니며 필요한 데이터 파일을 처음부터 전송합니다.

재시도 시 `PackageManager`에서 설치된 앱의 서명 정보를 조회할 수 있으면 저장한 지문과 비교합니다. Android의 패키지 가시성 제한으로 조회하지 못하는 경우에는 이 서명 비교를 수행하지 못합니다. 이와 별개로 실제 OBB 전송에 앞서 ADB 엔진이 대상 사용자의 설치된 패키지와 기대 버전 코드를 항상 확인합니다.

APK와 OBB가 모두 완료되면 복구 기록과 선택 항목을 제거하고, 자동 정리 설정에 따라 준비 파일을 삭제합니다. 완료 정리와 화면 갱신은 취소되지 않는 문맥에서 마칩니다. APK만 성공한 작업은 성공으로 합산하지 않고 `partial` 결과와 데이터 재시도 동작을 제공합니다.

복구에는 **저장된 기록과 원본 캐시가 모두 남아 있어야 합니다.** 시스템의 캐시 제거, 앱 데이터 삭제, 복구 기록 저장 실패, 성공 응답 확인과 기록 사이의 강제 프로세스 종료까지 완전 복구를 보장하지 않습니다. `install-commit` 응답이 끊겨 결과가 불확실한 경우에는 APK 성공을 추정하거나 OBB 전송을 진행하지 않습니다. 실제 설치 상태를 확인하고 원본 파일을 다시 선택해야 할 수 있습니다.

관련 코드: [PendingDataStore.kt](../app/src/main/java/dev/junseo/oneinstall/PendingDataStore.kt), [InstallController.kt](../app/src/main/java/dev/junseo/oneinstall/InstallController.kt).

## 일반 설치 경로

`NativePackageInstaller.prepare()`는 `PackageInstaller`의 전체 설치 세션을 생성하고 APK 크기를 지정한 뒤 `openWrite()`로 전달합니다. 파일별 `fsync()` 후 세션을 닫고 ID를 반환합니다. API 31 이상에서는 `USER_ACTION_REQUIRED`를 명시하고 API 33 이상에서는 로컬 파일 출처를 지정합니다.

Controller는 명시적 수신자를 가진 변경 가능한 `PendingIntent`로 `commit()`합니다. `InstallResultReceiver`가 `STATUS_PENDING_USER_ACTION`을 받으면 Android 설치 확인 화면으로 전달하고, `STATUS_SUCCESS`를 받은 경우에만 완료를 기록합니다. `commit()` 호출이나 파일 전송률 100%는 설치 성공을 뜻하지 않습니다.

요청 토큰·세션 ID·기록용 앱 정보를 최종 결과까지 보관합니다. 프로세스가 재생성된 뒤 최종 콜백이 도착하고 대응 기록이 남아 있으면 설치 기록에 반영합니다. 취소·오류에서는 소유한 세션을 폐기합니다. 이 콜백 처리와 OBB 재시도 기록은 별도이며, 일반 설치 전송을 자동으로 이어서 복원하지 않습니다.

관련 코드: [NativePackageInstaller.kt](../app/src/main/java/dev/junseo/oneinstall/packages/NativePackageInstaller.kt), [InstallResultReceiver.kt](../app/src/main/java/dev/junseo/oneinstall/InstallResultReceiver.kt).

## 내장 ADB 연결과 세션

`LocalAdbDiscovery`는 Android NSD로 `_adb-tls-pairing._tcp.`와 `_adb-tls-connect._tcp.` 서비스를 필요한 동안만 찾습니다. 발견 주소가 현재 기기의 인터페이스인지 확인하며 실제 연결 주소는 `127.0.0.1`입니다. 사용자는 Android 무선 디버깅을 켜고 6자리 코드로 최초 등록합니다. 알림 직접 답장과 수동 입력을 제공하며 코드 자체는 저장하지 않습니다.

`AdbKeyVault`는 RSA 인증 키와 인증서를 만들고 Android Keystore의 AES-256-GCM 키로 암호화한 바이트를 `noBackupFilesDir`에 저장합니다. ADB에 전달하는 RSA 키 자체를 Keystore 안의 비추출형 키로 사용하는 구조는 아닙니다.

`LocalAdbEngine.connect()`는 유효한 TLS 연결을 우선 재사용합니다. 연결이 없으면 저장된 포트를 시도하고 실패 시 제한된 시간 동안 mDNS로 새 포트를 찾습니다. 직접 지정한 포트가 있으면 그 포트만 시도합니다. 정상 연결은 30초 유휴 후 닫으며 운영체제의 무선 디버깅 설정은 변경하지 않습니다. 외부 기기 주소, 임의 셸 입력, 평문 TCP 5555 전환 기능은 없습니다.

실제 ADB 설치는 `install-create -r --user <사용자>` → `install-write` → `install-commit` 순서입니다. 세션에 쓸 파일명은 내부에서 만든 `part0.apk` 등의 값이며 사용자 파일명을 셸에 삽입하지 않습니다. 패키지와 OBB 경로·작업 식별자도 `AdbCommandPolicy`의 제한된 문법으로 생성합니다. APK 합계는 엔진에서도 8 GiB 이하로 검사합니다.

설치·OBB 작업을 시작할 때 `cmd activity get-current-user` 결과와 `Process.myUid() / 100000`을 비교합니다. 서로 다른 사용자·업무 프로필이면 작업을 중단하며 다른 프로필의 저장소를 대상으로 계속 진행하지 않습니다. OBB 목적지는 `/storage/emulated/<사용자>/Android/obb/<패키지>`입니다.

인증된 연결은 순차 작업 안에서 재사용하고 엔진의 mutex로 실제 설치 작업을 직렬화합니다. APK는 `exec:cmd package install-write -S ... -`로 세션에 직접 스트리밍하므로 `/data/local/tmp` 중간 복사본을 만들지 않습니다. 시스템 commit이나 큰 OBB 해시 확인처럼 응답이 오래 없는 동안에는 작은 별도 스트림으로 연결을 유지하되 작업별 전체 제한 시간을 적용합니다.

세션 ID와 OBB 임시 경로는 쓰기 전에 기록하고, 취소·실패 또는 다음 정상 연결에서 앱이 소유한 항목만 정리합니다. 취소 시 소켓을 닫고 정리 명령 자체에도 제한 시간을 둡니다. 세션 정리 기록은 설치 성공을 증명하는 기록이 아니며 불확실한 commit 결과의 자동 복구에 사용하지 않습니다. 바이트 단위 이어 보내기, 증분 설치, 델타 업데이트, 다중 ADB 연결 풀은 구현하지 않았습니다.

관련 코드: [LocalAdbEngine.kt](../app/src/main/java/dev/junseo/oneinstall/adb/LocalAdbEngine.kt). 의존성과 전송 라이브러리 수정 내역은 [adb-notes.md](adb-notes.md)에 있습니다.

## 기록, 진단과 캐시 정리

`HistoryStore`는 최신 설치 결과 100개를 보관합니다. 앱·패키지·버전·시각·설치 방식·성공 여부·설명과 부분 완료 여부를 기록하며, 페어링 코드·개인 키·URI 접근 권한은 기록에 넣지 않습니다. 기록 삭제는 앱 제거와 독립적인 동작입니다.

`DiagnosticStore`는 OneInstall의 파일 준비, 설치, 실패와 일부 연결 이벤트를 별도로 저장합니다. 다른 앱의 로그나 시스템 logcat을 수집하지 않습니다. 저장 전 `DiagnosticSanitizer`가 알려진 개인 키 블록, 인증 정보, 파일 URI와 로컬 경로 형태를 가리고, 기록을 최대 400줄·96 KiB로 제한합니다. 이 필터가 모든 임의 문자열의 민감 정보를 판별하는 것은 아닙니다. 고급 모드를 꺼도 내부 진단 이벤트는 기록되며, 로그 열람·복사·삭제·파일 저장 동작은 고급 모드에서만 제공합니다. 파일 저장은 사용자가 고른 위치에 수행하고 자동 전송하지 않습니다.

준비 파일은 설치 완료 후 기본으로 정리합니다. 자동 정리를 끄면 남은 파일은 수동 정리 또는 다음 시작 시 오래된 캐시 정리 대상이 됩니다. 시작 시 24시간이 지난 작업 폴더를 정리하되, 유효하게 복원한 데이터 대기 작업은 보존합니다. 목록에서 항목을 제거하거나 임시 파일을 비우면 해당 재시도에 필요한 원본 캐시도 지워집니다. 작업 중 캐시 정리는 막습니다.

관련 코드: [HistoryStore.kt](../app/src/main/java/dev/junseo/oneinstall/HistoryStore.kt), [DiagnosticStore.kt](../app/src/main/java/dev/junseo/oneinstall/DiagnosticStore.kt).

## 성능 구조와 검증 자료

v0.2.0의 성능 관련 변경은 데이터 복사·화면 갱신·검사 범위를 줄이는 구조입니다.

- APK/OBB를 고정 크기 버퍼로 처리하고 OBB를 원본 압축 파일에서 직접 전송합니다. OBB 전체를 미리 해제한 두 번째 캐시 파일은 만들지 않습니다.
- 분할 구성을 고른 뒤 설치할 APK에 전체 서명 검사를 수행합니다. 불필요한 후보 파일은 제거합니다.
- 유효한 TLS 연결과 인증 정보를 재사용하고 작업이 없을 때 탐색·연결을 종료합니다.
- 파일 준비·일반 설치 진행률은 약 80ms, ADB 전송 진행률은 약 100ms 간격으로 제한합니다. 작업 시작·완료는 별도로 반영합니다.
- 화면용 앱 정보와 96×96 아이콘을 캐시하고, 파일 작업과 아이콘 변환을 적절한 백그라운드 디스패처에서 처리합니다. 목록과 로그는 지연 렌더링을 사용합니다.

위 항목은 코드 구조에 대한 설명입니다. 설치 시간, 처리량, 메모리·배터리 개선 비율을 측정값으로 제시하지 않습니다. 원본 준비용 캐시, 추출한 APK, Android 설치 세션 저장 공간, OBB의 개별 교체용 임시 공간은 여전히 필요합니다.

단위 테스트는 경로·용량 한도, CRC 손상, ZIP64·링크·암호화 항목, XAPK 선언과 경로 매핑, 필수 분할 종류, 옵션 적용 정책, 명령 생성과 진단 정보 필터를 다룹니다. Android 계측 테스트에는 실제 APK 분석·서명, APK 묶음과 OBB 원본 보존, 페어링·전송 및 UI 동작을 확인하는 코드가 포함됩니다. **실제로 실행한 테스트, 빌드 결과와 미검증 환경은 [VALIDATION.md](VALIDATION.md)를 참조합니다.** 테스트 코드의 존재만으로 제조사별 저장소 접근, 실기기 설치 성공률 또는 성능이 검증됐다고 간주하지 않습니다.
