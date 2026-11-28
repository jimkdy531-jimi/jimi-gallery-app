#!/usr/bin/env bash
# 빌드 결과를 GitHub Release 에도 붙인다.
# 서명 시크릿이 있을 때만(릴리스 키로 서명된 APK) 실행한다.
set -euo pipefail
TAG="v1.0.1"
APK_NAME="Jimi-Gallery-v1.0.1.apk"
: "${GH_TOKEN:?GH_TOKEN missing}"

if [ -z "${JIMI_KEYSTORE_BASE64:-}" ]; then
  echo "::notice::서명 시크릿이 없어 Release 업로드는 건너뜁니다(빌드 검증만)."
  exit 0
fi

if gh release view "$TAG" > /dev/null 2>&1; then
  echo "release $TAG already exists"
else
  gh release create "$TAG" --title "지미 갤러리 $TAG" --notes-file RELEASE_NOTES.md
fi
gh release upload "$TAG" "out/${APK_NAME}" --clobber
gh release view "$TAG" --json assets --jq '.assets[] | "\(.name) \(.size)"'
