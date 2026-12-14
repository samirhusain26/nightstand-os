package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * The welcome list over Home on first boot. Each row opens the right place; a row ticks itself
 * when the board can tell (Steps.done), and otherwise he ticks it by tapping its circle. "Skip
 * for now" (or "All set" once the required rows are ticked) finishes it.
 */
@SuppressLint("ViewConstructor")
final class WelcomeSheet extends Sheet {
  static final int WIFI = 0, STATION = 1, PHOTOS = 2, ALARM = 3, APPS = 4;
  static final String[] TITLES = {"Join Wi-Fi", "Your station", "Add your photos", "Set an alarm",
      "Sign in to Google, then get YouTube Music and Find Hub"};
  static final String[] HINTS = {"Opens Android's Wi-Fi list", "Choose the stop and direction",
      "Send them from your phone's browser", "Choose a time on the dial", "Optional"};

  /** What the rows know and do; MainActivity implements it. */
  interface Steps {
    /** Ticked by the board (online, an alarm exists, …) or by hand. */
    boolean done(int step);

    void open(int step);

    void tick(int step);

    /** Skip for now / All set: the list stops showing on boot. */
    void finish();
  }

  private final Steps steps;
  private final RectF[] rows = new RectF[TITLES.length], ticks = new RectF[TITLES.length];
  private final RectF button = new RectF();
  private final Path check = new Path();
  private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

  WelcomeSheet(Context c, Steps steps, Runnable onClose) {
    super(c, 0, onClose);
    this.steps = steps;
    for (int i = 0; i < rows.length; i++) {
      rows[i] = new RectF();
      ticks[i] = new RectF();
    }
    stroke.setStyle(Paint.Style.STROKE);
    stroke.setStrokeCap(Paint.Cap.ROUND);
    stroke.setStrokeJoin(Paint.Join.ROUND);
    describe();
  }

  private boolean required() {
    for (int i = 0; i < APPS; i++) if (!steps.done(i)) return false;
    return true;
  }

  private void describe() {
    StringBuilder d = new StringBuilder("Welcome list.");
    for (int i = 0; i < TITLES.length; i++)
      d.append(' ').append(TITLES[i]).append(steps.done(i) ? ", done." : ".");
    setContentDescription(d);
  }

  /** Re-reads the ticks, e.g. after returning from Wi-Fi settings. */
  void refresh() {
    describe();
    invalidate();
  }

  @Override
  void place(RectF panel, float w, float h, float s) {
    float pw = Math.min(w - 80 * s, 960 * s);
    panel.set((w - pw) / 2, 48 * s, (w + pw) / 2, h - 48 * s);
  }

  @Override
  void drawContent(Canvas c, float s) {
    float pad = 40 * s, x = panel.left + pad, rowH = 96 * s, top = panel.top + 112 * s;
    text(c, "Welcome", x, panel.top + 72 * s, 40 * s, 700, Look.FG);
    for (int i = 0; i < rows.length; i++) {
      rows[i].set(panel.left + 16 * s, top + i * rowH, panel.right - 16 * s, top + (i + 1) * rowH - 8 * s);
      float r = 22 * s, cx = rows[i].left + 24 * s + r, cy = rows[i].centerY();
      ticks[i].set(cx - r, cy - r, cx + r, cy + r);
      int save = press.begin(c, rows[i]);
      boolean done = steps.done(i);
      stroke.setStrokeWidth(3 * s);
      if (done) {
        paint.setColor(Look.ACCENT);
        c.drawCircle(cx, cy, r, paint);
        check.reset();
        check.moveTo(cx - 10 * s, cy + 1 * s);
        check.lineTo(cx - 3 * s, cy + 8 * s);
        check.lineTo(cx + 11 * s, cy - 8 * s);
        stroke.setColor(0xFF11151E);
        c.drawPath(check, stroke);
      } else {
        stroke.setColor(Look.FAINT);
        c.drawCircle(cx, cy, r - 1.5f * s, stroke);
      }
      float tx = cx + r + 24 * s, width = rows[i].right - tx - 56 * s;
      Look.type(paint, getContext(), 26 * s, 600);
      text(c, Look.fit(paint, TITLES[i], width), tx, cy - 4 * s, 26 * s, 600, done ? Look.MUTED : Look.FG);
      Look.type(paint, getContext(), 20 * s, 500);
      text(c, Look.fit(paint, HINTS[i], width), tx, cy + 26 * s, 20 * s, 500, Look.FAINT);
      float chevron = 32 * s;
      Icons.draw(c, Icons.CHEVRON_RIGHT, new RectF(rows[i].right - 24 * s - chevron, cy - chevron / 2,
          rows[i].right - 24 * s, cy + chevron / 2), Look.FAINT);
      press.end(c, rows[i], 20 * s, save);
    }
    String label = required() ? "All set" : "Skip for now";
    Look.type(paint, getContext(), 24 * s, 600);
    float bw = paint.measureText(label) + 72 * s;
    button.set(panel.right - pad - bw, panel.bottom - pad - 64 * s, panel.right - pad, panel.bottom - pad);
    int save = press.begin(c, button);
    paint.setColor(required() ? Look.ACCENT : 0x26FFFFFF);
    c.drawRoundRect(button, button.height() / 2, button.height() / 2, paint);
    centered(c, label, button.centerX(), button.centerY() + 8 * s, 24 * s, 600,
        required() ? 0xFF11151E : Look.FG);
    press.end(c, button, button.height() / 2, save);
  }

  @Override
  RectF target(float x, float y) {
    float min = Press.MIN * getHeight() / 800f;
    if (Press.hitRect(button, min).contains(x, y)) return button;
    for (RectF r : rows) if (r.contains(x, y)) return r;
    return null;
  }

  @Override
  void tap(float x, float y) {
    float min = Press.MIN * getHeight() / 800f;
    if (Press.hitRect(button, min).contains(x, y)) {
      steps.finish();
      close();
      return;
    }
    for (int i = 0; i < rows.length; i++) {
      if (!rows[i].contains(x, y)) continue;
      if (Press.hitRect(ticks[i], min).contains(x, y) && !steps.done(i)) {
        steps.tick(i);
        refresh();
      } else {
        steps.open(i);
      }
      return;
    }
  }

  /** The welcome list stays until finished or skipped; a tap outside or a swipe down does nothing. */
  @Override
  boolean dismissable() {
    return false;
  }

  /** Test and accessibility hooks: a row's and the button's bounds after a draw. */
  RectF row(int i) {
    return new RectF(rows[i]);
  }

  RectF tickArea(int i) {
    return new RectF(ticks[i]);
  }

  RectF button() {
    return new RectF(button);
  }
}
