# OneInstall 내장 ADB 엔진

## 구현 범위

- Android 11 이상 무선 디버깅의 6자리 코드 페어링(TLS 1.3 + SPAKE2)을 사용합니다.
- Android NSD(mDNS)에서 `_adb-tls-pairing._tcp.` / `_adb-tls-connect._tcp.`를 찾습니다. 광고 주소가 현재 기기의 네트워크 인터페이스인지 검사하고 실제 접속은 `127.0.0.1`로 제한합니다.
- 암호화된 RSA 키를 재사용합니다. RSA 개인 키/인증서는 앱 `noBackupFilesDir`에 Android Keystore의 AES-256-GCM 키로 암호화해 저장합니다. 6자리 코드는 저장하거나 기록하지 않습니다.
- 마지막 연결 포트가 유효하면 재사용하고, 실패하면 최대 8초간 다시 탐색합니다. 별도의 ADB 서버, Shizuku, 터미널, TCP 5555 전환을 사용하지 않습니다.
- APK는 단일 PackageManager 설치 세션으로 전달합니다. 입력 APK를 64 KiB씩 `exec:cmd package install-write -S ... -`로 전송하며 `/data/local/tmp`에 추가 APK를 만들지 않습니다. 앱이 파일 검사·분할 선택을 위해 마련한 캐시에서 전송하므로 완전한 무복사는 아닙니다.
- 실패 시 자신의 설치 세션만 abandon합니다. 세션 ID는 재시작 후 정리용으로 저장합니다. 설치 연결을 끊으면 다음 정상 접속 때 그 세션을 정리합니다.
- 연속 설치는 같은 연결을 재사용하고 30초 유휴 뒤 연결을 닫습니다. 작업이 없을 때 mDNS·폴링·별도 서버를 계속 실행하지 않습니다.
- APK 파일명은 셸에 넣지 않습니다. 내부에서 생성한 `part0.apk` 같은 이름만 사용합니다. 공개 엔진 API에 임의 셸 명령이나 원격 호스트 입력은 없습니다.
- 최초 개발자 옵션 활성화·무선 디버깅 켜기는 사용자가 Android 설정에서 수행해야 합니다. 무선 디버깅 자체를 자동으로 꺼 주지는 않습니다.

## 라이브러리와 수정

1. **LibADB Android 3.1.1**, Muntashir Al-Islam — Apache-2.0 선택 (GPL-3.0-or-later와 이중 허가)
   - https://github.com/MuntashirAkon/libadb-android/tree/3.1.1
   - Java 소스는 `app/src/main/java/io/github/muntashirakon/adb`에 포함했습니다.
   - 원본 소스: `tools/libadb-android-3.1.1-source.zip`.
   - 수정: 페어링 소켓 연결 4초/읽기 10초 제한, 취소 시 소켓 닫기, 실패 초기화 상태에서도 안전한 close, peer-info 로그 제거.
   - 수정: 연결 소켓 4초 연결 제한/90초 비활성 읽기 제한, 종료 시 무한 join 방지.
   - 수정: SSLContext를 각 인증 키에 새로 연결하여 초기화 뒤 이전 키를 계속 쓰지 않게 함.
   - 수정: 소유권이 없는 연결 종료 코드에서 공용 개인 키를 destroy하지 않음.
   - 수정: 큰 WRTE 분할 때 각 패킷마다 OKAY 응답을 기다리도록 ACK 흐름 제어 수정.
   - 수정: TLS 여부를 확인하는 읽기 전용 접근자를 추가하여 일반 평문 ADB를 거부.
   - 수정: 원격 스트림 종료가 읽기보다 먼저 도착해도 응답을 끝까지 읽고 EOF로 종료하도록 수정. 단일 바이트를 unsigned로 반환.
   - 최적화: 각 스트림의 1MiB 최대 크기 수신 버퍼 선할당·중복 복사를 없애고 실제 수신 바이트를 감싸 읽음.
   - 최적화: 64KiB 전송 버퍼를 모든 분할 APK에서 재사용하고 진행률 알림을 초당 10회로 제한.
2. **SPAKE2 Android 2.2.1**, Muntashir Al-Islam — LGPL-3.0. 수정하지 않은 AAR.
   - https://github.com/MuntashirAkon/spake2-java/tree/2.2.1
3. **Conscrypt Android 2.5.3** — Apache-2.0, 포함된 BoringSSL은 자체 라이선스 포함. 수정하지 않은 AAR.
   - https://github.com/google/conscrypt/tree/2.5.3
4. **Bouncy Castle 1.81** (bcprov/bcpkix/bcutil jdk15to18) — MIT. 수정하지 않은 JAR.
   - https://www.bouncycastle.org/licence.html

`docs/adb-dependencies-sha256.txt`에 배포 바이너리 체크섬을 남겼습니다. 2026-11-27에 내려받은 공식 GitHub/JitPack/Maven Central 배포본입니다. Conscrypt와 SPAKE2의 arm64-v8a/armeabi-v7a/x86/x86_64 ELF LOAD 정렬은 모두 0x4000(16 KiB)임을 readelf로 확인했습니다. 완성 APK의 ZIP 정렬은 별도로 검사해야 합니다.

## 알려진 제약

- 무선 디버깅을 운영체제에서 껐거나 인증을 취소하면 자동 재연결할 수 없습니다. 다시 켜거나 재등록해야 합니다.
- 일부 제조사에서 로컬 mDNS 광고 탐색이나 백그라운드 알림 응답을 제한할 수 있습니다. 수동 포트 입력 경로를 유지합니다.
- Android의 보안 정책·Play Protect·관리자 제한을 자동으로 해제하지 않습니다. ADB를 통한 설치도 Android의 패키지 검증 결과에 따릅니다.
- 증분 설치, 델타 업데이트, 설치 도중의 바이트 단위 재개는 구현하지 않았습니다. 실패한 세션은 안전하게 폐기하고 다시 시도합니다.
- 업스트림 LibADB 자체는 공식적인 보안 감사를 받지 않았다고 명시합니다. 배포 전에 실기기 테스트가 필요합니다.
- 키를 지우는 `forget()`은 앱 내부 인증 정보만 삭제합니다. Android 설정의 등록된 기기 항목에서 권한을 취소하는 작업은 별도입니다.

## 실기기/에뮬레이터 통합 테스트

`AdbIntegrationDeviceTest`는 선택적으로 현재 Android 무선 디버깅 페어링 창의 `pairingPort`와 `pairingCode`, 필요 시 `connectPort`, 설치할 테스트 APK의 `fixturePath`를 AndroidJUnitRunner 인자로 받습니다. 인자가 없으면 이 테스트만 건너뜁니다. `fixturePath`가 없으면 instrumentation assets의 `qa-target.apk`를 앱 캐시로 복사합니다. 테스트는 실제 페어링 → TLS 연결 → 스트리밍 설치 → 연결 종료 → 저장된 인증으로 재접속을 확인합니다. 디버깅 활성화나 보안 정책 해제는 테스트 코드가 수행하지 않습니다. 설치 대상의 패키지/버전은 호스트에서도 확인해야 합니다.

별도의 `AdbKeyVaultDeviceTest`와 `PairingCryptoDeviceTest`는 기기 등록 없이 암호화된 키 복원·변조 거부와 네이티브 SPAKE2/AES-GCM의 정상/잘못된 코드 처리를 검증합니다. 테스트용 키는 고유한 별도 별칭을 사용해 실제 앱 인증 정보와 분리됩니다.
