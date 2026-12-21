"""Reuse a completed main build only for delivery tooling fixes, never application changes."""
import json
import os
from pathlib import Path
import re
import subprocess as sp

from release import api, require

ALLOWED = {'scripts/ci/arm-host.sh', '.github/workflows/android-apk.yml', '.github/workflows/release-signed-musicflow.yml'}
ALLOWED.update('scripts/ci/'+name+'.py' for name in (
    'emulator_delivery', 'resume', 'test_resume', 'workflow_matrix', 'publish_channels',
    'release', 'television', 'device'))
CHECKS = ('plan', 'targets / native', 'targets / phone / check', 'targets / tv / check',
          'targets / required', 'required')


def same_source(source, head):
    require(all(re.fullmatch('[a-f0-9]{40}', s) for s in (source,head)), 'Invalid commit')
    sp.run(['git','merge-base','--is-ancestor',source,head], check=True)
    changes = sp.check_output(['git','diff','--no-renames','--name-only','-z',source,head]).decode()
    require(set(changes.split('\0')[:-1]) <= ALLOWED, 'Changed build or application requires fresh checks')


def eligible(run, jobs):
    require(run['head_branch']=='main' and run['event']=='push' and run['status']=='completed'
            and run['conclusion']=='failure' and run['path']=='.github/workflows/release-signed-musicflow.yml'
            and run['head_commit']['message'].startswith('[emulator-release] '), 'Not a failed main delivery')
    outcomes = {j['name']:j['conclusion'] for j in jobs}
    require(len(jobs)==len(outcomes) and all(outcomes.get('checks / '+n)=='success' for n in CHECKS)
            and outcomes.get('device')=='failure' and outcomes.get('publish')=='skipped',
            'Original check missing, failed, or publication attempted')


def main():
    message=json.loads(Path(os.environ['GITHUB_EVENT_PATH']).read_text())['head_commit']['message']
    m=re.match(r'^\[emulator-release\] resume ([1-9][0-9]*)\b',message)
    require(m and os.environ['GITHUB_REF']=='refs/heads/main' and os.environ['GITHUB_EVENT_NAME']=='push'
            and os.environ['GITHUB_REPOSITORY']=='smoc1983-web/MusicFlow-', 'Invalid resume request')
    path='actions/runs/'+m[1]
    run=api(path)
    eligible(run,api(path+'/jobs?per_page=100')['jobs'])
    source=run['head_sha']
    same_source(source,os.environ['GITHUB_SHA'])
    artifacts=api(path+'/artifacts?per_page=100')['artifacts']
    for target in ('phone','tv'):
        for prefix in ('preflight','harness','notices'):
            wanted=f'{prefix}-{target}-{source}'
            matches=[a for a in artifacts if a['name']==wanted and not a['expired']]
            require(len(matches)==1 and matches[0]['workflow_run']['head_sha']==source, 'Missing '+wanted)
    with open(os.environ['GITHUB_OUTPUT'],'a') as out:
        print('source='+source, 'run='+m[1], sep='\n', file=out)
    print('Reusing checked phone and TV builds from',source,'run',m[1])


if __name__=='__main__':
    main()
