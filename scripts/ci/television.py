"""Stable TV channel. It stays a prerelease so phone /latest is never replaced."""
import os
from pathlib import Path
import re
import subprocess as sp
import sys
import zipfile

from release import api, code, require, sha, tool
from verify_tv_payload import verify_payload

PACKAGE = 'com.musicflow.preview.tv.dev'
CERT = 'a08d130ce58140602906c31eea316f517bfe7c28399b0ba6db874b763ac55b50'


def source():
    text = Path('app/build.gradle.kts').read_text()
    number, version = re.findall(r'versionCode = (\d+)\s+versionName = "([^"]+)"', text)[1]
    require(code(version) == int(number), 'TV version code mismatch')
    return version


def filename(version):
    return 'MusicFlow-TV_'+version+'.apk'


def current():
    versions = [r['tag_name'][1:-3] for r in api('releases?per_page=30')
                if not r['draft'] and r['prerelease'] and re.fullmatch(r'v\d+\.\d+\.\d+-tv', r['tag_name'])]
    return max(versions, key=code)


def verify(apk, version, signed=True, baseline=False):
    info = sp.check_output([tool('aapt'), 'dump', 'badging', apk], text=True)
    require(f"name='{PACKAGE}' versionCode='{code(version)}' versionName='{version}-tv'" in info
            and 'android.software.leanback' in info, 'Wrong TV application')
    require(baseline or 'application-debuggable' not in info, 'Debug TV package')
    sp.run([tool('zipalign'), '-c', '-P', '16', '4', apk], check=True)
    result = sp.run([tool('apksigner'), 'verify', '--verbose', '--print-certs', apk],
                    text=True, capture_output=True)
    if signed:
        result.check_returncode()
        for line in ['Number of signers: 1', 'Signer #1 certificate SHA-256 digest: '+CERT,
                     'Verified using v2 scheme (APK Signature Scheme v2): true',
                     'Verified using v3 scheme (APK Signature Scheme v3): true']:
            require(line in result.stdout.splitlines(), 'TV signature mismatch')
    else:
        require(result.returncode != 0, 'Unexpected TV signature')
    if not baseline:
        verify_payload(apk)
        sp.run([sys.executable,'scripts/verify-tv-scenes.py', apk], check=True)
        if not signed:
            with zipfile.ZipFile(apk) as z, zipfile.ZipFile('app/libs/mfengine.aar') as aar:
                for abi in ('arm64-v8a','armeabi-v7a'):
                    require(z.read(f'lib/{abi}/libgojni.so') == aar.read(f'jni/{abi}/libgojni.so'),
                            'Changed native TV engine')
                    require(z.read(f'lib/{abi}/libc++_shared.so') ==
                            Path('app/src/main/jniLibs',abi,'libc++_shared.so').read_bytes(), 'Changed C++ runtime')


def publish(version, commit):
    out = Path('out')
    apk = out / filename(version)
    require(sha(apk) == os.environ['VERIFIED_SHA'], 'Not the tested TV file')
    require((out/'commit').read_text().strip() == commit, 'Wrong TV commit')
    sp.run(['sha256sum','-c','SHA256SUMS.txt'], cwd=out, check=True)
    verify(apk, version)
    tag = 'v'+version+'-tv'
    if not any(r['tag_name'] == tag for r in api('releases?per_page=100')):
        require(code(version) > code(current()) and api('commits/main')['sha'] == commit, 'Stale TV release')
        sp.run(['gh','release','create',tag,apk,out/f'MusicFlow_{version}-third-party-sources.zip',
                out/'SHA256SUMS.txt','--target',commit,'--prerelease','--latest=false',
                '--title','MusicFlow TV '+version,'--notes','Обновление MusicFlow TV для Android TV.'],check=True)
    release = api('releases/tags/'+tag)
    require(not release['draft'] and release['prerelease'] and release['target_commitish'] == commit and
            api('git/ref/tags/'+tag)['object']['sha'] == commit and current() == version, 'Unexpected TV tag')
    assets = {a['name']:a for a in release['assets']}
    for f in (apk, out/f'MusicFlow_{version}-third-party-sources.zip', out/'SHA256SUMS.txt'):
        asset = assets[f.name]
        require(asset['state'] == 'uploaded' and asset['digest'] == 'sha256:'+sha(f)
                and asset['size'] == f.stat().st_size, 'TV asset conflict')
    require(assets[apk.name]['browser_download_url'] ==
            f'https://github.com/smoc1983-web/MusicFlow-/releases/download/{tag}/{apk.name}', 'Wrong TV update URL')


if __name__ == '__main__':
    version = source()
    if sys.argv[1] == 'plan':
        previous = current()
        require(code(version) >= code(previous), 'TV version regression')
        if version != previous:
            with open(os.environ['GITHUB_OUTPUT'], 'a') as f:
                print('version='+version, file=f)
    elif sys.argv[1] == 'unsigned':
        verify(Path(sys.argv[2]),version,signed=False)
    elif sys.argv[1] == 'publish':
        publish(version, os.environ['GITHUB_SHA'])
    else:
        sys.exit('Unknown TV command')
