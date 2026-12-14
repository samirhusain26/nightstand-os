package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;

/**
 * A settings row: label on the left, then a value and chevron (CHEVRON), a switch (SWITCH), or
 * just the value (PLAIN, not tappable; ACTION, tappable). The section list uses NAV, a lit pill
 * when selected; a selected ACTION row is lit the same way (pick lists). Sizes are in Echo pixels times s().
 */
@SuppressLint("ViewConstructor")
class SettingsRow extends View {
  static final int CHEVRON = 0, SWITCH = 1, PLAIN = 2, NAV = 3, ACTION = 4;
  static final float HEIGHT = 76, PAD = 28;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  final Press press = new Press(this);
  final RectF area = new RectF();
  private final int kind;
  private String label, value;
  private String icon;
  private boolean on;
  private final boolean reduced;
  private long changedAt;

  SettingsRow(Context c, int kind, String label, String value) {
    super(c);
    this.kind = kind;
    this.label = label;
    reduced = BoardSettings.bool(c, "reduceMotion");
    press.setReducedMotion(reduced);
    setValue(value);
    setContentDescription(label);
    if (kind != PLAIN) setClickable(true);
    setFocusable(kind != PLAIN);
    setMinimumHeight(Math.round(HEIGHT * s(c)));
  }

  /** Echo pixels to screen pixels: the screen's short side over 800. */
  static float s(Context c) {
    android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
    return Math.min(m.widthPixels, m.heightPixels) / 800f;
  }

  void setValue(String value) {
    this.value = value;
    setStateDescription(kind == SWITCH ? (on ? "On" : "Off") : value);
    invalidate();
  }

  /** A Material icon drawn before the label (Add). */
  void setIcon(String icon) {
    this.icon = icon;
    invalidate();
  }

  void setOn(boolean on) {
    if (this.on == on) return;
    this.on = on;
    changedAt = SystemClock.uptimeMillis();
    setStateDescription(on ? "On" : "Off");
    setSelected(on);
    invalidate();
  }

  boolean isOn() {
    return on;
  }

  @Override
  protected void onMeasure(int w, int h) {
    setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w),
        resolveSize(Math.round(HEIGHT * s(getContext())), h));
  }

  @Override
  protected void onDraw(Canvas c) {
    float s = s(getContext()), w = getWidth(), h = getHeight(), pad = PAD * s;
    area.set(0, 0, w, h);
    int save = press.begin(c, area);
    if ((kind == NAV || kind == ACTION) && isSelected()) {
      paint.setColor(0x2EFFFFFF);
      c.drawRoundRect(area, h / 2, h / 2, paint);
    }
    float x = pad;
    if (icon != null) {
      Icons.draw(c, icon, x, h / 2 - 14 * s, 28 * s, Look.ACCENT);
      x += 40 * s;
    }
    float right = w - pad;
    if (kind == CHEVRON) {
      Icons.draw(c, Icons.CHEVRON_RIGHT, right - 28 * s, h / 2 - 14 * s, 28 * s, Look.FAINT);
      right -= 40 * s;
    } else if (kind == SWITCH) {
      float tw = Toggle.W * s, th = Toggle.H * s;
      RectF track = new RectF(right - tw, (h - th) / 2, right, (h + th) / 2);
      long since = SystemClock.uptimeMillis() - changedAt;
      Toggle.draw(c, track, Toggle.position(on, since, reduced), s);
      if (since < Toggle.MS) postInvalidateOnAnimation();
      right -= tw + 20 * s;
    }
    float baseline = h / 2 + 8 * s;
    if (value != null && !value.isEmpty()) {
      Look.type(paint, getContext(), 22 * s, 500).setColor(Look.MUTED);
      String shown = Look.fit(paint, value, (right - x) * .55f);
      float vw = paint.measureText(shown);
      c.drawText(shown, right - vw, baseline, paint);
      right -= vw + 24 * s;
    }
    Look.type(paint, getContext(), 23 * s, kind == NAV && isSelected() ? 600 : 500).setColor(Look.FG);
    c.drawText(Look.fit(paint, label, right - x), x, baseline, paint);
    press.end(c, area, kind == NAV ? h / 2 : 0, save);
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (!isClickable()) return false;
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) press.down(new RectF(0, 0, getWidth(), getHeight()));
    else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) press.up();
    return super.onTouchEvent(e);
  }

  /**
   * A glass card holding rows, with hairlines between them. The glass is drawn in window
   * coordinates so its blurred photo lines up with the backdrop while the pane scrolls.
   */
  static final class Group extends LinearLayout {
    private final Paint line = new Paint();
    private final RectF r = new RectF();
    private final int[] at = new int[2];

    Group(Context c) {
      super(c);
      setOrientation(VERTICAL);
      setWillNotDraw(false);
      line.setColor(0x1AFFFFFF);
    }

    @Override
    protected void onDraw(Canvas c) {
      glass(this, c, r, at);
    }

    /** Glass over the whole of v, placed in window coordinates. */
    static void glass(View v, Canvas c, RectF r, int[] at) {
      float s = s(v.getContext());
      v.getLocationInWindow(at);
      int save = c.save();
      c.translate(-at[0], -at[1]);
      r.set(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight());
      Glass.draw(c, r, Glass.RADIUS * s, PhotoBackdrop.get(v.getContext()), true, s);
      c.restoreToCount(save);
    }

    @Override
    protected void dispatchDraw(Canvas c) {
      super.dispatchDraw(c);
      float pad = PAD * s(getContext());
      for (int i = 1; i < getChildCount(); i++) {
        View v = getChildAt(i);
        if (v.getVisibility() == VISIBLE) c.drawRect(pad, v.getTop(), getWidth() - pad, v.getTop() + 1, line);
      }
    }
  }

  /**
   * A small pill: a text or icon chip for segments, day chips, steppers, the back button and
   * plain buttons. Selected or primary fills it; the hit area stays at least 64 px tall.
   */
  static final class Cell extends View {
    static final int CHIP = 0, PRIMARY = 1, SECONDARY = 2, BARE = 3;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Press press = new Press(this);
    private final RectF pill = new RectF();
    private final String text, icon;
    private final int style;
    private float iconTurn;

    Cell(Context c, String text, String icon, int style, String description, Runnable action) {
      super(c);
      this.text = text;
      this.icon = icon;
      this.style = style;
      setContentDescription(description != null ? description : text);
      if (action != null) setOnClickListener(v -> action.run());
      else setClickable(false);
    }

    /** Degrees, for a chevron that points back. */
    Cell turn(float degrees) {
      iconTurn = degrees;
      return this;
    }

    @Override
    protected void onMeasure(int w, int h) {
      float s = s(getContext());
      float want = icon != null ? 64 * s : button()
          ? Look.type(paint, getContext(), 24 * s, 700).measureText(text) + 2 * 36 * s
          : Look.type(paint, getContext(), 21 * s, 600).measureText(text) + 2 * 26 * s;
      float tall = button() ? Buttons.H + 8 : 64;
      setMeasuredDimension(resolveSize(Math.round(want), w), resolveSize(Math.round(tall * s), h));
    }

    /** Text buttons are the shared primary and secondary Buttons. */
    private boolean button() {
      return icon == null && (style == PRIMARY || style == SECONDARY);
    }

    @Override
    protected void onDraw(Canvas c) {
      float s = s(getContext()), inset = 6 * s;
      if (button()) pill.set(inset / 2, (getHeight() - Buttons.H * s) / 2, getWidth() - inset / 2, (getHeight() + Buttons.H * s) / 2);
      else pill.set(inset / 2, inset, getWidth() - inset / 2, getHeight() - inset);
      int save = press.begin(c, pill);
      if (button()) {
        Buttons.draw(c, pill, text, style == PRIMARY, s);
        press.end(c, pill, pill.height() / 2, save);
        return;
      }
      boolean filled = style == PRIMARY || (style == CHIP && isSelected());
      if (style != BARE) {
        paint.setColor(style == PRIMARY ? Look.ACCENT : filled ? 0x38FFFFFF : style == SECONDARY ? 0x24FFFFFF : 0);
        c.drawRoundRect(pill, pill.height() / 2, pill.height() / 2, paint);
      }
      int fg = style == PRIMARY ? 0xFF11151E : filled || style != CHIP ? Look.FG : Look.MUTED;
      if (!isEnabled()) fg = 0x47FFFFFF;
      if (icon != null) {
        float size = 30 * s;
        int turn = c.save();
        c.rotate(iconTurn, getWidth() / 2f, getHeight() / 2f);
        if (icon.isEmpty()) { // minus: Material has no rounded "remove" here, so a rounded bar
          paint.setColor(fg);
          c.drawRoundRect(getWidth() / 2f - 10 * s, getHeight() / 2f - 1.5f * s,
              getWidth() / 2f + 10 * s, getHeight() / 2f + 1.5f * s, 1.5f * s, 1.5f * s, paint);
        } else Icons.draw(c, icon, (getWidth() - size) / 2, (getHeight() - size) / 2, size, fg);
        c.restoreToCount(turn);
      } else {
        Look.type(paint, getContext(), 21 * s, filled || style != CHIP ? 600 : 500).setColor(fg);
        float tw = paint.measureText(text);
        c.drawText(text, (getWidth() - tw) / 2, getHeight() / 2f + 7.5f * s, paint);
      }
      press.end(c, pill, pill.height() / 2, save);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (!isClickable() || !isEnabled()) return false;
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) press.down(new RectF(pill));
      else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) press.up();
      return super.onTouchEvent(e);
    }
  }
}
