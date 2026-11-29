#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -f "$HOME/MyAI-LocalDream/env.sh" ]]; then source "$HOME/MyAI-LocalDream/env.sh"; fi
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
export ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-$ANDROID_SDK_ROOT/ndk/28.2.13676358}"
export QNN_SDK_ROOT="${QNN_SDK_ROOT:-$HOME/MyAI-LocalDream/sdk/qairt/2.51.0.260929}"
export LOCAL_DREAM_REPO="${LOCAL_DREAM_REPO:-$HOME/Downloads/MyAI_Mac_CPP_Setup/local-dream-full}"
echo "========== MyAI Mac diagnostics =========="
echo "Project        : $ROOT"
echo "LocalDream Git : $LOCAL_DREAM_REPO"
echo "Android SDK    : $ANDROID_SDK_ROOT"
echo "Android NDK    : $ANDROID_NDK_ROOT"
echo "Qualcomm QNN   : $QNN_SDK_ROOT"
errors=0
check() { if [[ -e "$1" ]]; then echo "[OK] $2"; else echo "[THIEU] $2 -> $1"; errors=$((errors+1)); fi; }
for cmd in git cmake ninja java python3 rustup; do if command -v "$cmd" >/dev/null; then echo "[OK] $cmd"; else echo "[THIEU] $cmd"; errors=$((errors+1)); fi; done
check "$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" 'Android NDK CMake toolchain'
check "$ANDROID_SDK_ROOT/platforms/android-36" 'Android API 36'
check "$LOCAL_DREAM_REPO/.git" 'Local Dream complete Git repo (not snapshot ZIP)'
check "$QNN_SDK_ROOT/include/QNN" 'Qualcomm QNN headers'
check "$QNN_SDK_ROOT/examples/QNN/SampleApp/SampleApp" 'QNN SampleApp'
check "$QNN_SDK_ROOT/lib/aarch64-android/libQnnHtp.so" 'QNN Android ARM64 shared library'
for f in LICENSE.pdf NOTICE.txt QNN_NOTICE.txt; do check "$QNN_SDK_ROOT/$f" "QNN notice $f"; done
if [[ -d "$LOCAL_DREAM_REPO/.git" ]]; then
 echo 'Local Dream commit:'; git -C "$LOCAL_DREAM_REPO" rev-parse HEAD || true
 echo 'Missing submodules (prefix - indicates not initialized):'
 git -C "$LOCAL_DREAM_REPO" submodule status --recursive | grep '^-' || true
fi
if [[ -d "$QNN_SDK_ROOT" ]]; then
 echo 'QNN HTP stub versions:'; find "$QNN_SDK_ROOT/lib/aarch64-android" -maxdepth 1 -name 'libQnnHtpV*Stub.so' -print 2>/dev/null | sed 's,.*/,,' | sort || true
fi
printf '\nHoan thanh: %s muc con thieu (muc can thiet cho full native build)\n' "$errors"
if [[ $errors -gt 0 ]]; then exit 2; fi
