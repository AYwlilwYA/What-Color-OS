#!/system/bin/sh
# 开机引导：把守护脚本放到后台后立刻退出（post-fs-data.d 是阻塞执行，不能久留）

BIN=/data/adb/usb_keepalive.sh
[ -f "$BIN" ] || exit 0

if command -v setsid >/dev/null 2>&1; then
  setsid sh "$BIN" </dev/null >/dev/null 2>&1 &
else
  nohup sh "$BIN" </dev/null >/dev/null 2>&1 &
fi
exit 0
