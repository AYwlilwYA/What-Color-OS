"""逐帧量取厂商手绘 AOD 揭示曲线：统计图案区「彩色亮像素」数量与覆盖半径。

用法：python -I scripts/hp_vendor_growth.py <frames_dir>
纯 stdlib 解 PNG。区域取画面上部图案区（排除时钟区）。
"""
import glob
import os
import struct
import sys
import zlib


def readpng(path):
    b = open(path, 'rb').read()
    if b[:8] != b'\x89PNG\r\n\x1a\n':
        raise ValueError('不是 PNG: ' + path)
    i = 8
    idat = b''
    w = h = bpp = None
    while i < len(b):
        ln = struct.unpack('>I', b[i:i + 4])[0]
        typ = b[i + 4:i + 8]
        data = b[i + 8:i + 8 + ln]
        if typ == b'IHDR':
            w, h, bd, ct, comp, filt, inter = struct.unpack('>IIBBBBB', data[:13])
            if bd != 8 or ct not in (2, 6) or inter != 0:
                raise ValueError('不支持的 PNG 格式')
            bpp = 4 if ct == 6 else 3
        elif typ == b'IDAT':
            idat += data
        i += 12 + ln
    raw = zlib.decompress(idat)
    stride = w * bpp
    out = bytearray(w * h * bpp)
    prev = bytearray(stride)
    pos = 0
    for y in range(h):
        f = raw[pos]
        pos += 1
        line = bytearray(raw[pos:pos + stride])
        pos += stride
        if f == 1:
            for x in range(bpp, stride):
                line[x] = (line[x] + line[x - bpp]) & 0xFF
        elif f == 2:
            for x in range(stride):
                line[x] = (line[x] + prev[x]) & 0xFF
        elif f == 3:
            for x in range(stride):
                a = line[x - bpp] if x >= bpp else 0
                line[x] = (line[x] + ((a + prev[x]) >> 1)) & 0xFF
        elif f == 4:
            for x in range(stride):
                a = line[x - bpp] if x >= bpp else 0
                bb = prev[x]
                c = prev[x - bpp] if x >= bpp else 0
                p = a + bb - c
                pa = abs(p - a)
                pb = abs(p - bb)
                pc = abs(p - c)
                pr = a if (pa <= pb and pa <= pc) else (bb if pb <= pc else c)
                line[x] = (line[x] + pr) & 0xFF
        out[y * stride:(y + 1) * stride] = line
        prev = line
    return w, h, bpp, out


def metrics(path, y0, y1):
    w, h, bpp, px = readpng(path)
    colored = 0
    max_r = 0
    sx = sy = n = 0
    for y in range(max(0, y0), min(h, y1), 2):
        row = y * w * bpp
        for x in range(0, w, 2):
            o = row + x * bpp
            r, g, b = px[o], px[o + 1], px[o + 2]
            # 彩色笔画：通道差大且亮度不低
            mx, mn = max(r, g, b), min(r, g, b)
            if mx > 70 and (mx - mn) > 28:
                colored += 1
                sx += x
                sy += y
                n += 1
    if n:
        cx, cy = sx / n, sy / n
        for y in range(max(0, y0), min(h, y1), 4):
            row = y * w * bpp
            for x in range(0, w, 4):
                o = row + x * bpp
                r, g, b = px[o], px[o + 1], px[o + 2]
                mx, mn = max(r, g, b), min(r, g, b)
                if mx > 70 and (mx - mn) > 28:
                    d = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5
                    if d > max_r:
                        max_r = d
    return colored, max_r


def main():
    d = sys.argv[1]
    fs = sorted(glob.glob(os.path.join(d, '*.png')))
    print('frames', len(fs))
    prev = None
    for i, p in enumerate(fs):
        c, r = metrics(p, 300, 1250)
        d_ = '' if prev is None else (' Δ%+d' % (c - prev))
        print('f%04d colored=%5d maxR=%4.0f%s' % (i + 1, c, r, d_))
        prev = c


if __name__ == '__main__':
    main()
