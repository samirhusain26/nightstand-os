package os.nightstand.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import java.util.Random;

/**
 * The small companion eyes: two white pills in a glass capsule. They blink every 6–8 s, drift up
 * to 4 px over about 18 s in whole pixels, bop to music and glance toward the leave chip. They
 * wear one mood at a time ({@link EyeMood}), as a change of shape only: a level lid when sleepy,
 * a lifted lower edge when pleased, a lower eye for a squint. A mood eases in and out over two
 * seconds and then holds still, so the owner redraws only when {@link #dirty} says the pose moved.
 */
final class SmallEyes {
  static final long BLINK_MS = 180, MOOD_MS = 2000;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Random random = new Random();
  private final RectF eye = new RectF();
  private final Path shape = new Path(), cut = new Path();
  /** How far each mood's shape was on (0 … 1) when the mood last changed, by EyeMood constant. */
  private final float[] from = new float[4];
  private long nextBlink = SystemClock.uptimeMillis() + 6000 + random.nextInt(2000), blinkStart = -1;
  private long moodStart = -MOOD_MS, drawnPose = Long.MIN_VALUE;
  private int mood;
  private boolean reduced, bop, glance;

  SmallEyes() {
    paint.setColor(Look.FG);
  }

  /** No drift or bop, and a mood is worn at once; the blink stays. */
  void setReducedMotion(boolean reduced) {
    this.reduced = reduced;
  }

  /**
   * bop: music is playing and Settings allows it; glance: leave within 5 minutes; mood: an
   * EyeMood. ease is false when the eyes were not on screen, so they arrive already in the mood.
   */
  void set(boolean bop, boolean glance, int mood, boolean ease) {
    this.bop = bop;
    this.glance = glance;
    if (mood == this.mood) return;
    long t = SystemClock.uptimeMillis();
    for (int m = 1; m < from.length; m++) from[m] = amount(m, t);
    this.mood = mood;
    moodStart = ease && !reduced ? t : t - MOOD_MS;
  }

  /** How far mood m's shape is on at t: 0 not at all … 1 fully. */
  private float amount(int m, long t) {
    float p = reduced ? 1 : Math.min(1, (t - moodStart) / (float) MOOD_MS);
    return from[m] + ((m == mood ? 1 : 0) - from[m]) * p * p * (3 - 2 * p);
  }

  /** 0 open … 1 closed. */
  private float closed(long t) {
    if (t >= nextBlink && blinkStart < 0) blinkStart = t;
    if (blinkStart < 0) return 0;
    float p = (t - blinkStart) / (float) BLINK_MS;
    if (p >= 1) {
      blinkStart = -1;
      nextBlink = t + 6000 + random.nextInt(2000);
      return 0;
    }
    return (float) Math.sin(Math.PI * p);
  }

  private int dx(long t) {
    if (glance) return -4;
    return reduced ? 0 : (int) Math.round(4 * Math.sin(2 * Math.PI * t / 18_000.0));
  }

  private int dy(long t) {
    int drift = reduced ? 0 : (int) Math.round(2 * Math.sin(2 * Math.PI * t / 13_000.0));
    int beat = bop && !reduced ? (int) Math.round(-2 * Math.abs(Math.sin(Math.PI * t / 500.0))) : 0;
    return drift + beat + (glance ? 1 : 0);
  }

  private long pose(long t) {
    long pose = (dx(t) + 16) * 4096 + (dy(t) + 16) * 64 + Math.round(closed(t) * 16);
    for (int m = 1; m < from.length; m++) pose = pose * 64 + Math.round(amount(m, t) * 32);
    return pose;
  }

  /** The visible pose differs from the last one drawn. */
  boolean dirty() {
    return pose(SystemClock.uptimeMillis()) != drawnPose;
  }

  /** How soon to check again: every frame while blinking, bopping or easing a mood, otherwise a few times a second. */
  long delay() {
    boolean easing = !reduced && SystemClock.uptimeMillis() - moodStart < MOOD_MS;
    return blinkStart >= 0 || (bop && !reduced) || easing ? 16 : 120;
  }

  /** capsule is the glass pill; eyes are 20 × 38 in a 72 px capsule, 16 × 30 in a 64 px one. */
  void draw(Canvas c, RectF capsule, PhotoBackdrop backdrop, boolean veiled, float s) {
    Glass.draw(c, capsule, Glass.PILL, backdrop, veiled, s);
    drawPills(c, capsule, s);
  }

  /** The eyes alone, for the small view that sits over a capsule its page drew. */
  void drawPills(Canvas c, RectF capsule, float s) {
    long t = SystemClock.uptimeMillis();
    drawnPose = pose(t);
    float lid = amount(EyeMood.SLEEPY, t), smile = amount(EyeMood.PLEASED, t), squint = amount(EyeMood.SQUINT, t);
    boolean large = capsule.height() >= 70 * s;
    float w = (large ? 20 : 16) * s, h = (large ? 38 : 30) * s, apart = capsule.width() * .165f;
    float open = h * (1 - .88f * closed(t)) * (1 - .58f * squint); // a squint is a level oval, wider than high
    float cx = capsule.centerX() + dx(t) * s, cy = capsule.centerY() + dy(t) * s;
    for (int side = -1; side <= 1; side += 2) {
      float x = cx + side * apart;
      eye.set(x - w / 2, cy - open / 2, x + w / 2, cy + open / 2);
      if (lid == 0 && smile == 0) {
        c.drawRoundRect(eye, w / 2, Math.min(w, open) / 2, paint);
        continue;
      }
      shape.rewind();
      shape.addRoundRect(eye, w / 2, Math.min(w, open) / 2, Path.Direction.CW);
      if (lid > 0) { // sleepy: a level lid over the top third, moving in whole pixels so its edge stays crisp
        cut.rewind();
        cut.addRect(eye.left - 1, eye.top - 1, eye.right + 1, eye.top + Math.round(lid * open / 3), Path.Direction.CW);
        shape.op(cut, Path.Op.DIFFERENCE);
      }
      if (smile > 0) { // pleased: a cheek lifts the lower edge, most in the middle
        float r = .6f * w;
        cut.rewind();
        cut.addCircle(x, eye.bottom + r - smile * .42f * open, r, Path.Direction.CW);
        shape.op(cut, Path.Op.DIFFERENCE);
      }
      c.drawPath(shape, paint);
    }
  }
}
