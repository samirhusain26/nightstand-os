package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * A glass sheet over the whole window (weather detail, welcome list). The page underneath is
 * dimmed; the sheet closes on a tap outside it, a swipe down, or after idleMs without a touch
 * (0 = never). Subclasses place the panel and draw and handle what is inside it.
 */
@SuppressLint("ViewConstructor")
abstract class Sheet extends View {
  static final int DIM = 0x66000000;
  final PhotoBackdrop backdrop;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  final RectF panel = new RectF();
  final Press press = new Press(this);
  private final Runnable onClose, idle = this::close;
  private final long idleMs;
  private float downX, downY;
  private boolean closed;

  Sheet(Context c, long idleMs, Runnable onClose) {
    super(c);
    this.idleMs = idleMs;
    this.onClose = onClose;
    backdrop = PhotoBackdrop.get(c);
    setFocusable(true);
  }

  /** Adds the sheet above everything in from's window, as Snackbar does; returns it. */
  static <T extends Sheet> T show(View from, T sheet) {
    View content = from.getRootView().findViewById(android.R.id.content);
    if (content instanceof ViewGroup) ((ViewGroup) content).addView(sheet,
        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    return sheet;
  }

  boolean isOpen() {
    return !closed && getParent() != null;
  }

  /** Removes the sheet; onClose runs once. */
  void close() {
    if (closed) return;
    closed = true;
    removeCallbacks(idle);
    if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
    onClose.run();
  }

  /** The panel's bounds for this window size; s = height / 800. */
  abstract void place(RectF panel, float w, float h, float s);

  abstract void drawContent(Canvas c, float s);

  /** A tap inside the panel. */
  abstract void tap(float x, float y);

  /** Whether a tap outside or a swipe down closes it. */
  boolean dismissable() {
    return true;
  }

  /** The pressable thing under a touch-down, drawn pressed through press; null for none. */
  RectF target(float x, float y) {
    return null;
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    backdrop.attach(this);
    touched();
  }

  @Override
  protected void onDetachedFromWindow() {
    super.onDetachedFromWindow();
    backdrop.detach(this);
    removeCallbacks(idle);
  }

  private void touched() {
    removeCallbacks(idle);
    if (idleMs > 0) postDelayed(idle, idleMs);
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = h / 800f;
    if (w <= 0 || h <= 0) return;
    c.drawColor(DIM);
    place(panel, w, h, s);
    Glass.draw(c, panel, Glass.RADIUS * s, backdrop, true, s);
    drawContent(c, s);
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    touched();
    float s = getHeight() / 800f;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        downX = e.getX();
        downY = e.getY();
        press.down(target(downX, downY));
        return true;
      case MotionEvent.ACTION_UP:
        press.up();
        float dy = e.getY() - downY, dx = Math.abs(e.getX() - downX);
        if (dy > 120 * s && dy > dx) {
          if (dismissable()) close();
        } else if (dx < 24 * s && Math.abs(dy) < 24 * s) {
          if (panel.contains(downX, downY)) tap(downX, downY);
          else if (dismissable()) close();
        }
        return true;
      case MotionEvent.ACTION_CANCEL:
        press.up();
        return true;
      default:
        return true;
    }
  }

  /** Left-aligned text in Inter at the size and weight. */
  void text(Canvas c, String t, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    paint.setTextAlign(Paint.Align.LEFT);
    c.drawText(t, x, y, paint);
  }

  void centered(Canvas c, String t, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    paint.setTextAlign(Paint.Align.CENTER);
    c.drawText(t, x, y, paint);
    paint.setTextAlign(Paint.Align.LEFT);
  }
}
