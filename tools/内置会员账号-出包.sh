#!/usr/bin/env bash
# 把「我的网易云会员账号 Cookie」内置进 APK，直接出可安装包。
#
# 用法（在项目主目录跑）：
#   bash tools/内置会员账号-出包.sh "MUSIC_U=xxxxxx; __csrf=yyyyyy; NMTID=zzzz"
#   bash tools/内置会员账号-出包.sh -f cookie.txt        # 从文件读
#   bash tools/内置会员账号-出包.sh --clear              # 清空内置号，只出普通包
#
# 做的事：写 app/src/main/assets/ne_builtin_cookie.txt → 版本号 +1（vc +1，版本末位 +1）
#        → gradle assembleRelease → zipalign → apksigner → 产物放在项目主目录。
set -euo pipefail

BASE="/home/user/Doubao/chats/38462129162302722"
SRC="$BASE/src/迅流下载-源码-v1.71.0"
ASSET="$SRC/app/src/main/assets/ne_builtin_cookie.txt"
BT="$BASE/build_env/sdk/build-tools/33.0.2"
export JAVA_HOME="$BASE/build_env/jdk17"
export ANDROID_HOME="$BASE/build_env/sdk"
export PATH="$JAVA_HOME/bin:$PATH"

# --check "MUSIC_U=..."：只验这个 Cookie 有没有效、是不是会员，不出包
if [ "${1:-}" = "--check" ] && [ -n "${2:-}" ]; then
  echo "== 验号 =="
  curl -s -m 10 \
    -A 'Mozilla/5.0 (Linux; Android 13; 23117RK66C) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36' \
    -H 'Referer: https://music.163.com/' \
    -H "Cookie: $2" \
    'https://music.163.com/api/nuser/account/get' \
  | python3 -c "
import json,sys
d=json.load(sys.stdin)
p=d.get('profile') or {}
a=d.get('account') or {}
if not p:
    print('❌ 这个 Cookie 没有效（account/profile 都是 null）'); raise SystemExit(1)
print('✅ 有效')
print('   昵称：', p.get('nickname'))
print('   用户ID：', p.get('userId'))
print('   vipType：', p.get('vipType'), '（0=非会员，11=音乐包，1/12=黑胶等，看服务端口径）')
print('   手机：', (p.get('mobile') or '')[:3] + '****' + (p.get('mobile') or '')[-4:])
"
  exit 0
fi

COOKIE=""
if [ "${1:-}" = "--clear" ]; then
  COOKIE=""
elif [ "${1:-}" = "-f" ] && [ -n "${2:-}" ]; then
  COOKIE="$(tr -d '\r' < "$2" | grep -v '^#' | tr '\n' ' ' | sed 's/  */ /g; s/^ *//; s/ *$//')"
elif [ -n "${1:-}" ]; then
  COOKIE="$1"
else
  echo "用法：bash tools/内置会员账号-出包.sh \"MUSIC_U=...; __csrf=...\" | -f cookie.txt | --clear"
  echo "验号：bash tools/内置会员账号-出包.sh --check \"MUSIC_U=...; __csrf=...\""
  exit 1
fi

if [ -n "$COOKIE" ] && ! printf '%s' "$COOKIE" | grep -q 'MUSIC_U='; then
  echo "❌ 这串里没有 MUSIC_U=，网易云的登录态就是它，检查一下"
  exit 1
fi

mkdir -p "$(dirname "$ASSET")"
{
  echo "# 内置网易云会员账号 Cookie（自动生成，别提交到公开仓库）"
  echo "# 生成时间：$(date '+%Y-%m-%d %H:%M:%S')"
  if [ -n "$COOKIE" ]; then printf '%s\n' "$COOKIE"; fi
} > "$ASSET"

if [ -z "$COOKIE" ]; then
  echo "== 已清空内置账号 =="
else
  echo "== 已写入内置账号（${#COOKIE} 字节）=="
fi

echo "== 版本 +1 =="
python3 - "$SRC" <<'PY'
import re, sys, pathlib
src = pathlib.Path(sys.argv[1])
g = src / "app/build.gradle"
s = g.read_text(encoding="utf8")
m = re.search(r"versionCode (\d+)", s)
code = int(m.group(1)) + 1
m2 = re.search(r'versionName "([\d.]+)"', s)
name = m2.group(1)
parts = name.split(".")
parts[-1] = str(int(parts[-1]) + 1)
new = ".".join(parts)
s = s.replace(f"versionCode {code - 1}", f"versionCode {code}", 1)
s = s.replace(f'versionName "{name}"', f'versionName "{new}"', 1)
g.write_text(s, encoding="utf8")

c = src / "app/src/main/java/com/xunliu/downloader/AppConfig.java"
t = c.read_text(encoding="utf8")
t = t.replace(f'VERSION_NAME = "{name}"', f'VERSION_NAME = "{new}"', 1)
t = t.replace(f"VERSION_CODE = {code - 1}", f"VERSION_CODE = {code}", 1)
c.write_text(t, encoding="utf8")
print(f"{new} / vc{code}")
PY

echo "== 编译 =="
cd "$SRC"
"$BASE/build_env/gradle-7.6/bin/gradle" assembleRelease --console=plain --offline -q

VER_NAME="$(grep -oP 'versionName "\K[^"]+' app/build.gradle | head -1)"
VER_CODE="$(grep -oP 'versionCode \K\d+' app/build.gradle | head -1)"
APK="app/build/outputs/apk/release/app-release.apk"
OUT="$BASE/Git.App-${VER_NAME}-vc${VER_CODE}-内置会员账号.apk"

"$BT/zipalign" -f -p 4 "$APK" /tmp/al_builtin.apk
"$BT/apksigner" sign --ks "$BASE/build/keystore/xunliu.jks" \
  --ks-pass pass:xunliu2026 --key-pass pass:xunliu2026 --ks-key-alias xunliu \
  --out "$OUT" /tmp/al_builtin.apk
"$BT/apksigner" verify "$OUT"

echo "== 出包 =="
ls -l "$OUT"
sha256sum "$OUT"
"$BT/aapt2" dump badging "$OUT" | head -1
