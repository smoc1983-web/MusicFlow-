"""Offline exercise of the actual YAML gates. Requires PyYAML. Never dispatches a workflow."""
import os, yaml,subprocess as sp,itertools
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
assert str([a,b,c,r]).count(':app:assembleRelease')==1
assert all(x not in str([a,b,c,r]) for x in ('assembleDebug', 'connectedDebugAndroidTest','assembleDebugAndroidTest',':app:clean'))
n=0
def run(job,**env):
    global n
    n+=1
    return sp.run(['bash','-e','-c',job['steps'][-1]['run']],env={**os.environ,**env},capture_output=True).returncode==0
states=['success','skipped','cancelled','failure']
for phone,tv,res in itertools.product(['true','false'],['true','false'],states):
    assert run(a['jobs']['required'],PLAN='success',PHONE=phone,TV=tv,BUILDS=res)==(res==('skipped' if phone==tv=='false' else 'success'))
for version,sign,device in itertools.product(['','0.8.8'],states,states):
    assert run(r['jobs']['release-gate'],CHECKS='success',VERSION=version,SIGN=sign,DEVICE=device,EXPECTED='1'*64,VERIFIED='1'*64)==(sign==device==('success' if version else 'skipped'))
assert not run(r['jobs']['release-gate'],CHECKS='success',VERSION='0.8.8',SIGN='success',DEVICE='success',EXPECTED='1'*64,VERIFIED='2'*64)
print('Workflow routing, single assembly, serialized publisher and',n,'gate outcomes PASS')
