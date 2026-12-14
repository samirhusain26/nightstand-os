package os.nightstand.app;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Looper;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.Random;
import java.util.function.BooleanSupplier;
import org.robolectric.Shadows;
import android.view.View;
import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Echo Show 8 screen helpers: 1280 x 800 px, 961 x 600 dp at tvdpi. */
final class Echo {
  static final String QUALIFIERS = "w961dp-h600dp-land-tvdpi";
  static final int W = 1280, H = 800;

  static void useBundledFont() {
    Look.useFontFile(new File(System.getProperty("assetDir"), Look.FONT));
  }

  static void layout(View v) {
    v.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
    v.layout(0, 0, W, H);
  }

  static Bitmap render(View v) {
    layout(v);
    Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(b));
    return b;
  }

  static Bitmap save(View v, String file) throws Exception {
    Bitmap b = render(v);
    save(b, file);
    return b;
  }

  static void save(Bitmap b, String file) throws Exception {
    try (OutputStream s = Files.newOutputStream(Paths.get(System.getProperty("outDir"), file + ".png"))) {
      assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, s));
    }
  }

  /**
   * A generated stand-in for one of his photos: a sky gradient over a skyline of random blocks.
   * Bright = pale midday sky; otherwise a dark dusk. Never a real photo.
   */
  static File scene(File dir, String name, boolean bright, long seed) throws Exception {
    int w = 2400, h = 1600;
    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setShader(new LinearGradient(0, 0, 0, h, bright ? 0xff8ec5f0 : 0xff141a33,
        bright ? 0xfff4f7fb : 0xffd9844a, Shader.TileMode.CLAMP));
    c.drawRect(0, 0, w, h, p);
    p.setShader(null);
    Random r = new Random(seed);
    for (int x = 0; x < w; ) {
      int bw = 90 + r.nextInt(220), bh = 200 + r.nextInt(bright ? 500 : 700);
      int grey = bright ? 0x50 + r.nextInt(0x30) : 0x10 + r.nextInt(0x0c);
      p.setColor(0xff000000 | grey << 16 | grey << 8 | Math.min(255, grey + 12));
      c.drawRect(x, h - bh, x + bw, h, p);
      p.setColor(bright ? 0x55ffffff : 0x99ffd27a);
      for (int y = h - bh + 30; y < h - 20; y += 46)
        for (int wx = x + 16; wx < x + bw - 20; wx += 34) if (r.nextInt(3) > 0) c.drawRect(wx, y, wx + 14, y + 22, p);
      x += bw + 6;
    }
    dir.mkdirs();
    File f = new File(dir, name);
    try (OutputStream out = new FileOutputStream(f)) {
      b.compress(Bitmap.CompressFormat.JPEG, 92, out);
    }
    b.recycle();
    return f;
  }

  static float luma(int argb) {
    return PhotoMath.luma(argb);
  }

  static float meanLuma(Bitmap b, RectF area) {
    double sum = 0;
    int n = 0;
    for (int y = Math.max(0, (int) area.top); y < Math.min(b.getHeight(), (int) area.bottom); y++)
      for (int x = Math.max(0, (int) area.left); x < Math.min(b.getWidth(), (int) area.right); x++, n++)
        sum += luma(b.getPixel(x, y));
    return n == 0 ? 0 : (float) (sum / n);
  }

  /** Each ARGB channel within tolerance. */
  static void near(int expected, int actual, int tolerance) {
    for (int shift = 0; shift < 32; shift += 8)
      assertTrue(String.format("expected #%08X, was #%08X", expected, actual),
          Math.abs(((expected >>> shift) & 0xff) - ((actual >>> shift) & 0xff)) <= tolerance);
  }

  static void until(BooleanSupplier result) throws Exception {
    long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
    do {
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      if (result.getAsBoolean()) return;
      Thread.sleep(25);
    } while (System.nanoTime() < deadline);
    fail("timed out");
  }
}
