package os.nightstand.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.view.View;

/**
 * The warmer evening screen: a multiply wash over everything drawn under it in the window, so white
 * turns peach and black stays black. Gone at 0; it never takes a touch or speaks to a screen reader.
 */
final class WarmTint extends View {
  private float amount;
  private int color = 0xFFFFFFFF;

  WarmTint(Context c) {
    super(c);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    setVisibility(GONE);
  }

  /** 0 (none) to 1 (Evening.WARM). */
  void set(float to) {
    to = Math.max(0, Math.min(1, to));
    if (to == amount) return;
    amount = to;
    color = Evening.tint(to);
    setVisibility(to > 0 ? VISIBLE : GONE);
    invalidate();
  }

  float amount() {
    return amount;
  }

  @Override
  protected void onDraw(Canvas c) {
    c.drawColor(color, PorterDuff.Mode.MULTIPLY);
  }
}
