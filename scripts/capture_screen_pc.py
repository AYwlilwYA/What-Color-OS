"""PC 侧投屏录屏：手机不出截屏负载，帧在电脑上拆。

手机自己 screencap 连拍会抢渲染线程、掉帧，录不到真实的转场中间帧；
改成 scrcpy 把画面投到电脑录 mp4，再用 ffmpeg 拆帧/量亮度。

用法：
  python -I scripts/capture_screen_pc.py --flow aod --seconds 16 --tag aod静态
  python -I scripts/capture_screen_pc.py --flow wake --seconds 14 --tag 唤醒
  python -I scripts/capture_screen_pc.py --flow aod_wake --seconds 16 --tag 息屏唤醒
  python -I scripts/capture_screen_pc.py --flow none --seconds 10 --tag 只录屏

⚠ doze（息屏面板点亮）期间 scrcpy 不产帧：从息屏状态起录，录到的第一帧已经是
唤醒后的画面，整段 AOD→锁屏转场会丢。要录这段转场必须让编码器先跑起来，
用 --flow aod_wake（起录时亮屏 → 灭屏进 AOD → 再唤醒）。

产物固定落 <repo>/_logs/<时间戳>-<tag>-screen/（rec.mp4 / frames/ / stats.txt），
绝对路径写进 _logs/SCREEN_LATEST.txt，分析方直接读文件，不用人回路径。
"""

import argparse
import os
import re
import shutil
import subprocess
import sys
import time
from datetime import datetime

# 子进程一律不开窗口、不抢焦点：录屏是后台活，弹出控制台会把用户的窗口顶掉
HIDDEN = {"creationflags": subprocess.CREATE_NO_WINDOW} if os.name == "nt" else {}

ADB_FALLBACKS = (
    r"E:/gongju/Android/Tools/platform-tools/adb.exe",
)
SCRCPY_FALLBACKS = (
    r"E:/gongju/Android/Tools/scrcpy/scrcpy.exe",
)
FFMPEG_FALLBACKS = (
    r"D:/xiaogongju/ffmpeg/ffmpeg-9.0-full_build/bin/ffmpeg.exe",
)

FLOWS = {
    "none": [],
    "aod": [(1.0, "keyevent 26")],
    "sleep": [(1.0, "keyevent 26")],
    "wake": [(1.0, "keyevent 26"), (4.0, "keyevent 224")],
    "unlock": [(1.0, "keyevent 26"), (4.0, "keyevent 224"), (2.0, "keyevent 82")],
    "wake_unlock": [(1.0, "keyevent 26"), (4.0, "keyevent 224"), (1.5, "keyevent 82")],
    "aod_wake": [(1.0, "keyevent 26"), (6.0, "keyevent 26")],
}


def repo_root():
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def find_exe(name, fallbacks=()):
    """找可执行文件：PATH 里只认 .exe，避免 Git 自带的 shell 包装。"""
    found = shutil.which(name)
    if found and found.lower().endswith(".exe"):
        return found
    if found and not fallbacks:
        return found
    for path in fallbacks:
        if os.path.isfile(path):
            return path
    if found:
        return found
    return None


def list_devices(adb):
    out = subprocess.run([adb, "devices"], capture_output=True, text=True, timeout=30, **HIDDEN).stdout
    serials = []
    for line in out.splitlines():
        m = re.match(r"^(\S+)\s+device\b", line)
        if m:
            serials.append(m.group(1))
    return serials


def pick_device(adb, want):
    if want:
        return want
    real = [s for s in list_devices(adb) if not s.startswith("emulator-")]
    if len(real) == 1:
        return real[0]
    for serial in real:
        model = subprocess.run(
            [adb, "-s", serial, "shell", "getprop", "ro.product.model"],
            capture_output=True, text=True, timeout=30, **HIDDEN,
        ).stdout.strip()
        if model == "PJZ110":
            return serial
    return real[0] if real else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--flow", default="none", choices=sorted(FLOWS))
    ap.add_argument("--seconds", type=float, default=16.0)
    ap.add_argument("--tag", default="screen")
    ap.add_argument("--device", default="")
    ap.add_argument("--fps", type=int, default=15)
    ap.add_argument("--bitrate", default="24M")
    ap.add_argument("--no-frames", action="store_true")
    args = ap.parse_args()

    adb = find_exe("adb", ADB_FALLBACKS)
    scrcpy = find_exe("scrcpy", SCRCPY_FALLBACKS)
    ffmpeg = find_exe("ffmpeg", FFMPEG_FALLBACKS)
    if not adb:
        print("ADB_MISSING: 找不到 adb.exe")
        return 1
    if not scrcpy:
        print("SCRCPY_MISSING: 找不到 scrcpy.exe")
        return 1

    target = pick_device(adb, args.device)
    if not target:
        print("ADB_DEVICE_MISSING: 没找到真机，请插机或开无线调试")
        return 1
    state = subprocess.run(
        [adb, "-s", target, "get-state"], capture_output=True, text=True, timeout=30, **HIDDEN
    ).stdout.strip()
    if state != "device":
        print("ADB_DEVICE_MISSING: 设备 {} 不在线（state={}）".format(target, state))
        return 1
    print("DEVICE={}".format(target))

    log_dir = os.path.join(repo_root(), "_logs")
    os.makedirs(log_dir, exist_ok=True)
    safe = re.sub(r'[\\/:*?"<>|\s]+', "_", args.tag) or "screen"
    stamp = datetime.now().strftime("%Y-%m-%d-%H%M%S")
    out_dir = os.path.abspath(os.path.join(log_dir, "{}-{}-screen".format(stamp, safe)))
    frames_dir = os.path.join(out_dir, "frames")
    os.makedirs(frames_dir, exist_ok=True)
    video = os.path.join(out_dir, "rec.mp4")

    cmd = [
        scrcpy, "-s", target, "-N", "-r", video,
        "--max-fps=60",
        "--time-limit={}".format(int(args.seconds)),
        "--video-bit-rate={}".format(args.bitrate),
    ]
    proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, **HIDDEN)
    print("REC_START flow={} seconds={} video={}".format(args.flow, args.seconds, video))

    t0 = time.time()
    for delay, shell in FLOWS[args.flow]:
        time.sleep(delay)
        subprocess.run([adb, "-s", target, "shell", "input"] + shell.split(), timeout=30, **HIDDEN)
        print("STEP t={:.2f}s input {}".format(time.time() - t0, shell))

    try:
        out, _ = proc.communicate(timeout=args.seconds + 60)
    except subprocess.TimeoutExpired:
        proc.kill()
        out, _ = proc.communicate()
    err = "\n".join([l for l in (out or "").splitlines() if l.strip()])
    if err:
        print(err)
    if not os.path.isfile(video):
        print("REC_FAILED: 没生成 mp4（-r 必须是绝对路径）")
        return 1
    size = os.path.getsize(video)
    print("REC_DONE bytes={} elapsed={:.1f}s".format(size, time.time() - t0))

    stats = os.path.join(out_dir, "stats.txt")
    if ffmpeg:
        with open(stats, "w", encoding="utf-8") as fh:
            subprocess.run(
                [ffmpeg, "-hide_banner", "-nostats", "-i", video,
                 "-vf", "signalstats,metadata=print:file=-", "-f", "null", "-"],
                stdout=fh, stderr=subprocess.DEVNULL, timeout=600, **HIDDEN,
            )
        print("STATS={}".format(os.path.abspath(stats)))
    else:
        print("FFMPEG_MISSING: 跳过亮度序列")

    if not args.no_frames and ffmpeg:
        subprocess.run(
            [ffmpeg, "-hide_banner", "-loglevel", "error", "-i", video,
             "-vf", "fps={}".format(args.fps), os.path.join(frames_dir, "f%04d.png")],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=600, **HIDDEN,
        )
        count = len([n for n in os.listdir(frames_dir) if n.endswith(".png")])
        print("FRAMES={} count={} fps={} （第 N 帧 ≈ (N-1)/{} 秒）".format(
            os.path.abspath(frames_dir), count, args.fps, args.fps))

    latest = os.path.join(log_dir, "SCREEN_LATEST.txt")
    with open(latest, "w", encoding="utf-8") as fh:
        fh.write(video + "\n")
    print("VIDEO={}".format(os.path.abspath(video)))
    print("DIR={}".format(out_dir))
    return 0


if __name__ == "__main__":
    sys.exit(main())
