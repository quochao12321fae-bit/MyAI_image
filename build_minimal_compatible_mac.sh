#!/usr/bin/env bash
# Build existing Kotlin/Compose app, never uninstall or erase data.
set -euo pipefail
cd "$(dirname "$0")"
if ! command -v java >/dev/null 2>&1; then
  echo '[STOP] Chưa có JDK 17 hoặc 21'; exit 2
fi
if [[ ! -f ./debug.keystore ]]; then
  echo '[STOP] Thiếu debug.keystore GỐC trong thư mục dự án.'
  echo 'Hãy sao chép đúng keystore đã ký APK MyAI đang cài trên điện thoại.'
  echo 'Không tự tạo khóa mới hoặc gỡ ứng dụng để cài đè; có thể mất dữ liệu.'
  exit 3
fi
if [[ ! -d "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}" ]]; then
  echo '[STOP] Chưa tìm thấy Android SDK. Cài SDK trong Android Studio và cấu hình ANDROID_HOME.'
  exit 4
fi
python3 verify_ui_compatible.py .
chmod +x gradlew
./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon
APK=app/build/outputs/apk/debug/app-debug.apk
[[ -s "$APK" ]] || { echo '[STOP] Không có APK kết quả.'; exit 5; }
echo '[BUILT] APK: '"$(pwd)/$APK"
shasum -a 256 "$APK" 2>/dev/null || sha256sum "$APK"
if [[ "${1:-}" == '--install' ]]; then
  if ! command -v adb >/dev/null 2>&1; then
    export PATH="$HOME/Library/Android/sdk/platform-tools:$PATH"
  fi
  command -v adb >/dev/null 2>&1 || { echo '[STOP] Thiếu adb'; exit 6; }
  echo '[INSTALL] adb install -r (không gỡ, không xóa dữ liệu)'
  adb install -r "$APK"
  adb shell pm path com.aistudio.myai.npuxqk || true
fi
