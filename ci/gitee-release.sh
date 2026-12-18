#!/usr/bin/env bash
set -euo pipefail

OWNER="zhi-ming-chenZzz"
REPO="jclient"
API_BASE="https://gitee.com/api/v5/repos/${OWNER}/${REPO}"

DRY_RUN="${DRY_RUN:-0}"
ALLOW_UNTAGGED="${ALLOW_UNTAGGED:-0}"
SKIP_SDK_SETUP="${SKIP_SDK_SETUP:-0}"
SKIP_BUILD="${SKIP_BUILD:-0}"
SKIP_KEYSTORE="${SKIP_KEYSTORE:-0}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${ROOT_DIR}"

TEMP_JKS=""
cleanup() {
  if [[ -n "${TEMP_JKS}" && -f "${TEMP_JKS}" ]]; then
    rm -f "${TEMP_JKS}"
  fi
}
trap cleanup EXIT

# 1. 读取 version.properties 并校验 Git Tag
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
if [[ -n "${GIT_TAG}" ]]; then
  if [[ "${GIT_TAG}" != "${TAG}" ]]; then
    echo "错误：当前 Git Tag (${GIT_TAG}) 与 version.properties (${TAG}) 不一致" >&2
    exit 1
  fi
  echo "已校验 Git Tag：${GIT_TAG} (versionCode=${VERSION_CODE})"
elif [[ "${DRY_RUN}" == "1" || "${ALLOW_UNTAGGED}" == "1" ]]; then
  echo "警告：当前 HEAD 无精确匹配的 Git Tag，使用目标标签 ${TAG}" >&2
else
  echo "错误：当前 HEAD 无精确匹配的 Git Tag（期望 ${TAG}），拒绝正式发布（调试可设置 DRY_RUN=1 或 ALLOW_UNTAGGED=1）" >&2
  exit 1
fi

# 2. 按需安装 Android SDK（支持 ~/android-sdk 缓存）
if [[ "${SKIP_SDK_SETUP}" != "1" ]]; then
  ANDROID_SDK_DIR="${HOME}/android-sdk"
  SDKMANAGER="${ANDROID_SDK_DIR}/cmdline-tools/latest/bin/sdkmanager"
  if [[ ! -x "${SDKMANAGER}" ]]; then
    echo "正在安装 Android cmdline-tools 到 ${ANDROID_SDK_DIR}..."
    mkdir -p "${ANDROID_SDK_DIR}/cmdline-tools"
    TMP_ZIP="$(mktemp /tmp/cmdline-tools-XXXXXX.zip)"
    TMP_UNZIP="$(mktemp -d /tmp/cmdline-unzip-XXXXXX)"
    curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip" -o "${TMP_ZIP}"
    unzip -q "${TMP_ZIP}" -d "${TMP_UNZIP}"
    rm -rf "${ANDROID_SDK_DIR}/cmdline-tools/latest"
    mv "${TMP_UNZIP}/cmdline-tools" "${ANDROID_SDK_DIR}/cmdline-tools/latest"
    rm -rf "${TMP_ZIP}" "${TMP_UNZIP}"
  fi
  export ANDROID_HOME="${ANDROID_SDK_DIR}"
  export ANDROID_SDK_ROOT="${ANDROID_SDK_DIR}"
  export PATH="${ANDROID_SDK_DIR}/platform-tools:${ANDROID_SDK_DIR}/cmdline-tools/latest/bin:${PATH}"

  if [[ ! -d "${ANDROID_SDK_DIR}/platforms/android-37.0" || ! -d "${ANDROID_SDK_DIR}/build-tools/37.0.0" ]]; then
    echo "正在接受 Android SDK 许可并安装 platform-tools / android-37.0 / build-tools 37.0.0..."
    set +o pipefail
    yes | "${SDKMANAGER}" --sdk_root="${ANDROID_SDK_DIR}" --licenses >/dev/null || true
    set -o pipefail
    "${SDKMANAGER}" --sdk_root="${ANDROID_SDK_DIR}" "platform-tools" "platforms;android-37.0" "build-tools;37.0.0"
  fi
fi

# 3. 解码签名密钥库（禁止用 debug 签名发布）
if [[ "${SKIP_KEYSTORE}" != "1" ]]; then
  for var_name in JCLIENT_KEYSTORE_B64 JCLIENT_KEYSTORE_PASSWORD JCLIENT_KEY_ALIAS JCLIENT_KEY_PASSWORD; do
    if [[ -z "${!var_name:-}" ]]; then
      echo "错误：缺少必需的签名环境变量 ${var_name}" >&2
      exit 1
    fi
  done
  TEMP_JKS="${RUNNER_TEMP:-/tmp}/jclient-release.jks"
  printf '%s' "${JCLIENT_KEYSTORE_B64}" | tr -d '\r\n ' | base64 -d > "${TEMP_JKS}"
  export JCLIENT_KEYSTORE_FILE="${TEMP_JKS}"
  echo "已准备正式签名密钥库 (${JCLIENT_KEYSTORE_FILE})"
fi

# 4. 构建签名 Release APK
if [[ "${SKIP_BUILD}" != "1" ]]; then
  chmod +x ./gradlew
  ./gradlew :app:assembleRelease --no-daemon --stacktrace
fi

# 5. 收集产物并生成 dist/update.json
V7A_SRC="app/build/outputs/apk/release/app-armeabi-v7a-release.apk"
ARM64_SRC="app/build/outputs/apk/release/app-arm64-v8a-release.apk"
if [[ ! -f "${V7A_SRC}" || ! -f "${ARM64_SRC}" ]]; then
  echo "错误：未找到分架构 Release APK 产物" >&2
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

# 6. Dry-Run 模式在此结束
if [[ "${DRY_RUN}" == "1" ]]; then
  echo "=== DRY_RUN 完成，产物列表 ==="
  ls -lh dist/
  echo "=== dist/update.json ==="
  cat dist/update.json
  exit 0
fi

# 7. 创建或查询 Gitee Release
if [[ -z "${RELEASE_TOKEN:-}" ]]; then
  echo "错误：缺少 RELEASE_TOKEN 环境变量" >&2
  exit 1
fi

extract_release_id() {
  if has_python3; then
    python3 -c 'import json,sys; d=json.load(sys.stdin); print(d.get("id",""))' 2>/dev/null || true
  else
    sed -n 's/^[[:space:]]*{[[:space:]]*"id":[[:space:]]*\([0-9][0-9]*\).*/\1/p' | head -n 1 || true
  fi
}

echo "查询标签 ${TAG} 是否已有发行版..."
GET_RESP_FILE="$(mktemp)"
GET_CODE="$(curl -sS -o "${GET_RESP_FILE}" -w "%{http_code}" \
  -H "Authorization: token ${RELEASE_TOKEN}" \
  "${API_BASE}/releases/tags/${TAG}")"

RELEASE_ID=""
if [[ "${GET_CODE}" == "200" ]]; then
  RELEASE_ID="$(cat "${GET_RESP_FILE}" | extract_release_id)"
fi
rm -f "${GET_RESP_FILE}"

if [[ -z "${RELEASE_ID}" ]]; then
  echo "创建新发行版 ${TAG}..."
  CREATE_PAYLOAD="$(cat <<EOF
{
  "access_token": "${RELEASE_TOKEN}",
  "tag_name": "${TAG}",
  "name": "JellyLite TV ${TAG}",
  "body": ${CHANGELOG_JSON},
  "target_commitish": "${GITEE_COMMIT:-master}",
  "prerelease": false
}
EOF
)"
  CREATE_RESP_FILE="$(mktemp)"
  CREATE_CODE="$(curl -sS -o "${CREATE_RESP_FILE}" -w "%{http_code}" \
    -X POST "${API_BASE}/releases" \
    -H "Content-Type: application/json" \
    -d "${CREATE_PAYLOAD}")"
  if [[ "${CREATE_CODE}" != "200" && "${CREATE_CODE}" != "201" ]]; then
    echo "错误：创建发行版失败 (HTTP ${CREATE_CODE})" >&2
    cat "${CREATE_RESP_FILE}" >&2
    rm -f "${CREATE_RESP_FILE}"
    exit 1
  fi
  RELEASE_ID="$(cat "${CREATE_RESP_FILE}" | extract_release_id)"
  rm -f "${CREATE_RESP_FILE}"
fi

if [[ -z "${RELEASE_ID}" ]]; then
  echo "错误：未能获取 Release ID" >&2
  exit 1
fi
echo "目标 Release ID: ${RELEASE_ID}"

# 8. 上传两个 APK 与 update.json（若同 Release 下已存在同名附件则先清理，支持幂等重跑）
delete_existing_asset_if_present() {
  local target_name="$1"
  if ! has_python3; then
    return 0
  fi
  local list_file
  list_file="$(mktemp)"
  local list_code
  list_code="$(curl -sS -o "${list_file}" -w "%{http_code}" \
    -H "Authorization: token ${RELEASE_TOKEN}" \
    "${API_BASE}/releases/${RELEASE_ID}/attach_files" || true)"
  if [[ "${list_code}" == "200" ]]; then
    local matched_ids
    matched_ids="$(python3 -c '
import json, sys
name = sys.argv[1]
items = json.load(sys.stdin)
if isinstance(items, list):
    for it in items:
        if isinstance(it, dict) and it.get("name") == name and it.get("id") is not None:
            print(it["id"])
' "${target_name}" < "${list_file}" 2>/dev/null || true)"
    for aid in ${matched_ids}; do
      echo "删除已有同名附件 ${target_name} (attach_file_id=${aid})..."
      curl -sS -X DELETE \
        -H "Authorization: token ${RELEASE_TOKEN}" \
        "${API_BASE}/releases/${RELEASE_ID}/attach_files/${aid}" >/dev/null || true
    done
  fi
  rm -f "${list_file}"
}

upload_asset() {
  local file_path="$1"
  local file_name
  file_name="$(basename "${file_path}")"
  delete_existing_asset_if_present "${file_name}"
  echo "上传附件 ${file_name}..."
  local resp_file
  resp_file="$(mktemp)"
  local http_code
  http_code="$(curl -sS -o "${resp_file}" -w "%{http_code}" \
    -X POST "${API_BASE}/releases/${RELEASE_ID}/attach_files" \
    -F "access_token=${RELEASE_TOKEN}" \
    -F "file=@${file_path}")"
  if [[ "${http_code}" != "200" && "${http_code}" != "201" ]]; then
    echo "错误：上传 ${file_name} 失败 (HTTP ${http_code})" >&2
    cat "${resp_file}" >&2
    rm -f "${resp_file}"
    exit 1
  fi
  rm -f "${resp_file}"
  echo "上传成功：${file_name} (HTTP ${http_code})"
}

upload_asset "dist/${V7A_NAME}"
upload_asset "dist/${ARM64_NAME}"
upload_asset "dist/update.json"

echo "发行版 ${TAG} 发布完成。"
