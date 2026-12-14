package os.nightstand.app;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * A message pill near the bottom of the window, with an optional action (Undo). Replaces stock
 * toasts. A new message replaces the one showing. With no window it records and draws nothing.
 * Over Home it sits in the band under the tiles, which the Night light pill shares, and stays out
 * of that pill's corner: centred when it fits, slid left when it is long, shortened when it is
 * longer still. Over every other page it sits higher, above that page's bottom controls.
 */
@SuppressLint("ViewConstructor")
final class Snackbar extends View {
  static final long SHORT_MS = 4000, ACTION_MS = 6000, ARM_MS = 600;
  /** In px at 800 high. Over Home: the pill's bottom above the screen's, and the room kept free at the right. */
  static final float HOME_BOTTOM = 32, HOME_CORNER = 300;
  /** Over any other page: the pill's bottom above the screen's. */
  static final float BOTTOM = 146;
  private static Snackbar showing;
  private static String lastMessage;
  private static Runnable lastAction;
  private final String message, action;
  private final Runnable onAction;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final RectF pill = new RectF(), actionArea = new RectF();
  private final Runnable dismiss = this::dismiss;
  private final long shownAt = android.os.SystemClock.uptimeMillis();
  private final boolean home;

  private Snackbar(View from, String message, String action, Runnable onAction) {
    super(from.getContext());
    home = overHome(from);
    this.message = message;
    this.action = action;
    this.onAction = onAction;
    setContentDescription(action == null ? message : message + ". " + action);
  }

  /** Goes after SHORT_MS. */
  static void show(View from, String message) {
    show(from, message, null, null);
  }

  /** Goes after ACTION_MS or when the action is tapped; the action runs at most once. */
  static void show(View from, String message, String action, Runnable onAction) {
    Runnable once = onAction == null ? null : new Runnable() {
      private boolean ran;

      @Override public void run() {
        if (ran) return;
        ran = true;
        onAction.run();
      }
    };
    lastMessage = message;
    lastAction = once;
    if (showing != null) showing.dismiss();
    View content = from.getRootView().findViewById(android.R.id.content);
    if (!(content instanceof ViewGroup)) return;
    Snackbar bar = new Snackbar(from, message, once == null ? null : action, once);
    ((ViewGroup) content).addView(bar, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT));
    showing = bar;
    bar.postDelayed(bar.dismiss, once == null ? SHORT_MS : ACTION_MS);
    bar.announceForAccessibility(message);
  }

  /** True when from is Home, or the page host while Home is the page that shows. */
  private static boolean overHome(View from) {
    for (View v = from; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
      if (v instanceof HomeView) return true;
      if (v instanceof ScreenHost) return ((ScreenHost) v).page(((ScreenHost) v).current()) instanceof HomeView;
    }
    return false;
  }

  /** The latest message, for tests. */
  static String last() {
    return lastMessage;
  }

  /** Tests: where the pill is drawn. */
  RectF pillArea() {
    return new RectF(pill);
  }

  /** Tests: where the action is drawn. */
  RectF actionArea() {
    return actionArea;
  }

  /** Tests: taps the action; a second call does nothing. */
  static void runLastAction() {
    if (lastAction == null) return;
    lastAction.run();
    if (showing != null) showing.dismiss();
  }

  private void dismiss() {
    removeCallbacks(dismiss);
    if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
    if (showing == this) showing = null;
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = h / 800f;
    if (w <= 0 || h <= 0) return;
    float pad = 28 * s, gap = 24 * s, side = 56 * s;
    float act = action == null ? 0 : Look.type(paint, getContext(), 22 * s, 700).measureText(action);
    float around = 2 * pad + (action == null ? 0 : gap + act);
    float bottom = h - (home ? HOME_BOTTOM : BOTTOM) * s, keep = home ? HOME_CORNER * s : side;
    Look.type(paint, getContext(), 22 * s, 500);
    String shown = Look.fit(paint, message, w - side - keep - around);
    float pw = around + paint.measureText(shown);
    float left = Math.max(side, Math.min((w - pw) / 2, w - keep - pw));
    pill.set(left, bottom - 64 * s, left + pw, bottom);
    actionArea.set(pill.right - pad - act - gap / 2, pill.top, pill.right, pill.bottom);
    Glass.draw(c, pill, Glass.PILL, PhotoBackdrop.get(getContext()), true, s);
    float baseline = pill.centerY() + 8 * s;
    Look.type(paint, getContext(), 22 * s, 500).setColor(Look.FG);
    c.drawText(shown, pill.left + pad, baseline, paint);
    if (action == null) return;
    Look.type(paint, getContext(), 22 * s, 700).setColor(Look.ACCENT);
    c.drawText(action, pill.right - pad - act, baseline, paint);
  }

  /** Touches outside the pill fall through to the page underneath. */
  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (!pill.contains(e.getX(), e.getY())) return false;
    // The pill can land on the button that raised it; a quick repeat tap must not run the action.
    if (e.getActionMasked() == MotionEvent.ACTION_UP && onAction != null
        && e.getEventTime() - shownAt >= ARM_MS
        && Press.hitRect(actionArea, Press.MIN * getHeight() / 800f).contains(e.getX(), e.getY())) {
      onAction.run();
      dismiss();
    }
    return true;
  }
}
