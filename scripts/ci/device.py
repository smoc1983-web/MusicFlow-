"""Trusted, isolated ARM devices only. Never install a debug application or build a runner."""
import os
from pathlib import Path
import re
import secrets
import subprocess as sp
import tempfile

from release import code, require, sha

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
    if not passing(output):
        failures = re.findall(r'(?m)(?:^|Caused by: |stack=)([\w$.]+(?:Exception|Error))', output)
        frames = re.findall(r'at com\.musicflow\.app\.([\w.$<>]+\([\w.:-]+\))', output)
        print('Android failure:', failures[:4], frames[:5], flush=True)
        raise ValueError('Failed, skipped or missing Android test: '+test)


def installed(serial, pkg):
    path = adb(serial, 'shell','pm','path',pkg)
    require(path.startswith('package:') and '\n' not in path, 'Expected one installed APK')
    return path.removeprefix('package:')


def check(channel, serial, apk, runner, digest):
    import television
    tv = channel is television
    pkg = channel.PACKAGE
    version = channel.source()
    previous = channel.current()
    suffix = '-tv' if tv else ''
    require(code(previous) < code(version), 'Not an upgrade')
    require(sha(apk) == digest, 'Wrong candidate')
    channel.verify(apk, version)
    require(adb(serial,'shell','getprop','ro.product.cpu.abi').startswith('arm'), 'Native ARM required')
    if tv:
        require('android.software.leanback' in adb(serial,'shell','pm','list','features'), 'Not Android TV')
    with tempfile.TemporaryDirectory() as temp:
        prior = Path(temp)/'previous.apk'
        adb(serial, 'pull', installed(serial, pkg), str(prior))
        channel.verify(prior, previous, baseline=True)
        record = channel.api('releases/tags/v'+previous+suffix)
        asset = next(a for a in record['assets'] if a['name'] ==
                     (channel.filename(previous) if tv else f'MusicFlow_{previous}.apk'))
        require(asset['digest'] == 'sha256:'+sha(prior), 'Installed baseline differs from channel')
    marker = secrets.token_hex(16)
    upgrade = 'com.musicflow.app.OfficialUpgradeAndroidTest#'
    require('Success' in adb(serial,'install','-r','-t',str(runner)), 'Runner installation failed')
    try:
        run(serial, pkg, upgrade+'beforeUpgrade', marker=marker, expectedPackage=pkg)
        require('Success' in adb(serial,'install','-r',str(apk)), 'In-place installation failed')
        path = installed(serial, pkg)
        require(adb(serial,'shell','sha256sum',path).split()[0] == digest, 'Installed bytes differ')
        started = adb(serial,'shell','am','start','-W','-n',pkg+'/com.musicflow.app.MainActivity')
        require('Status: ok' in started, 'Launch failed')
        run(serial, pkg, upgrade+'afterUpgrade', marker=marker, previous=previous+suffix,
            version=version+suffix, bytes=apk.stat().st_size)
        if tv:
            for case in methods('TelevisionAndroidTest','tvAndroidTest'):
                if case.endswith('#armPackageExplainsIncompatibleX86Bridge'):
                    bridge = os.environ.get('MUSICFLOW_TV_X86_SERIAL')
                    if bridge:
                        require('Success' in adb(bridge,'install','-r',str(apk)), 'Bridge TV installation failed')
                        require(adb(bridge,'shell','sha256sum',installed(bridge,pkg)).split()[0] == digest,
                                'Different TV APK on x86 bridge')
                        require('Success' in adb(bridge,'install','-r','-t',str(runner)), 'Bridge runner failed')
                        try:
                            run(bridge, pkg, case)
                        finally:
                            adb(bridge,'uninstall',pkg+'.test')
                else:
                    run(serial, pkg, case)
        else:
            tests = sp.check_output(['python3','scripts/verify-android-results.py','selection','all'],text=True)
            for case in tests.strip().split(','):
                run(serial, pkg, case)
            for cls in PHONE:
                for case in methods(cls):
                    run(serial, pkg, case)
        require(sha(apk) == digest and adb(serial,'shell','sha256sum',installed(serial,pkg)).split()[0] == digest,
                'Artifact changed during checks')
    finally:
        require('Success' in adb(serial,'uninstall',pkg+'.test'), 'Remove lab runner')
