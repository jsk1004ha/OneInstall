Tiny genuine APK fixtures for import tests only, not included in the production app.
Package dev.junseo.oneinstall.fixture; versionCode 1; minSdk 30; targetSdk 36; no executable code.
base.apk and four config ABI APKs share a disposable test-only RSA signer.
These fixtures contain no production signing material. Recreate with:
ANDROID_HOME=/path/to/sdk python3 tools/generate-split-fixtures.py
The script generates a new key in a temporary directory and removes it after signing.
Only the .apk assets are packed into test ZIPs by PackageImporterDeviceTest.
