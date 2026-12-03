#!/usr/bin/env python3
"""Recreate tiny signed test-only APKs. A new disposable signer is never saved in the repository."""
from pathlib import Path
import os, subprocess, tempfile

repo = Path(__file__).resolve().parent.parent
sdk = Path(os.environ['ANDROID_HOME'])
build_tools = sdk / 'build-tools/36.0.0'
dest = repo / 'app/src/androidTest/assets/split-fixture'
dest.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory(prefix='oneinstall-test-signer-') as temp:
    work = Path(temp)
    password = 'temporary-test-fixture-only'
    env = dict(os.environ, ONEINSTALL_FIXTURE_PASSWORD=password)
    subprocess.run(['keytool', '-genkeypair', '-keystore', str(work/'signer.p12'), '-storetype', 'PKCS12',
                    '-alias', 'fixture', '-storepass:env', 'ONEINSTALL_FIXTURE_PASSWORD', '-keypass:env', 'ONEINSTALL_FIXTURE_PASSWORD',
                    '-keyalg', 'RSA', '-keysize', '2048', '-validity', '3650', '-dname', 'CN=OneInstall Test Fixture'],
                   env=env, check=True, capture_output=True)
    for qualifier in [None, 'arm64_v8a', 'armeabi_v7a', 'x86_64', 'x86']:
        name = 'base' if qualifier is None else 'config.' + qualifier
        split = '' if qualifier is None else f' split="{name}" configForSplit="base"'
        manifest = work / 'AndroidManifest.xml'
        manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="dev.junseo.oneinstall.fixture" android:versionCode="1" android:versionName="1.0"{split}>
            <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="36"/>
            <application android:hasCode="false" android:label="분할 분석 검증"/>
        </manifest>''')
        unsigned = work / (name + '.apk')
        subprocess.run([str(build_tools/'aapt2'), 'link', '-o', str(unsigned), '--manifest', str(manifest),
                        '-I', str(sdk/'platforms/android-36/android.jar')], check=True)
        output = dest / (name + '.apk')
        subprocess.run(['java', '-jar', str(build_tools/'lib/apksigner.jar'), 'sign', '--ks', str(work/'signer.p12'),
                        '--ks-key-alias', 'fixture', '--ks-pass', 'env:ONEINSTALL_FIXTURE_PASSWORD',
                        '--key-pass', 'env:ONEINSTALL_FIXTURE_PASSWORD', '--min-sdk-version', '30', '--out', str(output), str(unsigned)],
                        env=env, check=True)
        subprocess.run(['java', '-jar', str(build_tools/'lib/apksigner.jar'), 'verify', '--min-sdk-version', '30', str(output)], check=True)
        output.with_suffix('.apk.idsig').unlink(missing_ok=True)
        print(name, output.stat().st_size)
