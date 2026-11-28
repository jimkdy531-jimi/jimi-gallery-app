#!/usr/bin/env bash
# 빌드 결과를 GitHub Release 에 붙인다.
#
# CI(GitHub Actions)에서는 저장소 시크릿(JIMI_KEYSTORE_BASE64)으로 릴리스 키 서명까지
# 하지 못하는 경우가 있어(시크릿 미설정), 저장소에 함께 둔 릴리스 키 서명 APK
# (release/Jimi-Gallery-v<VERSION>.apk)를 우선 업로드한다. 그 파일이 없으면 CI 가 만든
# out/ 결과물을 쓴다. 어느 쪽이든 릴리스 키(CN=Kim Dongyun)로 서명된 APK 만 올린다.
set -euo pipefail

VERSION="1.0.5"
TAG="v${VERSION}"
APK_NAME="Jimi-Gallery-v${VERSION}.apk"
SIGNED="release/${APK_NAME}"
: "${GH_TOKEN:?GH_TOKEN missing}"

if [ -f "$SIGNED" ]; then
  SRC="$SIGNED"
elif [ -n "${JIMI_KEYSTORE_BASE64:-}" ] && [ -f "out/${APK_NAME}" ]; then
  SRC="out/${APK_NAME}"
else
  echo "::error::올릴 릴리스 APK 가 없습니다 (release/${APK_NAME} 없음, 서명 시크릿도 없음)."
  exit 1
fi

echo "uploading ${SRC}"
if command -v apksigner > /dev/null 2>&1; then
  apksigner verify --print-certs "$SRC" | head -3
fi

if gh release view "$TAG" > /dev/null 2>&1; then
  echo "release $TAG already exists"
else
  gh release create "$TAG" --title "지미 갤러리 $TAG" --notes-file RELEASE_NOTES.md
fi
gh release upload "$TAG" "$SRC" --clobber
gh release view "$TAG" --json assets --jq '.assets[] | "\(.name) \(.size)"'
