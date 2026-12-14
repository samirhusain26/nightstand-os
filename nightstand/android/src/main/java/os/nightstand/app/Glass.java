package os.nightstand.app;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import java.util.LinkedHashMap;
import java.util.Map;

/** The glass recipe: soft shadow, the blurred photo, a dark tint and a border lit from above. */
final class Glass {
  static final int TINT = 0x8011151E, EDGE_TOP = 0x5CFFFFFF, EDGE_BOTTOM = 0x12FFFFFF, SHADOW = 0x4D000000;
  static final float RADIUS = 28f, PILL = -1f;
  // Drawn on the main thread only, so one paint and one unit gradient serve every call.
  private static final Paint PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
  private static final LinearGradient EDGE = new LinearGradient(0, 0, 0, 1, EDGE_TOP, EDGE_BOTTOM, Shader.TileMode.CLAMP);
  private static final Matrix PLACE = new Matrix();
  /**
   * One quarter-scale blurred shape per box size, scaled up when drawn. A live blur (a shadow layer) was made again,
   * and kept, at every fraction of a pixel a page swipe passed through: about 70 MB on the Echo after a few swipes.
   */
  private static final Map<String, Bitmap> SHADOWS = new LinkedHashMap<String, Bitmap>(16, .75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
      return size() > 64;
    }
  };
  private static final Paint SPRITE = new Paint(Paint.FILTER_BITMAP_FLAG);
  private static final RectF TO = new RectF();
  /** Tests: how many shadows have been drawn so far. */
  static int shadowsMade;

  private Glass() {}

  /**
   * radius is in screen px, or PILL for half the height. s = view height / 800. A null backdrop
   * (a drawn background such as the alarm editor's sky) gets the tint and border only.
   */
  static void draw(Canvas c, RectF r, float radius, PhotoBackdrop backdrop, boolean veiled, float s) {
    float rad = radius == PILL ? r.height() / 2 : radius;
    PAINT.setShader(null);
    PAINT.setStyle(Paint.Style.FILL);
    if (backdrop != null) {
      shadow(c, r, rad, s);
      PAINT.setColor(0xFF000000);
      c.drawRoundRect(r, rad, rad, PAINT);
      backdrop.fillBlurred(c, r, rad, veiled);
    }
    PAINT.setColor(TINT);
    c.drawRoundRect(r, rad, rad, PAINT);
    float stroke = 1.5f * s, in = stroke / 2;
    PLACE.setScale(1, r.height());
    PLACE.postTranslate(0, r.top);
    EDGE.setLocalMatrix(PLACE);
    PAINT.setColor(0xFF000000);
    PAINT.setShader(EDGE);
    PAINT.setStyle(Paint.Style.STROKE);
    PAINT.setStrokeWidth(stroke);
    c.drawRoundRect(r.left + in, r.top + in, r.right - in, r.bottom - in, rad - in, rad - in, PAINT);
    PAINT.setShader(null);
    PAINT.setStyle(Paint.Style.FILL);
  }

  /** The soft shadow: the box blurred by 37 px, 14 px lower, in SHADOW. */
  private static void shadow(Canvas c, RectF r, float rad, float s) {
    final int div = 4;
    float blur = 37 * s / div;
    int pad = (int) Math.ceil(2 * blur); // the blur has faded out within two of its radii
    String key = Math.round(r.width()) + "x" + Math.round(r.height()) + "r" + Math.round(rad) + "s" + s;
    Bitmap sprite = SHADOWS.get(key);
    if (sprite == null) {
      float w = r.width() / div, h = r.height() / div;
      sprite = Bitmap.createBitmap((int) Math.ceil(w) + 2 * pad, (int) Math.ceil(h) + 2 * pad, Bitmap.Config.ALPHA_8);
      Paint blurred = new Paint(Paint.ANTI_ALIAS_FLAG);
      blurred.setMaskFilter(new BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL));
      new Canvas(sprite).drawRoundRect(pad, pad, pad + w, pad + h, rad / div, rad / div, blurred);
      SHADOWS.put(key, sprite);
      shadowsMade++;
    }
    float left = r.left - pad * div, top = r.top - pad * div + 14 * s;
    TO.set(left, top, left + sprite.getWidth() * div, top + sprite.getHeight() * div);
    SPRITE.setColor(SHADOW);
    c.drawBitmap(sprite, null, TO, SPRITE);
  }
}
