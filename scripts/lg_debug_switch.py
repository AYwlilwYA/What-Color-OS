"""设置页内部调试开关的通用读写（按资源 id）。

开关在「日志与诊断」→「内部调试」子页里，要先按文本导航进去才找得到。
用法：python -I scripts/lg_debug_switch.py <serial> <资源id> [--check|--on|--off]
示例：python -I scripts/lg_debug_switch.py <serial> switchEngineFullLog --on
成功打印 `<id> checked=true/false`；找不到节点打印 UNKNOWN 并退 2。
"""
import importlib.util
import re
import sys
import time

ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
if len(ARGS) < 2:
    print("用法：python -I scripts/lg_debug_switch.py <serial> <资源id> [--check|--on|--off]")
    sys.exit(2)
SERIAL, RID = ARGS[0], ARGS[1]
MODE = "on" if "--on" in sys.argv[1:] else "off" if "--off" in sys.argv[1:] else "check"

spec = importlib.util.spec_from_file_location("aud", "scripts/aod_midframe_audit.py")
aud = importlib.util.module_from_spec(spec)
aud.SERIAL = SERIAL
spec.loader.exec_module(aud)

# 往「内部调试」页钻的导航锚点：「日志与诊断」只是分组标题点不动，别当锚点。
NAV = ("我已知晓", "内部调试", "设置")


def find_rid(xml):
    """按资源 id 找节点，返回 (checked, bounds)。"""
    for m in re.finditer(r"<node[^>]*>", xml):
        n = m.group(0)
        if RID not in n:
            continue
        c = re.search(r'checked="([^"]*)"', n)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        return (c.group(1) if c else None), (tuple(map(int, b.groups())) if b else None)
    return None, None


def open_page():
    """回桌面再启动设置页，按文本逐层钻到内部调试页。"""
    aud.awake()
    aud.shell("input keyevent 3")
    time.sleep(0.6)
    for _ in range(3):
        aud.shell("input keyevent 4")
        time.sleep(0.35)
    aud.shell("am start -n com.coloros16.liquidglass/.ui.SettingsActivity")
    time.sleep(2.4)
    xml = ""
    for _ in range(28):
        xml = aud.dump()
        checked, box = find_rid(xml)
        if box is not None:
            return checked, box
        ns = aud.nodes(xml)
        tapped = False
        for t in NAV:
            n = aud.find(ns, t)
            if n:
                aud.tap(n["box"])
                tapped = True
                break
        if not tapped:
            aud.shell("input swipe 540 1800 540 700 200")
            time.sleep(0.8)
    return None, None


checked, box = open_page()
if box is None:
    print("UNKNOWN 找不到 %s" % RID)
    sys.exit(2)
if MODE == "check":
    print("%s checked=%s" % (RID, checked))
    sys.exit(0)

want = "true" if MODE == "on" else "false"
if checked == want:
    print("%s checked=%s（已是目标值）" % (RID, checked))
    sys.exit(0)
x = (box[0] + box[2]) // 2
y = (box[1] + box[3]) // 2
aud.shell("input tap %d %d" % (x, y))
time.sleep(0.8)
checked2, _ = find_rid(aud.dump())
print("%s checked=%s" % (RID, checked2))
sys.exit(0 if checked2 == want else 3)
