package os.nightstand.app;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Clock page under the top bar: alarm cards with switches and "+ Add alarm" on the left; the timer
 * (amber ring, presets, −1 / +1), Find my phone and Night light on the right; all glass.
 */
final class ClockView extends View implements TopBar.Owner {
  static final String FIND_HUB = "https://www.google.com/android/find", FIND_HUB_APP = "com.google.android.apps.adm";
  private static final int MAX_ALARMS = 4;
  private static final int[] PRESETS = {5, 10, 15, 25};
  private static final String[] DAY_NAMES = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
  private final PhotoBackdrop backdrop;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final GestureDetector gestures;
  private final Press press = new Press(this);
  private final TopBar bar;
  private final List<RectF> cards = new ArrayList<>(), toggles = new ArrayList<>(), chips = new ArrayList<>();
  private final RectF add = new RectF(), timer = new RectF(), ring = new RectF(), phone = new RectF(),
      nightLight = new RectF();
  private List<Alarms.Alarm> alarms = new ArrayList<>();
  private long timerEnd, timerStart;
  private boolean toldUnreadable, reduced;
  private int switched = -1;
  private long switchedAt;
  private final Runnable second = new Runnable() {
    @Override public void run() {
      refresh();
      if (timerEnd > System.currentTimeMillis()) postDelayed(this, 1000);
    }
  };

  ClockView(Context context) {
    this(context, PhotoBackdrop.get(context));
  }

  ClockView(Context context, PhotoBackdrop backdrop) {
    super(context);
    this.backdrop = backdrop;
    bar = new TopBar(this, press, this::go);
    setFocusable(true);
    gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
      @Override public boolean onDown(MotionEvent e) {
        return true;
      }

      @Override public boolean onSingleTapUp(MotionEvent e) {
        return tap(e.getX(), e.getY());
      }

      @Override public void onLongPress(MotionEvent e) {
        hidePhoto(e.getX(), e.getY());
      }
    });
    refresh();
  }

  private void go(int target) {
    if (getParent() instanceof ScreenHost) ((ScreenHost) getParent()).go(target);
  }

  void setReducedMotion(boolean reduced) {
    this.reduced = reduced;
    press.setReducedMotion(reduced);
    bar.setReducedMotion(reduced);
  }

  /** A copy of the Night light button's drawn rect; empty before the first frame. */
  RectF nightLightButton() {
    return new RectF(nightLight);
  }

  /** Reloads alarms and the timer from storage. */
  void refresh() {
    alarms = AlarmScheduler.load(getContext());
    boolean unreadable = AlarmStore.unreadable(getContext());
    if (!unreadable) toldUnreadable = false;
    else if (!toldUnreadable && isAttachedToWindow()) {
      toldUnreadable = true;
      Snackbar.show(this, "Alarms couldn't be read", "Start fresh", () -> {
        AlarmStore.reset(getContext());
        refresh();
      });
    }
    timerEnd = AlarmScheduler.timerEnd(getContext());
    timerStart = getContext().getSharedPreferences(AlarmScheduler.PREFS, 0).getLong("timerStart", 0);
    boolean sunrise = BoardSettings.integer(getContext(), "alarmSunrise") > 0;
    boolean hour24 = BoardSettings.bool(getContext(), "hour24");
    StringBuilder d = new StringBuilder("Clock. Alarms: ");
    if (alarms.isEmpty()) d.append("none. ");
    for (Alarms.Alarm a : alarms) {
      d.append(time(a, hour24));
      if (!hour24) d.append(' ').append(meridiem(a));
      d.append(a.enabled ? ", " + summary(a, sunrise) + ", on. " : ", off. ");
    }
    String left = timerLeft(getContext());
    d.append(left == null ? "Timer off. " : "Timer " + left + " left. ").append("Find my phone. Night light.");
    setContentDescription(d);
    invalidate();
  }

  @Override public TopBar bar() {
    return bar;
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    backdrop.attach(this);
    bar.attach();
    refresh();
    post(second);
  }

  @Override
  protected void onDetachedFromWindow() {
    backdrop.detach(this);
    bar.detach();
    removeCallbacks(second);
    super.onDetachedFromWindow();
  }

  static String time(Alarms.Alarm a) {
    return time(a, false);
  }

  static String time(Alarms.Alarm a, boolean hour24) {
    if (hour24) return (a.hour < 10 ? "0" : "") + a.hour + ":" + (a.minute < 10 ? "0" : "") + a.minute;
    return (a.hour % 12 == 0 ? 12 : a.hour % 12) + ":" + (a.minute < 10 ? "0" : "") + a.minute;
  }

  static String meridiem(Alarms.Alarm a) {
    return a.hour < 12 ? "AM" : "PM";
  }

  static String days(int days) {
    if (days == 0) return "Once";
    if (days == 0b1111111) return "Every day";
    if (days == 0b0011111) return "Mon–Fri";
    if (days == 0b1100000) return "Sat, Sun";
    List<String> names = new ArrayList<>();
    for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) names.add(DAY_NAMES[i]);
    return String.join(", ", names);
  }

  static String summary(Alarms.Alarm a) {
    return summary(a, true);
  }

  static String summary(Alarms.Alarm a, boolean sunrise) {
    return sunrise ? days(a.days) + " · sunrise" : days(a.days);
  }

  /** "8:24" while the timer runs, else null. */
  static String timerLeft(Context c) {
    long left = AlarmScheduler.timerEnd(c) - System.currentTimeMillis();
    if (left <= 0) return null;
    long s = (left + 999) / 1000;
    return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) press.down(target(e.getX(), e.getY()));
    else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) press.up();
    return gestures.onTouchEvent(e) || super.onTouchEvent(e);
  }

  /** The bar and small controls before the cards that contain them; each hit area at least 64 px. */
  private RectF target(float x, float y) {
    float min = Press.MIN * getHeight() / 800f;
    RectF top = bar.target(x, y, min);
    if (top != null) return top;
    List<RectF> none = Collections.emptyList();
    List<List<RectF>> groups = Arrays.asList(toggles, cards, Collections.singletonList(add), chips,
        timerEnd > System.currentTimeMillis() ? Collections.singletonList(ring) : none,
        Arrays.asList(phone, nightLight));
    for (List<RectF> group : groups) {
      int i = Press.pick(group, x, y, min);
      if (i >= 0) return group.get(i);
    }
    return null;
  }

  private static int indexOf(List<RectF> group, RectF target) {
    for (int i = 0; i < group.size(); i++) if (group.get(i) == target) return i;
    return -1;
  }

  /** Long press on the bare photo hides it. Presses on a card belong to the card. */
  private void hidePhoto(float x, float y) {
    if (target(x, y) != null || timer.contains(x, y)) return;
    Runnable undo = backdrop.hideCurrent();
    if (undo != null) Snackbar.show(this, "Photo hidden", "Undo", undo);
  }

  private boolean tap(float x, float y) {
    RectF t = target(x, y);
    if (t == null) return false;
    if (bar.tap(t)) return true;
    int i = indexOf(toggles, t);
    if (i >= 0 && i < alarms.size()) {
      Alarms.Alarm a = alarms.get(i);
      if (AlarmStore.update(getContext(), new Alarms.Alarm(a.id, a.hour, a.minute, a.days, !a.enabled))) {
        switched = a.id;
        switchedAt = SystemClock.uptimeMillis();
      }
      refresh();
      return true;
    }
    i = indexOf(cards, t);
    if (i >= 0 && i < alarms.size()) {
      AlarmEditorView.open(this, alarms.get(i), this::refresh);
      return true;
    }
    if (t == add) {
      AlarmEditorView.open(this, null, this::refresh);
      return true;
    }
    i = indexOf(chips, t);
    if (i >= 0) {
      preset(i);
      return true;
    }
    if (t == ring) {
      setTimer(0, 0);
      return true;
    }
    if (t == nightLight) {
      go(ScreenHost.NIGHT_LIGHT);
      return true;
    }
    return t == phone && findPhone();
  }

  private void preset(int chip) {
    long now = System.currentTimeMillis();
    boolean running = timerEnd > now;
    if (chip < PRESETS.length) setTimer(now + PRESETS[chip] * 60_000L, now);
    else if (running) setTimer(Math.max(now + 1000, timerEnd + (chip == PRESETS.length ? -60_000L : 60_000L)), timerStart);
  }

  private void setTimer(long end, long start) {
    getContext().getSharedPreferences(AlarmScheduler.PREFS, 0).edit().putLong("timerStart", start).commit();
    AlarmScheduler.setTimer(getContext(), end);
    refresh();
    removeCallbacks(second);
    if (end > 0) postDelayed(second, 1000);
  }

  /** Opens Google's Find Hub (the app if installed, else the browser); offers the app when nothing can. */
  boolean findPhone() {
    Context c = getContext();
    Intent find = new Intent(Intent.ACTION_VIEW, Uri.parse(FIND_HUB)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try {
      if (find.resolveActivity(c.getPackageManager()) == null) throw new ActivityNotFoundException();
      c.startActivity(find);
    } catch (ActivityNotFoundException nothing) {
      Snackbar.show(this, "Can't open Find Hub", "Get Find Hub", () -> {
        try {
          c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + FIND_HUB_APP))
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException noStore) {
          Snackbar.show(this, "Open the Play Store to get Find Hub");
        }
      });
    }
    return true;
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = h / 800f;
    if (w <= 0) return;
    if (ScreenHost.drawsBackdrop(this)) backdrop.drawVeiled(c, getWidth(), getHeight());
    bar.draw(c, w, s, backdrop, true);
    float left = 56 * s, right = 656 * s;
    Look.caps(paint, getContext(), 17 * s).setColor(Look.MUTED);
    c.drawText("ALARMS", left + 4 * s, 148 * s, paint);
    cards.clear();
    toggles.clear();
    boolean sunrise = BoardSettings.integer(getContext(), "alarmSunrise") > 0;
    boolean hour24 = BoardSettings.bool(getContext(), "hour24");
    float y = 166 * s, cardH = 108 * s, gap = 16 * s;
    for (int i = 0; i < alarms.size() && i < MAX_ALARMS; i++, y += cardH + gap) {
      Alarms.Alarm a = alarms.get(i);
      RectF card = new RectF(left, y, right, y + cardH);
      cards.add(card);
      int save = press.begin(c, card);
      Glass.draw(c, card, Glass.RADIUS * s, backdrop, true, s);
      int fg = a.enabled ? Look.FG : Look.FAINT;
      String label = time(a, hour24);
      text(c, label, card.left + 28 * s, card.top + 62 * s, 56 * s, 700, fg);
      if (!hour24) text(c, meridiem(a), card.left + 36 * s + paint.measureText(label), card.top + 62 * s, 24 * s, 600, fg);
      fit(c, a.enabled ? summary(a, sunrise) : days(a.days) + " · off", card.left + 30 * s, card.top + 92 * s, 19 * s, 500,
          a.enabled ? Look.MUTED : Look.FAINT, card.width() - 160 * s);
      RectF toggle = new RectF(card.right - 28 * s - Toggle.W * s, card.centerY() - Toggle.H / 2 * s,
          card.right - 28 * s, card.centerY() + Toggle.H / 2 * s);
      toggles.add(toggle);
      long since = a.id == switched ? SystemClock.uptimeMillis() - switchedAt : Toggle.MS;
      if (since < Toggle.MS && !reduced) postInvalidateOnAnimation();
      int knob = press.begin(c, toggle);
      Toggle.draw(c, toggle, Toggle.position(a.enabled, since, reduced), s);
      press.end(c, toggle, toggle.height() / 2, knob);
      press.end(c, card, Glass.RADIUS * s, save);
    }
    add.setEmpty();
    if (alarms.size() < MAX_ALARMS) {
      Look.type(paint, getContext(), 22 * s, 600);
      add.set(left, y, left + 24 * s + 28 * s + 10 * s + paint.measureText("Add alarm") + 28 * s, y + 64 * s);
      int save = press.begin(c, add);
      Glass.draw(c, add, Glass.PILL, backdrop, true, s);
      Icons.draw(c, Icons.ADD, add.left + 22 * s, add.centerY() - 14 * s, 28 * s, Look.FG);
      text(c, "Add alarm", add.left + 60 * s, add.centerY() + 8 * s, 22 * s, 600, Look.FG);
      press.end(c, add, add.height() / 2, save);
    }
    drawTimer(c, w, s);
    float top = timer.bottom + 20 * s, half = (timer.width() - 16 * s) / 2;
    phone.set(timer.left, top, timer.left + half, h - 60 * s);
    nightLight.set(timer.right - half, top, timer.right, h - 60 * s);
    button(c, phone, Icons.PHONE_IN_TALK, "Find my phone", s);
    button(c, nightLight, Icons.NIGHTLIGHT, "Night light", s);
  }

  private void button(Canvas c, RectF r, String icon, String label, float s) {
    int save = press.begin(c, r);
    Glass.draw(c, r, Glass.RADIUS * s, backdrop, true, s);
    Look.type(paint, getContext(), 24 * s, 700);
    float size = 32 * s, width = paint.measureText(label), start = r.centerX() - (width + size + 12 * s) / 2;
    Icons.draw(c, icon, start, r.centerY() - size / 2, size, Look.ACCENT);
    text(c, label, start + size + 12 * s, r.centerY() + 9 * s, 24 * s, 700, Look.FG);
    press.end(c, r, Glass.RADIUS * s, save);
  }

  private void drawTimer(Canvas c, float w, float s) {
    timer.set(w - 56 * s - 528 * s, 116 * s, w - 56 * s, 560 * s);
    Glass.draw(c, timer, Glass.RADIUS * s, backdrop, true, s);
    long now = System.currentTimeMillis();
    boolean running = timerEnd > now;
    float r = 104 * s, cx = timer.centerX(), cy = timer.top + 36 * s + r;
    ring.set(cx - r, cy - r, cx + r, cy + r);
    int save = press.begin(c, ring);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(14 * s);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setColor(0x33ffffff);
    c.drawOval(ring, paint);
    if (running) {
      float total = Math.max(1, timerEnd - (timerStart > 0 ? timerStart : now));
      paint.setColor(Look.ACCENT);
      c.drawArc(ring, -90, -360 * Math.min(1, (timerEnd - now) / total), false, paint);
    }
    paint.setStyle(Paint.Style.FILL);
    String left = timerLeft(getContext());
    center(c, running ? left : "Timer", cx, cy + 20 * s, 60 * s, 700, Look.FG);
    center(c, running ? "tap to cancel" : "choose minutes", cx, cy + 54 * s, 18 * s, 500, Look.MUTED);
    press.end(c, ring, r, save);
    chips.clear();
    String[] labels = running ? new String[] {"5", "10", "15", "25", "−1", "+1"} : new String[] {"5 min", "10", "15", "25"};
    float chipH = 64 * s, chipGap = 10 * s, pad = 24 * s, chipW = (timer.width() - 2 * pad - (labels.length - 1) * chipGap) / labels.length;
    float top = timer.bottom - pad - chipH;
    for (int i = 0; i < labels.length; i++) {
      RectF chip = new RectF(timer.left + pad + i * (chipW + chipGap), top, timer.left + pad + i * (chipW + chipGap) + chipW,
          top + chipH);
      chips.add(chip);
      int chipSave = press.begin(c, chip);
      paint.setColor(0x2effffff);
      c.drawRoundRect(chip, chipH / 2, chipH / 2, paint);
      center(c, labels[i], chip.centerX(), chip.centerY() + 8 * s, 22 * s, 600, Look.FG);
      press.end(c, chip, chipH / 2, chipSave);
    }
  }

  private void text(Canvas c, String value, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    c.drawText(value, x, y, paint);
  }

  private void center(Canvas c, String value, float x, float y, float size, int weight, int color) {
    paint.setTextAlign(Paint.Align.CENTER);
    text(c, value, x, y, size, weight, color);
    paint.setTextAlign(Paint.Align.LEFT);
  }

  private void fit(Canvas c, String value, float x, float y, float size, int weight, int color, float width) {
    Look.type(paint, getContext(), size, weight);
    text(c, Look.fit(paint, value, width), x, y, size, weight, color);
  }
}
