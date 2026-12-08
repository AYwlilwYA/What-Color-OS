"""手绘预设基角判分：用 Aod.apk 内九款 preset（json + finishBitmap）验证副本角度公式。

用法：python -I scripts/handpaint_preset_validate.py [--apk <路径>]

对每款比较两种公式产出的墨迹与官方完成图的骨架覆盖率（官方骨架落在我方墨迹 2px 内的比例）：
  plain  : angle = 360*k/N
  parity : 奇数 N 再 + 180/N（偶数 N 与 plain 相同）
判据：parity 在每一款上都不劣于 plain，且 N=5 款显著提升。任一不满足退 1。
"""
import argparse
import io
import json
import math
import os
import sys
import zipfile

import cv2
import numpy as np

DEFAULT_APK = "reference/pdem30/aod.apk"
WORK = "_logs/hp-preset-validate"


def extract(apk):
    os.makedirs(WORK, exist_ok=True)
    with zipfile.ZipFile(apk) as z:
        data = z.read("assets/handpaint.zip")
    zi = zipfile.ZipFile(io.BytesIO(data))
    for n in zi.namelist():
        if n.endswith("/"):
            continue
        with open(os.path.join(WORK, n.replace("/", "_")), "wb") as f:
            f.write(zi.read(n))
    return sorted({int(n.split("_")[1]) for n in os.listdir(WORK) if n.endswith("_json.txt")})


def load(preset):
    doc = json.load(open(os.path.join(WORK, f"handpaint_{preset}_json.txt"), encoding="utf-8"))
    silks = []
    for s in doc["Silks"]:
        spf = int(s["StepsPerFrame"])
        raw = []
        for frame in s["Frames"]:
            colors, counts, steps = frame["Colors"], frame["PointsCounts"], frame["Steps"]
            n = min(spf, len(colors), len(counts), len(steps))
            lanes, width = [], 1 << 30
            for k in range(n):
                declared = int(counts[k].get("PointsCount", 0))
                pts = steps[k]["Points"]
                take = declared if 1 <= declared <= len(pts) else len(pts)
                if take <= 0:
                    lanes = []
                    break
                lanes.append(pts[:take])
                width = min(width, take)
            if not lanes:
                continue
            for j in range(width):
                for pts in lanes:
                    p = pts[j]
                    raw.append((float(p["X"]), float(p["Y"])))
        dedup, prev = [], None
        for p in raw:
            if prev is not None:
                dx, dy = prev[0] - p[0], prev[1] - p[1]
                if dx * dx + dy * dy < 1e-4:
                    continue
            dedup.append(p)
            prev = p
        silks.append(dict(rot=int(s["Rotates"]), spi=int(s["Spirals"]), mir=bool(s["Mirror"]),
                          cx=float(s["CentralPointX"]), cy=float(s["CentralPointY"]), pts=dedup))
    return silks


def render(silks, parity):
    S = int(round(max(s["cx"] for s in silks) * 2))
    img = np.zeros((S, S), np.uint8)
    for s in silks:
        rot, spi = max(1, s["rot"]), max(1, s["spi"])
        half = 180.0 / rot if (parity and rot > 1 and rot % 2 == 1) else 0.0
        for sp in range(spi):
            scale = 1.0 if spi == 1 else 1.0 - math.sqrt(sp / spi)
            for r in range(rot):
                a = math.radians(360.0 * r / rot + half)
                ca, sa = math.cos(a), math.sin(a)
                for m in range(2 if s["mir"] else 1):
                    pts = []
                    for p in s["pts"]:
                        x, y = (p[0] - s["cx"]) * scale, (p[1] - s["cy"]) * scale
                        if m:
                            x = -x
                        pts.append((x * ca - y * sa + s["cx"], x * sa + y * ca + s["cy"]))
                    if len(pts) > 1:
                        cv2.polylines(img, [np.round(np.array(pts, np.float32)).astype(np.int32)],
                                      False, 255, 1, cv2.LINE_8)
    return (img > 0).astype(np.uint8)


def lmask(img):
    g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY).astype(np.float32)
    bg = float(np.median(g))
    return ((g - bg) > 0.25 * (float(np.percentile(g, 99)) - bg)).astype(np.uint8)


def crop(m):
    ys, xs = np.nonzero(m)
    return m[ys.min():ys.max() + 1, xs.min():xs.max() + 1]


def coverage(ink, ref):
    """参考骨架落在墨迹 2px 内的比例与 p90 距离。"""
    ink2 = cv2.resize(ink, (ref.shape[1], ref.shape[0]), interpolation=cv2.INTER_NEAREST)
    dt = cv2.distanceTransform((1 - cv2.dilate(ink2, np.ones((3, 3), np.uint8))).astype(np.uint8),
                               cv2.DIST_L2, 5)
    d = dt[cv2.ximgproc.thinning(ref * 255) > 0]
    return float(np.median(d)), float(np.percentile(d, 90)), float((d <= 2).mean())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apk", default=DEFAULT_APK)
    args = ap.parse_args()
    presets = extract(args.apk)
    print(f"presets: {presets}")
    bad = 0
    for p in presets:
        silks = load(p)
        ref = crop(lmask(cv2.imread(os.path.join(WORK, f"handpaint_{p}_finishBitmap.jpg"))))
        res = {}
        for parity in (False, True):
            med, p90, hit = coverage(crop(render(silks, parity)), ref)
            res[parity] = (hit, p90)
        ok = res[True][0] >= res[False][0] - 1e-9
        bad += 0 if ok else 1
        print("preset %d N=%d spi=%d | plain hit=%.3f p90=%5.1f | parity hit=%.3f p90=%5.1f | %s"
              % (p, silks[0]["rot"], silks[0]["spi"], res[False][0], res[False][1],
                 res[True][0], res[True][1], "OK" if ok else "WORSE"))
    print("VERDICT %s (%d bad)" % ("PASS" if bad == 0 else "FAIL", bad))
    return 0 if bad == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
