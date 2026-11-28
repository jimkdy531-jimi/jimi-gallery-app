#!/usr/bin/env bash
# GitHub Actions 용 릴리스 빌드 (지미 갤러리 v1.0.0)
# 시크릿: JIMI_KEYSTORE_BASE64, JIMI_KEYSTORE_PASSWORD
set -euo pipefail

APP_VERSION="1.0.0"
APK_NAME="Jimi-Gallery-v${APP_VERSION}.apk"

echo "::group::keystore"
if [ -z "${JIMI_KEYSTORE_BASE64:-}" ]; then
  echo "::error::secret JIMI_KEYSTORE_BASE64 is missing"
  exit 1
fi
if [ -z "${JIMI_KEYSTORE_PASSWORD:-}" ]; then
  echo "::error::secret JIMI_KEYSTORE_PASSWORD is missing"
  exit 1
fi
KS="${RUNNER_TEMP:-/tmp}/jimi-gallery-release.p12"
printf '%s' "$JIMI_KEYSTORE_BASE64" | base64 -d > "$KS"
chmod 600 "$KS"
export JIMI_KEYSTORE_FILE="$KS"
export JIMI_KEY_ALIAS="jimigallery"
keytool -list -keystore "$KS" -storetype PKCS12 -storepass "$JIMI_KEYSTORE_PASSWORD" | head -5
echo "::endgroup::"

echo "::group::android sdk"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
if ! command -v sdkmanager > /dev/null 2>&1; then
  for d in "$ANDROID_HOME/cmdline-tools/latest/bin" "$ANDROID_HOME"/cmdline-tools/*/bin "$ANDROID_HOME/tools/bin"; do
    if [ -x "$d/sdkmanager" ]; then
      PATH="$d:$PATH"
      break
    fi
  done
  export PATH
fi
sdkmanager --version
yes | sdkmanager --licenses > /dev/null 2>&1 || true
sdkmanager "platforms;android-34" "build-tools;34.0.0" > /dev/null
echo "sdk.dir=$ANDROID_HOME" > local.properties
echo "::endgroup::"

echo "::group::unit tests"
cd "${GITHUB_WORKSPACE:-$(pwd)}"
gradle :app:testReleaseUnitTest --no-daemon --console=plain
echo "::endgroup::"

echo "::group::gradle assembleRelease"
gradle :app:assembleRelease --no-daemon --console=plain
echo "::endgroup::"

mkdir -p out
cp app/build/outputs/apk/release/app-release.apk "out/${APK_NAME}"
"$ANDROID_HOME"/build-tools/34.0.0/apksigner verify --print-certs "out/${APK_NAME}" | head -3
ls -l out
sha256sum "out/${APK_NAME}"
