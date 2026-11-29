#!/usr/bin/env python3
"""Standard-library static test of MyAI brand integration (not an Android runtime test)."""
from pathlib import Path
import sys,xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parent.parent
res=ROOT/'app/src/main/res'
files=[
    'drawable-nodpi/myai_app_icon_art.png',
    'drawable-nodpi/myai_splash_background.png',
    'drawable-nodpi/myai_in_app_wordmark.png',
    'drawable-nodpi/myai_adaptive_launcher_foreground.png',
]
errors=[]
for f in files:
    p=res/f
    if not p.exists() or p.stat().st_size < 1000:errors.append(f'missing asset: {f}')
for d in ('mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi'):
    for f in ('ic_launcher.png','ic_launcher_round.png'):
        if not (res/f'mipmap-{d}'/f).exists(): errors.append(f'missing mipmap-{d}/{f}')
for f in ('AndroidManifest.xml',):
    try: ET.parse(ROOT/'app/src/main'/f)
    except Exception as e: errors.append(f'XML invalid {f}: {e}')
for p in list(res.rglob('*.xml')):
    try:ET.parse(p)
    except Exception as e:errors.append(f'XML invalid {p}: {e}')
src=(ROOT/'app/src/main/java/com/example/MyAiSplashScreen.kt').read_text()
vm=(ROOT/'app/src/main/java/com/example/StartupViewModel.kt').read_text()
chat=(ROOT/'app/src/main/java/com/example/ui/screens/ChatScreen.kt').read_text()
drawer=(ROOT/'app/src/main/java/com/example/ui/components/MyAiMinimalDrawer.kt').read_text()
for expected in ('R.drawable.myai_splash_background','state.fraction','state.message','state.error','startup_real_progress','startup_percent'):
    if expected not in src:errors.append(f'splash missing: {expected}')
for expected in ('AppPreferencesManager(context).settingsFlow.first()', 'openHelper.writableDatabase.query("SELECT 1")','root.mkdirs()','ready = true'):
    if expected not in vm:errors.append(f'startup VM real check missing: {expected}')
for expected in ('myai_in_app_header_logo','myai_in_app_welcome_logo','InstalledModelPicker','empty_greeting_message','empty_greeting_title'):
    if expected not in chat:errors.append(f'chat missing: {expected}')
if 'MyAiBrandWordmark' not in drawer: errors.append('drawer missing wordmark')
if errors:
    print('FAIL:')
    for e in errors: print(' -',e)
    sys.exit(1)
print('PASS: assets, mipmaps, XML parsing, startup milestones, chat model picker and wordmark references')
print('NOTE: Compile and on-device verification are still required.')
