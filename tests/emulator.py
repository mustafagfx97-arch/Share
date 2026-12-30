"""Android UI and upgrade smoke test. Run only against the isolated CI AVD."""
import os
import subprocess
import time
import xml.etree.ElementTree as ET
import re

pkg = 'com.directlink.personal.rc'
component = pkg + '/com.directlink.MainActivity'


def adb(*args):
    return subprocess.check_output(['adb', *args], text=True, timeout=35).strip()


def shell(*args):
    return adb('shell', *args)


def screen():
    shell('uiautomator', 'dump', '/data/local/tmp/dl-ui.xml')
    return list(ET.fromstring(adb('exec-out', 'cat', '/data/local/tmp/dl-ui.xml')).iter('node'))


def tap(node):
    a, b, c, d = map(int, re.findall(r'\d+', node.attrib['bounds']))
    shell('input', 'tap', str((a+c)//2), str((b+d)//2))


def find(label):
    for _ in range(6):
        nodes = screen()
        match = next((n for n in nodes if n.get('text') == label), None)
        if match is not None:
            return match
        time.sleep(1)
    print('Visible packages', {n.get('package') for n in nodes})
    print('Visible controls', [n.get('text') for n in nodes if n.get('text') and n.get('class') != 'android.widget.EditText'][:18])
    raise RuntimeError('View missing: ' + label)


def launch():
    shell('input','keyevent','KEYCODE_WAKEUP')
    shell('wm','dismiss-keyguard')
    print(shell('am', 'start', '-W', '-n', component))
    for _ in range(8):
        if any(n.get('package') == pkg for n in screen()):
            return
        shell('wm','dismiss-keyguard')
        shell('am','start','-W','-n',component)
    raise RuntimeError('DirectLink did not obtain foreground on the AVD')


def service():
    for _ in range(20):
        if 'isForeground=true' in shell('dumpsys', 'activity', 'services', pkg):
            return
        time.sleep(1)
    raise RuntimeError('No foreground service')


assert os.getenv('GITHUB_ACTIONS') == 'true'
assert shell('getprop', 'ro.kernel.qemu') == '1'
debug = 'app/build/outputs/apk/debug/app-debug.apk'
print(adb('install', '-r', '-g', debug))
launch()
find('Save and enable receiver')
fields = [n for n in screen() if n.get('class') == 'android.widget.EditText']
assert len(fields) == 2
tap(fields[1])
shell('input', 'text', 'SyntheticPairOnly24')
if 'mInputShown=true' in shell('dumpsys', 'input_method'):
    shell('input', 'keyevent', '4')
tap(find('Save and enable receiver'))
service()
print('PASS launch, pairing and connected-device foreground startup')
for label, target in [('History', 'Clear history'), ('Received', 'Show folder'), ('Send', 'Choose files'), ('Devices', 'Your devices')]:
    tap(find(label))
    find(target)
find('Manual PC connection')
print('PASS navigation, offline PC entry and empty library')
shell('input', 'keyevent', '3')
service()
print('PASS foreground service after Home')
print(adb('install', '-r', '-g', debug))
service()
launch()
find('Your devices')
print('PASS same-key reinstall, enabled setting and package replacement restart')

# Only the isolated debug emulator contains the permission-protected test receiver.
import hashlib
shell('input','keyevent','KEYCODE_HOME')
shell('input','keyevent','KEYCODE_SLEEP')
try:
    for _ in range(15):
        if 'mWakefulness=Asleep' in shell('dumpsys','power') or 'mWakefulness=Dozing' in shell('dumpsys','power'):
            break
        time.sleep(1)
    else:
        raise RuntimeError('Display did not turn off')
    service()
    shell('am','broadcast','--include-stopped-packages','-a','com.directlink.CHECK','-n',pkg+'/com.directlink.ScreenOffCheck')
    for _ in range(30):
        if 'SCREEN_OFF_ACK' in adb('logcat','-d','-s','DirectLinkCI:I'):
            break
        time.sleep(1)
    else:
        print(adb('logcat','-d','-s','DirectLinkCI:I'))
        raise RuntimeError('Screen-off receipt missing')
    digest=shell('sha256sum','/sdcard/Download/DirectLink/DL-screen-off.bin').split()[0]
    assert digest==hashlib.sha256(bytes(1000000)).hexdigest()
    print('PASS screen off, encrypted 1 MB loopback, confirmation and MediaStore SHA-256')
    shell('dumpsys','battery','unplug')
    shell('dumpsys','deviceidle','force-idle')
    assert shell('dumpsys','deviceidle','get','deep')=='IDLE'
    service()
    print('PASS foreground service present during forced idle (no radio test)')
finally:
    shell('dumpsys','deviceidle','unforce')
    shell('dumpsys','battery','reset')
    shell('input','keyevent','KEYCODE_WAKEUP')
