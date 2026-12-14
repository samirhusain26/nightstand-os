package os.nightstand.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Seven round day chips, Monday first, in 64 px slots (each slot is its touch target). days uses
 * Alarms.Alarm's bits: bit0 = Mon .. bit6 = Sun. s = view height / 800.
 */
final class DayChips {
  static final float SLOT = 64f, CHIP = 56f, WIDTH = 7 * SLOT;
  static final String[] LETTERS = {"M", "T", "W", "T", "F", "S", "S"};
  static final String[] NAMES = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
  private static final Paint PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

  private DayChips() {}

  /** The seven chips' visual bounds. */
  static RectF[] rects(float left, float top, float s) {
    RectF[] out = new RectF[7];
    float inset = (SLOT - CHIP) / 2 * s;
    for (int i = 0; i < 7; i++) {
      float x = left + i * SLOT * s;
      out[i] = new RectF(x + inset, top + inset, x + (SLOT - (SLOT - CHIP) / 2) * s, top + (SLOT - (SLOT - CHIP) / 2) * s);
    }
    return out;
  }

  static int toggle(int days, int index) {
    return days ^ (1 << index);
  }

  /** "Once", "Every day", "Mon–Fri", "Weekends", or the days by name. */
  static String summary(int days) {
    if (days == 0) return "Once";
    if (days == 0b1111111) return "Every day";
    if (days == 0b0011111) return "Mon–Fri";
    if (days == 0b1100000) return "Weekends";
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < 7; i++)
      if ((days & (1 << i)) != 0) s.append(s.length() == 0 ? "" : ", ").append(NAMES[i]);
    return s.toString();
  }

  static void draw(Canvas c, float left, float top, int days, float s) {
    RectF[] chips = rects(left, top, s);
    for (int i = 0; i < 7; i++) {
      boolean on = (days & (1 << i)) != 0;
      PAINT.setColor(on ? Look.ACCENT : Buttons.SECONDARY);
      c.drawOval(chips[i], PAINT);
      Look.type(PAINT, null, 22 * s, on ? 700 : 600).setColor(on ? Buttons.PRIMARY_TEXT : Look.FG);
      PAINT.setTextAlign(Paint.Align.CENTER);
      c.drawText(LETTERS[i], chips[i].centerX(), chips[i].centerY() + 8 * s, PAINT);
      PAINT.setTextAlign(Paint.Align.LEFT);
    }
  }
}
