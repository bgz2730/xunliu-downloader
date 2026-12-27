#!/usr/bin/env bash
# 一键发版：提交 → 打 tag vX.Y.Z → 推送 → GitHub Actions 自动编译并上传 Release。
#
# 用法：
#   tools/publish.sh "更新说明：修了 xxx"                 # 只推源码 + tag，APK 由 CI 编
#   tools/publish.sh "更新说明" --apk ../迅流下载2.16.3-共存版.apk   # 顺手把本地已编好的 APK 也传上去
#
# 前提：
#   · 已在仓库根目录、且 remote origin 指向你的 GitHub 仓库
#   · gh 已登录（gh auth login）或环境变量 GITHUB_TOKEN 可用
#   · 三处版本号已经改好（app/build.gradle / AppConfig.java / strings.xml 的 app_name）
set -euo pipefail

MSG="${1:-}"
if [ -z "$MSG" ]; then
  echo "用法：tools/publish.sh \"本次更新说明\" [--apk <apk 路径>]" >&2
  exit 1
fi
shift || true

APK=""
if [ "${1:-}" = "--apk" ]; then
  APK="${2:-}"
  [ -n "$APK" ] || { echo "--apk 后面要跟 APK 路径" >&2; exit 1; }
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# ---------- 1. 读版本号，确保 tag 与 versionName 一致 ----------
VN=$(grep -E 'versionName' app/build.gradle | head -1 | sed -E 's/.*"([^"]+)".*/\1/')
VC=$(grep -E 'versionCode' app/build.gradle | head -1 | sed -E 's/[^0-9]//g')
TAG="v${VN}"
echo "版本：$VN（versionCode $VC），tag：$TAG"

if git rev-parse "$TAG" >/dev/null 2>&1; then
  echo "tag $TAG 已经存在，先把版本号往上改一位再来" >&2
  exit 1
fi

# 三处版本号一致性自检（少改一处是最常见的翻车方式）
if ! grep -q "VERSION_NAME = \"$VN\"" app/src/main/java/com/xunliu/downloader/AppConfig.java; then
  echo "AppConfig.VERSION_NAME 与 build.gradle 不一致" >&2
  exit 1
fi
if ! grep -q "VERSION_CODE = $VC" app/src/main/java/com/xunliu/downloader/AppConfig.java; then
  echo "AppConfig.VERSION_CODE 与 build.gradle 不一致" >&2
  exit 1
fi

# ---------- 2. 提交 + 打 tag + 推送 ----------
git add -A
if git diff --cached --quiet; then
  echo "没有需要提交的改动，只推 tag"
else
  git commit -m "release: $TAG  $MSG"
fi
git tag -a "$TAG" -m "$TAG  $MSG"

BRANCH="$(git rev-parse --abbrev-ref HEAD)"
git push origin "$BRANCH"
git push origin "$TAG"

# ---------- 3.（可选）本地 APK 也附到 Release ----------
# CI 大约 2~5 分钟出包；如果本地已经编好，直接传可以省掉等别人的时间。
# 注意：CI 的 Release 一旦建好，这里只做 upload（不重复 create）。
if [ -n "$APK" ]; then
  [ -f "$APK" ] || { echo "找不到 APK：$APK" >&2; exit 1; }
  NAME="xunliu-${VN}-xl.apk"
  echo "等待 GitHub Actions 建 Release（最多 6 分钟）…"
  for i in $(seq 1 36); do
    if gh release view "$TAG" >/dev/null 2>&1; then
      gh release upload "$TAG" "$APK#$NAME" --clobber
      echo "已把本地 APK 传到 Release：$NAME"
      break
    fi
    sleep 10
    [ "$i" = 36 ] && echo "CI 还没建好 Release，稍后手动：gh release upload $TAG \"$APK#$NAME\""
  done
fi

echo "完成：源码与 tag 已推送，APK 由 GitHub Actions 自动编译上传。"
echo "看进度：gh run watch   /   仓库 Actions 页面"
