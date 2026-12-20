"""One trusted job per release. Keys stay on the isolated lab machine."""
import os
from pathlib import Path
import shutil
import subprocess as sp
import tempfile

import device
import release
import television
from release import require, sha, tool


def sign(prefix, source, dest):
    # Both files use the installed application identity. Never fall back to debug signing.
    alias = os.environ[prefix+'KEY_ALIAS']
    store = os.environ[prefix+'KEYSTORE']
    sp.run([tool('apksigner'), 'sign', '--ks',store,'--ks-key-alias',alias,
            '--ks-pass','env:'+prefix+'STORE_PASSWORD','--key-pass','env:'+prefix+'KEY_PASSWORD',
            '--v1-signing-enabled','false','--v2-signing-enabled','true','--v3-signing-enabled','true',
            '--v4-signing-enabled','false','--out',dest,source],check=True,stderr=sp.DEVNULL)


def verify_target(target, version):
    channel = television if target == 'tv' else release
    require(version == channel.source(), 'Version mismatch')
    prefix = 'MUSICFLOW_'+target.upper()+'_'
    serial = os.environ[prefix+'SERIAL']
    preflight = Path('preflight-'+target+'-'+os.environ['GITHUB_SHA'])
    unsigned = preflight/'app-release-unsigned.apk'
    require((preflight/'commit').read_text().strip() == os.environ['GITHUB_SHA'], 'Stale artifact')
    out = Path('verified') / target
    out.mkdir(parents=True,exist_ok=False)
    apk = out/(television.filename(version) if target == 'tv' else f'MusicFlow_{version}.apk')
    sign(prefix, unsigned, apk)
    channel.verify(apk, version)
    digest = sha(apk)
    with tempfile.TemporaryDirectory(dir=os.environ['RUNNER_TEMP']) as tmp:
        runner = Path(tmp)/'runner.apk'
        sign(prefix, preflight/'runner.apk', runner)
        device.check(channel,serial,apk,runner,digest)
    archive = f'MusicFlow_{version}-third-party-sources.zip'
    shutil.copyfile(preflight/archive,out/archive)
    shutil.copyfile(preflight/'commit',out/'commit')
    (out/'SHA256SUMS.txt').write_text(''.join(f'{sha(f)}  {f.name}\n' for f in (apk,out/archive)))
    with open(os.environ['GITHUB_OUTPUT'],'a') as result:
        print(target+'='+digest,file=result)


if __name__ == '__main__':
    require(os.environ['GITHUB_REF']=='refs/heads/main' and os.environ['GITHUB_EVENT_NAME']=='push' and
            os.environ['GITHUB_REPOSITORY']=='smoc1983-web/MusicFlow-', 'Untrusted invocation')
    require(release.api('commits/main')['sha']==os.environ['GITHUB_SHA'],'Superseded release')
    for platform in ('phone','tv'):
        if version := os.environ[platform.upper()]:
            verify_target(platform,version)
