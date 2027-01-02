#!/usr/bin/env bash
# Git.App 发包脚本（只走自己主机，不碰 GitHub）
# 流程：校验版本号 → gradle 离线构建 release → 校验 APK → 上传到 /根目录/dl_upload.php（存成 dl/xunliu-latest.apk）
#       → 核对线上 /dl/xunliu-latest.apk 的 sha256 → 可选发一条更新公告
#
# 用法：
#   tools/release.sh [--notice "公告正文" [--notice-title "标题"] [--keep-notice]]
#   tools/release.sh --no-build      # 直接用已有 app/build/outputs/apk/release/app-release.apk 上传
#   tools/release.sh --dry           # 只构建/校验，不上传、不发公告
#   tools/release.sh --note "这版改了什么" [--force]   # 顺手写进 dl/info.json，App 2.30.429+ 更新弹窗直接读
#
# 环境变量：RELEASE_KEY（默认内置 27c10997…）、HOST（默认 https://gitapp.dada.im）
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PROJ="$(cd "$ROOT/../.." && pwd)"            # …/38462129162302722
cd "$ROOT"

HOST="${HOST:-https://gitapp.dada.im}"
KEY="${RELEASE_KEY:-27c10997d92f85bf86e45080}"
JDK="${JDK:-$PROJ/build_env/jdk17}"
SDK="${SDK:-$PROJ/build_env/sdk}"
GRADLE="${GRADLE:-$PROJ/build_env/gradle-7.6/bin/gradle}"
BUILD_TOOLS="${BUILD_TOOLS:-$SDK/build-tools/33.0.2}"

NOTICE=""; NOTICE_TITLE=""; KEEP_NOTICE=""; NO_BUILD=""; DRY=""; NOTE=""; FORCE=""
while [ $# -gt 0 ]; do
  case "$1" in
    --note)         NOTE="${2:-}"; shift 2 ;;
    --force)        FORCE="1"; shift ;;
    --notice)       NOTICE="${2:-}"; shift 2 ;;
    --notice-title) NOTICE_TITLE="${2:-}"; shift 2 ;;
    --keep-notice)  KEEP_NOTICE="--keep"; shift ;;
    --no-build)     NO_BUILD="1"; shift ;;
    --dry)          DRY="1"; shift ;;
    *) echo "未知参数：$1" >&2; exit 1 ;;
  esac
done

# ---------- 1) 版本号一致性 ----------
G_VC=$(grep -E '^\s*versionCode ' app/build.gradle | head -1 | awk '{print $2}')
G_VN=$(grep -E '^\s*versionName ' app/build.gradle | head -1 | sed -E 's/.*"([^"]+)".*/\1/')
A_VC=$(grep -E 'VERSION_CODE\s*=' app/src/main/java/com/xunliu/downloader/AppConfig.java | head -1 | grep -oE '[0-9]+')
A_VN=$(grep -E 'VERSION_NAME\s*=' app/src/main/java/com/xunliu/downloader/AppConfig.java | head -1 | sed -E 's/.*"([^"]+)".*/\1/')
echo "[1/5] 版本：build.gradle ${G_VN}(vc${G_VC}) / AppConfig ${A_VN}(vc${A_VC})"
if [ "$G_VC" != "$A_VC" ] || [ "$G_VN" != "$A_VN" ]; then
  echo "版本号两边不一致，先改齐（build.gradle 与 AppConfig.java）再发" >&2
  exit 2
fi

# ---------- 2) 构建 ----------
if [ -z "$NO_BUILD" ]; then
  echo "[2/5] 构建 assembleRelease（离线）…"
  JAVA_HOME="$JDK" ANDROID_HOME="$SDK" PATH="$JDK/bin:$PATH" \
    "$GRADLE" assembleRelease --offline -q 2>&1 | tail -3
else
  echo "[2/5] 跳过构建（--no-build）"
fi
APK="app/build/outputs/apk/release/app-release.apk"
[ -f "$APK" ] || { echo "找不到 $APK" >&2; exit 3; }

# ---------- 3) 校验 ----------
BADGE=$("$BUILD_TOOLS/aapt" dump badging "$APK" | grep -E "^package:")
echo "[3/5] $BADGE"
echo "$BADGE" | grep -q "versionCode='${G_VC}'" && echo "$BADGE" | grep -q "versionName='${G_VN}'" || { echo "APK 版本号与源码不一致" >&2; exit 4; }
SIZE=$(stat -c%s "$APK"); SHA=$(sha256sum "$APK" | cut -d' ' -f1)
echo "      size=$SIZE sha256=$SHA"
OUTDIR="$PROJ"
OUT="$OUTDIR/Git.App-${G_VN}-vc${G_VC}.apk"
cp "$APK" "$OUT"

if [ -n "$DRY" ]; then echo "[4/5] --dry：不上传。产物 $OUT"; exit 0; fi

# ---------- 4) 上传到主机 ----------
echo "[4/5] 上传到 $HOST/dl_upload.php …"
EXTRA=()
[ -n "$NOTE" ] && EXTRA+=(-F "note=${NOTE}")
[ -n "$FORCE" ] && EXTRA+=(-F "force=1")
RESP=$(curl -sS -m 180 -H "X-Admin: $KEY" -F "apk=@$APK" \
  -F "versionName=${G_VN}" -F "versionCode=${G_VC}" "${EXTRA[@]}" \
  "$HOST/dl_upload.php")
echo "      $RESP"
echo "$RESP" | grep -q '"ok":true' || { echo "上传失败" >&2; exit 5; }

echo "[5/5] 核对线上文件…"
curl -sS -m 30 -D /tmp/dlh.txt -o /tmp/dl_check.apk "$HOST/dl/xunliu-latest.apk"
ONLINE_SHA=$(sha256sum /tmp/dl_check.apk | cut -d' ' -f1)
if [ "$ONLINE_SHA" != "$SHA" ]; then
  echo "线上 sha256 不一致：$ONLINE_SHA ≠ $SHA" >&2; exit 6
fi
grep -iE "^HTTP|^content-type|^content-length|^content-disposition" /tmp/dlh.txt | sed 's/^/      /'
echo "      线上 sha256=$ONLINE_SHA ✓（官网 dl.php / 本地包已换新）"

# ---------- 可选：更新公告 ----------
if [ -n "$NOTICE" ]; then
  [ -z "$NOTICE_TITLE" ] && NOTICE_TITLE="Git.App ${G_VN} 已发布"
  echo "发更新公告：$NOTICE_TITLE"
  bash tools/notice.sh --title "$NOTICE_TITLE" --body "$NOTICE" --level info --always $KEEP_NOTICE --id "release-${G_VN}"
fi

echo
echo "完成：${G_VN}（vc${G_VC}）已上主机，未推 GitHub。"
echo "  本地包：$OUT"
echo "  官网下载：$HOST/dl.php → $HOST/dl/xunliu-latest.apk"
