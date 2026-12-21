"""Reconcile before upload and verify public downloads. No packaging in this job."""
import os
from pathlib import Path
import subprocess as sp
import tempfile
import release
import television

commit = os.environ.get('SOURCE_SHA') or os.environ['GITHUB_SHA']

for target,channel in [('PHONE',release), ('TV',television)]:
    version = os.environ[target]
    if not version:
        continue
    digest = os.environ[target+'_SHA']
    os.environ['VERIFIED_SHA'] = digest
    release.require(channel.source() == version, 'Unexpected source version')
    stage = Path('verified') / target.lower()
    stage.rename('out')
    try:
        channel.publish(version,commit)
        name = television.filename(version) if target == 'TV' else f'MusicFlow_{version}.apk'
        tag = 'v'+version+('-tv' if target == 'TV' else '')
        with tempfile.TemporaryDirectory() as tmp:
            file = Path(tmp)/name
            url = f'https://github.com/smoc1983-web/MusicFlow-/releases/download/{tag}/{name}'
            sp.run(['curl','-fsL','--proto','=https','--retry','5','--retry-all-errors',
                    '--max-time','180','-o',file,url],check=True)
            release.require(release.sha(file)==digest,'Public APK differs from installed APK')
    finally:
        Path('out').rename(stage)
