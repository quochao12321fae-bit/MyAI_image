#!/usr/bin/env python3
"""Standard-library static test of MyAI brand integration (not an Android runtime test)."""
from pathlib import Path
import sys,xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parent.parent
res=ROOT/'app/src/main/res'
errors=[]
android = '{http://schemas.android.com/apk/res/android}'
app = ET.parse(res.parent/'AndroidManifest.xml').find('application')
code = res.parent/'java/com/example'
design = (code/'ui/components/MyAiDesignSystem.kt').read_text()
service = (code/'engine/LocalDreamBackendService.kt').read_text()
for attr in ('icon', 'roundIcon'):
    icon = app.attrib[android + attr].split('/')[-1]
    layers = ET.parse(res/'mipmap-anydpi-v26'/f'{icon}.xml')
    for layer in ('background', 'foreground', 'monochrome'):
        name = layers.find(layer).attrib[android + 'drawable'].split('/')[-1]
        path = res/'drawable'/f'{name}.xml'
        if not path.is_file():
            errors.append(f'missing launcher layer: {path}')
        elif layer == 'background':
            color = ET.parse(path).find('solid').attrib[android + 'color'].split('/')[-1]
            if f'colorResource(R.color.{color})' not in design:
                errors.append('badge background differs from launcher')
        elif layer == 'foreground' and f'painterResource(R.drawable.{name})' not in design:
            errors.append('badge foreground differs from launcher')
        elif layer == 'monochrome' and f'R.drawable.{name}' not in service:
            errors.append('notification differs from monochrome launcher')
for p in list(res.rglob('*.xml')):
    try:ET.parse(p)
    except Exception as e:errors.append(f'XML invalid {p}: {e}')
src=(ROOT/'app/src/main/java/com/example/MyAiSplashScreen.kt').read_text()
vm=(ROOT/'app/src/main/java/com/example/StartupViewModel.kt').read_text()
chat=(ROOT/'app/src/main/java/com/example/ui/screens/ChatScreen.kt').read_text()
drawer=(ROOT/'app/src/main/java/com/example/ui/components/MyAiMinimalDrawer.kt').read_text()
for expected in ('MyAiAppBadge(','state.fraction','state.message','state.error','startup_real_progress','startup_percent'):
    if expected not in src:errors.append(f'splash missing: {expected}')
for expected in ('AppPreferencesManager(context).settingsFlow.first()', 'openHelper.writableDatabase.query("SELECT 1")','root.mkdirs()','ready = true'):
    if expected not in vm:errors.append(f'startup VM real check missing: {expected}')
for expected in ('myai_in_app_header_logo','myai_in_app_welcome_logo','InstalledModelPicker','empty_greeting_message','empty_greeting_title'):
    if expected not in chat:errors.append(f'chat missing: {expected}')
progress = chat.split('private fun ActiveGenerationProgressCard(', 1)[1].split('\n}', 1)[0]
if 'MyAiAppBadge(' not in progress or 'onClick = onCancel' not in progress:
    errors.append('generation card missing launcher badge or cancel action')
if 'MyAiBrandWordmark' not in drawer: errors.append('drawer missing wordmark')
if errors:
    print('FAIL:')
    for e in errors: print(' -',e)
    sys.exit(1)
print('PASS: assets, mipmaps, XML parsing, startup milestones, chat model picker and wordmark references')
print('NOTE: Compile and on-device verification are still required.')
