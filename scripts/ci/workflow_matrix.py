"""Offline exercise of the actual YAML gates. Requires PyYAML. Never dispatches a workflow."""
import re, os, yaml,subprocess as sp,itertools
from pathlib import Path
def load(name):
    return yaml.load(Path('.github/workflows/'+name+'.yml').read_text(), Loader=yaml.BaseLoader)
a,b,c,r=map(load,['android-apk','android-build','android-target','release-signed-musicflow'])
assert a['on']['push']['branches-ignore']==r['on']['push']['branches']==['main']
assert a['on']['pull_request']['branches']==['main']
assert 'github.event.pull_request.head.repo.full_name != github.repository' in a['jobs']['plan']['if']
assert r['jobs']['checks']['uses'].endswith('/android-apk.yml')
assert b['concurrency']['cancel-in-progress']=='true' and 'github.ref' in b['concurrency']['group']
assert 'concurrency' not in r and r['jobs']['publish']['concurrency']['cancel-in-progress']=='false'
assert all(b['jobs'][name]['if']==f"inputs.{name} == 'true'" for name in ('phone','tv'))
assert c['jobs']['check']['steps'][-2]['if']=="inputs.candidate != ''"
assert 'gradle' not in str(r['jobs']['publish']).lower()
assert len(re.findall(r"\bassembleRelease\b", str([a,b,c,r])))==1
assert all(x not in str([a,b,c,r]) for x in ('assembleDebug', 'connectedDebugAndroidTest','assembleDebugAndroidTest',':app:clean'))
n=0
def run(job,**env):
    global n
    n+=1
    return sp.run(['bash','-e','-c',job['steps'][-1]['run']],env={**os.environ,**env},capture_output=True).returncode==0
states=['success','skipped','cancelled','failure']
for phone,tv,res in itertools.product(['true','false'],['true','false'],states):
    assert run(a['jobs']['required'],PLAN='success',PHONE=phone,TV=tv,BUILDS=res)==(res==('skipped' if phone==tv=='false' else 'success'))
resume=dict(PLAN='success',PHONE='true',TV='true',BUILDS='skipped', REUSE='123',SOURCE='a'*40,
            MOBILE_VERSION='0.8.8',TV_VERSION='0.8.6')
assert run(a['jobs']['required'],**resume)
for bad in [dict(SOURCE=''),dict(PLAN='failure'),dict(BUILDS='failure'),dict(TV_VERSION=''),dict(PHONE='false')]:
    assert not run(a['jobs']['required'],**{**resume,**bad})
assert 'vars.MUSICFLOW_ARM_LAB' in r['jobs']['device']['if']
assert 'vars.MUSICFLOW_ARM_LAB' in a['jobs']['targets']['with']['candidate']
assert 'vars.MUSICFLOW_ARM_LAB' in a['jobs']['targets']['with']['tv_candidate']
assert 'needs.release-gate.result' in r['jobs']['publish']['if']
assert r['jobs']['device']['concurrency']['cancel-in-progress']=='false'
assert ':app:assembleReleaseAndroidTest' in str(c)
assert 'verified/' == r['jobs']['device']['steps'][-1]['with']['path']
assert 'preflight-' in c['jobs']['check']['steps'][-1]['with']['name']
for phone,tv,device,bridge in itertools.product(['','0.8.8'],['','0.8.6'],states,states):
    env=dict(CHECKS='success',PHONE=phone,TV=tv,TV_REQUIRED='true' if tv else 'false',
             DEVICE=device,TV_EMULATOR=bridge,PHONE_SHA='1'*64 if phone else '',
             TV_SHA='2'*64 if tv else '',TV_INSTALLED='2'*64 if tv else '')
    expected=(device==('success' if phone or tv else 'skipped') and bridge==('success' if tv else 'skipped'))
    def check(**overrides):
        return run(r['jobs']['release-gate'],**{**env,**overrides})
    assert check()==expected,env
    assert not check(CHECKS='failure')
    if phone:
        assert not check(PHONE_SHA='')
        if not tv:
            assert not check(TV_REQUIRED='true')
    if tv:
        assert not check(TV_INSTALLED='3'*64)
        assert not check(TV_SHA='')
print('Workflow routing, single assembly, serialized publisher and',n,'gate outcomes PASS')
