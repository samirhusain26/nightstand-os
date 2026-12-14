package os.nightstand.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Primary and secondary buttons: pills 72 px tall. Primary is the accent with dark text, secondary
 * 14 % white with white text. Pair with Press for the pressed state; s = view height / 800.
 */
final class Buttons {
  static final float H = 72f;
  static final int PRIMARY_TEXT = 0xFF1A1206, SECONDARY = 0x24FFFFFF;
  // Drawn on the main thread only.
  private static final Paint PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

  private Buttons() {}

  static void draw(Canvas c, RectF r, String label, boolean primary, float s) {
    PAINT.setColor(primary ? Look.ACCENT : SECONDARY);
    c.drawRoundRect(r, r.height() / 2, r.height() / 2, PAINT);
    Look.type(PAINT, null, 24 * s, primary ? 700 : 600).setColor(primary ? PRIMARY_TEXT : Look.FG);
    PAINT.setTextAlign(Paint.Align.CENTER);
    c.drawText(Look.fit(PAINT, label, r.width() - 24 * s), r.centerX(), r.centerY() + 8.5f * s, PAINT);
    PAINT.setTextAlign(Paint.Align.LEFT);
  }
}
