import android.graphics.*;
import com.coloros16.liquidglass.engine.*;
import com.coloros16.liquidglass.ui.SeedlingCapsulePainter;
import kotlin.Unit;
import java.io.FileOutputStream;

public final class SeedlingCapsuleProbe {
    public static void main(String[] args) throws Exception {
        try {
            render(args);
        } catch (Throwable failure) {
            failure.printStackTrace(System.out);
            System.exit(1);
        }
    }
    public static void render(String[] args) throws Exception {
        if (Typeface.DEFAULT == null) {
            java.lang.reflect.Method load = Typeface.class.getDeclaredMethod("loadPreinstalledSystemFontMap");
            load.setAccessible(true);
            load.invoke(null);
        }
        Bitmap bmp = Bitmap.createBitmap(960, 760, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.WHITE);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        SeedlingLayoutParams params = new SeedlingLayoutParams();
        SeedlingCapsulePainter painter = new SeedlingCapsulePainter();
        String[] labels = {
            "充电中 88%", "配送中 11:17送达", "超级闪充 45%", "左转 31米",
            "已接单 7月11日 00:47", "跑步 0.6 km", "待支付 28.56元", "录音中 00:00",
            "已进站", "行程中 17:20到", "胎压低", "登机口 B203"
        };
        for(int i=0;i<labels.length;i++) {
            int x=240+480*(i%2), y=60+(i/2)*126;
            SeedlingKind kind = i==7 ? SeedlingKind.RECORDING : SeedlingKind.LIVE_UPDATE;
            SeedlingCompact compact = new SeedlingCompact(null,labels[i],null,"",null,null,null);
            SeedlingActivity act = new SeedlingActivity("demo","demo",kind,1,false,1000,1000,compact,new SeedlingExpanded(),true,null,40,false,0,false);
            SeedlingCutoutGeometry.Hole hole = new SeedlingCutoutGeometry.Hole(x-14,y-14,x+14,y+14,x*2);
            float lead = painter.leadingWidth(act,72000,params,2);
            float w = params.fitCapsule(painter.naturalWidth(act,72000,params,2,hole),720,2,hole,0);
            float left = x-14-params.holeGapPx(2)-params.padEndPx(2)-lead;
            canvas.save();
            canvas.translate(x-left-w/2,0);
            ink.setColor(Color.BLACK);
            canvas.drawRoundRect(left,y-30,left+w,y+30,30,30,ink);
            ink.setColor(0xff212121);
            canvas.drawCircle(x,y,14,ink);
            painter.draw(canvas,act,72000,params,2,hole,left,y-30,w,60,1,
              (cx,cy,size,tint)->{ink.setColor(0xff4C91DB);canvas.drawCircle(cx,cy,size/2,ink);return Unit.INSTANCE;},
              (cx,cy,r,active)->Unit.INSTANCE);
            canvas.restore();
        }
        try(FileOutputStream os=new FileOutputStream(args[0])){bmp.compress(Bitmap.CompressFormat.PNG,100,os);}
        System.out.println("PASS samples="+labels.length);
    }
}
