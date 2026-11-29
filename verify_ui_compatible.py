#!/usr/bin/env python3
"""Read-only structural checks; does not substitute for Gradle or Android device tests."""
from pathlib import Path
import sys,hashlib,json,re
root=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else Path(__file__).resolve().parent
manifest=json.loads((root/'MINIMAL_UI_CHANGELOG_COMPATIBLE.json').read_text(encoding='utf-8'))
fail=[]
def check(name,cond):
    print('[PASS]' if cond else '[FAIL]', name)
    if not cond:fail.append(name)
for relative,record in manifest.items():
    p=root/relative
    check('manifest '+relative, p.is_file() and (record['after_sha256'] is None or hashlib.sha256(p.read_bytes()).hexdigest()==record['after_sha256']))
a=(root/'app/src/main/java/com/example/MainActivity.kt').read_text()
d=(root/'app/src/main/java/com/example/ui/components/MyAiMinimalDrawer.kt').read_text()
c=(root/'app/src/main/java/com/example/ui/screens/ChatScreen.kt').read_text()
g=(root/'app/src/main/java/com/example/ui/screens/GalleryScreen.kt').read_text()
h=(root/'app/src/main/java/com/example/ui/screens/HistoryAndMemoryScreen.kt').read_text()
m=(root/'app/src/main/java/com/example/ui/screens/ModelManagerScreen.kt').read_text()
s=(root/'app/src/main/java/com/example/ui/screens/SettingsScreen.kt').read_text()
e=(root/'app/src/main/java/com/example/ui/screens/MyAiFeatureStatusScreen.kt').read_text()
v=(root/'app/src/main/java/com/example/viewmodel/MyAiViewModel.kt').read_text()
check('new drawer WIRED to actual MainActivity', 'MyAiMinimalDrawer(' in a and 'import com.example.ui.components.MyAiMinimalDrawer' in a)
check('old drawer widget REMOVED', 'NavigationDrawerItem(' not in a)
for menu,tag in [('New Chat','drawer_new_chat'),('Scheduled','drawer_scheduled'),('Gallery','drawer_gallery'),('Plugin','drawer_plugins'),('Explore','drawer_explore')]:
    check('menu '+menu, tag in d)
check('history & settings reachable', 'drawer_history' in d and 'drawer_settings' in d)
check('real history conversation callbacks', 'viewModel.openConversation(conversation)' in a)
check('real explore model catalog', 'viewModel.navigateTo(MainDestination.MODELS)' in a)
check('unsupported scheduler/plugin not faked', 'chưa có trình cài plugin' in e and 'chưa có bộ lập lịch' in e)
check('new destinations wired', 'MainDestination.SCHEDULED, MainDestination.PLUGINS -> MyAiFeatureStatusScreen' in a and 'SCHEDULED("Đã lên lịch")' in v)
check('latest message button', 'jump_to_latest_button' in c)
check('avoid duplicate keyboard inset padding', '.imePadding()' not in c)
check('IME adjustResize kept in manifest', 'android:windowSoftInputMode="adjustResize"' in (root/'app/src/main/AndroidManifest.xml').read_text())
check('gallery multi-select preserved', 'selectedIds' in g and 'exportGalleryImages(selectedImages)' in g and 'shareGalleryImages(selectedImages)' in g)
check('localized menu + feature statuses', 'uiCopy(language' in d and 'uiCopy(language' in e)
check('history, model management, settings kept', 'HistoryAndMemoryScreen(' in h and 'ModelManagerScreen(' in m and 'SettingsScreen(' in s)
check('app id preserved','applicationId = "com.aistudio.myai.npuxqk"' in (root/'app/build.gradle.kts').read_text())
check('Gradle wrapper files present', (root/'gradlew').is_file() and (root/'gradle/wrapper/gradle-wrapper.jar').is_file())
print(f'VALIDATION: {len(fail)} structural failures; Android compilation/device tests NOT performed.')
sys.exit(1 if fail else 0)
