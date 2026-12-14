package os.nightstand.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import java.util.List;

/**
 * Pressed state for drawn targets: the pressed one shrinks a little and lightens, then eases
 * back on release. Hit rects grow to at least 64 px (48 dp on the Echo) without changing visuals.
 */
final class Press {
  static final float MIN = 64f, SCALE = 0.97f;
  static final int LIGHTEN = 0x14FFFFFF; // 8 % white
  static final long RELEASE_MS = 120;
  private final View host;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF target = new RectF();
  private boolean pressed, reduced;
  private long releasedAt;

  Press(View host) {
    this.host = host;
    paint.setColor(LIGHTEN);
  }

  /** Lighten only, no scale. */
  void setReducedMotion(boolean reduced) {
    this.reduced = reduced;
  }

  /** visual grown about its centre to at least min x min. */
  static RectF hitRect(RectF visual, float min) {
    float dx = Math.max(0, (min - visual.width()) / 2), dy = Math.max(0, (min - visual.height()) / 2);
    return new RectF(visual.left - dx, visual.top - dy, visual.right + dx, visual.bottom + dy);
  }

  /** The target whose hit rect holds the point and whose centre is nearest; -1 for none. Empty rects are skipped. */
  static int pick(List<RectF> visuals, float x, float y, float min) {
    int best = -1;
    float nearest = Float.MAX_VALUE;
    for (int i = 0; i < visuals.size(); i++) {
      RectF v = visuals.get(i);
      if (v.isEmpty() || !hitRect(v, min).contains(x, y)) continue;
      float d = (v.centerX() - x) * (v.centerX() - x) + (v.centerY() - y) * (v.centerY() - y);
      if (d < nearest) {
        nearest = d;
        best = i;
      }
    }
    return best;
  }

  /** null clears at once. */
  void down(RectF target) {
    pressed = target != null;
    releasedAt = 0;
    if (pressed) this.target.set(target);
    else this.target.setEmpty();
    host.invalidate();
  }

  /** For ACTION_UP and ACTION_CANCEL; the release animates. */
  void up() {
    if (!pressed) return;
    pressed = false;
    releasedAt = SystemClock.uptimeMillis();
    host.invalidate();
  }

  /** 1 while pressed, easing to 0 over RELEASE_MS after release; 0 for any other target. */
  private float amount(RectF t) {
    if (target.isEmpty() || !target.equals(t)) return 0;
    if (pressed) return 1;
    float left = 1 - (SystemClock.uptimeMillis() - releasedAt) / (float) RELEASE_MS;
    if (left <= 0) {
      target.setEmpty();
      return 0;
    }
    host.postInvalidateOnAnimation();
    return left;
  }

  /** Call before drawing a target: scales the canvas about its centre while pressed; returns the save count. */
  int begin(Canvas c, RectF t) {
    int save = c.save();
    float a = amount(t);
    if (a > 0 && !reduced) {
      float k = 1 - (1 - SCALE) * a;
      c.scale(k, k, t.centerX(), t.centerY());
    }
    return save;
  }

  /** Call after: lightens the pressed target, then restores. */
  void end(Canvas c, RectF t, float radius, int save) {
    float a = amount(t);
    if (a > 0) {
      paint.setAlpha(Math.round(a * Color.alpha(LIGHTEN)));
      c.drawRoundRect(t, radius, radius, paint);
    }
    c.restoreToCount(save);
  }
}
