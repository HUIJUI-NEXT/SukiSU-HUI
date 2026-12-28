#!/data/adb/ksu/bin/busybox ash
# hui-bot.sh — 不依赖 Python 的 Telegram 机器人轮询器。
#
# 设备上没有 Python 运行时，而响应命令只需要「取更新 → 判断命令 → 回一条」，
# 用 curl + 文本提取就够了。所有状态放在内存（offset），进程退出后从 0 重新拉，
# Telegram 会重发未确认的更新，因此丢一次不会丢消息。
#
# 用法：TELEGRAM_BOT_TOKEN=... sh hui-bot.sh
# 密钥只从环境变量或 /data/local/tmp/hui-secrets/tg.token 读取，不写进仓库。

set -u

T="${TELEGRAM_BOT_TOKEN:-}"
[ -z "$T" ] && [ -f /data/local/tmp/hui-secrets/tg.token ] && T=$(cat /data/local/tmp/hui-secrets/tg.token)
[ -z "$T" ] && { echo "no token" >&2; exit 2; }

API="https://api.telegram.org/bot$T"
CURL="chroot /data/local/tmp/debian /usr/bin/curl"
CHANNEL="${TG_CHANNEL:-@HuiJuiSU}"
GROUP="${TG_GROUP:-@Huijuiforge}"
REPO="${HUI_REPO:-https://github.com/huijui123neo/hui-manager}"

send() {
  chat="$1"; text="$2"
  $CURL -sS --max-time 20 -X POST "$API/sendMessage" \
    -d "chat_id=$chat" --data-urlencode "text=$text" \
    -d "disable_web_page_preview=true" >/dev/null 2>&1
}

links_text() {
  printf '%s\n' \
    "HUIJUI root 管理器" "" \
    "频道: $CHANNEL" \
    "群组: $GROUP" \
    "源码: $REPO" \
    "发布: $REPO/releases" "" \
    "频道发版本公告，群组反馈问题。"
}

help_text() {
  printf '%s\n' \
    "命令" \
    "/links  频道、群与仓库链接" \
    "/build  最近一次构建状态" \
    "/status 管理器说明" \
    "/help   显示帮助" "" \
    "直接提问也可以，群里回复更快。"
}

status_text() {
  printf '%s\n' \
    "HUIJUI root 管理器" "" \
    "基于 SukiSU 的管理器分支，带主题商店、模块仓库、SuSFS/KPM 配置与内置 HUI Agent。" \
    "需要设备已通过 SukiSU 内核获得 root；没有内核时应用仍可打开，但功能受限。" "" \
    "刷入内核模块前请先备份 boot。"
}

build_text() {
  f=/data/local/tmp/hui-secrets/build-state.txt
  if [ -f "$f" ]; then cat "$f"; else printf '%s\n' "还没有构建记录。"; fi
}

# 从 JSON 里取第一个出现的字段值；够用且不引入 jq 依赖。
json_field() {
  sed -n "s/.*\"$1\":[ ]*\"\{0,1\}\([^\",}]*\)\"\{0,1\}.*/\1/p" | head -n 1
}

offset=""
echo "bot polling started"
while true; do
  if [ -n "$offset" ]; then
    resp=$($CURL -sS --max-time 40 "$API/getUpdates?timeout=25&offset=$offset" 2>/dev/null)
  else
    resp=$($CURL -sS --max-time 40 "$API/getUpdates?timeout=25" 2>/dev/null)
  fi
  [ -z "$resp" ] && { sleep 3; continue; }

  # 逐条处理：按 update_id 切块
  echo "$resp" | tr '{' '\n' | grep '"update_id"' | while read -r chunk; do
    uid=$(printf '%s' "$chunk" | json_field update_id)
    text=$(printf '%s' "$chunk" | sed -n 's/.*"text":"\([^"]*\)".*/\1/p' | head -n 1)
    chat=$(printf '%s' "$chunk" | sed -n 's/.*"chat":{[^}]*"id":\(-\{0,1\}[0-9]*\).*/\1/p' | head -n 1)
    [ -n "$uid" ] && echo "$uid"
    [ -z "$text" ] && continue
    [ -z "$chat" ] && continue
    case "$text" in
      /start*|/links*) send "$chat" "$(links_text)" ;;
      /help*)          send "$chat" "$(help_text)" ;;
      /status*)        send "$chat" "$(status_text)" ;;
      /build*)         send "$chat" "$(build_text)" ;;
    esac
  done > /tmp/hui-bot-lastid 2>/dev/null

  last=$(tail -n 1 /tmp/hui-bot-lastid 2>/dev/null)
  if [ -n "$last" ]; then
    offset=$((last + 1))
  else
    sleep 2
  fi
done
