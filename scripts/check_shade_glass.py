"""用合成色带验证下拉玻璃的屏幕坐标、壁纸切换和局部透明度。"""

from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
if len(sys.argv) == 2:
    sys.path.insert(0, sys.argv[1])

import skia

source = ROOT / "app/src/main/kotlin/com/coloros16/liquidglass/hook/IosShadeGlass.kt"
program = source.read_text(encoding="utf8").split('"""')[1]
effect = skia.RuntimeEffect.MakeForShader(program)


def sample(offset, blend, kind=1):
    builder = skia.RuntimeShaderBuilder(effect)
    gradient = skia.GradientShader.MakeLinear(
        [skia.Point(0, 0), skia.Point(0, 160)], [skia.ColorBLUE, skia.ColorRED]
    )
    builder.setChild("appImage", gradient)
    builder.setChild("wallImage", skia.Shaders.Color(skia.ColorGREEN))
    for name in ("appImageMap", "wallImageMap"):
        builder.setUniform(name, skia.V3(1, 0, 0))
    builder.setUniform("movement", skia.V3(offset, blend, 1))
    builder.setUniform("box", skia.V4(100, 120, 90, 30))
    builder.setUniform("lens", skia.V2(20, kind))
    surface = skia.Surface(200, 160)
    canvas = surface.getCanvas()
    canvas.clear(skia.ColorTRANSPARENT)
    canvas.drawRoundRect(skia.Rect.MakeXYWH(10, 90, 180, 60), 20, 20,
                         skia.Paint(Shader=builder.makeShader()))
    pixels = surface.makeImageSnapshot().toarray(colorType=skia.ColorType.kRGBA_8888_ColorType)
    return tuple(map(int, pixels[120, 100])), tuple(map(int, pixels[149, 100])), int(pixels[80, 100, 3])


def check():
    for kind in (0, 1):
        start = sample(-90, 0, kind)
        moved = sample(-30, 0, kind)
        half = sample(-30, .5, kind)
        wall = sample(0, 1, kind)
        assert start[0][0] < moved[0][0] and start[0][2] > moved[0][2]
        assert moved[0][1] < half[0][1] < wall[0][1]
        assert all(x[2] == 0 for x in (start, moved, half, wall))
        assert sample(-90, 0, kind) == start
        print("kind", kind, "centers", start[0], moved[0], half[0], wall[0])
    rim = sample(-30, 0, 2)
    assert rim[0][3] == 0 and rim[1][3] > 0 and rim[2] == 0
    print("PASS", skia.__version__, "rim", rim)


if __name__ == "__main__":
    check()
