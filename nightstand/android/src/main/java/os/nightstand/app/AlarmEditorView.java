package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The full-screen alarm editor: the time dial on the left; on the right the readout, the AM/PM
 * switch (sun on sky blue, moon on navy; the whole sky crossfades over 1.6 s), day chips, Cancel
 * and Save, and Delete when editing. openTime gives the same page without days or Delete for
 * picking a plain time (Night, chime hours). It lays itself over android.R.id.content.
 */
@SuppressLint("ViewConstructor")
final class AlarmEditorView extends ViewGroup {
  interface TimeListener {
    void picked(int hour24, int minute);
  }

  static final long SKY_MS = 1600, REDUCED_MS = 120;
  static final int WEEKDAYS = 0b0011111;
  private static final int[] DAY_SKY = {0xFF2F6FB4, 0xFF7DB7E2}, NIGHT_SKY = {0xFF070B1E, 0xFF1B2552};
  private static final int SUN_TRACK = 0xFF6EC1F0, MOON_TRACK = 0xFF1B2850, MOON = 0xFFF4EBD0;
  private static final float[][] STARS = stars();
  private final TimeDial dial;
  private final Alarms.Alarm existing;
  private final boolean alarm;
  private final String title;
  private final TimeListener onPicked;
  private final Runnable onClosed;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.DITHER_FLAG);
  private final Press press = new Press(this);
  private final RectF full = new RectF(), meridiem = new RectF(), track = new RectF(), cancel = new RectF(),
      save = new RectF(), delete = new RectF();
  private RectF[] chips = new RectF[0];
  private LinearGradient daySky, nightSky;
  private final boolean reduced;
  private int days;
  private float skyFrom;
  private long skyChangedAt;
  private boolean closed;

  private AlarmEditorView(Context c, Alarms.Alarm existing, boolean alarm, String title, int hour24, int minute,
      TimeListener onPicked, Runnable onClosed) {
    super(c);
    this.existing = existing;
    this.alarm = alarm;
    this.title = title;
    this.onPicked = onPicked;
    this.onClosed = onClosed == null ? () -> {} : onClosed;
    days = existing != null ? existing.days : WEEKDAYS;
    boolean r;
    try {
      r = BoardSettings.bool(c, "reduceMotion");
    } catch (RuntimeException unreadable) {
      r = false;
    }
    reduced = r;
    press.setReducedMotion(reduced);
    dial = new TimeDial(c);
    dial.setTime(hour24, minute);
    dial.setOnChange(this::changed);
    addView(dial);
    skyFrom = hour24 >= 12 ? 1 : 0;
    setWillNotDraw(false);
    setFocusable(true);
    setFocusableInTouchMode(true);
    describe();
  }

  /** The alarm editor; alarmOrNull null adds a new alarm (7:00 AM, Mon–Fri). onClosed runs after Cancel, Save or Delete. */
  static AlarmEditorView open(View from, Alarms.Alarm alarmOrNull, Runnable onClosed) {
    int h = alarmOrNull == null ? 7 : alarmOrNull.hour, m = alarmOrNull == null ? 0 : alarmOrNull.minute;
    return attach(from, new AlarmEditorView(from.getContext(), alarmOrNull, true, null, h, m, null, onClosed));
  }

  /** A plain time on the same page, without days or Delete; onSave gets the time on Save. */
  static AlarmEditorView openTime(View from, String title, int hour24, int minute, TimeListener onSave,
      Runnable onClosed) {
    return attach(from, new AlarmEditorView(from.getContext(), null, false, title, hour24, minute, onSave, onClosed));
  }

  private static AlarmEditorView attach(View from, AlarmEditorView editor) {
    View content = from.getRootView().findViewById(android.R.id.content);
    if (content instanceof ViewGroup) ((ViewGroup) content).addView(editor,
        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    editor.requestFocus();
    return editor;
  }

  TimeDial dial() {
    return dial;
  }

  int days() {
    return days;
  }

  boolean isOpen() {
    return !closed && getParent() != null;
  }

  /** The time as the readout shows it: "7:00". */
  String readout() {
    int h = dial.hour24() % 12 == 0 ? 12 : dial.hour24() % 12;
    return h + ":" + (dial.minute() < 10 ? "0" : "") + dial.minute();
  }

  void toggleMeridiem() {
    skyFrom = sky();
    skyChangedAt = SystemClock.uptimeMillis();
    dial.setTime(dial.hour24() + 12, dial.minute());
    changed();
  }

  void toggleDay(int index) {
    days = DayChips.toggle(days, index);
    changed();
  }

  void cancel() {
    close();
  }

  void save() {
    Context c = getContext();
    int h = dial.hour24(), m = dial.minute();
    View host = (View) getParent();
    if (!alarm) {
      close();
      if (onPicked != null) onPicked.picked(h, m);
      return;
    }
    boolean saved = existing == null ? AlarmStore.add(c, h, m, days) != null
        : AlarmStore.update(c, new Alarms.Alarm(existing.id, h, m, days, true));
    close();
    if (!saved && host != null && AlarmStore.unreadable(c)) Snackbar.show(host, "Alarms couldn't be read");
  }

  void delete() {
    if (existing == null) return;
    Context c = getContext();
    View host = (View) getParent();
    Alarms.Alarm gone = AlarmStore.remove(c, existing.id);
    close();
    if (gone != null && host != null) Snackbar.show(host, "Alarm deleted", "Undo", () -> {
      AlarmStore.restore(c, gone);
      onClosed.run();
    });
  }

  private void close() {
    if (closed) return;
    closed = true;
    if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
    onClosed.run();
  }

  private void changed() {
    describe();
    invalidate();
  }

  private void describe() {
    String time = TimeDial.label(dial.hour24(), dial.minute());
    setContentDescription(alarm ? (existing == null ? "New alarm " : "Alarm ") + time + ", " + DayChips.summary(days)
        + ". Cancel, Save" + (existing == null ? "" : ", Delete") : title + " " + time + ". Cancel, Save");
  }

  /** 0 = day sky, 1 = night sky, easing in and out between them after the switch. */
  private float sky() {
    float to = dial.hour24() >= 12 ? 1 : 0;
    long ms = reduced ? REDUCED_MS : SKY_MS;
    float t = Math.min(1, (SystemClock.uptimeMillis() - skyChangedAt) / (float) ms);
    if (t >= 1) return to;
    postInvalidateOnAnimation();
    float eased = t < .5f ? 2 * t * t : 1 - (float) Math.pow(-2 * t + 2, 2) / 2;
    return skyFrom + (to - skyFrom) * eased;
  }

  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    int w = getDefaultSize(getSuggestedMinimumWidth(), widthSpec), h = getDefaultSize(getSuggestedMinimumHeight(), heightSpec);
    setMeasuredDimension(w, h);
    int size = Math.round(640 * h / 800f);
    dial.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY));
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    float s = (b - t) / 800f;
    int size = dial.getMeasuredWidth(), left = Math.round(64 * s), top = (b - t - size) / 2;
    dial.layout(left, top, left + size, top + size);
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    daySky = new LinearGradient(0, 0, 0, h, DAY_SKY[0], DAY_SKY[1], Shader.TileMode.CLAMP);
    nightSky = new LinearGradient(0, 0, 0, h, NIGHT_SKY[0], NIGHT_SKY[1], Shader.TileMode.CLAMP);
    full.set(0, 0, w, h);
    float s = h / 800f, x = 64 * s + 640 * s + 64 * s, right = w - 64 * s;
    track.set(x, 352 * s, x + 176 * s, 428 * s);
    meridiem.set(track.left, track.top, track.right + 110 * s, track.bottom);
    chips = DayChips.rects(x, 470 * s, s);
    float y = 680 * s, bh = Buttons.H * s, gap = 16 * s;
    if (existing != null) {
      float bw = (right - x - 2 * gap) / 3;
      delete.set(x, y, x + bw, y + bh);
      cancel.set(delete.right + gap, y, delete.right + gap + bw, y + bh);
    } else {
      float bw = (right - x - gap) / 2;
      delete.setEmpty();
      cancel.set(x, y, x + bw, y + bh);
    }
    save.set(cancel.right + gap, y, right, y + bh);
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = h / 800f;
    if (w <= 0 || daySky == null) return;
    float night = sky();
    paint.setShader(daySky);
    c.drawRect(full, paint);
    if (night > 0) {
      paint.setShader(nightSky);
      paint.setAlpha(Math.round(255 * night));
      c.drawRect(full, paint);
      paint.setShader(null);
      paint.setColor(Look.FG);
      for (float[] star : STARS) {
        paint.setAlpha(Math.round(255 * night * star[3]));
        c.drawCircle(star[0] * w, star[1] * h, star[2] * s, paint);
      }
      paint.setAlpha(255);
    }
    paint.setShader(null);
    Look.grain(c, full);
    float x = track.left;
    paint.setShadowLayer(10 * s, 0, 2 * s, 0x40000000);
    text(c, (alarm ? existing == null ? "NEW ALARM" : "ALARM" : title.toUpperCase(java.util.Locale.US)), x, 112 * s,
        17 * s, 600, Look.MUTED, true);
    text(c, readout(), x - 6 * s, 266 * s, 150 * s, 700, Look.FG, false);
    if (alarm) text(c, DayChips.summary(days), x, 318 * s, 26 * s, 500, Look.MUTED, false);
    paint.clearShadowLayer();
    switchDrawn(c, night, s);
    if (alarm) {
      DayChips.draw(c, track.left, 470 * s, days, s);
      for (RectF chip : chips) press.end(c, chip, chip.height() / 2, press.begin(c, chip));
    }
    button(c, cancel, "Cancel", false, s);
    button(c, save, "Save", true, s);
    if (existing != null) button(c, delete, "Delete", false, s);
  }

  private void button(Canvas c, RectF r, String label, boolean primary, float s) {
    int saved = press.begin(c, r);
    Buttons.draw(c, r, label, primary, s);
    press.end(c, r, r.height() / 2, saved);
  }

  /** The AM/PM switch: a sun on sky blue sliding to a moon on navy with stars, then "AM" or "PM". */
  private void switchDrawn(Canvas c, float night, float s) {
    int saved = press.begin(c, meridiem);
    float r = track.height() / 2;
    paint.setColor(mix(SUN_TRACK, MOON_TRACK, night));
    c.drawRoundRect(track, r, r, paint);
    paint.setColor(Look.FG);
    for (int i = 0; i < 4; i++) {
      paint.setAlpha(Math.round(200 * night));
      c.drawCircle(track.left + (24 + 22 * i) * s, track.top + (i % 2 == 0 ? 24 : 50) * s, 2 * s, paint);
    }
    paint.setAlpha(255);
    float knob = r - 8 * s, kx = track.left + r + night * (track.width() - 2 * r), ky = track.centerY();
    if (night < 1) {
      paint.setColor(Look.ACCENT);
      paint.setAlpha(Math.round(60 * (1 - night)));
      c.drawCircle(kx, ky, knob + 6 * s, paint);
      paint.setAlpha(Math.round(255 * (1 - night)));
      c.drawCircle(kx, ky, knob, paint);
    }
    if (night > 0) {
      paint.setColor(MOON);
      paint.setAlpha(Math.round(255 * night));
      c.drawCircle(kx, ky, knob, paint);
      paint.setColor(MOON_TRACK);
      paint.setAlpha(Math.round(255 * night));
      c.drawCircle(kx + knob * .45f, ky - knob * .35f, knob * .8f, paint);
    }
    paint.setAlpha(255);
    text(c, dial.hour24() >= 12 ? "PM" : "AM", track.right + 24 * s, track.centerY() + 12 * s, 34 * s, 700, Look.FG,
        false);
    press.end(c, meridiem, r, saved);
  }

  private void text(Canvas c, String t, float x, float y, float size, int weight, int color, boolean caps) {
    if (caps) Look.caps(paint, getContext(), size);
    else Look.type(paint, getContext(), size, weight);
    paint.setColor(color);
    c.drawText(t, x, y, paint);
  }

  private RectF target(float x, float y) {
    List<RectF> all = new ArrayList<>();
    all.add(meridiem);
    all.add(cancel);
    all.add(save);
    all.add(delete);
    if (alarm) for (RectF chip : chips) all.add(chip);
    int hit = Press.pick(all, x, y, Press.MIN * getHeight() / 800f);
    return hit < 0 ? null : all.get(hit);
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        press.down(target(e.getX(), e.getY()));
        return true;
      case MotionEvent.ACTION_UP:
        press.up();
        RectF hit = target(e.getX(), e.getY());
        if (hit == meridiem) toggleMeridiem();
        else if (hit == cancel) cancel();
        else if (hit == save) save();
        else if (hit == delete) delete();
        else for (int i = 0; i < chips.length; i++) if (hit == chips[i]) toggleDay(i);
        return true;
      case MotionEvent.ACTION_CANCEL:
        press.up();
        return true;
      default:
        return true;
    }
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
    if (e.getAction() == KeyEvent.ACTION_UP) cancel();
    return true;
  }

  /** x, y as fractions of the window, radius in design px, brightness. */
  private static float[][] stars() {
    Random r = new Random(11);
    float[][] out = new float[48][];
    for (int i = 0; i < out.length; i++)
      out[i] = new float[] {r.nextFloat(), r.nextFloat() * .9f, 1 + r.nextFloat() * 1.6f, .35f + r.nextFloat() * .65f};
    return out;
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
