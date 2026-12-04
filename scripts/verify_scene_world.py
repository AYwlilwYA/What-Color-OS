"""世界层取心脱钩判分：多次采样里 lens/photo/anchor 必须逐字符不变。

用法：
  python -I scripts/verify_scene_world.py baseline.log moved.log stretched.log
  python -I scripts/verify_scene_world.py --self-test

判据：
  1. 同一批内同款 lens/photo/anchor 只能有一个取值（运行时不得漂）；
  2. 跨批同款三元组逐字符一致（挪时钟、改拉伸都不许动内容圆心）；
  3. 跨批 clock-place 的 center 或 stretch 必须发生变化（否则时钟没动，取证无效 ⇒ INCONCLUSIVE）；
  4. 跨批 clockAod（样式默认锚点）不变（变了说明换款，样本不可比）。

日志来源：AodPreviewView 的 scene-world（1s 节流）与 AodPreviewEditDelegate 的 clock-place（800ms 节流）。
"""
import re
import sys

RE_SCENE = re.compile(
    r"scene-world style=(\S+) state=(\S+) lens=(\S+) photo=(\S+) anchor=(\S+) clockAod=(\S+)")
RE_PLACE = re.compile(
    r"clock-place state=(\S+) anchorL=(\S+) anchorT=(\S+) center=\(([^)]+)\) "
    r"cfg=\(([^)]+)\) stretch=\(([^)]+)\)")


def parse_lines(lines):
    """返回 ({style: {(lens, photo, anchor, clockAod)}}, {(center, stretch)})。"""
    scene = {}
    place = set()
    for line in lines:
        m = RE_SCENE.search(line)
        if m:
            style, _state, lens, photo, anchor, clock_aod = m.groups()
            scene.setdefault(style, set()).add((lens, photo, anchor, clock_aod))
            continue
        m = RE_PLACE.search(line)
        if m:
            place.add((m.group(4), m.group(6)))
    return scene, place


def parse(path):
    with open(path, encoding="utf-8", errors="replace") as fh:
        return parse_lines(fh)


def judge(batches):
    """batches: [(label, scene, place)]，返回 (verdict, bad 列表, 说明列表)。"""
    bad = []
    notes = []
    styles = sorted({s for _, sc, _ in batches for s in sc})
    if not styles:
        return "INCONCLUSIVE", [], ["所有批次都没有 scene-world 行"]

    for label, sc, _ in batches:
        for style, vals in sc.items():
            triples = {(v[0], v[1], v[2]) for v in vals}
            if len(triples) > 1:
                bad.append("批 %s 款 %s 同批内内容圆心漂移：%s" % (label, style, sorted(triples)))

    for style in styles:
        ref = None
        ref_label = None
        for label, sc, _ in batches:
            if style not in sc:
                continue
            triples = {(v[0], v[1], v[2]) for v in sc[style]}
            if ref is None:
                ref, ref_label = triples, label
            elif triples != ref:
                bad.append("款 %s 内容圆心跨批变化：%s=%s vs %s=%s"
                           % (style, ref_label, sorted(ref), label, sorted(triples)))
        aods = {v[3] for _, sc, _ in batches if style in sc for v in sc[style]}
        if len(aods) > 1:
            bad.append("款 %s 样式默认时钟锚点跨批变化（换款了？）：%s" % (style, sorted(aods)))
        if ref and len(ref) == 1:
            lens, photo, anchor = list(ref)[0]
            notes.append("款 %s 内容圆心 lens=%s photo=%s anchor=%s 跨 %d 批一致"
                         % (style, lens, photo, anchor,
                            sum(1 for _, sc, _ in batches if style in sc)))

    places = [p for _, _, p in batches if p]
    if len(places) < 2:
        return "INCONCLUSIVE", bad, notes + ["clock-place 采样批不足 2 个，无法证明时钟真的动过"]
    changed = False
    for i in range(len(places) - 1):
        if places[i] != places[i + 1]:
            changed = True
    if not changed:
        return "INCONCLUSIVE", bad, notes + [
            "clock-place 的 center/stretch 各批全同 ⇒ 时钟没动过，本轮取证无效"]
    notes.append("时钟位置/拉伸确有变化：%d 批共 %d 种取值"
                 % (len(places), len(set().union(*places))))

    return ("FAIL" if bad else "PASS"), bad, notes


def self_test():
    ok = True

    def expect(name, got, want):
        nonlocal ok
        good = got == want
        print("selftest %-34s %s %s" % (name, got, "OK" if good else "FAIL(want %s)" % want))
        if not good:
            ok = False

    def scene(style="sail", lens="0.500,0.435", photo="0.500,0.435",
              anchor="0.500,0.435", clock="0.500,0.435", state="aod"):
        return ("11-22 17:40:00.000  1  1 I Lg: scene-world style=%s state=%s lens=%s "
                "photo=%s anchor=%s clockAod=%s" % (style, state, lens, photo, anchor, clock))

    def place(center="540.0,1034.0", stretch="1.000,1.000"):
        return ("11-22 17:40:00.000  1  1 I Lg: clock-place state=aod anchorL=100.0 "
                "anchorT=800.0 center=(%s) cfg=(0.5000,0.4350) stretch=(%s)" % (center, stretch))

    def run(*line_groups):
        batches = []
        for i, lines in enumerate(line_groups):
            sc, pl = parse_lines(lines)
            batches.append(("b%d" % i, sc, pl))
        return judge(batches)[0]

    expect("正例：挪位+拉伸，圆心不变",
           run([scene(), place()], [scene(), place(center="540.0,834.0")],
               [scene(), place(stretch="1.200,1.000")]), "PASS")
    expect("反例：挪时钟带走了镜片圆心",
           run([scene(), place()], [scene(lens="0.400,0.500"), place(center="540.0,834.0")]),
           "FAIL")
    expect("反例：时钟完全没动",
           run([scene(), place()], [scene(), place()]), "INCONCLUSIVE")
    expect("反例：同批内圆心漂移",
           run([scene(), scene(lens="0.450,0.435"), place()], [scene(), place(center="1,2")]),
           "FAIL")
    expect("反例：换款（默认锚点变了）",
           run([scene(), place()], [scene(clock="0.360,0.155"), place(center="1,2")]), "FAIL")
    expect("反例：没有 scene-world 行",
           run([place()], [place(center="1,2")]), "INCONCLUSIVE")
    expect("照片款分支",
           run([scene(style="photo", photo="0.520,0.410", anchor="0.520,0.410"), place()],
               [scene(style="photo", photo="0.520,0.410", anchor="0.520,0.410"),
                place(center="1,2")]), "PASS")

    print("SELFTEST", "PASS" if ok else "FAIL")
    return 0 if ok else 1


def main():
    args = sys.argv[1:]
    if args and args[0] == "--self-test":
        return self_test()
    if not args or args[0] in ("-h", "--help"):
        print(__doc__)
        return 2
    batches = []
    for path in args:
        sc, pl = parse(path)
        batches.append((path, sc, pl))
        print("== %s" % path)
        if not sc:
            print("   （无 scene-world）")
        for style, vals in sorted(sc.items()):
            for lens, photo, anchor, clock in sorted(vals):
                print("   style=%-10s lens=%-15s photo=%-15s anchor=%-15s clockAod=%s"
                      % (style, lens, photo, anchor, clock))
        print("   clock-place 取值 %d 种%s" % (
            len(pl), ("：" + "; ".join("%s|%s" % (c, s) for c, s in sorted(pl))) if pl else ""))
    verdict, bad, notes = judge(batches)
    for n in notes:
        print("  note: %s" % n)
    for b in bad:
        print("  BAD : %s" % b)
    print("VERDICT", verdict)
    return 0 if verdict == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main())
