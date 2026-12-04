#!/system/bin/sh
# 周期性把 USB 调试开关与 USB 功能配置纠回可用状态；正常时零动作。
# 环境变量可覆盖：USB_KL_LOG / USB_KL_PID / USB_KL_INTERVAL / USB_KL_MAXLOG / USB_KL_DRYRUN

LOG=${USB_KL_LOG:-/data/local/tmp/usb_keepalive.log}
PIDF=${USB_KL_PID:-/data/local/tmp/usb_keepalive.pid}
INTERVAL=${USB_KL_INTERVAL:-30}
MAXLOG=${USB_KL_MAXLOG:-262144}
DRYRUN=${USB_KL_DRYRUN:-0}
USB_FIX_COOLDOWN=${USB_KL_USB_COOLDOWN:-60}

log() { echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$LOG" 2>/dev/null; }

if [ -f "$PIDF" ]; then
  old=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$old" ] && [ "$old" != "$$" ] && kill -0 "$old" 2>/dev/null; then
    exit 0
  fi
fi
echo $$ > "$PIDF" 2>/dev/null

if [ -f "$LOG" ]; then
  sz=$(wc -c < "$LOG" 2>/dev/null)
  if [ -n "$sz" ] && [ "$sz" -gt "$MAXLOG" ]; then
    tail -c 65536 "$LOG" > "$LOG.tmp" 2>/dev/null && mv "$LOG.tmp" "$LOG" 2>/dev/null
  fi
fi

waited=0
while [ "$(getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != "1" ]; do
  waited=$((waited + 3))
  if [ "$waited" -gt 600 ]; then
    log "give up waiting boot_completed"
    exit 0
  fi
  sleep 3
done

log "start pid=$$ interval=${INTERVAL}s dryrun=${DRYRUN}"
abnormal=""
last_usb_fix=0

while true; do
  fix=""

  ae=$(settings get global adb_enabled 2>/dev/null | tr -d '\r')
  if [ "$ae" != "1" ]; then
    [ "$DRYRUN" = "1" ] || settings put global adb_enabled 1 2>/dev/null
    fix="${fix} adb_enabled=${ae:-?}->1"
  fi

  de=$(settings get global development_settings_enabled 2>/dev/null | tr -d '\r')
  if [ "$de" != "1" ]; then
    [ "$DRYRUN" = "1" ] || settings put global development_settings_enabled 1 2>/dev/null
    fix="${fix} dev_settings=${de:-?}->1"
  fi

  cfg=$(getprop sys.usb.config 2>/dev/null | tr -d '\r')
  case "$cfg" in
    *adb*) ;;
    *)
      st=$(getprop sys.usb.state 2>/dev/null | tr -d '\r')
      if [ -z "$cfg" ] && [ -z "$st" ]; then
        :
      elif [ "${st#*adb}" != "$st" ]; then
        :
      else
        now_s=$(date +%s 2>/dev/null)
        if [ -z "$now_s" ] || [ $((now_s - last_usb_fix)) -ge "$USB_FIX_COOLDOWN" ]; then
          [ "$DRYRUN" = "1" ] || svc usb setFunctions mtp,adb 2>/dev/null
          last_usb_fix=${now_s:-0}
          fix="${fix} usb=${cfg:-?}/${st:-?}->mtp,adb"
        fi
      fi
      ;;
  esac

  if [ -n "$fix" ]; then
    if [ "$fix" != "$abnormal" ]; then
      log "FIX${fix}"
      abnormal="$fix"
    fi
    sleep 5
  else
    if [ -n "$abnormal" ]; then
      log "OK state normal"
      abnormal=""
    fi
    sleep "$INTERVAL"
  fi
done
