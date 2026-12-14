package os.nightstand.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import java.util.ArrayList;
import java.util.List;

/**
 * The light: the whole screen as one warm light on the sun curve. Dragging up makes it brighter
 * and whiter, down dimmer and redder. The words along the bottom start it somewhere: Night at the
 * saved dim level, never above NIGHT_MAX, off after ten minutes untouched; Read at the top, and
 * after 45 minutes untouched it sinks to dark over five and switches off. A tap anywhere else
 * closes it. While it shows it owns the window brightness (MainActivity leaves brightness alone
 * while isShowing()).
 */
@SuppressLint("ViewConstructor")
final class NightLightView extends View {
  /** Night never opens above this level of the sun curve: red-orange at about 7 % of the screen's level. */
  static final float NIGHT_MAX = .3f;
  static final long NIGHT_OFF_MS = 10 * 60_000L, READ_MS = 45 * 60_000L, SINK_MS = 5 * 60_000L;
  /** A word's level is reached over GLIDE_MS; a sinking light takes a step every TICK_MS. */
  static final long HINT_MS = 4000, GLIDE_MS = 700, TICK_MS = 250;
  static final String KEY = "nightLightLevel";
  /** The room lights are told again once the level has moved this far. */
  static final float LAMP_STEP = .005f;
  /** Material Symbols Rounded "lightbulb", FILL 1, weight 300. */
  static final String LIGHTBULB =
      "M480-96.92q-30.31 0-52.27-21-21.96-21-23.88-51.31h152.3q-1.92 30.31-23.88 51.31-21.96 21-52.27 21Zm-120-127.7q-12.77 0-21.38-8.61-8.62-8.62-8.62-21.39 0-12.77 8.62-21.38 8.61-8.62 21.38-8.62h240q12.77 0 21.38 8.62 8.62 8.61 8.62 21.38t-8.62 21.39q-8.61 8.61-21.38 8.61H360ZM336.15-340q-62.84-39.08-99.49-102.12Q200-505.15 200-580q0-116.92 81.54-198.46T480-860q116.92 0 198.46 81.54T760-580q0 74.85-36.66 137.88-36.65 63.04-99.49 102.12h-287.7Z";
  private static final String HINT = "Drag up for brighter, down for dimmer · Tap to close";

  /** The room lights' part of the light. Tests swap in lamps that only write down what they are told. */
  interface Lamps {
    /** True when a light is set up on this unit; asked once, when the screen opens. */
    boolean any(Context c);

    void lamp(Context c, float level);

    void restore(Context c);

    /** The wind-down's progress, 0 to 1; at 1 the lights picked for it go off. */
    default void windDown(Context c, float progress) {
      Lights.windDown(c, progress);
    }
  }

  static final Lamps ROOM_LIGHTS = new Lamps() {
    @Override public boolean any(Context c) {
      return Lights.any(c);
    }

    @Override public void lamp(Context c, float level) {
      Lights.lamp(c, level);
    }

    @Override public void restore(Context c) {
      Lights.restore(c);
    }
  };
  static volatile Lamps lamps = ROOM_LIGHTS;

  /** One word in the row: what it says and what a tap on it starts. */
  static final class Word {
    final String label;
    final Runnable start;
    final RectF box = new RectF();

    Word(String label, Runnable start) {
      this.label = label;
      this.start = start;
    }
  }

  private final SharedPreferences prefs;
  private final Runnable onClose, hideHint = this::invalidate;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final Press press = new Press(this);
  private final List<Word> words = new ArrayList<>();
  private final Word night = word("Night", () -> glideTo(nightLevel())), read = word("Read", () -> glideTo(1));
  private final boolean reduced, rooms;
  private final Lamps told = lamps;
  private final RectF roomsButton = new RectF();
  private Runnable onRooms;
  /** The level the room lights were last told; -1 before the first word. */
  private float toldLevel = -1;
  private Word on = night, pressed;
  private boolean pressedRooms;
  private float level, downX, downY, dragFrom, sinkFrom, glideFrom, glideEnd;
  /** sinkMs is above 0 while the light sinks. */
  private long openedAt, sinkAt, sinkMs, glideAt;
  private boolean closed, dragging, woke;
  /** True while the light follows a wind-down (WindDown): it ends dark, and the lamps are the wind-down's. */
  private boolean winding;
  private String windLine = "";
  /** The breathing light (Breathing): on while breathing, its pace, top and start on the looper's clock. */
  private boolean breathing, breathingIn;
  private int breathPace;
  private float breathTop;
  private long breathAt;
  private final Runnable idle = () -> {
    if (on == read) sink(SINK_MS);
    else close();
  };
  private final Runnable tick = new Runnable() {
    @Override public void run() {
      float left = 1 - (SystemClock.uptimeMillis() - sinkAt) / (float) sinkMs;
      if (left <= 0) {
        close();
        return;
      }
      show(sinkFrom * left);
      tell(level, false);
      postDelayed(this, TICK_MS);
    }
  };

  /** A wind-down: the light follows its level, and closes when it is over so the night clock shows. */
  private final Runnable follow = new Runnable() {
    @Override public void run() {
      if (!WindDown.running(getContext())) {
        close();
        return;
      }
      show(WindDown.level(getContext()));
      postDelayed(this, TICK_MS);
    }
  };

  /** One frame of the breathing light; after its session it sinks to dark, as Read does at its end. */
  private final Runnable breath = new Runnable() {
    @Override public void run() {
      long t = SystemClock.uptimeMillis() - breathAt;
      if (t >= Breathing.SESSION_MS) {
        sink(Breathing.SINK_MS);
        return;
      }
      show(Breathing.level(t, breathPace, breathTop));
      if (Breathing.breathingIn(t, breathPace) != breathingIn) {
        breathingIn = !breathingIn;
        describe();
      }
      postDelayed(this, Breathing.FRAME_MS);
    }
  };

  /** One frame of a glide, eased at both ends; on the looper's clock like the sink, so the light never jumps. */
  private final Runnable glide = new Runnable() {
    @Override public void run() {
      long left = glideAt + GLIDE_MS - SystemClock.uptimeMillis();
      float t = Math.min(1, 1 - left / (float) GLIDE_MS);
      show(glideFrom + (glideEnd - glideFrom) * t * t * (3 - 2 * t));
      if (left > 0) postDelayed(this, Math.min(16, left)); // the last frame lands on the end
    }
  };

  NightLightView(Context c, Runnable onClose) {
    super(c);
    this.onClose = onClose;
    prefs = c.getSharedPreferences(BoardSettings.PREFS, Context.MODE_PRIVATE);
    reduced = BoardSettings.bool(c, "reduceMotion")
        || Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
    press.setReducedMotion(reduced);
    level = nightLevel();
    winding = WindDown.running(c); // opened again during a wind-down: after a peek, an alarm or a restart
    if (winding) level = WindDown.level(c);
    rooms = told.any(c.getApplicationContext());
    describe();
    setFocusable(true);
  }

  /** Adds the light above everything in from's window, on Night. */
  static NightLightView show(View from, Runnable onClose) {
    NightLightView light = new NightLightView(from.getContext(), onClose);
    View content = from.getRootView().findViewById(android.R.id.content);
    if (content instanceof ViewGroup) ((ViewGroup) content).addView(light,
        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    return light;
  }

  private Word word(String label, Runnable start) {
    Word word = new Word(label, start);
    words.add(word);
    return word;
  }

  /**
   * Adds a word to the end of the row. A tap on it makes it the word that is on, stops a sink and
   * runs start, which may call glideTo and sink. An added word has no countdown of its own.
   */
  void addWord(String label, Runnable start) {
    Word word = word(label, start);
    if (winding && label.equals(WindDown.WORD)) {
      on = word;
      windDown();
    }
    invalidate();
  }

  /**
   * The "Wind down" word: starts a wind-down from where the light is, or follows the one that runs.
   * Night or Read stops it; a drag does nothing meanwhile; a tap on the bare light closes the screen
   * and the board shows Home dimly for a while before the wind-down light comes back.
   */
  void windDown() {
    Context c = getContext();
    if (!WindDown.running(c)) WindDown.start(c, level);
    winding = true;
    removeCallbacks(idle);
    still();
    java.text.SimpleDateFormat time = new java.text.SimpleDateFormat(
        BoardSettings.bool(c, "hour24") ? "HH:mm" : "h:mm", java.util.Locale.US);
    time.setTimeZone(java.util.TimeZone.getTimeZone("America/New_York"));
    windLine = "Dark at " + time.format(new java.util.Date(WindDown.endsAt(c)));
    describe();
    follow.run();
  }

  boolean windingDown() {
    return winding;
  }

  /**
   * The "Breathe" word (Settings → Night → Breathing light): the light glides to its top, then sinks
   * and swells at the set pace, out first, for Breathing.SESSION_MS. The lamps keep the top.
   */
  void breathe() {
    breathPace = Math.max(1, BoardSettings.integer(getContext(), "breathe"));
    breathTop = Breathing.top(level);
    glideTo(breathTop);
    breathing = true;
    breathingIn = false;
    long wait = reduced ? 0 : GLIDE_MS;
    breathAt = SystemClock.uptimeMillis() + wait;
    postDelayed(breath, wait);
    describe();
  }

  boolean breathing() {
    return breathing;
  }

  /** Where the light is on the sun curve: 0 deep red and dim, 1 warm white and full. */
  float level() {
    return level;
  }

  /** The word that is on. */
  String on() {
    return on.label;
  }

  /** A copy of a word's drawn box; empty when the row has no such word. */
  RectF word(String label) {
    place();
    for (Word word : words) if (word.label.equals(label)) return new RectF(word.box);
    return new RectF();
  }

  /** What a tap on the Rooms button opens; the button shows only on a unit with lights set up. */
  void setOnRooms(Runnable open) {
    onRooms = open;
  }

  /** A copy of the Rooms button's drawn box; empty on a unit with no lights set up. */
  RectF roomsButton() {
    place();
    return new RectF(roomsButton);
  }

  boolean isShowing() {
    return !closed && getParent() != null;
  }

  /** True while the light runs down to dark by itself. */
  boolean sinking() {
    return sinkMs > 0;
  }

  void close() {
    if (closed) return;
    closed = true;
    removeCallbacks(idle);
    still();
    removeCallbacks(hideHint);
    if (rooms && !winding) told.restore(getContext().getApplicationContext()); // a wind-down keeps the lamps
    if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
    onClose.run();
  }

  /** The saved Night level, an old night light's brightness included: never above the cap. */
  private float nightLevel() {
    return Math.max(0, Math.min(NIGHT_MAX, prefs.getFloat(KEY, NIGHT_MAX)));
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    openedAt = SystemClock.uptimeMillis();
    postDelayed(hideHint, HINT_MS);
    show(level);
    if (winding) return; // the lamps are the wind-down's; addWord picks it up
    tell(level, true);
    countdown();
  }

  @Override
  protected void onDetachedFromWindow() {
    super.onDetachedFromWindow();
    removeCallbacks(idle);
    still();
    removeCallbacks(hideHint);
  }

  /** Nothing moves the light by itself any more: no sink, no glide. */
  private void still() {
    removeCallbacks(breath);
    if (breathing) {
      breathing = false;
      describe();
    }
    removeCallbacks(follow);
    removeCallbacks(tick);
    sinkMs = 0;
    removeCallbacks(glide);
  }

  /** Eases the light to a level over GLIDE_MS; with Reduce motion it is there at once. */
  void glideTo(float to) {
    removeCallbacks(glide);
    if (reduced) {
      show(to);
      tell(level, true);
      return;
    }
    glideFrom = level;
    glideEnd = Math.max(0, Math.min(1, to));
    glideAt = SystemClock.uptimeMillis();
    postDelayed(glide, 16);
    tell(glideEnd, true); // the lamps get where the screen is going, once, and fade by themselves
  }

  /** Runs the light from where it is down to dark over ms, then switches it off. A touch brings it back. */
  void sink(long ms) {
    removeCallbacks(idle);
    still();
    sinkFrom = level;
    sinkAt = SystemClock.uptimeMillis();
    sinkMs = ms;
    postDelayed(tick, TICK_MS);
  }

  /** The level, the window's brightness with it, and a fresh frame. */
  private void show(float to) {
    level = Math.max(0, Math.min(1, to));
    if (getContext() instanceof Activity) {
      Window window = ((Activity) getContext()).getWindow();
      WindowManager.LayoutParams p = window.getAttributes();
      // Finer than the backlight's own steps, and the window is not laid out afresh for less.
      float brightness = Math.round(SunCurve.brightness(level) * 500) / 500f;
      if (p.screenBrightness != brightness) {
        p.screenBrightness = brightness;
        window.setAttributes(p);
      }
    }
    invalidate();
  }

  /** Tells the room lights the level: always when sure, otherwise once it has moved LAMP_STEP. */
  private void tell(float to, boolean sure) {
    if (!rooms || closed || winding || to == toldLevel || !sure && Math.abs(to - toldLevel) < LAMP_STEP) return;
    toldLevel = to;
    told.lamp(getContext().getApplicationContext(), to);
  }

  /**
   * Every touch and every word starts the wait again: Night switches off after ten minutes
   * untouched, Read starts to sink after 45. A word added later keeps its own time.
   */
  private void countdown() {
    removeCallbacks(idle);
    if (on == night || on == read) postDelayed(idle, on == night ? NIGHT_OFF_MS : READ_MS);
  }

  /** A tap on a word: it is the one that is on, a sink stops, and its countdown starts. */
  private void turnOn(Word word) {
    on = word;
    still();
    if (winding && !word.label.equals(WindDown.WORD)) { // Night or Read ends a wind-down; the lamps go back first
      winding = false;
      WindDown.cancel(getContext());
    }
    word.start.run();
    countdown();
    describe();
    invalidate();
  }

  private void describe() {
    if (breathing) {
      setContentDescription("Light, breathing. " + (breathingIn ? "Breathe in" : "Breathe out") + ". Tap Night or Read to stop.");
      return;
    }
    if (winding) {
      setContentDescription("Light, winding down. " + windLine + ". Tap Night or Read to stop.");
      return;
    }
    setContentDescription("Light, on " + on.label + ". Drag up for brighter, down for dimmer. Tap to close."
        + (rooms ? " Rooms button at the top right." : ""));
  }

  /** The row of words: centred, 44 px above the bottom edge, each a target 72 px high and 128 px or wider. */
  private void place() {
    float w = getWidth(), h = getHeight(), s = h / 800f, gap = 8 * s, total = -gap;
    Look.type(paint, getContext(), 28 * s, 600);
    for (Word word : words) {
      word.box.set(0, h - 116 * s, Math.max(128 * s, paint.measureText(word.label) + 64 * s), h - 44 * s);
      total += word.box.width() + gap;
    }
    float x = (w - total) / 2;
    for (Word word : words) {
      word.box.offsetTo(x, word.box.top);
      x = word.box.right + gap;
    }
    if (!rooms) return;
    // Top right on the 56 px margin: the lightbulb and "Rooms", a 72 px target.
    Look.type(paint, getContext(), 24 * s, 600);
    float right = w - 56 * s;
    roomsButton.set(right - 36 * s - 32 * s - 10 * s - paint.measureText("Rooms") - 24 * s, 40 * s, right, 112 * s);
  }

  /** The Rooms button's touch area runs to the corner, so a near miss in the dark still counts. */
  private boolean onRoomsButton(float x, float y) {
    return rooms && x >= roomsButton.left && y <= roomsButton.bottom;
  }

  private Word wordAt(float x, float y) {
    place();
    for (Word word : words) if (Press.hitRect(word.box, Press.MIN * getHeight() / 800f).contains(x, y)) return word;
    return null;
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = h / 800f;
    int color = SunCurve.color(level), ink = SunCurve.inkOn(color);
    c.drawColor(color);
    place();
    for (Word word : words) {
      int save = press.begin(c, word.box);
      if (word == on) {
        // The Music page's chip ring, in the ink.
        float in = 1.25f * s;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f * s);
        paint.setColor(ink);
        c.drawRoundRect(word.box.left + in, word.box.top + in, word.box.right - in, word.box.bottom - in,
            word.box.height() / 2, word.box.height() / 2, paint);
        paint.setStyle(Paint.Style.FILL);
      }
      center(c, word.label, word.box.centerX(), word.box.centerY() + 10 * s, 28 * s, 600, ink);
      press.end(c, word.box, word.box.height() / 2, save);
    }
    if (rooms) {
      int save = press.begin(c, roomsButton);
      Icons.draw(c, LIGHTBULB, roomsButton.left + 24 * s, roomsButton.centerY() - 16 * s, 32 * s, ink);
      Look.type(paint, getContext(), 24 * s, 600).setColor(ink);
      c.drawText("Rooms", roomsButton.left + 66 * s, roomsButton.centerY() + 9 * s, paint);
      press.end(c, roomsButton, roomsButton.height() / 2, save);
    }
    if (winding) center(c, windLine, w / 2, h - 148 * s, 20 * s, 500, ink);
    else if (breathing) center(c, breathingIn ? "Breathe in" : "Breathe out", w / 2, h - 148 * s, 20 * s, 500, ink);
    else if (SystemClock.uptimeMillis() - openedAt < HINT_MS) center(c, HINT, w / 2, h - 148 * s, 20 * s, 500, ink);
  }

  private void center(Canvas c, String text, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    paint.setTextAlign(Paint.Align.CENTER);
    c.drawText(text, x, y, paint);
    paint.setTextAlign(Paint.Align.LEFT);
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    float h = Math.max(1, getHeight()), slop = 24 * h / 800f;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        countdown();
        downX = e.getX();
        downY = e.getY();
        dragging = false;
        place();
        pressedRooms = onRoomsButton(downX, downY);
        pressed = pressedRooms ? null : wordAt(downX, downY);
        press.down(pressedRooms ? roomsButton : pressed == null ? null : pressed.box);
        woke = sinking() && pressed == null; // the Rooms button too: the first touch only brings the light back
        if (woke) { // someone is still up: the light comes back, and a touch on the bare light does nothing else
          float back = sinkFrom;
          still();
          glideTo(back);
        }
        return true;
      case MotionEvent.ACTION_MOVE:
        if (woke || winding && dragging) return true;
        if (!dragging) {
          if (Math.abs(e.getX() - downX) < slop && Math.abs(e.getY() - downY) < slop) return true;
          dragging = true; // past the slop the finger moves the light, wherever it started
          if (winding) return true; // a wind-down's light follows the clock: a drag only keeps it open
          still();
          dragFrom = level;
          press.down(null);
        }
        show(dragFrom + (downY - e.getY()) / h); // a full-height drag spans the whole range
        tell(level, false);
        return true;
      case MotionEvent.ACTION_UP:
        press.up();
        if (woke) return true;
        if (dragging) {
          tell(level, true); // where the drag came to rest
          if (on == night) prefs.edit().putFloat(KEY, Math.min(NIGHT_MAX, level)).apply();
        } else if (pressedRooms) {
          if (onRooms != null) onRooms.run();
        } else if (pressed != null) turnOn(pressed);
        else close();
        return true;
      default:
        return true;
    }
  }
}
