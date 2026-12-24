#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -f "$HOME/MyAI-LocalDream/env.sh" ]]; then source "$HOME/MyAI-LocalDream/env.sh"; fi
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
export ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-$ANDROID_SDK_ROOT/ndk/28.2.13676358}"
export QNN_SDK_ROOT="${QNN_SDK_ROOT:-$HOME/MyAI-LocalDream/sdk/qairt/2.51.0.260929}"
export LOCAL_DREAM_REPO="${LOCAL_DREAM_REPO:-$HOME/Downloads/MyAI_Mac_CPP_Setup/local-dream-full}"
export PATH="$ROOT/scripts/toolchain:$HOME/.cargo/bin:$PATH"
export RUSTUP_TOOLCHAIN=1.84.0
[[ -d "$LOCAL_DREAM_REPO/.git" ]] || { echo "[THIEU] Original full Git repository: $LOCAL_DREAM_REPO"; exit 2; }
[[ -f "$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" ]] || { echo '[THIEU] NDK r28c'; exit 2; }
[[ -f "$QNN_SDK_ROOT/lib/aarch64-android/libQnnHtp.so" ]] || { echo '[THIEU] QNN SDK, configure QNN_SDK_ROOT'; exit 2; }
for f in "$QNN_SDK_ROOT/LICENSE.pdf" "$QNN_SDK_ROOT/NOTICE.txt" "$QNN_SDK_ROOT/QNN_NOTICE.txt"; do
 [[ -f "$f" ]] || { echo "[THIEU] QNN license/notice: $f"; exit 2; }
done
printf '[MyAI] Local Dream commit: '; git -C "$LOCAL_DREAM_REPO" rev-parse HEAD
printf '[MyAI] Synchronizing pinned dependencies from this exact Git commit...\n'
# Pin the core API contract to the files already integrated in MyAI.
for relative in src/main.cpp src/RequestParser.hpp src/QnnRuntime.hpp include/DitEngine.h; do
  if ! cmp -s "$ROOT/app/src/main/cpp/$relative" "$LOCAL_DREAM_REPO/app/src/main/cpp/$relative"; then
    if [[ "$relative" == "src/RequestParser.hpp" ]] &&
       grep -Fq "Decode an SDXL image/mask into the fixed 1024 canvas" "$ROOT/app/src/main/cpp/$relative"; then
      echo "[MyAI] Intentional RequestParser overlay: preserve SDXL reference framing."
      continue
    fi
    echo "[WARNING] Native source differs from MyAI snapshot: $relative"
    if [[ "${MYAI_ALLOW_SOURCE_MISMATCH:-0}" != '1' ]]; then
      echo 'Stop: obtain matching Local Dream source revision, or carefully verify and set MYAI_ALLOW_SOURCE_MISMATCH=1.'
      exit 2
    fi
  fi
done
git -C "$LOCAL_DREAM_REPO" submodule sync --recursive
git -C "$LOCAL_DREAM_REPO" submodule update --init --recursive
if git -C "$LOCAL_DREAM_REPO" submodule status --recursive | grep -q '^[-+]'; then
 echo 'Dependency missing/modified: inspect git submodule status --recursive'; exit 2
fi
cd "$LOCAL_DREAM_REPO/app/src/main/cpp"
# The master snapshot's CMakePresets hardcodes /data/android-ndk-r28 for Linux.
# Temporarily replace ONLY the two build configs with Mac-compatible equivalents
# from this MyAI package, restore both when this script exits.
BACKUP_DIR="$(mktemp -d)"
cp -p CMakePresets.json "$BACKUP_DIR/CMakePresets.json"
cp -p CMakeLists.txt "$BACKUP_DIR/CMakeLists.txt"
cp -p src/RequestParser.hpp "$BACKUP_DIR/RequestParser.hpp"
restore_configs() {
  cp -p "$BACKUP_DIR/CMakePresets.json" "$LOCAL_DREAM_REPO/app/src/main/cpp/CMakePresets.json"
  cp -p "$BACKUP_DIR/CMakeLists.txt" "$LOCAL_DREAM_REPO/app/src/main/cpp/CMakeLists.txt"
  cp -p "$BACKUP_DIR/RequestParser.hpp" "$LOCAL_DREAM_REPO/app/src/main/cpp/src/RequestParser.hpp"
  rm -rf "$BACKUP_DIR"
}
trap restore_configs EXIT
# Overlay only the reviewed MyAI-owned parser change; the external checkout is
# restored by the EXIT trap so this build never leaves the user's submodule dirty.
cp "$ROOT/app/src/main/cpp/src/RequestParser.hpp" src/RequestParser.hpp
cp "$ROOT/app/src/main/cpp/CMakePresets.json" CMakePresets.json
cp "$ROOT/app/src/main/cpp/CMakeLists.txt" CMakeLists.txt
echo '[MyAI] CMake configure (macOS compatibility overlay, original files preserved)'
cmake --preset android-release
JOBS="${MYAI_BUILD_JOBS:-$(sysctl -n hw.logicalcpu 2>/dev/null || echo 4)}"
echo "[MyAI] Build C++ core with $JOBS jobs"
cmake --build --preset android-release --parallel "$JOBS"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
ASSETS="$ROOT/app/src/main/assets"
mkdir -p "$JNI" "$ASSETS/qnnlibs" "$ASSETS/licenses/qnn-2.51.0.260929"
CORE="$PWD/build/android/bin/arm64-v8a/libstable_diffusion_core.so"
[[ -s "$CORE" ]] || { echo "[FAIL] Core not produced at $CORE"; exit 3; }
cp -f "$CORE" "$JNI/"
[[ -f build/android/qnnlibs/libQnnHtp.so ]] || { echo '[FAIL] QNN assets not staged by CMake'; exit 3; }
# Do not leave old binaries from prior SDK releases mixed in with new QNN binaries.
find "$ASSETS/qnnlibs" -maxdepth 1 -type f -name '*.so' -delete
cp -f build/android/qnnlibs/*.so "$ASSETS/qnnlibs/"
cp -f build/android/qnn-notices/* "$ASSETS/licenses/qnn-2.51.0.260929/"
if [[ "${BUILD_DIT:-0}" == '1' ]]; then
 [[ -d "${HEXAGON_SDK_ROOT:-}/tools" ]] || { echo '[THIEU] HEXAGON_SDK_ROOT (DiT requires Hexagon SDK)'; exit 3; }
 echo '[MyAI] Building optional DiT + Hexagon skels'
 bash dit/build.sh
 mkdir -p "$ASSETS/ditlibs"
 cp -f dit/build/android/lib/arm64-v8a/libdit_engine.so "$JNI/"
 cp -f dit/build/android/sdcpp/ggml/src/ggml-hexagon/libggml-htp-v{79,81,85}.so "$ASSETS/ditlibs/"
else
 echo '[MyAI] DiT skipped: set BUILD_DIT=1 and HEXAGON_SDK_ROOT to build it later.'
fi
MANIFEST="$ROOT/NATIVE_BUILD_MANIFEST.txt"
{
 echo "Local Dream revision: $(git -C "$LOCAL_DREAM_REPO" rev-parse HEAD)"
 echo 'QNN SDK expected revision: 2.51.0.260929'
 echo "NDK: $ANDROID_NDK_ROOT"
 echo 'Generated at: '"$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
 echo "DiT built: ${BUILD_DIT:-0}"
 echo 'SHA256:'
 shasum -a 256 "$JNI"/*.so "$ASSETS/qnnlibs"/*.so
} > "$MANIFEST"
echo "[OK] Core staged: $JNI/libstable_diffusion_core.so"
echo "[OK] QNN runtime staged: $ASSETS/qnnlibs"
echo '[NEXT] bash scripts/03_build_apk_macbook.sh'
