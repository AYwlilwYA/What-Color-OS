import android.graphics.Path;
import android.graphics.RectF;
import android.view.SurfaceControl;
import com.coloros16.liquidglass.sf.SfBand;
import com.coloros16.liquidglass.sf.SfBlurCall;
import com.coloros16.liquidglass.sf.SfRegionMask;
import java.util.List;

public final class SfRegionProbe {
    private static void submit(float[][] rows) {
        SurfaceControl target = new SurfaceControl.Builder().setName("LgShapeProbe")
            .setHidden(true).setBufferSize(640, 480).build();
        try {
            if (!target.isValid()) throw new AssertionError("invalid layer");
            String error = SfBlurCall.INSTANCE.applyRegions(target, rows, 0);
            if (error != null) throw new AssertionError(error);
            error = SfBlurCall.INSTANCE.applyRegions(target, new float[0][], 0);
            if (error != null) throw new AssertionError(error);
            System.out.println("submitted=" + rows.length + " cleared=true");
        } finally {
            target.release();
        }
    }

    private static float[][] convert(Path path, float corner) {
        SfRegionMask snapshot = SfRegionMask.Companion.snapshot(path, new RectF(10, 20, 110, 100), 200, 160);
        path.reset();
        List<SfBand> bands = snapshot.bands(200, 160, corner);
        return SfBand.Companion.encode(bands, -12, 6, 200, 160, corner, 13);
    }

    private static void check(int kind, Path path) {
        float[][] rows = convert(path, 0);
        int area = 0;
        for (int y = 0; y < 160; y++) {
            for (int x = 0; x < 200; x++) {
                boolean inside = kind == 0 ? x < 60 || y >= 64 :
                    kind == 1 ? x < 60 || x >= 140 || y < 40 || y >= 120 :
                    kind == 2 ? x < 60 || x >= 140 :
                    kind == 3 ? x >= 60 && x < 140 && y >= 40 && y < 120 : false;
                int hits = 0;
                for (float[] r : rows) {
                    if (r.length != 32 || r[6] != 0) throw new AssertionError("layout");
                    if (x - 12 >= r[2] && y + 6 >= r[3] && x - 12 < r[4] && y + 6 < r[5]) hits++;
                }
                if (hits != (inside ? 1 : 0)) throw new AssertionError(kind + " " + x + "," + y + " hits=" + hits);
                area += hits;
            }
        }
        System.out.println("shape=" + kind + " bands=" + rows.length + " area=" + area);
    }

    public static void main(String[] args) {
        try {
            verify(args);
        } catch (Throwable failure) {
            failure.printStackTrace(System.out);
            System.exit(1);
        }
        System.exit(0);
    }

    private static void verify(String[] args) {
        Path p = new Path();
        p.addRect(10, 20, 40, 52, Path.Direction.CW);
        p.addRect(10, 52, 110, 100, Path.Direction.CW);
        check(0, p);
        p.setFillType(Path.FillType.EVEN_ODD);
        p.addRect(10, 20, 110, 100, Path.Direction.CW);
        p.addRect(40, 40, 80, 80, Path.Direction.CW);
        check(1, p);
        p.addRect(10, 20, 40, 100, Path.Direction.CW);
        p.addRect(80, 20, 110, 100, Path.Direction.CW);
        check(2, p);
        p.addRect(40, 40, 80, 80, Path.Direction.CW);
        check(3, p);
        check(4, p);
        p.addRoundRect(10, 20, 110, 100, 8, 8, Path.Direction.CW);
        float[][] fast = convert(p, 16);
        if (fast.length != 1 || fast[0][6] != 16) throw new AssertionError("round");
        p.setFillType(Path.FillType.EVEN_ODD);
        p.addRect(10, 20, 110, 100, Path.Direction.CW);
        p.addCircle(60, 60, 20, Path.Direction.CW);
        float[][] ring = convert(p, 0);
        if (ring.length < 4) throw new AssertionError("circle");
        for (float[] row : ring) {
            if (row[2] <= 88 && row[4] > 88 && row[3] <= 86 && row[5] > 86) throw new AssertionError("center");
        }
        for (int[] screen : new int[][]{{1080, 2376}, {1264, 2780}, {1440, 3168}}) {
            float scale = Math.min(1f, 380f / (screen[1] * 0.3f));
            float w = screen[0] * 0.7f * scale;
            float h = screen[1] * 0.3f * scale;
            p.reset();
            p.addOval(0, 0, w * 0.45f, h, Path.Direction.CW);
            p.addOval(w * 0.55f, 0, w, h, Path.Direction.CW);
            SfRegionMask pair = SfRegionMask.Companion.snapshot(p, new RectF(0, 0, w, h), w, h);
            List<SfBand> parts = pair.bands(w, h, h / 4f);
            if (parts == null || parts.isEmpty()) throw new AssertionError("pair missing");
            float[][] result = SfBand.Companion.encode(parts, 0, 0, w, h, 0, 13);
            if (result.length != parts.size()) throw new AssertionError("pair invalid");
            for (float[] row : result) {
                if (row[2] < w / 2 && row[4] > w / 2) throw new AssertionError("pair gap");
            }
            System.out.println("pair=" + screen[0] + " rows=" + parts.size());
            if (args.length == 1 && "--submit".equals(args[0])) submit(result);
        }
        System.out.println("PASS pixels=160000 round=" + fast.length + " circularHole=" + ring.length);
    }
}
