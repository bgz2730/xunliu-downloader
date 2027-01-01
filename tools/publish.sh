#!/usr/bin/env bash
# 一键发版：提交 → 打 tag vX.Y.Z → 推送 → 本地编译 release APK → 校验签名 → 建 GitHub Release 上传。
#
# 用法：
#   tools/publish.sh "更新说明" [--apk <已编好的 apk>] [--notes <markdown 文件>]
#
# 说明：
#   · 不带 --apk 时会自己跑 ./gradlew assembleRelease（最稳，版本号一定和 tag 对得上）
#   · --notes 指定 Release 说明文件（一般用项目目录里的 更新说明-X.Y.Z.md）
#   · 想改成 GitHub Actions 云端出包：见 tools/ci/README.txt（需要 token 带 workflow 权限）
set -euo pipefail

MSG="${1:-}"
if [ -z "$MSG" ]; then
  echo "用法：tools/publish.sh \"本次更新说明\" [--apk <apk>] [--notes <md>]" >&2
  exit 1
fi
shift || true

APK=""
NOTES=""
while [ $# -gt 0 ]; do
  case "$1" in
    --apk)   APK="${2:-}"; shift 2 ;;
    --notes) NOTES="${2:-}"; shift 2 ;;
    *) echo "未知参数：$1" >&2; exit 1 ;;
  esac
done

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# ---------- 1. 版本号三处自检 ----------
VN=$(grep -E 'versionName' app/build.gradle | head -1 | sed -E 's/.*"([^"]+)".*/\1/')
VC=$(grep -E 'versionCode' app/build.gradle | head -1 | sed -E 's/[^0-9]//g')
TAG="v${VN}"
echo "版本：$VN（versionCode $VC），tag：$TAG"

git rev-parse "$TAG" >/dev/null 2>&1 && { echo "tag $TAG 已存在，先升版本号" >&2; exit 1; }
grep -q "VERSION_NAME = \"$VN\"" app/src/main/java/com/xunliu/downloader/AppConfig.java \
  || { echo "AppConfig.VERSION_NAME 与 build.gradle 不一致" >&2; exit 1; }
grep -q "VERSION_CODE = $VC" app/src/main/java/com/xunliu/downloader/AppConfig.java \
  || { echo "AppConfig.VERSION_CODE 与 build.gradle 不一致" >&2; exit 1; }
# 2.30.54 起对外品牌名改成 Git.App；这里两种都认，别因为改名把发版卡住
grep -qE ">(Git\.App|迅流下载$VN)<" app/src/main/res/values/strings.xml \
  || { echo "strings.xml 的 app_name 既不是 Git.App 也不是 迅流下载$VN" >&2; exit 1; }

# ---------- 2. 提交 + 打 tag + 推送 ----------
git add -A
# 2.30.419：公开仓库的硬闸。这两类文件一旦跟着提交推上去，就再也收不回来了：
#   · assets/ne_builtin_cookie.txt —— 内置会员账号的真实 Cookie（等于把号送人）
#   · 任何 .jks / keystore —— 发布签名私钥（等于把签名权送人）
BAD="$(git diff --cached --name-only | grep -Ei 'ne_builtin_cookie|(^|/)[^/]*\.jks$|\.keystore$' || true)"
if [ -n "$BAD" ]; then
  echo "拒绝发版：暂存区里有不该进公开仓库的文件：" >&2
  echo "$BAD" >&2
  echo "先把它们从暂存区撤下来（git restore --staged <文件>），或确认已在 .gitignore 里" >&2
  exit 1
fi
if git diff --cached --quiet; then
  echo "没有需要提交的改动，只推 tag"
else
  git commit -m "release: $TAG  $MSG"
fi
git tag -a "$TAG" -m "$TAG  $MSG"

BRANCH="$(git rev-parse --abbrev-ref HEAD)"
git push origin "$BRANCH"
git push origin "$TAG"

# ---------- 3. 出包 ----------
NAME="xunliu-${VN}-xl.apk"
if [ -z "$APK" ]; then
  export JAVA_HOME="${JAVA_HOME:-/home/user/Doubao/chats/38462129162302722/build_env/jdk17}"
  export ANDROID_HOME="${ANDROID_HOME:-/home/user/Doubao/chats/38462129162302722/build_env/sdk}"
  ./gradlew assembleRelease --no-daemon -q
  APK="app/build/outputs/apk/release/app-release.apk"
fi
[ -f "$APK" ] || { echo "找不到 APK：$APK" >&2; exit 1; }

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -n "$SDK" ] && [ -x "$SDK/build-tools/33.0.2/apksigner" ]; then
  "$SDK/build-tools/33.0.2/apksigner" verify --print-certs "$APK" | head -3
fi

# ---------- 4. 建 Release 并上传 ----------
# 下载用的文件名要好看：先复制成 xunliu-X.Y.Z-xl.apk 再传
# （不要用 gh 的 "file#label" 写法：老版本 gh 会把它拼成 "2.16.3-.apk" 这种怪名字）
STAGE="$(mktemp -d)"
cp "$APK" "$STAGE/$NAME"

# 源码包一起传（2.16.4 起强制要求）：Release 里除了 APK 必须有「这一版 tag 对应的源码」，
# 否则以后想复现某个版本就得去翻 tag 的历史（GitHub 自动生成的 Source code 只是快照，不带版本号）。
# 打包前先删构建产物，避免把 app/build 里的 class、中间 jar 塞进去。
SRC_NAME="xunliu-${VN}-source.zip"
# 2.30.419：删不掉不算错 —— gradle daemon 还攥着 dex 的 fuse 临时文件时 rm 会报
# Device or resource busy，原样会让整个发版脚本中断（release 还没建）。构建产物本来就不进源码包（zip 已 -x 排除）。
rm -rf app/build build .gradle 2>/dev/null || true
# 2.30.419：源码包也要排除敏感/冗余 —— Release 资产是公开可下载的，
# 以前这里只删了 build，结果是内置会员 Cookie 和签名 jks 一起被打进源码包。
( cd .. && rm -f "$SRC_NAME" && zip -qr "$SRC_NAME" "$(basename "$ROOT")" \
    -x "*/ne_builtin_cookie.txt" \
    -x "*/keystore/*" -x "*.jks" \
    -x "*/build/*" -x "*/.gradle/*" -x "*/.git/*" \
    -x "*.apk" -x "*source.zip" >/dev/null )
SRC_PATH="$(cd .. && pwd)/$SRC_NAME"
[ -f "$SRC_PATH" ] || { echo "源码包没生成：$SRC_PATH" >&2; exit 1; }
cp "$SRC_PATH" "$STAGE/$SRC_NAME"
echo "源码包：$SRC_NAME（$(du -h "$SRC_PATH" | cut -f1)）"

if [ -n "$NOTES" ] && [ -f "$NOTES" ]; then
  gh release create "$TAG" "$STAGE/$NAME" "$STAGE/$SRC_NAME" \
    --title "迅流下载 $VN" --notes-file "$NOTES"
else
  gh release create "$TAG" "$STAGE/$NAME" "$STAGE/$SRC_NAME" \
    --title "迅流下载 $VN" --notes "$MSG"
fi
rm -rf "$STAGE"

echo "完成：$(gh release view "$TAG" --json url -q .url)"
