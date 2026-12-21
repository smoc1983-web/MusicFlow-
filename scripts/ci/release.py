"""One official phone package. Fail closed on ambiguous or partial releases."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess as sp
import sys
import zipfile

CERT = 'c461ee635d5b295ef6c765e1ae533d0079dc6e53cb2632a11a1b445773752410'
PACKAGE = 'com.musicflow.preview'


def require(ok, message):
    if not ok:
        raise ValueError(message)


def sha(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def code(version):
    require(re.fullmatch(r'\d+\.\d{1,2}\.\d{1,2}', version), 'Invalid release version')
    a, b, c = map(int, version.split('.'))
    return a*10000 + b*100 + c


def source():
    text = Path('app/build.gradle.kts').read_text()
    version = re.search(r'versionName = "([^"]+)"', text)[1]
    require(f'applicationId = "{PACKAGE}"' in text and
            code(version) == int(re.search(r'versionCode = (\d+)', text)[1]), 'Wrong package or code')
    return version


def tool(name):
    return str(Path(os.environ['ANDROID_HOME']) / 'build-tools/36.0.0' / name)


def verify(apk, version, signed=True, baseline=False):
    info = sp.check_output([tool('aapt'), 'dump', 'badging', apk], text=True)
    require(f"name='{PACKAGE}' versionCode='{code(version)}' versionName='{version}'" in info
            and 'application-debuggable' not in info, 'Wrong app, version or debuggable APK')
    sp.run([tool('zipalign'), '-c', '-P', '16', '4', apk], check=True)
    if baseline:
        require(signed, 'Unsigned baseline')
    require(apk.stat().st_size <= 42000000, 'Exceeded ARM64 size budget')
    result = sp.run([tool('apksigner'), 'verify', '--verbose', '--print-certs',
                     '--min-sdk-version', '26', apk], text=True, capture_output=True)
    if signed:
        result.check_returncode()
        for line in ['Number of signers: 1', 'Signer #1 certificate SHA-256 digest: '+CERT,
                     'Verified using v2 scheme (APK Signature Scheme v2): true',
                     'Verified using v3 scheme (APK Signature Scheme v3): true']:
            require(line in result.stdout.splitlines(), 'Signature mismatch')
    else:
        require(result.returncode != 0, 'Unexpected signature')
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), 'Duplicate entries')
        require({n.split('/')[1] for n in names if n.startswith('lib/')} == {'arm64-v8a'}, 'Wrong ABI')
        require(not any('libtorrent' in n.lower() for n in names if n.startswith('lib/')), 'Legacy engine')
        require('assets/third_party/torrent-engine/linked-modules.json' in names, 'Missing notices')
        for lib, limit in [('libgojni.so', 28000000), ('libc++_shared.so', 2500000)]:
            entry = 'lib/arm64-v8a/'+lib
            require(z.getinfo(entry).file_size <= limit, 'Native size regression')
            if not signed:
                if lib == 'libgojni.so':
                    with zipfile.ZipFile('app/libs/mfengine.aar') as aar:
                        expected = aar.read('jni/arm64-v8a/'+lib)
                else:
                    expected = Path('app/src/main/jniLibs/arm64-v8a/'+lib).read_bytes()
                require(z.read(entry) == expected, 'Native payload mismatch')
    if not baseline:
        sp.run([sys.executable,'scripts/verify-tv-scenes.py', apk], check=True)


def api(path):
    return json.loads(sp.check_output(['gh','api','repos/'+os.environ['GITHUB_REPOSITORY']+'/'+path]))


def current():
    # A missing token or an HTTP error must not be interpreted as a missing release.
    return api('releases/latest')['tag_name'].removeprefix('v')


def existing(data, version, commit, files):
    require(data['tag_name'] == 'v'+version and not data['draft'] and not data['prerelease']
            and data['target_commitish'] == commit, 'Wrong tag, channel or commit')
    assets = {a['name']:a for a in data['assets']}
    for f in files:
        a = assets[f.name]
        require(a['digest'] == 'sha256:'+sha(f) and a['state'] == 'uploaded'
                and a['size'] == f.stat().st_size, 'Conflicting or incomplete existing release')


def current_head(commit):
    head = os.environ.get('GITHUB_SHA',commit)
    if head != commit:
        from resume import same_source
        same_source(commit,head)
    return api('commits/main')['sha'] == head


def publish(version, commit):
    out = Path('out')
    apk = out / f'MusicFlow_{version}.apk'
    files = [apk, out / f'MusicFlow_{version}-third-party-sources.zip', out/'SHA256SUMS.txt']
    require(sha(apk) == os.environ['VERIFIED_SHA'], 'Not the tested APK')
    require((out/'commit').read_text().strip() == commit, 'Different commit')
    sp.run(['sha256sum','-c','SHA256SUMS.txt'], cwd=out, check=True)
    verify(apk, version)
    tag = 'v'+version
    matches = [r for r in api('releases?per_page=100') if r['tag_name'] == tag]
    if not matches:
        require(code(version) > code(current()), 'Version must increase')
        require(current_head(commit), 'Superseded release')
        sp.run(['gh','release','create',tag,*files,'--target',commit,'--latest','--title',
                'MusicFlow '+version,'--notes','Официальное обновление MusicFlow для Android ARM64.'],check=True)
    existing(api('releases/tags/'+tag), version, commit, files)
    require(api('git/ref/tags/'+tag)['object']['sha'] == commit, 'Tag changed')
    require(current() == version, 'Latest release was not updated')
    feed = api('releases?per_page=30')
    url = f'https://github.com/{os.environ["GITHUB_REPOSITORY"]}/releases/download/{tag}/{apk.name}'
    require(any(r['tag_name'] == tag and not r['draft'] and not r['prerelease'] and
                any(a['browser_download_url'] == url and a['size'] == apk.stat().st_size
                    for a in r['assets']) for r in feed), 'Missing asset in the updater feed')
    print('Official assets confirmed:', tag, sha(apk))


if __name__ == '__main__':
    version = source()
    command = sys.argv[1]
    if command == 'plan':
        previous = current()
        require(code(version) >= code(previous), 'Version regression')
        if version != previous:
            with open(os.environ['GITHUB_OUTPUT'], 'a') as f:
                print('version='+version, file=f)
    elif command == 'publish':
        publish(version, os.environ['GITHUB_SHA'])
    elif command in ('unsigned', 'signed'):
        verify(Path(sys.argv[2]), version, command == 'signed')
    else:
        sys.exit('Unknown command')
