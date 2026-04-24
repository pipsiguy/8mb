#!/usr/bin/env bash
set -euo pipefail

ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
CMDLINE_VER="11076708"

if [ ! -d "$ANDROID_HOME/cmdline-tools/latest" ]; then
  echo "==> Installing Android command-line tools..."
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  cd "$ANDROID_HOME/cmdline-tools"
  curl -fsSLO "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_VER}_latest.zip"
  unzip -q "commandlinetools-linux-${CMDLINE_VER}_latest.zip"
  mv cmdline-tools latest
  rm "commandlinetools-linux-${CMDLINE_VER}_latest.zip"
fi

export ANDROID_HOME
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"

if [ ! -d "$ANDROID_HOME/platforms/android-34" ] || [ ! -d "$ANDROID_HOME/build-tools/34.0.0" ]; then
  echo "==> Installing Android SDK packages..."
  yes | sdkmanager --licenses >/dev/null 2>&1 || true
  sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
fi

PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$PROJECT_DIR"

if [ ! -f keystore/debug.keystore ]; then
  echo "==> Generating debug keystore..."
  mkdir -p keystore
  keytool -genkey -noprompt -keystore keystore/debug.keystore \
    -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US"
fi

echo "sdk.dir=$ANDROID_HOME" > local.properties

echo "==> Building release APK..."
./gradlew --no-daemon :app:assembleRelease

APK="$PROJECT_DIR/app/build/outputs/apk/release/app-release.apk"
echo ""
if [ -f "$APK" ]; then
  echo "APK ready: $APK"
  du -h "$APK"
else
  echo "Build finished but APK not found at expected path." >&2
  exit 1
fi
