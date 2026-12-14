package os.nightstand.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The top bar on Subway, Music and Clock (time, leave chip, status pill, small eyes, gear), and
 * Home's top-right cluster (eyes, gear, the pill under them). One per page; drawn by the page.
 */
final class TopBar {
  /** A page with a bar, so ScreenHost can lay its eyes view over the page. */
  interface Owner {
    TopBar bar();
  }

  /** What every page's bar shows; ScreenHost sets it once a second. */
  static HomeView.HomeState current = new HomeView.HomeState();
  static final float TOP = 30, HEIGHT = 64, SIDE = 56;
  private final View host;
  private final Press press;
  private final IntConsumer navigate;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final SmallEyes eyes = new SmallEyes();
  private final TextFade time, leave;
  private final RectF gear = new RectF(), capsule = new RectF(), pill = new RectF(), chip = new RectF();
  /**
   * The eyes in their own small view over the capsule, added and laid out by ScreenHost, so a
   * blink, drift or bop re-records and repaints only that and not the page under it.
   */
  final View eyesView;
  private StatusPill shownPill = StatusPill.EMPTY;
  private boolean ticking, eyesDrawn;
  /** The eyes have been off screen: they come back already in their mood, not easing into it on every page turn. */
  private boolean arriving = true;
  private final Runnable tick = new Runnable() {
    @Override public void run() {
      View v = layered() ? eyesView : host;
      boolean on = !capsule.isEmpty();
      if (v.isShown() && (on && eyes.dirty() || layered() && on != eyesDrawn)) v.invalidate();
      host.postDelayed(this, v.isShown() ? eyes.delay() : 500);
    }
  };

  TopBar(View host, Press press, IntConsumer navigate) {
    this.host = host;
    this.press = press;
    this.navigate = navigate;
    time = new TextFade(host);
    leave = new TextFade(host);
    eyesView = new View(host.getContext()) {
      @Override protected void onDraw(Canvas c) {
        eyesDrawn = !capsule.isEmpty();
        if (!eyesDrawn) return;
        c.translate(-getLeft(), -getTop()); // capsule is in page coordinates; the page sits at 0, 0
        eyes.drawPills(c, capsule, host.getHeight() / 800f);
      }

      @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility != VISIBLE) arriving = true;
      }
    };
    eyesView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  /** In a ScreenHost the eyes view draws the eyes; on its own (host renders) the page does. */
  private boolean layered() {
    return !ScreenHost.drawsBackdrop(host);
  }

  /** Lays eyesView over the capsule cluster() draws on a w x h page; ScreenHost calls it on layout. */
  void layoutEyes(int w, int h) {
    boolean home = host instanceof HomeView;
    float s = h / 800f, right = w - SIDE * s - (home ? 72 : IconButton.SIZE) * s - 14 * s, top = (home ? 40 : TOP) * s;
    float left = right - (home ? 132 : 108) * s, bottom = top + (home ? 72 : HEIGHT) * s;
    eyesView.layout((int) Math.floor(left), (int) Math.floor(top), (int) Math.ceil(right), (int) Math.ceil(bottom));
  }

  void attach() {
    if (!ticking) host.post(tick);
    ticking = true;
  }

  void detach() {
    host.removeCallbacks(tick);
    ticking = false;
  }

  void setReducedMotion(boolean reduced) {
    eyes.setReducedMotion(reduced);
    time.setReducedMotion(reduced);
    leave.setReducedMotion(reduced);
  }

  /** The pill for a state: as ScreenHost chose it, or from the state's own timer and alarm. */
  static StatusPill pill(HomeView.HomeState s) {
    return s.pill != null ? s.pill : StatusPill.choose(null, false, s.timerLeft, null, s.nextAlarm);
  }

  /** "Leave in 4 min", "Leave now", or the board's status text. */
  static String leaveText(HomeView.HomeState s) {
    if (s.leaveIn == null) return s.status == null ? "" : s.status;
    return "Now".equals(s.leaveIn) ? "Leave now" : "Leave in " + s.leaveIn + " min";
  }

  /** Leaving within five minutes: the eyes glance toward the chip. */
  static boolean soon(HomeView.HomeState s) {
    if (s.leaveIn == null) return false;
    if ("Now".equals(s.leaveIn) || "<1".equals(s.leaveIn)) return true;
    try {
      return Integer.parseInt(s.leaveIn) <= 5;
    } catch (NumberFormatException notMinutes) {
      return false;
    }
  }

  /** The eyes' mood for a state (an EyeMood); none while Settings → Eyes → Moods is off. */
  static int mood(Context c, HomeView.HomeState s) {
    return BoardSettings.bool(c, "eyesMoods") ? EyeMood.of(s.sleepy, soon(s), s.weatherKind) : EyeMood.NONE;
  }

  private Context context() {
    return host.getContext();
  }

  /** Subway, Music and Clock. leaveChip is false on Subway, where the leave time is the page. */
  void draw(Canvas c, float w, float s, PhotoBackdrop backdrop, boolean leaveChip) {
    HomeView.HomeState st = current;
    float top = TOP * s, h = HEIGHT * s, cy = top + h / 2, right = w - SIDE * s;
    time.set(st.time);
    Look.type(paint, context(), 42 * s, 700).setColor(Look.FG);
    time.draw(c, paint, SIDE * s, cy + 15 * s);
    float x = cluster(c, right, top, h, s, backdrop, true, IconButton.SIZE * s, 108 * s, st);
    chip.setEmpty();
    String text = leaveText(st);
    if (!leaveChip || text.isEmpty()) return;
    leave.set(text);
    Look.type(paint, context(), 22 * s, 600);
    float cw = Math.min(paint.measureText(text) + 92 * s, x - 16 * s - 300 * s); // 66 before the text, 26 after
    if (cw < 140 * s) return;
    chip.set(x - 16 * s - cw, top, x - 16 * s, top + h);
    int save = press.begin(c, chip);
    Glass.draw(c, chip, Glass.PILL, backdrop, true, s);
    BoardView.drawRouteBullet(c, st.route, chip.left + 38 * s, chip.centerY(), 17 * s);
    Look.type(paint, context(), 22 * s, 600).setColor(Look.FG);
    String fitted = Look.fit(paint, leave.value(), chip.right - chip.left - 92 * s);
    if (fitted.equals(leave.value())) leave.draw(c, paint, chip.left + 66 * s, chip.centerY() + 8 * s);
    else c.drawText(fitted, chip.left + 66 * s, chip.centerY() + 8 * s, paint);
    press.end(c, chip, chip.height() / 2, save);
  }

  /** Home: the eyes capsule and gear top-right, 40 px down, with the pill under them. */
  void drawHome(Canvas c, float w, float s, PhotoBackdrop backdrop, HomeView.HomeState st) {
    float right = w - SIDE * s, top = 40 * s;
    cluster(c, right, top, 72 * s, s, backdrop, false, 72 * s, 132 * s, null);
    chip.setEmpty();
    StatusPill p = pill(st);
    shownPill = p;
    pill.setEmpty();
    if (p.kind == StatusPill.NONE) return;
    drawPill(c, p, right, top + 72 * s + 16 * s, 56 * s, s, backdrop, false);
  }

  /** Gear at the right, eyes left of it, then (top-bar layout) the pill; returns the cluster's left edge. */
  private float cluster(Canvas c, float right, float top, float h, float s, PhotoBackdrop backdrop, boolean veiled,
      float gearSize, float capsuleW, HomeView.HomeState pillState) {
    float cy = top + h / 2;
    gear.set(right - gearSize, cy - gearSize / 2, right, cy + gearSize / 2);
    IconButton.draw(c, gear, Icons.SETTINGS, backdrop, veiled, s, press);
    float x = gear.left;
    capsule.setEmpty();
    if (BoardSettings.bool(context(), "smallEyes")) {
      HomeView.HomeState st = pillState != null ? pillState : current;
      eyes.set(st.playing && BoardSettings.bool(context(), "eyesBop"), soon(st), mood(context(), st), !arriving);
      arriving = false;
      capsule.set(x - 14 * s - capsuleW, top, x - 14 * s, top + h);
      int save = press.begin(c, capsule);
      if (layered()) Glass.draw(c, capsule, Glass.PILL, backdrop, veiled, s);
      else eyes.draw(c, capsule, backdrop, veiled, s);
      press.end(c, capsule, capsule.height() / 2, save);
      x = capsule.left;
    }
    pill.setEmpty();
    if (pillState == null) return x;
    StatusPill p = pill(pillState);
    shownPill = p;
    if (p.kind == StatusPill.NONE) return x;
    drawPill(c, p, x - 14 * s, top, h, s, backdrop, veiled);
    return pill.left;
  }

  private void drawPill(Canvas c, StatusPill p, float right, float top, float h, float s, PhotoBackdrop backdrop,
      boolean veiled) {
    Look.type(paint, context(), 22 * s, 600);
    float icon = 26 * s, pw = 28 * s + icon + 10 * s + paint.measureText(p.text) + 26 * s;
    pill.set(right - pw, top, right, top + h);
    int save = press.begin(c, pill);
    Glass.draw(c, pill, Glass.PILL, backdrop, veiled, s);
    boolean accent = p.kind == StatusPill.MISSED || p.kind == StatusPill.TIMER;
    String glyph = p.kind == StatusPill.OFFLINE ? Icons.WIFI_OFF : p.kind == StatusPill.TIMER ? Icons.TIMER
        : p.kind == StatusPill.SLEEP ? Icons.BEDTIME : Icons.ALARM;
    Icons.draw(c, glyph, pill.left + 24 * s, pill.centerY() - icon / 2, icon, accent ? Look.ACCENT : Look.FG);
    Look.type(paint, context(), 22 * s, 600).setColor(Look.FG);
    c.drawText(p.text, pill.left + 24 * s + icon + 10 * s, pill.centerY() + 8 * s, paint);
    press.end(c, pill, pill.height() / 2, save);
  }

  /** The bar's target under the point (each hit area at least min), or null. */
  RectF target(float x, float y, float min) {
    List<RectF> all = Arrays.asList(gear, capsule, pill, chip);
    int i = Press.pick(all, x, y, min);
    return i < 0 ? null : all.get(i);
  }

  /** Acts on a target from {@link #target}; false if it isn't the bar's. */
  boolean tap(RectF t) {
    if (t == null) return false;
    if (t == gear) navigate.accept(ScreenHost.SETTINGS);
    else if (t == capsule) navigate.accept(ScreenHost.EYES);
    else if (t == chip) navigate.accept(ScreenHost.SUBWAY);
    else if (t == pill) {
      if (shownPill.kind == StatusPill.OFFLINE) navigate.accept(ScreenHost.WIFI);
      else {
        if (shownPill.kind == StatusPill.MISSED) AlarmStore.clearMissed(context());
        navigate.accept(ScreenHost.CLOCK);
      }
    } else return false;
    return true;
  }

  /** For content descriptions. */
  String describe() {
    HomeView.HomeState st = current;
    String text = leaveText(st);
    StatusPill p = pill(st);
    return st.time + (text.isEmpty() ? "" : ". " + text) + (p.kind == StatusPill.NONE ? "" : ". " + p.text) + ".";
  }
}
