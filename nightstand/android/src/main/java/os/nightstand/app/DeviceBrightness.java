package os.nightstand.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.Window;
import android.view.WindowManager;

/**
 * The board's own brightness, applied to its window: Auto follows the light sensor on a log
 * curve, Manual uses the saved level. Changes glide over about a second; -1 hands back to Android.
 */
final class DeviceBrightness {
  static final long SMOOTH_MS = 1000;
  static final float FLOOR = .08f;
  private final Window window;
  private ValueAnimator glide;
  private float target = -2;

  DeviceBrightness(Window window) {
    this.window = window;
  }

  /** FLOOR in the dark up to full at 1000 lux and above, even steps per decade of light. */
  static float curve(float lux) {
    if (!(lux >= 0)) return .6f; // no reading yet
    float t = (float) (Math.log10(lux + 1) / Math.log10(1001));
    return FLOOR + (1 - FLOOR) * Math.max(0, Math.min(1, t));
  }

  /** The daytime level from Settings → Device: Auto from lux (null = no sensor), else Manual. */
  static float daytime(Context c, Float lux) {
    if (BoardSettings.bool(c, "brightnessAuto")) return lux == null ? -1 : curve(lux);
    return Math.max(.02f, BoardSettings.integer(c, "brightness") / 100f);
  }

  /** Glides the window to level; -1 (Android's own) and the first call apply at once. */
  void set(float level) {
    float from = window.getAttributes().screenBrightness;
    boolean gliding = glide != null && glide.isRunning();
    if (Math.abs(level - target) < .01f && (gliding || Math.abs(from - level) < .01f)) return;
    target = level;
    if (glide != null) glide.cancel();
    if (level < 0 || from < 0) {
      apply(level);
      return;
    }
    glide = ValueAnimator.ofFloat(from, level);
    glide.setDuration(SMOOTH_MS);
    glide.addUpdateListener(a -> apply((float) a.getAnimatedValue()));
    glide.start();
  }

  private void apply(float level) {
    WindowManager.LayoutParams p = window.getAttributes();
    if (p.screenBrightness == level) return;
    p.screenBrightness = level;
    window.setAttributes(p);
  }
}
