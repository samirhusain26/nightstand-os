package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.View;
import java.util.function.IntConsumer;

/** 0..100 on a track with an accent fill and a white knob; reports while dragging. */
@SuppressLint("ViewConstructor")
final class Slider extends View {
  private static final float KNOB = 34, TRACK = 8;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final IntConsumer onChange;
  private int value;

  Slider(Context c, String label, int value, IntConsumer onChange) {
    super(c);
    this.onChange = onChange;
    this.value = clamp(value);
    setContentDescription(label);
    setFocusable(true);
    setStateDescription(this.value + " %");
  }

  /** The value at x on a track from left to right (knob centres). */
  static int valueAt(float x, float left, float right) {
    if (right <= left) return 0;
    return clamp(Math.round((x - left) / (right - left) * 100));
  }

  private static int clamp(int v) {
    return Math.max(0, Math.min(100, v));
  }

  int value() {
    return value;
  }

  /** Moves and reports, as a drag would. */
  void set(int v) {
    v = clamp(v);
    if (v == value) return;
    value = v;
    setStateDescription(value + " %");
    invalidate();
    onChange.accept(value);
  }

  @Override
  protected void onMeasure(int w, int h) {
    setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w),
        resolveSize(Math.round(64 * SettingsRow.s(getContext())), h));
  }

  private float left() {
    return KNOB / 2 * SettingsRow.s(getContext());
  }

  private float right() {
    return getWidth() - left();
  }

  @Override
  protected void onDraw(Canvas c) {
    float s = SettingsRow.s(getContext()), cy = getHeight() / 2f, t = TRACK * s / 2;
    float x = left() + (right() - left()) * value / 100f;
    paint.setColor(0x40FFFFFF);
    c.drawRoundRect(left(), cy - t, right(), cy + t, t, t, paint);
    paint.setColor(Look.ACCENT);
    c.drawRoundRect(left(), cy - t, x, cy + t, t, t, paint);
    paint.setColor(0xFFFFFFFF);
    paint.setShadowLayer(6 * s, 0, 2 * s, 0x4D000000);
    c.drawCircle(x, cy, KNOB * s / 2, paint);
    paint.clearShadowLayer();
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        getParent().requestDisallowInterceptTouchEvent(true);
        // fall through
      case MotionEvent.ACTION_MOVE:
        set(valueAt(e.getX(), left(), right()));
        return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        getParent().requestDisallowInterceptTouchEvent(false);
        return true;
      default:
        return true;
    }
  }

  @Override
  public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0, 100, value));
    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
  }

  @Override
  public boolean performAccessibilityAction(int action, Bundle args) {
    if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) set(value + 10);
    else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) set(value - 10);
    else return super.performAccessibilityAction(action, args);
    return true;
  }
}
