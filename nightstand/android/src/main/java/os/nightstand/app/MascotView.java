package os.nightstand.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.util.Random;

/**
 * RoboEyes pill eyes. MODE_EYES is the soft-glow full screen shown when the small eyes are tapped:
 * a radial gradient in the chosen eyes colour, glowing eyes and grain; it fades in over 1.2 s and
 * back after 10 s or a tap. MODE_NIGHT (bedside) and MODE_DAWN (ring screen) keep their own looks.
 * RoboEyes steps at 30 Hz; frames in between are interpolated, so the eyes move at the display's rate.
 */
final class MascotView extends View {
  static final int MODE_EYES = 0, MODE_NIGHT = 2, MODE_DAWN = 4;
  static final long STEP_MS = 33, FADE_MS = 1200, SHOW_MS = 10_000;
  private static final long NIGHT_FADE_AFTER_MS = 60_000, NIGHT_FADE_MS = 4000;
  private static final int DAWN_EYES = 0xFFFFF3DF, EYE_BOTTOM = 0xFFE6ECFB, GLOW = 0xFFAAC3FF;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Path path = new Path();
  private final RectF rect = new RectF(), full = new RectF();
  private final Matrix matrix = new Matrix();
  private final RoboEyes eyes;
  private final LinearGradient eyeFill = new LinearGradient(0, 0, 0, 1, 0xFFFFFFFF, EYE_BOTTOM, Shader.TileMode.CLAMP);
  private Canvas canvas;
  private int mode = MODE_EYES, color = Look.MIDNIGHT, dawnInk = DAWN_EYES, recorded, framesSinceSize;
  private long modeSince, lastStep = -1;
  private boolean reducedMotion, tappable = true, hiding, happy;
  private float dawn = 1, scale = 1;
  // Eye rects of the previous and latest RoboEyes step: x, y, w, h, r for up to two eyes.
  private float[] previous = new float[10], latest = new float[10];
  private int previousCount, latestCount;
  private Shader floor;
  private Bitmap glow, backdrop;
  private Runnable onFinished;
  private final Runnable hide = this::hide;

  MascotView(Context context) {
    this(context, new Random());
  }

  MascotView(Context context, Random random) {
    super(context);
    paint.setDither(true);
    eyes = new RoboEyes(new RoboEyes.Surface() {
      @Override public void clear(int c) {
        if (mode != MODE_EYES && canvas != null && android.graphics.Color.alpha(c) > 0) canvas.drawColor(c);
      }

      @Override public void fillRoundRect(float x, float y, float w, float h, float r, int c) {
        if (mode == MODE_EYES) {
          if (recorded == 2) return;
          int at = 5 * recorded++;
          latest[at] = x;
          latest[at + 1] = y;
          latest[at + 2] = w;
          latest[at + 3] = h;
          latest[at + 4] = r;
          return;
        }
        paint.setColor(c);
        // The dawn eyes sit on the sunrise, so their eyelids (drawn in the clear background colour) cut the eye out.
        boolean cut = mode == MODE_DAWN && happy && android.graphics.Color.alpha(c) == 0;
        if (cut) paint.setXfermode(CLEAR);
        canvas.drawRoundRect(x, y, x + w, y + h, r, r, paint);
        paint.setXfermode(null);
      }

      @Override public void fillTriangle(float x0, float y0, float x1, float y1, float x2, float y2, int c) {
        if (mode == MODE_EYES) return; // the default mood draws no eyelids
        paint.setColor(c);
        path.reset();
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        path.close();
        canvas.drawPath(path, paint);
      }
    }, random);
    eyes.setMood(RoboEyes.DEFAULT);
    setContentDescription("Eyes");
  }

  void setReducedMotion(boolean reduced) {
    reducedMotion = reduced;
    applyMode();
  }

  /** The ring screen owns taps; full-screen eyes close on a tap. */
  void setTappable(boolean tappable) {
    this.tappable = tappable;
  }

  /** The eyes colour from Settings (Midnight by default); the glow recipe is the same for each. */
  void setColor(int color) {
    if (this.color == color) return;
    this.color = color;
    recycleBackdrop();
  }

  private void recycleBackdrop() {
    if (backdrop != null) backdrop.recycle();
    backdrop = null;
  }

  Bitmap backdrop() {
    return backdrop;
  }

  void setOnFinished(Runnable r) {
    onFinished = r;
  }

  void setMode(int mode) {
    if (this.mode == mode) return;
    this.mode = mode;
    modeSince = SystemClock.uptimeMillis();
    if (getWidth() > 0) sizes();
    applyMode();
  }

  int mode() {
    return mode;
  }

  /** Happy eyes (^ ^): the ring screen's thank-you once the eyes have been held. */
  void setHappy(boolean happy) {
    this.happy = happy;
    eyes.setMood(happy ? RoboEyes.HAPPY : RoboEyes.DEFAULT);
  }

  boolean happy() {
    return happy;
  }

  void setDawnProgress(float progress) {
    dawn = Math.max(0, Math.min(1, progress));
  }

  /** The dawn eyes' colour from the ring screen: cream on the dark sky, dark once the light is behind them. */
  void setDawnInk(int ink) {
    dawnInk = ink;
  }

  /** Fades in, then back after SHOW_MS. */
  void show() {
    hiding = false;
    setAlpha(0);
    animate().alpha(1).setDuration(reducedMotion ? TextFade.REDUCED_MS : FADE_MS).start();
    removeCallbacks(hide);
    postDelayed(hide, SHOW_MS);
  }

  /** Fades out, then calls the finished hook. */
  void hide() {
    if (hiding) return;
    hiding = true;
    removeCallbacks(hide);
    long ms = reducedMotion ? TextFade.REDUCED_MS : FADE_MS / 2;
    animate().alpha(0).setDuration(ms).start();
    postDelayed(() -> {
      if (onFinished != null) onFinished.run();
    }, ms);
  }

  private void applyMode() {
    eyes.setAutoblinker(mode != MODE_NIGHT, 3, 4);
    eyes.setIdleMode(!reducedMotion && mode == MODE_EYES, 2, 3);
    eyes.setCuriosity(false);
    eyes.setHFlicker(false);
    eyes.setVFlicker(false);
    eyes.setBop(0);
    eyes.setOpenAmount(1);
    eyes.setPosition(RoboEyes.DEFAULT);
    String[] names = {"Eyes", "", "Sleepy eyes", "", "Waking eyes"};
    setContentDescription(names[mode]);
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    if (w == 0 || h == 0) return;
    scale = Math.min(w / 1280f, h / 800f);
    eyes.begin(w, h, 30);
    sizes();
    applyMode();
    recycleBackdrop();
    floor = null;
    if (glow != null) glow.recycle();
    glow = null;
  }

  /** 220 × 340 pills, radius 70, 150 apart; the alarm's sunrise eyes are wide and low. */
  private void sizes() {
    boolean low = mode == MODE_DAWN;
    eyes.setWidth(px(low ? 200 : 220), px(low ? 200 : 220));
    eyes.setHeight(px(low ? 140 : 340), px(low ? 140 : 340));
    eyes.setBorderradius(px(low ? 60 : 70), px(low ? 60 : 70));
    eyes.setSpacebetween(px(low ? 100 : 150));
    eyes.setPosition(RoboEyes.DEFAULT);
    framesSinceSize = 0;
  }

  /** RoboEyes centres from the current size, so centre again once the eyes have grown in. */
  private void recentre() {
    if (++framesSinceSize == 15) eyes.setPosition(RoboEyes.DEFAULT);
  }

  private int px(float design) {
    return Math.max(1, Math.round(design * scale));
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (!tappable) return false;
    if (e.getActionMasked() == MotionEvent.ACTION_UP && mode == MODE_EYES) hide();
    return true;
  }

  private int eyeColour() {
    if (mode == MODE_DAWN) return dawnInk;
    long lit = SystemClock.uptimeMillis() - modeSince - NIGHT_FADE_AFTER_MS;
    float alpha = .4f * (lit <= 0 ? 1 : Math.max(0, 1 - lit / (float) NIGHT_FADE_MS));
    return (Math.round(alpha * 255) << 24) | (Look.NIGHT & 0xffffff);
  }

  /** Draws one frame for the given clock; host tests call it to settle the tweening. */
  void frame(Canvas c, long millis) {
    canvas = c;
    if (mode != MODE_EYES) {
      eyes.setColors(mode == MODE_NIGHT ? 0xff000000 : 0, eyeColour());
      eyes.setOpenAmount(mode == MODE_DAWN ? dawn : .1f);
      int layer = mode == MODE_DAWN && happy ? c.saveLayer(null, null) : -1;
      eyes.drawEyes(millis);
      if (layer >= 0) c.restoreToCount(layer);
      recentre();
      return;
    }
    if (lastStep < 0 || millis - lastStep > 10 * STEP_MS) {
      step(millis);
      step(millis);
    }
    while (millis - lastStep >= STEP_MS) step(lastStep + STEP_MS);
    drawGlowing(c, Math.min(1, (millis - lastStep) / (float) STEP_MS));
  }

  private void step(long at) {
    float[] swap = previous;
    previous = latest;
    latest = swap;
    previousCount = latestCount;
    recorded = 0;
    eyes.drawEyes(at);
    recentre();
    latestCount = recorded;
    lastStep = at;
  }

  private static int mix(int from, int to, float t) {
    int out = 0xff000000;
    for (int shift = 0; shift < 24; shift += 8) {
      int a = (from >>> shift) & 0xff, b = (to >>> shift) & 0xff;
      out |= Math.round(a + (b - a) * t) << shift;
    }
    return out;
  }

  private void shaders(int w, int h) {
    if (backdrop != null || w <= 0 || h <= 0) return;
    // #35466D, #24304A at 48 %, #131A2C at the edge for Midnight; the same steps for any colour.
    int centre = color == Look.MIDNIGHT ? 0xFF35466D : mix(color, 0xFFFFFFFF, .09f);
    int edge = color == Look.MIDNIGHT ? 0xFF131A2C : mix(color, 0xFF000000, .45f);
    Shader bg = new RadialGradient(.5f * w, .42f * h, (float) Math.hypot(w, h) * .55f,
        new int[] {centre, color, edge}, new float[] {0, .48f, 1}, Shader.TileMode.CLAMP);
    backdrop = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas bc = new Canvas(backdrop);
    Paint bgPaint = new Paint(Paint.DITHER_FLAG);
    bgPaint.setShader(bg);
    full.set(0, 0, w, h);
    bc.drawRect(full, bgPaint);
    Look.grain(bc, full);
    backdrop.setHasAlpha(false);
    int glowColour = color == Look.MIDNIGHT ? GLOW : mix(color, 0xFFFFFFFF, .6f);
    floor = new RadialGradient(0, 0, 1, new int[] {(0x2E << 24) | (glowColour & 0xffffff), 0},
        null, Shader.TileMode.CLAMP);
    glowFilter = new PorterDuffColorFilter((0x4D << 24) | (glowColour & 0xffffff), PorterDuff.Mode.SRC_IN);
  }

  private PorterDuffColorFilter glowFilter;
  private static final android.graphics.PorterDuffXfermode CLEAR =
      new android.graphics.PorterDuffXfermode(PorterDuff.Mode.CLEAR);
  private static final PorterDuffColorFilter SHADOW = new PorterDuffColorFilter(0x38000000, PorterDuff.Mode.SRC_IN);

  /** A quarter-scale blurred white pill with room for a 70 px blur; bilinear-scaled per frame for fast GPU fill. */
  private Bitmap glow() {
    if (glow != null) return glow;
    int div = 4;
    int pad = Math.max(2, Math.round(px(70) / (float) div));
    int w = Math.max(4, Math.round(px(220) / (float) div) + 2 * pad);
    int h = Math.max(4, Math.round(px(340) / (float) div) + 2 * pad);
    glow = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
    Paint blur = new Paint(Paint.ANTI_ALIAS_FLAG);
    blur.setMaskFilter(new BlurMaskFilter(Math.max(1f, px(35) / (float) div), BlurMaskFilter.Blur.NORMAL));
    float rad = Math.max(1f, px(70) / (float) div);
    new Canvas(glow).drawRoundRect(pad, pad, w - pad, h - pad, rad, rad, blur);
    return glow;
  }

  private void drawGlowing(Canvas c, float t) {
    int w = getWidth(), h = getHeight();
    shaders(w, h);
    if (backdrop != null) c.drawBitmap(backdrop, 0, 0, null);
    int n = Math.min(previousCount, latestCount);
    float pad = px(70);
    paint.setColor(0xFFFFFFFF);
    for (int i = 0; i < latestCount; i++) {
      float x = lerp(n > i, i, 0, t), y = lerp(n > i, i, 1, t), ew = lerp(n > i, i, 2, t),
          eh = lerp(n > i, i, 3, t), r = lerp(n > i, i, 4, t);
      // A faint floor glow under each eye.
      matrix.setScale(ew * .9f, px(36));
      matrix.postTranslate(x + ew / 2, y + eh + px(56));
      floor.setLocalMatrix(matrix);
      paint.setShader(floor);
      c.drawRect(x - ew, y + eh, x + 2 * ew, y + eh + px(120), paint);
      paint.setShader(null);
      // Soft shadow below, then the outer glow, both from the one blurred sprite.
      Bitmap sprite = glow();
      paint.setFilterBitmap(true);
      paint.setColor(0xFFFFFFFF);
      paint.setColorFilter(SHADOW);
      rect.set(x - pad, y - pad + px(18), x + ew + pad, y + eh + pad + px(18));
      c.drawBitmap(sprite, null, rect, paint);
      paint.setColorFilter(glowFilter);
      rect.set(x - pad, y - pad, x + ew + pad, y + eh + pad);
      c.drawBitmap(sprite, null, rect, paint);
      paint.setColorFilter(null);
      matrix.setScale(1, eh);
      matrix.postTranslate(0, y);
      eyeFill.setLocalMatrix(matrix);
      paint.setShader(eyeFill);
      c.drawRoundRect(x, y, x + ew, y + eh, r, r, paint);
      paint.setShader(null);
    }
  }

  private float lerp(boolean both, int eye, int field, float t) {
    float b = latest[eye * 5 + field];
    return both ? previous[eye * 5 + field] + (b - previous[eye * 5 + field]) * t : b;
  }

  @Override
  protected void onDraw(Canvas c) {
    if (getWidth() == 0) return;
    frame(c, SystemClock.uptimeMillis());
    if (!isShown()) return;
    postInvalidateDelayed(STEP_MS);
  }

  @Override
  protected void onDetachedFromWindow() {
    removeCallbacks(hide);
    recycleBackdrop();
    if (glow != null) glow.recycle();
    glow = null;
    super.onDetachedFromWindow();
  }
}
