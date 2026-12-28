"""Upgrade and remote checks on a fresh disposable TV emulator only."""
import hashlib,io,json,os,re,subprocess,sys,time,wave
from pathlib import Path
from xml.etree import ElementTree as ET

pkg='com.musicflow.preview.tv.dev'
proof=Path('signed-proof')
proof.mkdir(exist_ok=True)
def adb(*args,data=None):
    return subprocess.check_output(['adb',*args],input=data,timeout=80)
def shell(*args):
    return adb('shell',*args).decode().strip()
def key(k):
    shell('input','keyevent','KEYCODE_'+k)
    time.sleep(.65)
def dump():
    for _ in range(4):
        msg=shell('uiautomator','dump','/sdcard/ab-tv-state.xml')
        if 'dumped to' in msg:
            data=adb('exec-out','cat','/sdcard/ab-tv-state.xml')
            (proof/'last.xml').write_bytes(data)
            return ET.fromstring(data)
        time.sleep(1)
    raise RuntimeError(msg)
def node(text):
    for _ in range(4):
        tree=dump()
        for x in tree.iter('node'):
            if x.get('package')==pkg and text in x.get('text',''):
                return x
        time.sleep(.7)
    raise AssertionError((text,[x.get('text') for x in tree.iter('node') if x.get('text')][:25]))
def tap(text):
    item=node(text)
    x,y,r,b=map(int,re.findall(r'\d+',item.get('bounds')))
    shell('input','tap',str((x+r)//2),str((y+b)//2))
    time.sleep(.9)
def shot(name):
    (proof/(name+'.png')).write_bytes(adb('exec-out','screencap','-p'))
def install(file,sha,code):
    assert hashlib.sha256(Path(file).read_bytes()).hexdigest()==sha
    assert b'Success' in adb('install','-r',file)
    assert 'versionCode='+code+' ' in shell('dumpsys','package',pkg)
    installed=shell('pm','path',pkg).removeprefix('package:')
    assert shell('sha256sum',installed).split()[0]==sha
    assert 'MainActivity' in shell('cmd','package','resolve-activity','--brief','-a','android.intent.action.MAIN','-c','android.intent.category.LEANBACK_LAUNCHER','-p',pkg)
    print('Installed exact',code,sha,flush=True)
def launch():
    assert 'Status: ok' in shell('am','start','-W','-n',pkg+'/com.musicflow.app.MainActivity')
    time.sleep(2)
    node('Открыть чарт')
def stop():
    shell('am','force-stop',pkg)
def write(path,data):
    # Shell v2 with no PTY propagates the command's status, even for binary input.
    assert re.fullmatch(r'[a-z0-9_/.]+',path)
    adb('shell','-T',f"run-as {pkg} sh -c 'cat > {path}'",data=data)
    raw=adb('exec-out','run-as',pkg,'cat',path)
    assert raw==data,(path,len(raw),len(data))
    print("Verified synthetic fixture",path,len(raw),flush=True)
def prefs(name='musicflow'):
    return ET.fromstring(adb('exec-out','run-as',pkg,'cat','shared_prefs/'+name+'.xml'))
def read(key):
    return prefs().findtext("string[@name='"+key+"']")
def expect(mode):
    for _ in range(12):
        if read('tv_performance_mode')==mode:return
        time.sleep(.25)
    raise AssertionError(('expected',mode,'actual',read('tv_performance_mode')))
def check_saved():
    assert read('ui_theme')=='OBSIDIAN_GLASS'
    assert json.loads(read('favorites'))==favorites
    assert prefs('musicflow_cinema_user_urls_v4').find("long[@name='position-97']").get('value')=='71234'
    assert prefs('musicflow_tv_hub_v1').findtext("set[@name='favorites']/string")=='local|demo'
def focused():
    for item in dump().iter('node'):
        if item.get('focused')=='true' and item.get('package')==pkg:
            return ' '.join(n.get('text','') for n in item.iter('node')).strip()
    return ''
def panel():
    # A tap leaves Android in touch mode. Move fully into the left rail before
    # navigating to Settings. Never press OK until the intended item has focus.
    for _ in range(3):key('DPAD_LEFT')
    rail=['Главная','Поиск','Музыка','Радио','Кино','ТВ','Торренты','Избранное','Настройки']
    current=focused()
    print('Rail focus',current,flush=True)
    assert current in rail,current
    for _ in range(rail.index(current),len(rail)-1):key('DPAD_DOWN')
    assert focused()=='Настройки'
    key('DPAD_CENTER')
    node('Производительность')
    start=focused()
    print('Settings focus',start,flush=True)
    if start.startswith('Продолжать с места остановки'):
        key('DPAD_UP')
    elif start=='Оформление':
        key('DPAD_DOWN')
    selected=focused()
    assert selected=='Производительность',selected
    key('DPAD_CENTER')
    node('Автоматический')
    node('Стандартный')
    print('Profile focus',focused(),flush=True)
def media():
    tap('Избранное')
    node('TV fixture')
    tap('TV fixture')
    def playing(state):
        for _ in range(16):
            raw=shell('dumpsys','media_session')
            for block in raw.split('package=')[1:]:
                if block.startswith(pkg) and re.search(r'PlaybackState \{state=(?:[A-Z_]+\()?'+state+r'\b',block):return
            time.sleep(.5)
        (proof/'media.txt').write_text(raw)
        raise AssertionError('MediaSession state '+state)
    playing('3')
    key('MEDIA_PAUSE')
    playing('2')
    key('MEDIA_PLAY')
    playing('3')
    print('Preserved local favorite started, paused and resumed via MediaSession',flush=True)
assert shell('getprop','ro.kernel.qemu')=='1'
assert 'android.software.leanback' in shell('pm','list','features')
assert 'arm' in shell('getprop','ro.product.cpu.abilist')
assert pkg not in shell('pm','list','packages',pkg)
uri='content://'+pkg+'.diagnostics/musicflow_diagnostics/demo.wav'
favorites=[dict(id='local:'+uri,title='TV fixture',artist='MusicFlow',stream=uri,collectionTitle='Local',durationSec=120)]
try:
    install('previous.apk',os.environ['PREVIOUS_SHA'],'805')
    launch()
    stop()
    # Synthetic local-only records in the previous install. No reset or uninstall.
    data=prefs()
    data.find("string[@name='ui_theme']").text='OBSIDIAN_GLASS'
    for previous in data.findall("string[@name='favorites']"):data.remove(previous)
    ET.SubElement(data,'string',name='favorites').text=json.dumps(favorites)
    write('shared_prefs/musicflow.xml',ET.tostring(data))
    write('shared_prefs/musicflow_cinema_user_urls_v4.xml',b'<map><long name="position-97" value="71234" /></map>')
    write('shared_prefs/musicflow_tv_hub_v1.xml',b'<map><set name="favorites"><string>local|demo</string></set></map>')
    buf=io.BytesIO()
    with wave.open(buf,'wb') as sound:
        sound.setparams((1,2,8000,0,'NONE','NONE'))
        sound.writeframes((b'\x00\x01'*16+b'\x00\xff'*16)*30000)
    shell('run-as',pkg,'mkdir','-p','files/logs')
    write('files/logs/demo.wav',buf.getvalue())
    check_saved()
    launch()
    tap('Избранное')
    node('TV fixture')
    check_saved()
    print("Previous version displays and retains fixture",flush=True)
    stop()
    install(os.environ['APK'],os.environ['SIGNED_SHA'],'806')
    launch()
    check_saved()
    assert read('tv_performance_mode') is None
    print('Upgrade retained all records and default mode',flush=True)
    tap('Торренты')
    node('для x86')
    key('BACK')
    node('Открыть чарт')
    panel()
    assert focused()=='Автоматический'
    key('DPAD_DOWN')
    assert focused()=='Lite'
    key('DPAD_CENTER')
    expect('LITE')
    node('Активен Lite')
    print("Lite verified",flush=True)
    shot('lite')
    key('BACK')
    node('Производительность')
    restored=focused()
    assert restored=='Производительность',restored
    key('DPAD_CENTER')
    node('Активен Lite')
    key('DPAD_DOWN')
    key('DPAD_CENTER')
    expect('STANDARD')
    node('Активен стандартный режим')
    shot('standard')
    key('DPAD_UP')
    key('DPAD_CENTER')
    expect('LITE')
    stop()
    launch()
    panel()
    node('Активен Lite')
    expect('LITE')
    assert focused()=='Lite'
    key('DPAD_UP')
    key('DPAD_CENTER')
    expect('AUTO')
    check_saved()
    media()
    print('PASS 805 -> 806, data, D-pad, all profiles, cold restart, ARM/x86 guard',flush=True)
except Exception:
    shot('failure')
    (proof/'crash.txt').write_text(shell('logcat','-d','-b','crash')[-3000:])
    raise
