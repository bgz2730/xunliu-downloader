#!/usr/bin/env bash
# 无服务器公告的「广播」入口：改仓库根目录的 notice.json 并推上去，App 下一次拉取（≤6 小时）就能看到。
#
# 用法：
#   tools/notice.sh --title "标题" --body "正文" [选项]
#
# 选项：
#   --level info|warn|urgent   info=蓝条(默认) warn=橙条 urgent=红条且会自己弹一次、不可取消
#   --once | --always          once=看过一次就不再出现（默认）；always=每次进首页都显示
#   --from  YYYY-MM-DD[ HH:MM] 生效时间，缺省=立即
#   --until YYYY-MM-DD[ HH:MM] 失效时间，缺省=永久
#   --minvc N / --maxvc N      只给某个版本区间看（N 是 versionCode）
#   --action "按钮名|https://..."  给弹窗加一个跳转按钮
#   --id 20261230-01           指定 id（默认按时间生成）
#   --keep                     在现有公告前面插一条（保留旧的，最多 5 条）；不加则整份替换
#   --clear                    清空所有公告
#   --dry                      只打印将写入的 json，不提交
#
# 只能改这一个文件：脚本 commit 时显式带路径，不会把你的其它未提交改动一起推上去。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
FILE="notice.json"

TITLE=""; BODY=""; LEVEL="info"; ONCE="true"; FROM=""; UNTIL=""
MINVC="0"; MAXVC="0"; ACT=""; NEWID=""; KEEP=""; CLEAR=""; DRY=""
while [ $# -gt 0 ]; do
  case "$1" in
    --title)  TITLE="${2:-}"; shift 2 ;;
    --body)   BODY="${2:-}"; shift 2 ;;
    --level)  LEVEL="${2:-}"; shift 2 ;;
    --once)   ONCE="true"; shift ;;
    --always) ONCE="false"; shift ;;
    --from)   FROM="${2:-}"; shift 2 ;;
    --until)  UNTIL="${2:-}"; shift 2 ;;
    --minvc)  MINVC="${2:-0}"; shift 2 ;;
    --maxvc)  MAXVC="${2:-0}"; shift 2 ;;
    --action) ACT="${2:-}"; shift 2 ;;
    --id)     NEWID="${2:-}"; shift 2 ;;
    --keep)   KEEP="1"; shift ;;
    --clear)  CLEAR="1"; shift ;;
    --dry)    DRY="1"; shift ;;
    *) echo "未知参数：$1" >&2; exit 1 ;;
  esac
done

if [ -z "$CLEAR" ] && { [ -z "$TITLE" ] || [ -z "$BODY" ]; }; then
  echo "至少要给 --title 和 --body（清空用 --clear）" >&2
  exit 1
fi

python3 - "$FILE" "$TITLE" "$BODY" "$LEVEL" "$ONCE" "$FROM" "$UNTIL" "$MINVC" "$MAXVC" "$ACT" "$NEWID" "$KEEP" "$CLEAR" <<'PY'
import json, os, sys, time

(path, title, body, level, once, frm, until, minvc, maxvc, act, newid, keep, clear) = sys.argv[1:14]

cur = {"items": []}
if keep and os.path.exists(path):
    try:
        cur = json.load(open(path, encoding="utf-8"))
        if not isinstance(cur.get("items"), list):
            cur = {"items": []}
    except Exception:
        cur = {"items": []}

if clear:
    data = {"_readme": "公告源：改这个文件就等于广播。用 tools/notice.sh 生成，别手改结构。", "items": []}
else:
    item = {
        "id": newid or time.strftime("%Y%m%d-%H%M"),
        "title": title,
        "body": body,
        "level": level if level in ("info", "warn", "urgent") else "info",
        "once": once == "true",
        "startAt": frm,
        "endAt": until,
        "minVc": int(minvc or 0),
        "maxVc": int(maxvc or 0),
        "updatedAt": int(time.time() * 1000),
    }
    if act:
        label, _, url = act.partition("|")
        item["action"] = {"label": label.strip() or "去看看", "url": url.strip()}
    items = [item] + (cur.get("items") or []) if keep else [item]
    data = {"_readme": "公告源：改这个文件就等于广播。用 tools/notice.sh 生成，别手改结构。",
            "items": items[:5]}

s = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
open(path, "w", encoding="utf-8").write(s)
print(s)
PY

[ -n "$DRY" ] && { echo "(dry run，没有提交)"; exit 0; }

git add "$FILE"
if git diff --cached --quiet -- "$FILE"; then
  echo "notice.json 没有变化，跳过提交"
else
  MSG="notice: ${TITLE:-清空公告}"
  git commit -q -m "$MSG" -- "$FILE"
  git push -q origin "$(git rev-parse --abbrev-ref HEAD)"
  echo "已推送：$MSG"
fi

REPO="bgz2730/xunliu-downloader"
echo "线上核对（带时间戳绕过 CDN 5 分钟缓存）："
curl -s "https://raw.githubusercontent.com/$REPO/main/notice.json?t=$(date +%s)" | head -30
echo
echo "App 侧：下次进首页（或最多 6 小时后）自动生效。"
