package os.nightstand.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** A text value that crossfades for 240 ms when it changes (120 ms with reduced motion). */
final class TextFade {
  static final long MS = 240, REDUCED_MS = 120;
  private final View host;
  private String shown, previous;
  private long changedAt;
  private boolean reduced;

  TextFade(View host) {
    this.host = host;
  }

  void setReducedMotion(boolean reduced) {
    this.reduced = reduced;
  }

  /** 0 just after a change, 1 once settled; the first value appears at once. */
  float progress() {
    if (previous == null) return 1;
    float t = (SystemClock.uptimeMillis() - changedAt) / (float) (reduced ? REDUCED_MS : MS);
    if (t >= 1) {
      previous = null;
      return 1;
    }
    host.postInvalidateOnAnimation();
    return t;
  }

  void set(String value) {
    if (value == null) value = "";
    if (value.equals(shown)) return;
    if (shown != null && !shown.isEmpty() && host.isShown()) {
      previous = shown;
      changedAt = SystemClock.uptimeMillis();
    }
    shown = value;
  }

  String value() {
    return shown == null ? "" : shown;
  }

  /** Draws the value with p's typeface, size, colour and alignment, crossfading from the last one. */
  void draw(Canvas c, Paint p, float x, float y) {
    float t = progress();
    int color = p.getColor(), alpha = Color.alpha(color);
    if (previous != null && t < 1) {
      p.setAlpha(Math.round(alpha * (1 - t)));
      c.drawText(previous, x, y, p);
    }
    p.setAlpha(Math.round(alpha * t));
    c.drawText(value(), x, y, p);
    p.setColor(color);
  }
}
