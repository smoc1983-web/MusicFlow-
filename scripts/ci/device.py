"""Trusted, isolated ARM devices only. Never install a debug application or build a runner."""
import os
from pathlib import Path
import re
import secrets
import subprocess as sp
import tempfile

from release import PACKAGE, code, current, require, sha, source, verify

TV = PACKAGE+'.tv.dev'
ROOT = Path('app/src')
PHONE = ('IptvM3uAndroidTest SearchHistoryAndroidTest CatalogRelevanceAndroidTest '
         'MusicRecoveryAndroidTest ChartClipPlaybackAndroidTest ChartClipServiceBackgroundAndroidTest '
         'ChartClipUiAndroidTest VinylArtworkAndroidTest MobileParityAndroidTest '
         'CinemaPlayerCatalogNavigationAndroidTest CinemaRemoteAndroidTest '
         'TorrentRemoteAndroidTest EpisodeScrollAndroidTest MusicSourcesEmulatorTest').split()


def methods(cls, folder='androidTest'):
    src = ROOT / folder / 'java/com/musicflow/app' / (cls+'.kt')
    names = re.findall(r'@Test\s+fun\s+(\w+)\(', src.read_text())
    require(names and len(names) == src.read_text().count('@Test'), 'Unexpected test declaration: '+cls)
    return ['com.musicflow.app.'+cls+'#'+n for n in names]


def adb(serial, *args):
    return sp.check_output(['adb', '-s', serial, *args], timeout=300, text=True).strip()


def passing(report):
    codes = re.findall(r'^INSTRUMENTATION_STATUS_CODE: (-?\d+)', report, re.M)
    return (codes.count('1') == codes.count('0') == 1 and codes[-1] == '0' and all(c in ('0','1','2') for c in codes)
            and 'OK (1 test)' in report and 'INSTRUMENTATION_CODE: -1' in report)


def run(serial, pkg, test, **params):
    print(test, flush=True)
    opts = [s for k,v in params.items() for s in ('-e', k, str(v))]
    output = adb(serial, 'shell','am','instrument','-w','-r',*opts,'-e','class',test,
                 pkg+'.test/androidx.test.runner.AndroidJUnitRunner')
    require(passing(output), 'Failed, skipped or missing Android test: '+test)


def installed(serial, pkg):
    path = adb(serial, 'shell','pm','path',pkg)
    require(path.startswith('package:') and '\n' not in path, 'Expected one installed APK')
    return path.removeprefix('package:')


def check():
    serial = os.environ['MUSICFLOW_PHONE_SERIAL']
    apk = Path('out') / ('MusicFlow_'+source()+'.apk')
    digest = os.environ['EXPECTED_SHA']
    require(sha(apk) == digest and Path('out/commit').read_text().strip() == os.environ['GITHUB_SHA'],
            'Wrong candidate')
    verify(apk, source())
    previous = current()
    require(code(previous) < code(source()), 'Not an upgrade')
    with tempfile.TemporaryDirectory() as temp:
        prior = Path(temp)/'previous.apk'
        adb(serial, 'pull', installed(serial, PACKAGE), str(prior))
        verify(prior, previous, baseline=True)
    marker = secrets.token_hex(16)
    upgrade = 'com.musicflow.app.OfficialUpgradeAndroidTest#'
    run(serial, PACKAGE, upgrade+'beforeUpgrade', marker=marker)
    require('Success' in adb(serial,'install','-r',str(apk)), 'In-place installation failed')
    path = installed(serial, PACKAGE)
    require(adb(serial,'shell','sha256sum',path).split()[0] == digest, 'Installed bytes differ')
    started = adb(serial,'shell','am','start','-W','-n',PACKAGE+'/com.musicflow.app.MainActivity')
    require('Status: ok' in started, 'Launch failed')
    run(serial, PACKAGE, upgrade+'afterUpgrade', marker=marker, previous=previous,
        version=source(), bytes=apk.stat().st_size)
    tests = sp.check_output(['python3','scripts/verify-android-results.py','selection','all'],text=True)
    for case in tests.strip().split(','):
        run(serial, PACKAGE, case)
    for cls in PHONE:
        for case in methods(cls):
            run(serial, PACKAGE, case)
    if os.environ['TV_REQUIRED'] == 'true':
        tv = os.environ['MUSICFLOW_TV_SERIAL']
        require('android.software.leanback' in adb(tv,'shell','pm','list','features'), 'Not Android TV')
        # Provisioning binds a signed TV build to the same revision, independently of phone signing.
        require(os.environ['MUSICFLOW_TV_COMMIT'] == os.environ['GITHUB_SHA'], 'Stale TV revision')
        require(adb(tv,'shell','sha256sum',installed(tv, TV)).split()[0] == os.environ['MUSICFLOW_TV_SHA256'],
                'Stale TV installation')
        for case in methods('TelevisionAndroidTest','tvAndroidTest'):
            if case.endswith('#armPackageExplainsIncompatibleX86Bridge'):
                bridge = os.environ.get('MUSICFLOW_TV_X86_SERIAL')
                if bridge:
                    require(adb(bridge,'shell','sha256sum',installed(bridge, TV)).split()[0]
                            == os.environ['MUSICFLOW_TV_SHA256'], 'Different TV APK on x86 bridge')
                    run(bridge, TV, case)
            else:
                run(tv, TV, case)
    require(sha(apk) == digest, 'Artifact changed during checks')
    with open(os.environ['GITHUB_OUTPUT'], 'a') as out:
        print('digest='+digest, file=out)


if __name__ == '__main__':
    check()
