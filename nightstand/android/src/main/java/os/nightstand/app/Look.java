package os.nightstand.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.SparseArray;
import java.io.File;
import java.util.Random;

/** The Echo look: every new view takes its colours, glass and type from here. */
final class Look {
  static final int FG = 0xFFFFFFFF, MUTED = 0xC2FFFFFF /* 76 % */, FAINT = 0x8FFFFFFF /* 56 % */,
      NIGHT = 0xFFFF5A4A;
  static final int ACCENT = 0xFFF2B33D, MIDNIGHT = 0xFF24304A;
  static final String FONT = "fonts/Inter.ttf";
  private static final SparseArray<Typeface> FACES = new SparseArray<>();
  private static File fontFile;
  private static AssetManager assets;
  private static Bitmap grain;
  private static final Paint GRAIN = new Paint();

  private Look() {}

  /** Host tests have no packaged assets, so they load the checkout's font file instead. */
  static synchronized void useFontFile(File file) {
    fontFile = file;
    FACES.clear();
  }

  static Typeface inter(Context c) {
    return inter(c, 400);
  }

  /** Text cut ('opsz' 14). */
  static Typeface inter(Context c, int weight) {
    return inter(c, weight, 0);
  }

  /** No Context: uses the assets remembered from the first call that had one (route bullets). */
  static Typeface inter(int weight, float sizePx) {
    return inter(null, weight, sizePx);
  }

  /**
   * Inter is a variable font; each weight and optical size is a cached instance. Sizes of 32 px
   * and up use the display cut ('opsz' 32), smaller ones the text cut ('opsz' 14).
   */
  static synchronized Typeface inter(Context c, int weight, float sizePx) {
    int cut = sizePx >= 32 ? 32 : 14, key = weight * 100 + cut;
    Typeface face = FACES.get(key);
    if (face != null) return face;
    if (assets == null && c != null) assets = c.getAssets();
    if (fontFile == null && assets == null) return Typeface.create(Typeface.SANS_SERIF, weight, false);
    try {
      Typeface.Builder b = fontFile != null ? new Typeface.Builder(fontFile) : new Typeface.Builder(assets, FONT);
      face = b.setFontVariationSettings("'wght' " + weight + ", 'opsz' " + cut).setWeight(weight).build();
    } catch (RuntimeException missing) {
      face = null;
    }
    if (face == null) face = Typeface.create(Typeface.SANS_SERIF, weight, false);
    FACES.put(key, face);
    return face;
  }

  /** Letter spacing in ems: display sizes are set tighter. */
  static float tracking(float sizePx) {
    return sizePx >= 200 ? -0.05f : sizePx >= 150 ? -0.045f : sizePx >= 80 ? -0.04f : sizePx >= 34 ? -0.025f : 0;
  }

  /** Face for the size, text size, fixed-width digits and tracking. */
  static Paint type(Paint p, Context c, float sizePx, int weight) {
    p.setTypeface(inter(c, weight, sizePx));
    p.setTextSize(sizePx);
    p.setFontFeatureSettings("tnum");
    p.setLetterSpacing(tracking(sizePx));
    return p;
  }

  /** Small-caps labels: semibold, spaced out. */
  static Paint caps(Paint p, Context c, float sizePx) {
    type(p, c, sizePx, 600);
    p.setLetterSpacing(0.14f);
    return p;
  }

  /** value, or its longest prefix plus "…" that fits width. */
  static String fit(Paint p, String value, float width) {
    if (value == null || p.measureText(value) <= width) return value;
    int n = p.breakText(value, true, Math.max(0, width - p.measureText("…")), null);
    String out = value.substring(0, n).trim() + "…";
    while (n > 0 && p.measureText(out) > width) out = value.substring(0, --n).trim() + "…";
    return out;
  }

  /** One shared 128 x 128 tile of subtle translucent noise from a fixed seed. */
  static synchronized Bitmap grain() {
    if (grain != null) return grain;
    int[] px = new int[128 * 128];
    Random r = new Random(7);
    // Low-alpha black/white noise: normal SRC_OVER alpha blend avoids GPU framebuffer readback.
    for (int i = 0; i < px.length; i++) {
      int a = 1 + r.nextInt(5);
      int rgb = r.nextBoolean() ? 0x00FFFFFF : 0;
      px[i] = (a << 24) | rgb;
    }
    grain = Bitmap.createBitmap(px, 128, 128, Bitmap.Config.ARGB_8888);
    GRAIN.setShader(new BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
    return grain;
  }

  /** Package-private for tests verifying the grain paint stays on fast SRC_OVER. */
  static Paint grainPaint() {
    grain();
    return GRAIN;
  }

  /** Tiles subtle translucent grain over the area, so large gradients don't band. */
  static void grain(Canvas c, RectF area) {
    grain();
    c.drawRect(area, GRAIN);
  }

  static float dp(Context c, float value) {
    return value * c.getResources().getDisplayMetrics().density;
  }
}
