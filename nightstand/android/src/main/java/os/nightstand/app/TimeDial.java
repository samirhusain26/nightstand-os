package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import java.util.Locale;

/**
 * The time dial: a glass clock face with 60 ticks, numerals, a short amber hour hand and a long
 * white minute hand. A touch grabs the hand nearest in angle (within 15° of both, the touch nearer
 * the centre takes the hour hand) and moves it there; the held hand glows. Minutes snap to 5 and
 * don't carry into the hour. AM/PM stays as set: setTime with the hour you want.
 *
 * <p>Give it a square; it draws the face to fit. Changes are reported through setOnChange.
 */
@SuppressLint("ViewConstructor")
final class TimeDial extends View {
  static final int NONE = 0, HOUR = 1, MINUTE = 2;
  static final float GRAB_DEG = 15f;
  /** As fractions of the face radius: numerals sit at NUMERALS, so the hands stop short of them. */
  static final float HOUR_LEN = .46f, MINUTE_LEN = .64f, NUMERALS = .79f;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final RectF face = new RectF();
  private int hour24 = 7, minute;
  private int held = NONE;
  private Runnable onChange;

  TimeDial(Context c) {
    super(c);
    paint.setStrokeCap(Paint.Cap.ROUND);
    describe();
  }

  void setTime(int hour24, int minute) {
    this.hour24 = Math.floorMod(hour24, 24);
    this.minute = Math.floorMod(minute, 60);
    describe();
    invalidate();
  }

  int hour24() {
    return hour24;
  }

  int minute() {
    return minute;
  }

  int held() {
    return held;
  }

  void setOnChange(Runnable onChange) {
    this.onChange = onChange;
  }

  /** Degrees clockwise from 12 o'clock, 0 to 360, of a point dx right and dy down of the centre. */
  static float angle(float dx, float dy) {
    float deg = (float) Math.toDegrees(Math.atan2(dx, -dy));
    return deg < 0 ? deg + 360 : deg >= 360 ? deg - 360 : deg;
  }

  /** The minute for a minute-hand angle, snapped to 5. */
  static int minuteAt(float angle) {
    return Math.floorMod(Math.round(angle / 30f) * 5, 60);
  }

  /** The 12-hour hour (0 = 12) for an hour-hand angle; the hand sits minute × 0.5° past the hour. */
  static int hourAt(float angle, int minute) {
    return Math.floorMod(Math.round((angle - minute * .5f) / 30f), 12);
  }

  static float hourAngle(int hour, int minute) {
    return (Math.floorMod(hour, 12) + minute / 60f) * 30f;
  }

  static float minuteAngle(int minute) {
    return minute * 6f;
  }

  /** Smallest difference between two angles, 0 to 180. */
  static float apart(float a, float b) {
    float d = Math.abs(a - b) % 360;
    return d > 180 ? 360 - d : d;
  }

  /** Which hand a touch at angle and distance (as a fraction of the radius) takes. */
  static int grab(float angle, float distance, int hour, int minute) {
    float toHour = apart(angle, hourAngle(hour, minute)), toMinute = apart(angle, minuteAngle(minute));
    if (toHour <= GRAB_DEG && toMinute <= GRAB_DEG) return distance < (HOUR_LEN + MINUTE_LEN) / 2 ? HOUR : MINUTE;
    return toHour <= toMinute ? HOUR : MINUTE;
  }

  /** "7:05 AM". */
  static String label(int hour24, int minute) {
    int h = hour24 % 12 == 0 ? 12 : hour24 % 12;
    return String.format(Locale.US, "%d:%02d %s", h, minute, hour24 < 12 ? "AM" : "PM");
  }

  private void describe() {
    setContentDescription("Time " + label(hour24, minute));
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    float r = face.width() / 2, dx = e.getX() - face.centerX(), dy = e.getY() - face.centerY();
    float distance = r <= 0 ? 0 : (float) Math.hypot(dx, dy) / r, a = angle(dx, dy);
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        if (distance > 1.05f) return false;
        held = grab(a, distance, hour24, minute);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        move(a);
        return true;
      case MotionEvent.ACTION_MOVE:
        if (held != NONE) move(a);
        return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        held = NONE;
        invalidate();
        return true;
      default:
        return true;
    }
  }

  private void move(float a) {
    int h = hour24, m = minute;
    if (held == MINUTE) m = minuteAt(a);
    else h = hourAt(a, minute) + (hour24 >= 12 ? 12 : 0);
    boolean changed = h != hour24 || m != minute;
    hour24 = h;
    minute = m;
    describe();
    invalidate();
    if (changed && onChange != null) onChange.run();
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    float size = Math.min(w, h);
    face.set((w - size) / 2, (h - size) / 2, (w + size) / 2, (h + size) / 2);
  }

  @Override
  protected void onDraw(Canvas c) {
    float size = face.width(), s = size / 640f;
    if (size <= 0) return;
    float cx = face.centerX(), cy = face.centerY(), r = size / 2;
    // The editor's sky lies behind the face, so the glass is the tint and border alone.
    Glass.draw(c, face, Glass.PILL, null, true, s);
    paint.setStyle(Paint.Style.STROKE);
    for (int i = 0; i < 60; i++) {
      boolean bold = i % 5 == 0;
      double t = Math.toRadians(i * 6);
      float in = r * (bold ? .88f : .91f), out = r * .95f;
      paint.setStrokeWidth((bold ? 4f : 2f) * s);
      paint.setColor(bold ? Look.MUTED : Look.FAINT);
      c.drawLine(cx + in * (float) Math.sin(t), cy - in * (float) Math.cos(t), cx + out * (float) Math.sin(t),
          cy - out * (float) Math.cos(t), paint);
    }
    paint.setStyle(Paint.Style.FILL);
    Look.type(paint, getContext(), 44 * s, 600).setColor(Look.FG);
    paint.setTextAlign(Paint.Align.CENTER);
    for (int n = 1; n <= 12; n++) {
      double t = Math.toRadians(n * 30);
      c.drawText(Integer.toString(n), cx + r * NUMERALS * (float) Math.sin(t),
          cy - r * NUMERALS * (float) Math.cos(t) + 16 * s, paint);
    }
    paint.setTextAlign(Paint.Align.LEFT);
    hand(c, cx, cy, hourAngle(hour24, minute), r * HOUR_LEN, 16 * s, Look.ACCENT, held == HOUR);
    hand(c, cx, cy, minuteAngle(minute), r * MINUTE_LEN, 8 * s, Look.FG, held == MINUTE);
    paint.setColor(Look.FG);
    c.drawCircle(cx, cy, 12 * s, paint);
    paint.setColor(Look.ACCENT);
    c.drawCircle(cx, cy, 5 * s, paint);
  }

  private void hand(Canvas c, float cx, float cy, float deg, float len, float width, int color, boolean glow) {
    double t = Math.toRadians(deg);
    float x = cx + len * (float) Math.sin(t), y = cy - len * (float) Math.cos(t);
    paint.setStyle(Paint.Style.STROKE);
    if (glow)
      for (int i = 3; i >= 1; i--) {
        paint.setStrokeWidth(width + i * width * .9f);
        paint.setColor(color & 0x00FFFFFF | (0x22 << 24));
        c.drawLine(cx, cy, x, y, paint);
      }
    paint.setStrokeWidth(width);
    paint.setColor(color);
    c.drawLine(cx, cy, x, y, paint);
    paint.setStyle(Paint.Style.FILL);
  }
}
