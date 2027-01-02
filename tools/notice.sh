#!/usr/bin/env bash
# Git.App 公告投放器（2.30.428 起走自己主机，不再提交 GitHub）
# 后端：https://gitapp.dada.im/notice_admin.php（单文件 PHP，写同目录 notice.json）
# App 端（2.30.428+）每 5 分钟从 https://gitapp.dada.im/notice.json?t=… 拉一次，发完最多 5 分钟生效。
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
#   --id 20261230-01           指定 id（默认按时间生成；同 id 再发一次 = 改这条）
#   --keep                     保留现有公告，在前面插一条；不加 = 只留这一条（其余删掉）
#   --clear                    清空所有公告
#   --list                     只打印线上当前公告
#   --dry                      只打印将发送的内容，不真的发
#
# 环境变量：
#   NOTICE_KEY  管理员 key（默认用下面内置的，跟 notice_admin.php 里 $ADMIN_KEY 一致）
#   NOTICE_URL  后端地址（默认 https://gitapp.dada.im/notice_admin.php）
set -euo pipefail

URL="${NOTICE_URL:-https://gitapp.dada.im/notice_admin.php}"
KEY="${NOTICE_KEY:-27c10997d92f85bf86e45080}"

TITLE=""; BODY=""; LEVEL="info"; ONCE="1"; FROM=""; UNTIL=""
MINVC="0"; MAXVC="0"; ACT=""; NEWID=""; KEEP=""; CLEAR=""; LIST=""; DRY=""
while [ $# -gt 0 ]; do
  case "$1" in
    --title)  TITLE="${2:-}"; shift 2 ;;
    --body)   BODY="${2:-}"; shift 2 ;;
    --level)  LEVEL="${2:-}"; shift 2 ;;
    --once)   ONCE="1"; shift ;;
    --always) ONCE="0"; shift ;;
    --from)   FROM="${2:-}"; shift 2 ;;
    --until)  UNTIL="${2:-}"; shift 2 ;;
    --minvc)  MINVC="${2:-0}"; shift 2 ;;
    --maxvc)  MAXVC="${2:-0}"; shift 2 ;;
    --action) ACT="${2:-}"; shift 2 ;;
    --id)     NEWID="${2:-}"; shift 2 ;;
    --keep)   KEEP="1"; shift ;;
    --clear)  CLEAR="1"; shift ;;
    --list)   LIST="1"; shift ;;
    --dry)    DRY="1"; shift ;;
    *) echo "未知参数：$1" >&2; exit 1 ;;
  esac
done

command -v curl >/dev/null 2>&1 || { echo "需要 curl" >&2; exit 1; }

# ---------- 只看 ----------
list_ids() {
  curl -sS -m 15 "${URL}?op=list" -H "X-Admin: $KEY" \
    | python3 -c 'import sys,json
d=json.load(sys.stdin)
for i in d.get("items",[]):
    print("%s\t%s\t%s\tonce=%s" % (i.get("id",""), i.get("level","info"), i.get("title",""), i.get("once",False)))'
}

if [ -n "$LIST" ]; then
  echo "线上公告（${URL}）："
  list_ids
  exit 0
fi

if [ -z "$CLEAR" ] && { [ -z "$TITLE" ] || [ -z "$BODY" ]; }; then
  echo "至少要给 --title 和 --body（清空用 --clear，查看用 --list）" >&2
  exit 1
fi

# ---------- 生成 id ----------
ID="${NEWID:-$(date +%Y%m%d-%H%M%S)}"
ACT_LABEL=""; ACT_URL=""
if [ -n "$ACT" ]; then
  ACT_LABEL="${ACT%%|*}"
  ACT_URL="${ACT#*|}"; [ "$ACT_URL" = "$ACT" ] && ACT_URL=""
  [ -z "$ACT_LABEL" ] && ACT_LABEL="去看看"
fi

# ---------- 组装发布参数 ----------
send_add() {
  if [ -n "$DRY" ]; then
    echo "[dry] POST $URL"
    echo "  op=add id=$ID level=$LEVEL once=$ONCE title=$TITLE"
    echo "  body=$BODY"
    echo "  from=$FROM until=$UNTIL minVc=$MINVC maxVc=$MAXVC action=$ACT_LABEL|$ACT_URL"
    return 0
  fi
  curl -sS -m 20 -H "X-Admin: $KEY" -X POST "$URL" \
    --data-urlencode "op=add" \
    --data-urlencode "id=$ID" \
    --data-urlencode "title=$TITLE" \
    --data-urlencode "body=$BODY" \
    --data-urlencode "level=$LEVEL" \
    --data-urlencode "once=$ONCE" \
    --data-urlencode "startAt=$FROM" \
    --data-urlencode "endAt=$UNTIL" \
    --data-urlencode "minVc=$MINVC" \
    --data-urlencode "maxVc=$MAXVC" \
    --data-urlencode "actionLabel=$ACT_LABEL" \
    --data-urlencode "actionUrl=$ACT_URL"
  echo
}

del_id() {
  [ -n "$DRY" ] && { echo "[dry] DEL $1"; return 0; }
  curl -sS -m 20 -H "X-Admin: $KEY" -X POST "$URL" \
    --data-urlencode "op=del" --data-urlencode "id=$1" >/dev/null
}

# ---------- 执行 ----------
if [ -n "$CLEAR" ]; then
  echo "清空公告…"
  while IFS=$'\t' read -r id _; do
    [ -n "$id" ] && del_id "$id"
  done < <(list_ids)
  echo "已清空"
elif [ -n "$KEEP" ]; then
  echo "保留现有，前置插入 $ID …"
  send_add
else
  # 默认整份替换：先删其余，再发这一条
  echo "整份替换为 $ID …"
  while IFS=$'\t' read -r id _; do
    [ -n "$id" ] && [ "$id" != "$ID" ] && del_id "$id"
  done < <(list_ids)
  send_add
fi

# ---------- 核对 ----------
if [ -n "$DRY" ]; then echo "(dry run，什么都没发)"; exit 0; fi
echo
echo "线上核对（https://gitapp.dada.im/notice.json?t=…）："
curl -sS -m 15 "https://gitapp.dada.im/notice.json?t=$(date +%s)" | python3 -c 'import sys,json
d=json.load(sys.stdin)
for i in d.get("items",[]):
    print("  %s  [%s]  %s" % (i.get("id",""), i.get("level","info"), i.get("title","")))'
echo
echo "App 侧：2.30.428+ 下次进首页刷新（≤5 分钟）生效；老版本走 GitHub raw 看不到这条。"
