#!/usr/bin/env bash
set -euo pipefail

ALLOW_UNTAGGED="${ALLOW_UNTAGGED:-0}"
TARGET_TAG="${TARGET_TAG:-}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${ROOT_DIR}"

if [[ ! -f "version.properties" ]]; then
  echo "错误：缺少 version.properties" >&2
  exit 1
fi

VERSION_NAME="$(grep -E '^versionName=' version.properties | head -n 1 | cut -d'=' -f2- | tr -d '\r[:space:]')"
VERSION_CODE="$(grep -E '^versionCode=' version.properties | head -n 1 | cut -d'=' -f2- | tr -d '\r[:space:]')"
if [[ -z "${VERSION_NAME}" || -z "${VERSION_CODE}" ]]; then
  echo "错误：version.properties 格式无效" >&2
  exit 1
fi
TAG="v${VERSION_NAME}"

GIT_TAG="$(git describe --tags --exact-match 2>/dev/null || true)"
CHECK_TAG="${TARGET_TAG:-${GIT_TAG}}"
if [[ -n "${CHECK_TAG}" ]]; then
  if [[ "${CHECK_TAG}" != "${TAG}" && "${ALLOW_UNTAGGED}" != "1" ]]; then
    echo "错误：目标标签 (${CHECK_TAG}) 与 version.properties (${TAG}) 不一致" >&2
    exit 1
  fi
  echo "已校验标签：${TAG} (versionCode=${VERSION_CODE})"
elif [[ "${ALLOW_UNTAGGED}" == "1" ]]; then
  echo "提示：未提供精确匹配的 Git Tag，按 version.properties 生成 ${TAG} (versionCode=${VERSION_CODE})"
else
  echo "错误：当前 HEAD 无精确匹配的 Git Tag（期望 ${TAG}），拒绝生成正式发布产物（手动触发或调试请设置 ALLOW_UNTAGGED=1）" >&2
  exit 1
fi

V7A_SRC="app/build/outputs/apk/release/app-armeabi-v7a-release.apk"
ARM64_SRC="app/build/outputs/apk/release/app-arm64-v8a-release.apk"
if [[ ! -f "${V7A_SRC}" || ! -f "${ARM64_SRC}" ]]; then
  echo "错误：未找到分架构 Release APK 产物（${V7A_SRC} / ${ARM64_SRC}）" >&2
  exit 1
fi

rm -rf dist
mkdir -p dist

V7A_NAME="JellyLiteTV-${TAG}-armeabi-v7a.apk"
ARM64_NAME="JellyLiteTV-${TAG}-arm64-v8a.apk"
cp "${V7A_SRC}" "dist/${V7A_NAME}"
cp "${ARM64_SRC}" "dist/${ARM64_NAME}"

calc_sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    shasum -a 256 "$1" | awk '{print $1}'
  fi
}

calc_size() {
  if stat -c %s "$1" >/dev/null 2>&1; then
    stat -c %s "$1"
  else
    wc -c < "$1" | tr -d '[:space:]'
  fi
}

V7A_SHA="$(calc_sha256 "dist/${V7A_NAME}")"
V7A_SIZE="$(calc_size "dist/${V7A_NAME}")"
ARM64_SHA="$(calc_sha256 "dist/${ARM64_NAME}")"
ARM64_SIZE="$(calc_size "dist/${ARM64_NAME}")"

CHANGELOG_RAW=""
if [[ -f "RELEASE_NOTES.md" ]]; then
  CHANGELOG_RAW="$(cat RELEASE_NOTES.md)"
fi

has_python3() {
  command -v python3 >/dev/null 2>&1 && python3 -c 'import json,sys' >/dev/null 2>&1
}

json_escape() {
  if has_python3; then
    python3 -c 'import json,sys; print(json.dumps(sys.stdin.read(), ensure_ascii=False))'
  else
    awk 'BEGIN{ORS=""} {
      gsub(/\\/,"\\\\");
      gsub(/"/,"\\\"");
      gsub(/\r/,"");
      gsub(/\t/,"\\t");
      if (NR > 1) printf "\\n";
      printf "%s", $0
    } END{printf ""}' | sed 's/^/"/;s/$/"/'
  fi
}

CHANGELOG_JSON="$(printf '%s' "${CHANGELOG_RAW}" | json_escape)"

cat > dist/update.json <<EOF
{
  "versionCode": ${VERSION_CODE},
  "versionName": "${VERSION_NAME}",
  "tag": "${TAG}",
  "changelog": ${CHANGELOG_JSON},
  "apks": {
    "armeabi-v7a": {
      "file": "${V7A_NAME}",
      "sha256": "${V7A_SHA}",
      "size": ${V7A_SIZE}
    },
    "arm64-v8a": {
      "file": "${ARM64_NAME}",
      "sha256": "${ARM64_SHA}",
      "size": ${ARM64_SIZE}
    }
  }
}
EOF

if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  {
    echo "tag=${TAG}"
    echo "version_name=${VERSION_NAME}"
    echo "version_code=${VERSION_CODE}"
  } >> "${GITHUB_OUTPUT}"
fi

echo "发布产物打包完成："
ls -lh dist/
