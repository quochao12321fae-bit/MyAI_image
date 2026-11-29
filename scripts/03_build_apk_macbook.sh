#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
if [[ -f "$HOME/MyAI-LocalDream/env.sh" ]]; then source "$HOME/MyAI-LocalDream/env.sh"; fi
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
if [[ ! -s app/src/main/jniLibs/arm64-v8a/libstable_diffusion_core.so ]]; then
 echo '[FAIL] Native core missing: run bash scripts/02_build_cpp_macbook.sh first.'; exit 2
fi
if [[ ! -s app/src/main/assets/qnnlibs/libQnnHtp.so ]]; then
 echo '[FAIL] QNN assets missing: cannot ship an NPU APK without runtime.'; exit 2
fi
[[ -f gradle/wrapper/gradle-wrapper.jar ]] || { echo '[FAIL] Gradle wrapper JAR absent'; exit 2; }
[[ -x gradlew ]] || chmod +x gradlew
if [[ ! -f "$ROOT/debug.keystore" ]]; then
  echo '[MyAI] Create persistent local debug keystore (kept for future upgrades)'
  "$JAVA_HOME/bin/keytool" -genkeypair -noprompt \
    -keystore "$ROOT/debug.keystore" -alias androiddebugkey \
    -storepass android -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
fi
if [[ ! -f local.properties ]]; then printf 'sdk.dir=%s\n' "$ANDROID_SDK_ROOT" > local.properties; fi
mkdir -p build-logs
LOG="$ROOT/build-logs/assembleDebug.log"
echo '[MyAI] Building Android debug APK...'
set +e
./gradlew --no-daemon :app:assembleDebug 2>&1 | tee "$LOG"
result=${PIPESTATUS[0]}
set -e
if [[ $result -ne 0 ]]; then
 echo "[FAIL] Gradle build failed; send $LOG for analysis."; exit "$result"
fi
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
[[ -s "$APK" ]] || { echo '[FAIL] Gradle returned success but APK not found'; exit 3; }
echo "[OK] Debug APK: $APK"
ls -lh "$APK"
if [[ "${1:-}" == '--install' ]]; then
 command -v adb >/dev/null || { echo '[FAIL] adb not installed'; exit 3; }
 adb devices
 adb install -r "$APK"
fi
