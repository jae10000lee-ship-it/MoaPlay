#!/usr/bin/env bash
set +x
set -euo pipefail
umask 077
cd "$(dirname "$0")"
test -f project/build.sh || { echo 'project 폴더 바로 옆에 이 스크립트를 놓으세요.'; exit 2; }
for f in build/owner.p12 build/store.pass; do
  [[ -s "$f" ]] || { echo '기존 서명 파일 두 개가 필요합니다. 새 키 생성 없이 중단합니다.'; exit 3; }
done
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  test -z "$(git ls-files build/owner.p12 build/store.pass)" || { echo '키가 Git에 추적됩니다. 업로드 금지'; exit 3; }
  for f in build/owner.p12 build/store.pass; do
    git check-ignore -q "$f" || { echo '먼저 .gitignore에 /build/ 를 추가하세요.'; exit 3; }
  done
fi
export PATH="$PWD/tools/pip/cmake/data/bin:$PWD/tools/pip/bin:$PATH"
for tool in java curl unzip zip cmake ninja python3 make g++ xz;do
  command -v "$tool" >/dev/null || { echo "필요한 도구 $tool"; exit 2; }
done
expected=8746eb4802fbce55834eee940acfb6b2e1d185ab9ed8b352306a7c836bd19c29
if [[ "${1:-}" == --check ]];then echo '서명 파일 존재 확인 완료';exit 0;fi
if [[ -e build/pkg-arm64-v8a ]];then mv build/pkg-arm64-v8a "$(mktemp -d build/previous-XXXXXX)/";fi
bash project/setup.sh
bash project/engines.sh arm64-v8a
bash project/link.sh arm64-v8a
bash project/accelerate.sh
bash project/build.sh arm64-v8a
apk=build/pkg-arm64-v8a/MoaPlay.apk
tools/android-15/apksigner verify --print-certs "$apk" |grep -Fx "Signer #1 certificate SHA-256 digest: $expected"
tools/android-15/zipalign -c -P 16 4 "$apk"
sha256sum "$apk"
