"""One-time, offline APK signing exchange and device checks for the installed channels."""
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess as sp
import sys
import time

import device
import release
import television
from release import require, sha, tool
from device import adb, installed, methods, run


def requested(event, ref, message):
    return event == 'push' and ref == 'refs/heads/main' and message.startswith('[emulator-release] ')


def validate(targets, expected, actual):
    require(set(expected) == set(actual) == set(targets) and actual == expected and
            all(re.fullmatch('[a-f0-9]{64}', value) for value in actual.values()), 'Invalid installed digests')


def cases(platform):
    if platform == 'phone':
        selected = sp.check_output(['python3','scripts/verify-android-results.py','selection','all'],text=True)
        return selected.strip().split(',') + [case for cls in device.PHONE for case in methods(cls)]
    engine = ('#compressedEngineReadsPrivateVideo','#musicMovieTorrentAndRadio')
    return [case for case in methods('TelevisionAndroidTest','tvAndroidTest')
            if case.endswith(engine) == (platform == 'tv-engine')]


def initialize():
    from nacl.public import PrivateKey
    # One-use transport recipient only. No signing material is ever sent to CI.
    private = PrivateKey.generate()
    with open(Path(os.environ['RUNNER_TEMP'])/'recipient','xb') as f:
        os.chmod(f.name,0o600)
        f.write(bytes(private))
    message = json.loads(Path(os.environ['GITHUB_EVENT_PATH']).read_text())['head_commit']['message']
    require(requested(os.environ['GITHUB_EVENT_NAME'],os.environ['GITHUB_REF'],message),'Not approved')
    require(os.environ['GITHUB_REPOSITORY']=='smoc1983-web/MusicFlow-', 'Wrong repository')
    info = dict(key=bytes(private.public_key).hex(), sha=os.environ.get('SOURCE_SHA') or os.environ['GITHUB_SHA'],
                run=os.environ['GITHUB_RUN_ID'], attempt=os.environ['GITHUB_RUN_ATTEMPT'])
    files = {}
    for target in ('phone','tv'):
        if not os.environ[target.upper()]:
            continue
        base = Path('preflight-'+target+'-'+info['sha'])
        require((base/'commit').read_text().strip()==info['sha'],'Wrong preflight')
        files[target] = {n:sha(base/n) for n in ('app-release-unsigned.apk','runner.apk')}
    info['files'] = files
    Path('request.json').write_text(json.dumps(info))


def restore():
    from nacl.public import PrivateKey, SealedBox
    request = json.loads(Path('request.json').read_text())
    key = Path(os.environ['RUNNER_TEMP'])/'recipient'
    box = SealedBox(PrivateKey(key.read_bytes()))
    key.unlink()
    branch = 'delivery/response-'+request['run']+'-'+request['attempt']
    for i in range(90):
        result = sp.run(['gh','api','repos/smoc1983-web/MusicFlow-/contents/response.bin?ref='+branch,
                         '--jq','.content'],capture_output=True)
        if result.returncode == 0 and result.stdout.strip():
            break
        time.sleep(10)
    else:
        raise TimeoutError('No matching offline signatures received')
    response = json.loads(box.decrypt(base64.b64decode(b''.join(result.stdout.split()),validate=True)))
    require(response['request'] == request, 'Wrong recipient or version')
    for target, sources in request['files'].items():
        channel = television if target=='tv' else release
        version = channel.source()
        folder = Path('preflight-'+target+'-'+request['sha'])
        root = Path('verified')/target
        root.mkdir(parents=True)
        for name, old_sha in sources.items():
            src = folder/name
            require(sha(src)==old_sha,'Artifact changed')
            item = response[target][name]
            runner = name=='runner.apk'
            apk = Path(target+'-runner.apk') if runner else root/filename(target,version)
            sp.run(['zstd','-qd','--long=28','--patch-from='+str(src),'-o',apk],
                   input=base64.b64decode(item['patch'],validate=True), check=True)
            require(sha(apk)==item['sha'],'Signed file mismatch')
            if runner:
                proof = sp.check_output([tool('apksigner'),'verify','--print-certs',apk],text=True)
                require('Signer #1 certificate SHA-256 digest: '+channel.CERT in proof.splitlines(),
                        'Test certificate mismatch')
                identity = sp.check_output([tool('aapt'),'dump','badging',apk],text=True)
                require("package: name='"+channel.PACKAGE+".test'" in identity, 'Wrong runner')
            else:
                channel.verify(apk,version)
        archive = f'MusicFlow_{version}-third-party-sources.zip'
        shutil.copyfile(folder/archive,root/archive)
        shutil.copyfile(folder/'commit',root/'commit')
        (root/'SHA256SUMS.txt').write_text(''.join(f'{sha(f)}  {f.name}\n' for f in
                                            (root/filename(target,version),root/archive)))
        previous = channel.current()
        require(release.code(previous)<release.code(version),'Not newer than deployed version')
        tag = 'v'+previous+('-tv' if target=='tv' else '')
        oldname = filename(target,previous)
        sp.run(['gh','release','download',tag,'--pattern',oldname,'--dir','baseline'],check=True)
        prior = Path('baseline')/oldname
        channel.verify(prior,previous,baseline=True)
        asset = next(a for a in channel.api('releases/tags/'+tag)['assets'] if a['name']==oldname)
        require('sha256:'+sha(prior) == asset['digest'],'Baseline digest mismatch')
        Path(target+'-baseline').write_text(previous)


def filename(target,version):
    return television.filename(version) if target=='tv' else f'MusicFlow_{version}.apk'


def test(platform):
    serial = sp.check_output(['adb','get-serialno'],text=True).strip()
    if os.getenv('NATIVE_ARM') == 'true':
        require(serial=='127.0.0.1:5555' and os.environ['RUNNER_ENVIRONMENT']=='github-hosted'
                and os.uname().machine=='aarch64' and platform in ('phone','tv-engine')
                and adb(serial,'shell','getprop','ro.product.cpu.abi')=='arm64-v8a',
                'Expected disposable native ARM container')
    else:
        require(serial.startswith('emulator-'),'Disposable emulator only')
    tv = platform != 'phone'
    target = 'tv' if tv else 'phone'
    channel = television if tv else release
    pkg = channel.PACKAGE
    version = channel.source()
    prior = Path(target+'-baseline').read_text()
    apk = Path('verified')/target/filename(target,version)
    digest = sha(apk)
    suffix = '-tv' if tv else ''
    supported = adb(serial,'shell','getprop','ro.product.cpu.abilist')
    print('Emulator',platform,'ABI',supported,flush=True)
    if platform == 'tv':
        require('android.software.leanback' in adb(serial,'shell','pm','list','features'),'Not Android TV')
        adb(serial,'shell','settings','put','secure','show_ime_with_hard_keyboard','1')
    else:
        require('arm64-v8a' in supported, 'ARM64 bridge unavailable')
    for path in (Path('baseline')/filename(target,prior),Path(target+'-runner.apk')):
        require('Success' in adb(serial,'install','-t',str(path)), 'Install failed')
    marker = secrets.token_hex(16)
    upgrade = 'com.musicflow.app.OfficialUpgradeAndroidTest#'
    run(serial,pkg,upgrade+'beforeUpgrade',marker=marker,expectedPackage=pkg)
    require('Success' in adb(serial,'install','-r',str(apk)), 'Upgrade failed')
    def installed_sha():
        return adb(serial,'shell','sha256sum',installed(serial,pkg)).split()[0]
    require(installed_sha()==digest,'Installed APK mismatch')
    started = adb(serial,'shell','am','start','-W','-n',pkg+'/com.musicflow.app.MainActivity')
    require('Status: ok' in started,'Could not start app')
    run(serial,pkg,upgrade+'afterUpgrade',marker=marker,previous=prior+suffix,
        version=version+suffix,bytes=apk.stat().st_size)
    print(platform,'upgrade, history, updater passed',digest,flush=True)
    failed = []
    tests = cases(platform)
    for case in tests:
        adb(serial,'logcat','-c')
        try:
            if platform=='tv' and case.endswith('#launcherAtTvResolution'):
                adb(serial,'shell','wm','size','1280x720')
                adb(serial,'shell','wm','density','213')
                time.sleep(3)
            run(serial,pkg,case)
        except (ValueError,sp.SubprocessError):
            failed.append(case)
            crash = sp.run(['adb','-s',serial,'logcat','-b','crash','-d','-v','raw'],
                           text=True,capture_output=True,timeout=12).stdout
            print('Failed',case, re.findall(r'SIG[A-Z]+|[\w.]+(?:Exception|Error)|lib\w+\.so',crash)[:10],flush=True)
        finally:
            if platform=='tv' and case.endswith('#launcherAtTvResolution'):
                adb(serial,'shell','wm','size','reset')
                adb(serial,'shell','wm','density','reset')
                time.sleep(3)
    print(platform,'passed',len(tests)-len(failed),'of',len(tests),flush=True)
    require(not failed,'Failed Android checks: '+str(failed))
    require(installed_sha()==digest,'APK changed')
    Path(platform+'.proof').write_text(digest)


def prior_tv_proof(job, report, digest):
    checks = [s for s in job['steps'] if s['name']=='Android TV upgrade and D-pad controls']
    require(job['name']=='device' and job['head_sha']=='46802427c056d0183ca11d64e5673fcc174c1c5d'
            and job['run_id']==50726616808 and len(checks)==1 and checks[0]['conclusion']=='success',
            'Original Android TV job or D-pad step missing')
    start='tv upgrade, history, updater passed '+digest
    require(report.count(start)==1, 'Android TV installed a different file')
    section=report.split(start)[1]
    expected=cases('tv')
    end='tv passed '+str(len(expected))+' of '+str(len(expected))
    require(end in section, 'Incomplete Android TV coverage')
    body=section.split(end)[0]
    require('Failed com.musicflow' not in body and all(body.count(c)==1 for c in expected),
            'Missing or duplicate remote case')


def prior_tv():
    # The TV-only x86 bridge checks passed in a different step of the failed device job.
    # This evidence is scoped to the original build and cannot be used with a future APK.
    require(os.environ['SOURCE_SHA']=='d3c0467759bcb74541bc2a7fdfc0b1c1eea7174d','Different build')
    digest=sha(Path('verified/tv')/filename('tv',television.source()))
    path='actions/jobs/156531074187'
    report=sp.check_output(['gh','api','repos/smoc1983-web/MusicFlow-/'+path+'/logs'],text=True)
    prior_tv_proof(release.api(path),report,digest)
    Path('tv.proof').write_text(digest)
    print('All Android TV controls and in-place upgrade confirmed on identical APK',digest)


def finish():
    request = json.loads(Path('request.json').read_text())
    wanted = {t:sha(Path('verified')/t/filename(t,os.environ[t.upper()])) for t in request['files']}
    actual = {t:Path(t+'.proof').read_text() for t in request['files']}
    validate(request['files'],wanted,actual)
    if 'tv' in wanted:
        require(Path('tv-engine.proof').read_text()==wanted['tv'],'TV engine missing')
    with open(os.environ['GITHUB_OUTPUT'],'a') as out:
        for t,d in actual.items():
            print(t+'='+d, file=out)


if __name__ == '__main__':
    cmd = sys.argv[1]
    if cmd == 'test':
        test(sys.argv[2])
    else:
        {'init':initialize,'restore':restore,'finish':finish,'prior-tv':prior_tv}[cmd]()
