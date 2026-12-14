package os.nightstand.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The alarm and timer screen. Alarm: a sunrise on the sun curve (length from Settings) that ends
 * with the whole screen as plain warm light and stays so through ringing and snooze; the sound
 * starts at the alarm's time. Holding the eyes for a second skips today before the sound and stops
 * the alarm after it; a tap before the sound shows the board for PEEK_MS (owner Q15), after it a tap snoozes. "Stop
 * ringing after" ends the sound and shows "Alarm missed". Settings' "Preview sunrise" runs the same
 * ramp in a minute, silently. Recorded birdsong fades in over the five minutes before the sound
 * (GentleWake); with Sunrise Off the screen opens for them dark, at the night clock's level.
 */
public final class RingActivity extends Activity {
  static final int DAWN = 0, RINGING = 1, SNOOZED = 2, DONE = 3, MISSED = 4;
  /** A ring that arrives later than this (the clock jumped, or delivery was held) is reported, not rung. */
  static final long LATE_MS = 2 * 60_000L, PULSE_MS = 700;
  /** Hold the eyes this long to stop; a shorter press is a tap. The happy eyes show for HAPPY_MS before the board. */
  static final long HOLD_MS = 1000, TAP_MS = 200, HAPPY_MS = 450, LET_GO_MS = 250;
  /** "Preview sunrise" runs the whole ramp in this long, then closes. An ink that turns takes INK_MS over it. */
  static final long PREVIEW_MS = 60_000, INK_MS = 300;
  /** A tap during the sunrise shows the board this long, as the night clock's peek does, then the sunrise is back. */
  static final long PEEK_MS = 15_000;
  /** A timer keeps a warm glow part-way up the curve, not the alarm's full light. */
  static final float TIMER_LEVEL = .5f;
  /** The lamps are told again once the sunrise has moved this far. */
  private static final float LAMP_STEP = .005f;
  /** Where things sit, as parts of the screen's height; the sun's centre is below the bottom edge. */
  private static final float SUN_Y = 1.08f;
  /** The four things drawn on the picture and their heights, top to bottom. */
  private static final int EYES = 0, CLOCK = 1, LINE = 2, HINT = 3;
  private static final float[] HEIGHT = {.34f, .58f, .71f, .89f};
  /** True while this screen is in front; bedside mode stays out of its way. */
  static volatile boolean showing;
  /** True while sound is on; the board brings this screen back if Home covers it. */
  static volatile boolean live;
  /** Set by the board so the snooze screen can say when to leave; null when unknown. */
  static volatile String leaveBy, weather;
  /** While a tap during the sunrise shows the board, when that peek ends; 0 otherwise. */
  static volatile long peekEnds;

  /** The room lights' part of a sunrise. Tests swap in lamps that throw or never answer. */
  interface Lamps {
    void sunrise(Context c, float progress);

    void restore(Context c);
  }

  static final Lamps ROOM_LIGHTS = new Lamps() {
    @Override public void sunrise(Context c, float progress) {
      Lights.sunrise(c, progress);
    }

    @Override public void restore(Context c) {
      Lights.restore(c);
    }
  };
  static volatile Lamps lamps = ROOM_LIGHTS;
  /**
   * Lamps are told on a thread of their own, one call at a time, with room for four more waiting
   * (the oldest is dropped): a lamp that throws or never answers cannot hold up an alarm.
   */
  private static final ThreadPoolExecutor LAMP_THREAD = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(4), task -> {
        Thread thread = new Thread(task, "sunrise-lamps");
        thread.setDaemon(true);
        return thread;
      }, new ThreadPoolExecutor.DiscardOldestPolicy());

  static {
    LAMP_THREAD.allowCoreThreadTimeOut(true);
  }

  private final Handler handler = new Handler();
  private final AlarmTone tone = new AlarmTone(this);
  private final SideButtons sideButtons = new SideButtons();
  private RingView view;
  private MascotView mascot;
  private String mode = "alarm";
  private long trigger, occurrence, ringStarted, pulseAt;
  private int state = DONE;
  /** How far the lamps were last told the sunrise is; -1 when they have been told nothing. */
  private float lampAt = -1;
  /** How far through the hold, 0 to 1: the eyes open and grow with it. */
  private float hold;
  private boolean reduced;
  private Alarms.Options options = Alarms.Options.defaults();
  private final Runnable finishAfterHappy = this::dismiss;
  private final Runnable backFromPeek = this::front;

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      long now = System.currentTimeMillis();
      boolean preview = "preview".equals(mode);
      // The sound comes first: nothing below can delay it.
      if (state == DAWN && now >= trigger) {
        if (preview) {
          dismiss(); // the ramp has run
          return;
        }
        startRinging();
      }
      if (state == SNOOZED && now >= AlarmScheduler.snoozeUntil(RingActivity.this)) {
        trigger = AlarmScheduler.snoozeUntil(RingActivity.this); // so the scheduler's own snooze ring is a repeat
        startRinging();
      }
      if (state == DAWN && "alarm".equals(mode)) tone.birds(options.volume / 100f, trigger - now); // the gentle wake
      if (state == RINGING && "alarm".equals(mode) && options.stopMin > 0 && now - ringStarted >= options.stopMs())
        stopRinging();
      show();
      if (state != DONE) handler.postDelayed(this, preview ? 50 : state == DAWN ? 250 : 1000);
    }
  };

  /** Runs a call to the lamps off the alarm's own thread; whatever it throws is dropped. */
  static void lamp(Runnable call) {
    LAMP_THREAD.execute(() -> {
      try {
        call.run();
      } catch (RuntimeException | LinkageError ignored) { /* a lamp never stops an alarm */ }
    });
  }

  /** A sunrise ended missed or skipped, or a preview closed: the lamps go back to how they were. */
  static void restoreLamps(Context c) {
    Context app = c.getApplicationContext();
    lamp(() -> lamps.restore(app));
  }

  @Override
  public void onWindowFocusChanged(boolean focus) {
    super.onWindowFocusChanged(focus);
    if (focus)
      getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
          | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
  }

  @Override
  protected void onCreate(Bundle saved) {
    super.onCreate(saved);
    setShowWhenLocked(true);
    setTurnScreenOn(true);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    view = new RingView(this);
    mascot = new MascotView(this);
    mascot.setTappable(false);
    mascot.setMode(MascotView.MODE_DAWN);
    android.widget.FrameLayout root = new android.widget.FrameLayout(this);
    root.addView(view);
    // The eyes sit in the top 68 %, centred at the mockup's 34 % line.
    root.addView(mascot, new android.widget.FrameLayout.LayoutParams(-1, -1));
    root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      android.view.ViewGroup.LayoutParams p = mascot.getLayoutParams();
      int height = Math.round((b - t) * .68f);
      if (p.height != height) {
        p.height = height;
        mascot.setLayoutParams(p);
      }
    });
    setContentView(root);
    begin(getIntent());
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    if (intent.getBooleanExtra("front", false)) return; // The board bringing a ringing alarm back over Home.
    setIntent(intent);
    begin(intent);
  }

  private void begin(Intent intent) {
    String asked = intent.getStringExtra("mode");
    String nextMode = "timer".equals(asked) || "preview".equals(asked) ? asked : "alarm";
    long now = System.currentTimeMillis(), nextTrigger = intent.getLongExtra("trigger", now);
    // The scheduler arms a ring twice (its sunrise, then its sound) and again on every resume: a repeat
    // changes nothing, and one that arrives late does not undo a snooze.
    if (nextMode.equals(mode) && nextTrigger == trigger && (state == DAWN || state == RINGING || state == SNOOZED)) return;
    // A preview never takes the screen from an alarm, a timer or "Alarm missed".
    if ("preview".equals(nextMode) && state != DONE) return;
    if ("preview".equals(mode) && state == DAWN) lampsBack(); // an alarm or a timer takes over a preview
    mode = nextMode;
    trigger = nextTrigger;
    occurrence = intent.getLongExtra("occurrence", trigger);
    if (occurrence <= 0) occurrence = trigger;
    options = AlarmScheduler.options(this);
    reduced = BoardSettings.bool(this, "reduceMotion")
        || Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
    silence();
    handler.removeCallbacks(tick);
    handler.removeCallbacks(finishAfterHappy);
    hold = 0;
    lampAt = -1;
    view.resetInteraction();
    mascot.setHappy(false);
    if ("alarm".equals(mode) && (AlarmScheduler.handled(this, occurrence) || now - trigger > LATE_MS)) {
      // Handled already, or late (no late ringing): a late one is reported on the status pill.
      if (!AlarmScheduler.handled(this, occurrence)) AlarmScheduler.missed(this, occurrence);
      state = DONE;
      finish();
      return;
    }
    state = DAWN;
    if ("timer".equals(mode) || ("alarm".equals(mode) && now >= trigger)) startRinging();
    show();
    handler.post(tick);
  }

  private void startRinging() {
    if (handler.hasCallbacks(backFromPeek)) front(); // the sound brings the light back over a peek
    state = RINGING;
    live = true;
    ringStarted = System.currentTimeMillis();
    if ("timer".equals(mode)) tone.start();
    else tone.start(options.tone, options.volume / 100f, options.ramp ? GentleWake.BUILD_MS : 0);
  }

  /** "Stop ringing after": the sound stops and the screen says the alarm was missed until touched. */
  void stopRinging() {
    silence();
    state = MISSED;
    AlarmScheduler.dismissed(this, occurrence);
    lampsBack();
    show();
  }

  private void silence() {
    live = false;
    tone.stop();
  }

  /** The screen as it is now: its brightness, the picture, the eyes, and word to the lamps. */
  private void show() {
    brightness();
    view.refresh();
    eyes();
    tellLamps();
  }

  /** The mascot opens with the sunrise and stays nearly shut, sleepy, while snoozed. */
  private void eyes() {
    mascot.setVisibility(state == MISSED ? View.INVISIBLE : View.VISIBLE);
    float open = "timer".equals(mode) ? 1 : state == SNOOZED || dark() ? .12f : progress();
    mascot.setDawnProgress(Math.max(open, hold));
    float grow = reduced ? 1 : 1 + .1f * hold; // Reduce motion: the traced ring alone shows the hold
    mascot.setScaleX(grow);
    mascot.setScaleY(grow);
  }

  boolean ringing() {
    return state == RINGING;
  }

  int state() {
    return state;
  }

  AlarmTone tone() {
    return tone;
  }

  /** Before the sound of an alarm whose Sunrise is Off (the birdsong's minutes): no light, the night clock's look. */
  boolean dark() {
    return state == DAWN && "alarm".equals(mode) && options.sunriseMs() <= 0;
  }

  RingView view() {
    return view;
  }

  MascotView mascot() {
    return mascot;
  }

  /** How far the sunrise is, 0 to 1: over the Sunrise setting before the sound (a minute in a preview), then the top. */
  private float progress() {
    if (state != DAWN) return 1;
    return Alarms.sunriseProgress(System.currentTimeMillis(), trigger,
        "preview".equals(mode) ? PREVIEW_MS : options.sunriseMs());
  }

  /** Where the picture is on the sun curve. */
  float level() {
    return "timer".equals(mode) ? TIMER_LEVEL : progress();
  }

  private void brightness() {
    WindowManager.LayoutParams p = getWindow().getAttributes();
    float level = state == MISSED ? .3f : "timer".equals(mode) ? 1f
        : dark() ? BoardSettings.nightBrightness(this) : SunCurve.brightness(level());
    level = Math.round(level * 500) / 500f; // finer than the backlight's own steps, and the window is not laid out afresh every tick
    if (p.screenBrightness != level) {
      p.screenBrightness = level;
      getWindow().setAttributes(p);
    }
  }

  /** Tells the room lights how far the sunrise is, as it moves; the top is held through ringing and snooze. */
  private void tellLamps() {
    if ("timer".equals(mode) || state == MISSED || state == DONE) return;
    if ("alarm".equals(mode) && options.sunriseMs() <= 0) return; // Sunrise is Off: no light is asked for
    float p = progress();
    if (p == lampAt || (p < 1 && Math.abs(p - lampAt) < LAMP_STEP)) return;
    lampAt = p;
    Context app = getApplicationContext();
    lamp(() -> lamps.sunrise(app, p));
  }

  /** The sunrise ended with nobody up (skipped, missed), or a preview closed: lamps that were told anything go back. */
  private void lampsBack() {
    if (lampAt < 0) return;
    lampAt = -1;
    restoreLamps(this);
  }

  void snooze() {
    if (!"alarm".equals(mode) || state != RINGING) return;
    silence();
    state = SNOOZED;
    AlarmScheduler.snooze(this, System.currentTimeMillis() + options.snoozeMs());
    show();
  }

  /**
   * Before the sound this skips today's occurrence: the lamps go back and the board returns as it
   * was. After it, it stops the alarm: the lamps stay on and the board lands on Subway, awake.
   * Both are recorded. A timer and a preview just close.
   */
  void dismiss() {
    if (state == DONE) return;
    handler.removeCallbacks(backFromPeek);
    peekEnds = 0;
    boolean wasMissed = state == MISSED, skipped = state == DAWN;
    silence();
    state = DONE;
    handler.removeCallbacks(tick);
    handler.removeCallbacks(finishAfterHappy);
    if ("timer".equals(mode)) {
      AlarmScheduler.setTimer(this, 0);
    } else if ("preview".equals(mode)) {
      lampsBack();
    } else if (!wasMissed) {
      if (skipped) {
        AlarmScheduler.dismissed(this, occurrence);
        lampsBack();
      } else {
        AlarmScheduler.stopped(this, occurrence);
      }
      startActivity(new Intent(this, MainActivity.class).putExtra("page", ScreenHost.SUBWAY).putExtra("wake", !skipped)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }
    finish();
  }

  /** Back in front after a peek. */
  private void front() {
    handler.removeCallbacks(backFromPeek);
    peekEnds = 0;
    if (state == DONE) return;
    startActivity(new Intent(this, RingActivity.class).putExtra("front", true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
  }

  @Override
  protected void onResume() {
    super.onResume();
    showing = true;
  }

  @Override
  protected void onPause() {
    showing = false;
    super.onPause();
  }

  @Override
  @SuppressWarnings("deprecation")
  public void onBackPressed() {
    if (!"preview".equals(mode) && (state == DAWN || state == RINGING || state == SNOOZED)) return;
    dismiss();
  }

  /** Holding a volume button snoozes a ringing alarm (SideButtons); a press still changes the volume. */
  @Override
  public boolean onKeyDown(int keyCode, KeyEvent e) {
    return sideButtons.onKeyDown(e, "alarm".equals(mode) && state == RINGING, this::snooze) || super.onKeyDown(keyCode, e);
  }

  @Override
  protected void onDestroy() {
    handler.removeCallbacks(tick);
    handler.removeCallbacks(finishAfterHappy);
    handler.removeCallbacks(backFromPeek);
    peekEnds = 0;
    silence();
    super.onDestroy();
  }

  String clock(long millis) {
    SimpleDateFormat f = new SimpleDateFormat(BoardSettings.bool(this, "hour24") ? "HH:mm" : "h:mm", Locale.US);
    f.setTimeZone(TimeZone.getTimeZone(Alarms.ZONE.getId()));
    return f.format(new Date(millis));
  }

  static String greetingAt(long millis) {
    return Alarms.greeting(java.time.Instant.ofEpochMilli(millis).atZone(Alarms.ZONE).getHour());
  }

  /** Sunrise, ringing, snooze and missed faces; holding the eyes traces a ring around them and stops the alarm. */
  final class RingView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.DITHER_FLAG);
    private final RectF full = new RectF(), eyesBox = new RectF();
    private final Path ring = new Path(), traced = new Path();
    private final PathMeasure measure = new PathMeasure();
    /** Each ink as last drawn: where it came from, where it is going, and since when. */
    private final int[] inkFrom = new int[HEIGHT.length], inkTo = new int[HEIGHT.length];
    private final long[] inkSince = new long[HEIGHT.length];
    /** downAt is the hold's start (-1 when not holding); pressAt any press's start, to tell a tap. */
    private long downAt = -1, pressAt, letGoAt;
    private float letGoFrom;
    private boolean stopping;

    RingView(Context c) {
      super(c);
      setFocusable(true);
    }

    void resetInteraction() {
      downAt = -1;
      stopping = false;
      letGoFrom = 0;
      pulseAt = 0;
    }

    void refresh() {
      String said;
      if (state == MISSED) {
        said = "Alarm missed · " + clock(occurrence) + ". Touch to close.";
      } else if (state == SNOOZED) {
        said = "Snoozed. " + snoozeLine() + (leaveBy == null ? "" : ". " + leaveBy) + ". Hold the eyes to stop the alarm.";
      } else if ("timer".equals(mode)) {
        said = "Timer done. Tap to stop.";
      } else if ("preview".equals(mode)) {
        said = "Sunrise preview. " + clock(System.currentTimeMillis()) + ". Tap to close.";
      } else if (state == DAWN) {
        said = clock(System.currentTimeMillis()) + ". Alarm " + clock(occurrence) + ". " + greeting()
            + ". Tap to see the board. Hold the eyes to skip today.";
      } else {
        said = clock(System.currentTimeMillis()) + ". Alarm " + clock(occurrence) + ". " + greeting()
            + ". Tap to snooze, hold the eyes to stop.";
      }
      setContentDescription(said);
      invalidate();
    }

    private String snoozeLine() {
      long left = AlarmScheduler.snoozeUntil(RingActivity.this) - System.currentTimeMillis();
      return "Rings again in " + Math.max(1, (left + 59_999) / 60_000) + " min";
    }

    private String greeting() {
      String hello = greetingAt(System.currentTimeMillis());
      return weather == null ? hello : hello + " · " + weather;
    }

    /**
     * The ink for something at this height (0 top, 1 bottom) in the middle of the screen: cream on
     * the dark sky, dark once the sun's light is behind it.
     */
    int inkAt(float y) {
      if (dark()) return SunCurve.mix(0xff000000, BoardSettings.nightColor(getContext()), .55f); // as the bedside clock
      return state == MISSED ? Look.FG : SunCurve.inkOn(SunCurve.at(level(), SUN_Y - y));
    }

    /** The ink as drawn: when the light reaches something, its ink turns over INK_MS (at once with Reduce motion). */
    private int ink(int which) {
      int want = inkAt(HEIGHT[which]);
      long now = android.os.SystemClock.uptimeMillis();
      if (want != inkTo[which]) {
        inkFrom[which] = inkTo[which] == 0 || reduced ? want : SunCurve.mix(inkFrom[which], inkTo[which], turned(which, now));
        inkTo[which] = want;
        inkSince[which] = now;
      }
      float turned = turned(which, now);
      if (turned < 1) postInvalidateOnAnimation();
      return SunCurve.mix(inkFrom[which], want, turned);
    }

    private float turned(int which, long now) {
      return Math.min(1, (now - inkSince[which]) / (float) INK_MS);
    }

    /** The eyes with a margin: the dawn eyes are 500 × 140 design px, centred on the 34 % line. */
    private RectF eyesBox() {
      float s = Math.min(getWidth() / 1280f, getHeight() / 800f), x = getWidth() / 2f, y = HEIGHT[EYES] * getHeight();
      eyesBox.set(x - 300 * s, y - 110 * s, x + 300 * s, y + 110 * s);
      return eyesBox;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (stopping) return true;
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          pressAt = e.getEventTime();
          downAt = state != MISSED && "alarm".equals(mode) && eyesBox().contains(e.getX(), e.getY()) ? pressAt : -1;
          invalidate();
          return true;
        case MotionEvent.ACTION_MOVE:
          if (downAt >= 0) holdTo(e.getEventTime());
          return true;
        case MotionEvent.ACTION_UP:
          if (state == MISSED) {
            dismiss();
            return true;
          }
          boolean held = downAt >= 0;
          if (held) holdTo(e.getEventTime());
          if (stopping) return true;
          if (held) letGo();
          if (!held || e.getEventTime() - pressAt < TAP_MS) tapped();
          return true;
        default:
          if (downAt >= 0) letGo();
          return true;
      }
    }

    private void tapped() {
      if (!"alarm".equals(mode)) dismiss(); // a timer stops, a preview closes
      else if (state == DAWN) peek();
      else snooze();
    }

    private void holdTo(long now) {
      hold = Math.min(1, (now - downAt) / (float) HOLD_MS);
      eyes();
      invalidate();
      if (hold >= 1) stop();
    }

    /** The eyes go happy and the sound stops at once; the board follows a beat later. */
    private void stop() {
      stopping = true;
      downAt = -1;
      handler.removeCallbacks(tick);
      silence();
      mascot.setHappy(true);
      handler.postDelayed(finishAfterHappy, HAPPY_MS);
    }

    /** Let go early: the ring and the eyes ease back. */
    private void letGo() {
      downAt = -1;
      letGoFrom = hold;
      letGoAt = android.os.SystemClock.uptimeMillis();
      invalidate();
    }

    /** Before the sound a tap shows the board for PEEK_MS; the sunrise, its lamps and the sound go on behind it. */
    private void peek() {
      pulseAt = System.currentTimeMillis();
      handler.removeCallbacks(backFromPeek);
      handler.postDelayed(backFromPeek, PEEK_MS);
      peekEnds = System.currentTimeMillis() + PEEK_MS;
      startActivity(new Intent(RingActivity.this, MainActivity.class).putExtra("peek", true)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    @Override
    protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), s = h / 800f;
      if (w <= 0 || h <= 0) return;
      full.set(0, 0, w, h);
      if (state == MISSED) {
        paint.setColor(0xff0a0c14);
        c.drawRect(0, 0, w, h, paint);
        center(c, "Alarm missed · " + clock(occurrence), w / 2, .5f * h, 64 * s, 700, Look.FG);
        center(c, "Touch to close", w / 2, .58f * h, 24 * s, 500, Look.MUTED);
        return;
      }
      float level = level();
      try {
        sun(c, w, h, level);
      } catch (RuntimeException unpainted) {
        paint.setShader(null);
        c.drawColor(SunCurve.color(level)); // the light itself still shows
      }
      boolean timer = "timer".equals(mode);
      mascot.setDawnInk(ink(EYES));
      if (state == SNOOZED) {
        center(c, snoozeLine(), w / 2, .64f * h, 54 * s, 700, ink(CLOCK));
        if (leaveBy != null) center(c, leaveBy, w / 2, .72f * h, 26 * s, 500, ink(LINE));
      } else {
        center(c, timer ? "Time’s up" : clock(System.currentTimeMillis()), w / 2, .64f * h, 140 * s, 700, ink(CLOCK));
        center(c, timer ? "Tap to stop" : "preview".equals(mode) ? "Sunrise preview"
            : "Alarm " + clock(occurrence) + " · " + greeting(), w / 2, .72f * h, 28 * s, 600, ink(LINE));
      }
      ring(c, s);
      if (!timer) hint(c, w, h, s);
    }

    /**
     * The sunrise: a sun below the bottom edge fading into the sky, both from the sun curve. From
     * the curve's top the two are one colour and the whole screen is plain warm light.
     */
    private void sun(Canvas c, float w, float h, float level) {
      if (dark()) {
        c.drawColor(0xff000000);
        return;
      }
      int[] glow = SunCurve.glow(level);
      if (glow[0] == glow[glow.length - 1]) {
        c.drawColor(glow[0]);
        return;
      }
      paint.setColor(0xff000000); // opaque: the last text drawn may have left the paint see-through
      paint.setShader(new RadialGradient(w / 2, SUN_Y * h, SunCurve.reach(level) * h, glow, null, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, paint);
      paint.setShader(null);
      Look.grain(c, full);
    }

    /** While held, a faint pill around the eyes that a bright line traces clockwise from the top. */
    private void ring(Canvas c, float s) {
      long now = android.os.SystemClock.uptimeMillis();
      if (downAt >= 0) holdTo(now);
      else if (hold > 0 && !stopping) {
        hold = Math.max(0, letGoFrom * (1 - (now - letGoAt) / (float) LET_GO_MS));
        eyes();
      }
      // A tap is not a hold: the ring starts tracing once the press outlasts a tap.
      float tap = TAP_MS / (float) HOLD_MS, shown = Math.max(0, (hold - tap) / (1 - tap));
      if (shown > 0) trace(c, s, shown);
      if (!stopping && (downAt >= 0 || hold > 0)) postInvalidateOnAnimation();
    }

    private void trace(Canvas c, float s, float shown) {
      RectF r = eyesBox();
      float d = r.height();
      int ink = ink(EYES) & 0xffffff;
      ring.rewind();
      ring.moveTo(r.centerX(), r.top);
      ring.arcTo(r.right - d, r.top, r.right, r.bottom, -90, 180, false);
      ring.arcTo(r.left, r.top, r.left + d, r.bottom, 90, 180, false);
      ring.close();
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setStrokeWidth(5 * s);
      paint.setColor(Math.round(shown * 0x30) << 24 | ink);
      c.drawPath(ring, paint);
      measure.setPath(ring, false);
      traced.rewind();
      measure.getSegment(0, shown * measure.getLength(), traced, true);
      paint.setColor(0xff000000 | ink);
      c.drawPath(traced, paint);
      paint.setStyle(Paint.Style.FILL);
    }

    /** How to stop, and "tap to snooze" once ringing; before the sound it pulses on a tap. */
    private void hint(Canvas c, float w, float h, float s) {
      long since = System.currentTimeMillis() - pulseAt;
      float pulse = state == DAWN && since < PULSE_MS ? (float) Math.sin(Math.PI * since / PULSE_MS) : 0;
      String text = "preview".equals(mode) ? "tap to close"
          : state == DAWN ? "sound at " + clock(trigger) + " · tap for the board · hold my eyes to skip"
          : state == SNOOZED ? "hold my eyes to stop the alarm" : "hold my eyes to stop · tap to snooze";
      int ink = (pulse > 0 ? 0xff000000 : 0xcc000000) | ink(HINT) & 0xffffff;
      float grow = reduced ? 1 : 1 + .12f * pulse; // Reduce motion: the hint only darkens
      int save = c.save();
      c.scale(grow, grow, w / 2, .9f * h);
      center(c, text, w / 2, .9f * h, 20 * s, 600, ink);
      c.restoreToCount(save);
      if (pulse > 0) postInvalidateOnAnimation();
    }

    private void center(Canvas c, String text, float x, float y, float size, int weight, int color) {
      Look.type(paint, getContext(), size, weight).setColor(color);
      paint.setTextAlign(Paint.Align.CENTER);
      c.drawText(text, x, y, paint);
      paint.setTextAlign(Paint.Align.LEFT);
    }
  }
}
