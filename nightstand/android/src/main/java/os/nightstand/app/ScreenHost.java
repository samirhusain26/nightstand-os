package os.nightstand.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.ConnectivityManager;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.IntConsumer;

/**
 * Swipeable pages (Home, Subway, Music, Clock) over the one shared backdrop, which goes from
 * sharp on Home to veiled on Subway as the finger moves. Pages follow the finger and settle by
 * velocity or the halfway point; the ends rubber-band. Above the pages: an optional overlay
 * (bedside) and the full-screen eyes, shown only when the small eyes are tapped.
 */
final class ScreenHost extends FrameLayout {
  static final int HOME = 0, SUBWAY = 1, MUSIC = 2, CLOCK = 3;
  /** Targets beyond the pages: SETTINGS, WEATHER, NIGHT_LIGHT, ADD_PHOTOS and PEEK go to the opener. */
  static final int SETTINGS = 10, WEATHER = 11, NIGHT_LIGHT = 12, ADD_PHOTOS = 13, PEEK = 14, EYES = 15, WIFI = 16;
  static final long SETTLE_MS = 260;
  private final View[] pages;
  /** Each page's small eyes view (null for a page without a top bar); it moves and fades with its page. */
  private final View[] eyes;
  private final Paint dots = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float slop, fling;
  private final PhotoBackdrop backdrop;
  private View overlay;
  private MascotView fullEyes;
  private Runnable onUserActivity;
  private IntConsumer opener = target -> {};
  private VelocityTracker velocity;
  private ValueAnimator settle;
  private boolean reducedMotion, dragging;
  private float downX, downY, startPosition, position;
  private int current;
  private String barKey = "";

  ScreenHost(Context context, View... pages) {
    super(context);
    this.pages = pages;
    backdrop = PhotoBackdrop.get(context);
    slop = ViewConfiguration.get(context).getScaledTouchSlop();
    fling = Look.dp(context, 600); // px per second
    setWillNotDraw(false);
    setBackgroundColor(0xff000000);
    eyes = new View[pages.length];
    for (int i = 0; i < pages.length; i++) {
      addView(pages[i], new LayoutParams(-1, -1));
      pages[i].setVisibility(i == 0 ? VISIBLE : INVISIBLE);
      if (!(pages[i] instanceof TopBar.Owner)) continue;
      eyes[i] = ((TopBar.Owner) pages[i]).bar().eyesView;
      addView(eyes[i], new LayoutParams(0, 0)); // placed by onLayout
      follow(i);
    }
  }

  private void follow(int i) {
    if (eyes[i] == null) return;
    eyes[i].setVisibility(pages[i].getVisibility());
    eyes[i].setTranslationX(pages[i].getTranslationX());
    eyes[i].setAlpha(pages[i].getAlpha());
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    super.onLayout(changed, l, t, r, b);
    for (View page : pages) if (page instanceof TopBar.Owner) ((TopBar.Owner) page).bar().layoutEyes(r - l, b - t);
  }

  /** Pages draw the backdrop themselves only when shown on their own (host renders, tests). */
  static boolean drawsBackdrop(View page) {
    return !(page.getParent() instanceof ScreenHost);
  }

  void setReducedMotion(boolean reduced) {
    reducedMotion = reduced;
    if (fullEyes != null) fullEyes.setReducedMotion(reduced);
  }

  void setOnUserActivity(Runnable r) {
    onUserActivity = r;
  }

  /** Receives SETTINGS, WEATHER, NIGHT_LIGHT, ADD_PHOTOS and PEEK. */
  void setOpener(IntConsumer opener) {
    this.opener = opener;
  }

  int current() {
    return current;
  }

  View page(int index) {
    return pages[index];
  }

  /** A page, the full-screen eyes, the Wi-Fi panel, or something the opener shows. */
  void go(int target) {
    if (target >= 0 && target < pages.length) show(target);
    else if (target == EYES) showEyes();
    else if (target == WIFI) openWifi();
    else opener.accept(target);
  }

  /** Feeds Home and every page's top bar; called once a second. */
  void update(HomeView.HomeState s) {
    Context c = getContext();
    long sleep = SleepTimer.endsAt();
    s.pill = StatusPill.choose(AlarmStore.missedLabel(c), offline(c), s.timerLeft,
        sleep == 0 ? null : clock(c, sleep), s.nextAlarm);
    TopBar.current = s;
    if (pages[HOME] instanceof HomeView) ((HomeView) pages[HOME]).update(s);
    String key = s.time + '|' + TopBar.leaveText(s) + '|' + s.pill.text + '|' + s.playing + '|' + s.route;
    if (key.equals(barKey)) return;
    barKey = key;
    for (int i = 1; i < pages.length; i++) pages[i].invalidate();
  }

  private static boolean offline(Context c) {
    try {
      ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
      return cm != null && cm.getActiveNetwork() == null;
    } catch (SecurityException noPermission) {
      return false;
    }
  }

  private static String clock(Context c, long millis) {
    SimpleDateFormat f = new SimpleDateFormat(BoardSettings.bool(c, "hour24") ? "HH:mm" : "h:mm", Locale.US);
    f.setTimeZone(TimeZone.getTimeZone(Alarms.ZONE.getId()));
    return f.format(new Date(millis));
  }

  private void openWifi() {
    Context c = getContext();
    try {
      c.startActivity(new Intent(android.provider.Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    } catch (RuntimeException noPanel) {
      try {
        c.startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      } catch (RuntimeException none) {
        Snackbar.show(this, "Wi-Fi settings aren't available");
      }
    }
  }

  /** Soft-glow eyes over everything for ten seconds, or until tapped. Not over the bedside clock. */
  void showEyes() {
    if (overlay != null || fullEyes != null || !BoardSettings.bool(getContext(), "fullEyes")) return;
    fullEyes = new MascotView(getContext());
    fullEyes.setReducedMotion(reducedMotion);
    fullEyes.setColor(BoardSettings.eyesColor(getContext()));
    fullEyes.setOnFinished(this::hideEyes);
    addView(fullEyes, new LayoutParams(-1, -1));
    fullEyes.show();
  }

  private void hideEyes() {
    if (fullEyes == null) return;
    removeView(fullEyes);
    fullEyes = null;
  }

  /** The full-screen eyes while they show, else null. */
  MascotView eyes() {
    return fullEyes;
  }

  void show(int page) {
    if (page < 0 || page >= pages.length) return;
    if (settle != null) settle.cancel();
    if (page == current && position == page) return;
    int from = current;
    current = page;
    if (reducedMotion || getWidth() == 0) {
      place(page);
      View incoming = pages[page];
      if (from != page && getWidth() > 0) {
        for (View v : new View[] {incoming, eyes[page]}) {
          if (v == null) continue;
          v.setAlpha(0);
          v.animate().alpha(1).setDuration(TextFade.REDUCED_MS).start();
        }
      }
      return;
    }
    settleTo(page);
  }

  /** Lays the pages out for a fractional position: page i sits at (i - p) widths. */
  private void place(float p) {
    position = p;
    int w = getWidth();
    for (int i = 0; i < pages.length; i++) {
      float offset = i - p;
      boolean near = Math.abs(offset) < 1;
      pages[i].setVisibility(near ? VISIBLE : INVISIBLE);
      pages[i].setTranslationX(near ? offset * w : 0);
      if (near && !reducedMotion) pages[i].setAlpha(1);
      follow(i);
    }
    invalidate();
  }

  private void settleTo(int page) {
    if (settle != null) settle.cancel();
    float from = position;
    settle = ValueAnimator.ofFloat(from, page);
    long ms = Math.max(120, Math.round(SETTLE_MS * Math.min(1, Math.abs(page - from) + .3f)));
    settle.setDuration(ms);
    settle.setInterpolator(new DecelerateInterpolator(1.6f));
    settle.addUpdateListener(a -> place((float) a.getAnimatedValue()));
    settle.start();
  }

  /** A full-screen view above the pages (bedside); null removes it. The full-screen eyes give way to it. */
  void setOverlay(View view) {
    if (overlay == view) return;
    if (overlay != null) removeView(overlay);
    overlay = view;
    if (view != null) {
      hideEyes();
      if (view.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) view.getParent()).removeView(view);
      addView(view, new LayoutParams(-1, -1));
    }
    invalidate();
  }

  View overlay() {
    return overlay;
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    backdrop.attach(this);
  }

  @Override
  protected void onDetachedFromWindow() {
    backdrop.detach(this);
    if (settle != null) settle.cancel();
    super.onDetachedFromWindow();
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    place(current);
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      if (onUserActivity != null) onUserActivity.run();
      if (velocity != null) velocity.clear();
    }
    if (velocity == null) velocity = VelocityTracker.obtain();
    velocity.addMovement(e);
    return super.dispatchTouchEvent(e);
  }

  private boolean covered() {
    return overlay != null || fullEyes != null;
  }

  /** Takes over a horizontal drag from the page so taps inside it don't also fire. */
  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    if (covered()) return false;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        down(e);
        return false;
      case MotionEvent.ACTION_MOVE:
        float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
        dragging = dx > slop && dx > dy * 1.5f;
        return dragging;
      default:
        return false;
    }
  }

  private void down(MotionEvent e) {
    downX = e.getX();
    downY = e.getY();
    dragging = false;
    if (settle != null && settle.isRunning()) settle.end(); // a new touch lands on the page being settled
    startPosition = position;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (covered()) return false;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        down(e);
        return true;
      case MotionEvent.ACTION_MOVE:
        float dx = e.getX() - downX;
        if (!dragging) dragging = Math.abs(dx) > slop && Math.abs(dx) > Math.abs(e.getY() - downY) * 1.5f;
        if (dragging && !reducedMotion && getWidth() > 0) place(rubberBand(startPosition - dx / getWidth()));
        return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        release(e);
        return true;
      default:
        return true;
    }
  }

  /** Past either end the page moves a third as far as the finger, and never more than an eighth. */
  private float rubberBand(float p) {
    float last = pages.length - 1;
    if (p < 0) return -Math.min(.125f, -p / 3);
    if (p > last) return last + Math.min(.125f, (p - last) / 3);
    return p;
  }

  private void release(MotionEvent e) {
    float dx = e.getX() - downX;
    int target = current;
    if (dragging && e.getActionMasked() == MotionEvent.ACTION_UP && getWidth() > 0) {
      velocity.computeCurrentVelocity(1000);
      float vx = velocity.getXVelocity();
      if (Math.abs(vx) > fling && Math.signum(vx) == Math.signum(dx)) target = current + (vx < 0 ? 1 : -1);
      else target = Math.round(startPosition - dx / getWidth());
    }
    dragging = false;
    target = Math.max(0, Math.min(pages.length - 1, target));
    if (target != current) show(target);
    else if (position != target) {
      if (reducedMotion) place(target);
      else settleTo(target);
    }
  }

  @Override
  protected void dispatchDraw(Canvas canvas) {
    if (fullEyes != null && fullEyes.getAlpha() >= 1f) {
      drawChild(canvas, fullEyes, getDrawingTime());
      return;
    }
    if (overlay == null) {
      // Home is sharp, every other page veiled; between Home and Subway the veil follows the swipe.
      float veil = Math.max(0, Math.min(1, position));
      if (veil < 1) backdrop.drawSharp(canvas, getWidth(), getHeight());
      if (veil >= 1) backdrop.drawVeiled(canvas, getWidth(), getHeight());
      else if (veil > 0) {
        int save = canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(veil * 255));
        backdrop.drawVeiled(canvas, getWidth(), getHeight());
        canvas.restoreToCount(save);
      }
    }
    super.dispatchDraw(canvas);
    if (covered() || pages.length < 2) return;
    float d = Look.dp(getContext(), 7), pill = Look.dp(getContext(), 20), gap = Look.dp(getContext(), 6);
    float width = pill + (pages.length - 1) * (d + gap), x = (getWidth() - width) / 2;
    float y = getHeight() - Look.dp(getContext(), 14) - d;
    dots.setColor(0x73ffffff);
    for (int i = 0; i < pages.length; i++) {
      float w = i == current ? pill : d;
      canvas.drawRoundRect(x, y, x + w, y + d, d / 2, d / 2, dots);
      x += w + gap;
    }
  }
}
