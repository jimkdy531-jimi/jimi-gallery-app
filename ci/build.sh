#!/usr/bin/env bash
# GitHub Actions 용 릴리스 빌드 (지미 갤러리 v2.2.4)
# 서명 키는 저장소에 넣지 않는다.
#   - 시크릿 JIMI_KEYSTORE_BASE64/JIMI_KEYSTORE_PASSWORD 가 있으면 그 키로 서명
#   - 없으면 Gradle 기본(debug) 키로 빌드해 '빌드 성공'을 확인하고, 배포용 APK 는
#     배포 담당이 릴리스 키로 다시 서명해 올린다.
set -euo pipefail

APP_VERSION="2.2.4"
APK_NAME="Jimi-Gallery-v${APP_VERSION}.apk"

if [ -n "${JIMI_KEYSTORE_BASE64:-}" ] && [ -n "${JIMI_KEYSTORE_PASSWORD:-}" ]; then
  echo "::group::keystore (release key)"
  KS="${RUNNER_TEMP:-/tmp}/jimi-gallery-release.p12"
  printf '%s' "$JIMI_KEYSTORE_BASE64" | base64 -d > "$KS"
  chmod 600 "$KS"
  export JIMI_KEYSTORE_FILE="$KS"
  export JIMI_KEY_ALIAS="jimigallery"
  keytool -list -keystore "$KS" -storetype PKCS12 -storepass "$JIMI_KEYSTORE_PASSWORD" | head -3
  echo "::endgroup::"
else
  echo "::notice::서명 시크릿이 없어 기본(debug) 키로 빌드합니다. 배포 APK 는 릴리스 키로 다시 서명합니다."
fi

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

echo "::group::lint"
gradle :app:lintRelease --no-daemon --console=plain
echo "::endgroup::"

echo "::group::gradle assembleRelease"
gradle :app:assembleRelease --no-daemon --console=plain
echo "::endgroup::"

mkdir -p out
cp app/build/outputs/apk/release/app-release.apk "out/${APK_NAME}"
# .github/workflows/build-apk.yml 의 'Upload artifact' 경로는 App 권한(workflows)이 없어
# 저장소에서 직접 바꿀 수 없다. 예전 이름으로도 같은 파일을 복사해 워크플로가 깨지지 않게 한다.
# (워크플로를 v1.0.1 이름으로 바꾸면 이 줄은 지워도 된다)
cp "out/${APK_NAME}" "out/Jimi-Gallery-v1.0.0.apk"
"$ANDROID_HOME"/build-tools/34.0.0/apksigner verify --print-certs "out/${APK_NAME}" | head -3
ls -l out
sha256sum "out/${APK_NAME}"
