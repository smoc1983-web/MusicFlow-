"""TV bridge coverage without sending a signed instrumentation module to GitHub."""
import os
from pathlib import Path
import time
import xml.etree.ElementTree as ET
from device import adb, installed
from release import require, sha
from television import PACKAGE, filename, source
import subprocess as sp


def focus(serial, previous=None):
    for _ in range(10):
        time.sleep(1)
        if 'dumped to' not in adb(serial,'shell','uiautomator','dump','/sdcard/focus.xml'):
            continue
        tree = ET.fromstring(adb(serial,'exec-out','cat','/sdcard/focus.xml'))
        for node in tree.iter('node'):
            if node.get('package') == PACKAGE and node.get('focused') == 'true':
                bounds = node.get('bounds')
                if bounds and bounds != previous:
                    return bounds
    raise RuntimeError('No visible TV focus change')


serial = sp.check_output(['adb','get-serialno'],text=True).strip()
require(serial.startswith('emulator-'), 'Only a disposable Android TV emulator')
apk = Path('verified/tv') / filename(source())
digest = sha(apk)
require(digest == os.environ['VERIFIED_SHA'], 'Wrong TV candidate')
require('Success' in adb(serial,'install',str(apk)), 'TV bridge installation failed')
require(adb(serial,'shell','sha256sum',installed(serial,PACKAGE)).split()[0] == digest, 'Wrong installed TV APK')
require('Status: ok' in adb(serial,'shell','am','start','-W','-n',PACKAGE+'/com.musicflow.app.MainActivity'), 'Launch failed')
start = focus(serial)
adb(serial,'shell','input','keyevent','KEYCODE_DPAD_DOWN')
next_item = focus(serial,start)
adb(serial,'shell','input','keyevent','KEYCODE_DPAD_UP')
require(focus(serial,next_item)==start, 'TV focus did not return')
Path('tv-smoke.sha').write_text(digest)
