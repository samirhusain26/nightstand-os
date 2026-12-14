package os.nightstand.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** The drawn switch: a track from 25 % white to the accent, and a white knob that slides. */
final class Toggle {
  static final float W = 84f, H = 48f, KNOB = 38f;
  static final long MS = 160;
  private static final int OFF = 0x40FFFFFF;
  private static final Paint PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);

  private Toggle() {}

  /** 0 = off, 1 = on; eased out over MS after a change; reduced jumps. */
  static float position(boolean on, long sinceChangeMs, boolean reduced) {
    if (reduced || sinceChangeMs >= MS) return on ? 1 : 0;
    float t = 1 - Math.max(0, sinceChangeMs) / (float) MS, eased = 1 - t * t * t;
    return on ? eased : 1 - eased;
  }

  /** r is the track; s = view height / 800. */
  static void draw(Canvas c, RectF r, float position, float s) {
    PAINT.setColor(mix(OFF, Look.ACCENT, position));
    c.drawRoundRect(r, r.height() / 2, r.height() / 2, PAINT);
    float knob = KNOB * s / 2, inset = r.height() / 2 - knob;
    PAINT.setColor(0xFFFFFFFF);
    c.drawCircle(r.left + inset + knob + position * (r.width() - 2 * (inset + knob)), r.centerY(), knob, PAINT);
  }

  private static int mix(int from, int to, float t) {
    int out = 0;
    for (int shift = 0; shift < 32; shift += 8) {
      int a = (from >>> shift) & 0xff, b = (to >>> shift) & 0xff;
      out |= Math.round(a + (b - a) * t) << shift;
    }
    return out;
  }
}
