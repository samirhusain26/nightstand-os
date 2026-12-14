package os.nightstand.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;
import org.json.JSONObject;

/**
 * Home: his photo, the clock in the chosen face, the eyes, gear and status pill top-right, a row
 * of glass tiles (train, weather, music) and, under them at the right, the Night light pill. Each
 * tile can be turned off.
 */
final class HomeView extends View implements TopBar.Owner {
  /** What Home shows; nullable fields hide their part. */
  static final class HomeState {
    String time = "", date = "";
    String weatherPlace, weatherTemp, weatherLabel, weatherHiLo, weatherKind;
    String nextAlarm, timerLeft;
    String route = "1", trip = "", leaveIn, status = "", nextTrains = "";
    String nowTitle, nowArtist;
    Bitmap nowArt;
    boolean playing;
    /** Set by ScreenHost; null derives it from the timer and next alarm. */
    StatusPill pill;
    /** Evening or night: the small eyes look sleepy. */
    boolean sleepy;
    /** One line for a wet commute morning, such as "Rain around 8, take the umbrella". */
    String umbrella;
  }

  static final int MEDIA_PREVIOUS = 0, MEDIA_TOGGLE = 1, MEDIA_NEXT = 2;
  private final PhotoBackdrop backdrop;
  private final IntConsumer navigate;
  private IntConsumer media = action -> {};
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final GestureDetector gestures;
  private final Press press = new Press(this);
  private final TopBar bar;
  private final TextFade clock = new TextFade(this), leave = new TextFade(this);
  private final RectF subway = new RectF(), weather = new RectF(), music = new RectF(), addPhotos = new RectF(),
      dial = new RectF(), light = new RectF(), lightTouch = new RectF(), umbrella = new RectF();
  private final RectF[] controls = {new RectF(), new RectF(), new RectF()};
  private final Path clip = new Path();
  private HomeState state = new HomeState();
  private Bitmap shownArt;
  private float clockTextLeft;

  HomeView(Context context, IntConsumer navigate) {
    this(context, PhotoBackdrop.get(context), navigate);
  }

  HomeView(Context context, PhotoBackdrop backdrop, IntConsumer navigate) {
    super(context);
    this.navigate = navigate;
    this.backdrop = backdrop;
    bar = new TopBar(this, press, navigate);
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
  }

  RectF subwayTile() {
    return new RectF(subway);
  }

  /** A copy of the Night light pill's drawn rect. */
  RectF nightLightPill() {
    return new RectF(light);
  }

  /** A copy of the umbrella line's drawn rect; empty when there is no line. */
  RectF umbrellaPill() {
    return new RectF(umbrella);
  }

  void setMediaActions(IntConsumer actions) {
    media = actions;
  }

  void setReducedMotion(boolean reduced) {
    press.setReducedMotion(reduced);
    bar.setReducedMotion(reduced);
    clock.setReducedMotion(reduced);
    leave.setReducedMotion(reduced);
  }

  /** A copy of a media control's visual rect. */
  RectF mediaControl(int control) {
    return new RectF(controls[control]);
  }

  void update(HomeState s) {
    state = s;
    StringBuilder d = new StringBuilder("Home. ").append(s.time).append(", ").append(s.date).append('.');
    StatusPill pill = TopBar.pill(s);
    if (pill.kind != StatusPill.NONE) d.append(' ').append(pill.text).append('.');
    if (s.nextAlarm != null && pill.kind != StatusPill.ALARM) d.append(" Next alarm ").append(s.nextAlarm).append('.');
    if (s.timerLeft != null && pill.kind != StatusPill.TIMER) d.append(" Timer ").append(s.timerLeft).append(" left.");
    d.append(' ').append(s.trip).append(": ").append(TopBar.leaveText(s));
    if (!s.nextTrains.isEmpty()) d.append(", ").append(s.nextTrains);
    d.append('.');
    if (s.weatherTemp != null) d.append(" Weather ").append(s.weatherTemp).append(", ").append(s.weatherLabel).append('.');
    if (s.umbrella != null) d.append(' ').append(s.umbrella).append('.');
    if (s.nowTitle != null)
      d.append(s.playing ? " Playing " : " Paused: ").append(s.nowTitle)
          .append(s.nowArtist == null ? "" : " by " + s.nowArtist).append('.');
    // Each media read hands over a new art bitmap; keep the drawn one while its pixels match.
    if (s.nowArt != null && shownArt != null && s.nowArt != shownArt && s.nowArt.sameAs(shownArt)) s.nowArt = shownArt;
    boolean same = d.toString().contentEquals(getContentDescription() == null ? "" : getContentDescription())
        && s.nowArt == shownArt;
    shownArt = s.nowArt;
    if (same) return;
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
  }

  @Override
  protected void onDetachedFromWindow() {
    backdrop.detach(this);
    bar.detach();
    super.onDetachedFromWindow();
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) press.down(target(e.getX(), e.getY()));
    else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) press.up();
    return gestures.onTouchEvent(e) || super.onTouchEvent(e);
  }

  /** The bar and small controls before the tiles that contain them; each hit area at least 64 px. */
  private RectF target(float x, float y) {
    float min = Press.MIN * getHeight() / 800f;
    RectF top = bar.target(x, y, min);
    if (top != null) return top;
    if (lightTouch.contains(x, y)) return light;
    if (state.nowTitle != null && !music.isEmpty()) {
      int i = Press.pick(Arrays.asList(controls), x, y, min);
      if (i >= 0) return controls[i];
    }
    List<RectF> tiles = Arrays.asList(subway, weather, music, addPhotos, umbrella);
    int i = Press.pick(tiles, x, y, min);
    return i < 0 ? null : tiles.get(i);
  }

  /** Long press on the bare photo hides it. Presses on a tile belong to the tile. */
  private void hidePhoto(float x, float y) {
    if (target(x, y) != null) return;
    Runnable undo = backdrop.hideCurrent();
    if (undo != null) Snackbar.show(this, "Photo hidden", "Undo", undo);
  }

  private boolean tap(float x, float y) {
    RectF t = target(x, y);
    if (bar.tap(t)) return true;
    for (int i = 0; i < controls.length; i++)
      if (t == controls[i]) {
        media.accept(i);
        return true;
      }
    if (t == subway) navigate.accept(ScreenHost.SUBWAY);
    else if (t == weather) navigate.accept(ScreenHost.WEATHER);
    else if (t == music) navigate.accept(ScreenHost.MUSIC);
    else if (t == addPhotos) navigate.accept(ScreenHost.ADD_PHOTOS);
    else if (t == light) navigate.accept(ScreenHost.NIGHT_LIGHT);
    else if (t == umbrella) navigate.accept(ScreenHost.WEATHER);
    else return false;
    return true;
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = h / 800f;
    if (w <= 0 || h <= 0) return;
    if (ScreenHost.drawsBackdrop(this)) backdrop.drawSharp(c, getWidth(), getHeight());
    JSONObject settings = BoardSettings.get(getContext());
    float clockBottom = drawClock(c, s, settings.optString("clockFace", "bold"));
    bar.drawHome(c, w, s, backdrop, state);

    addPhotos.setEmpty();
    if (!backdrop.hasPhoto() && PhotoLibrary.get(getContext()).photos().isEmpty()) {
      Look.type(paint, getContext(), 22 * s, 600);
      float pw = 28 * s + 30 * s + 10 * s + paint.measureText("Add photos") + 28 * s;
      addPhotos.set(clockTextLeft, clockBottom + 24 * s, clockTextLeft + pw, clockBottom + 24 * s + 64 * s);
      int save = press.begin(c, addPhotos);
      Glass.draw(c, addPhotos, Glass.PILL, backdrop, false, s);
      Icons.draw(c, Icons.ADD, addPhotos.left + 24 * s, addPhotos.centerY() - 15 * s, 30 * s, Look.FG);
      text(c, "Add photos", addPhotos.left + 64 * s, addPhotos.centerY() + 8 * s, 22 * s, 600, Look.FG);
      press.end(c, addPhotos, addPhotos.height() / 2, save);
    }

    float pad = 28 * s, radius = Glass.RADIUS * s;
    layoutTiles(w, h, settings);
    // All glass first, so no tile's shadow falls on a neighbour's text.
    for (RectF r : new RectF[] {subway, weather, music}) {
      if (r.isEmpty()) continue;
      int save = press.begin(c, r);
      Glass.draw(c, r, radius, backdrop, false, s);
      c.restoreToCount(save);
    }
    if (!subway.isEmpty()) {
      int save = press.begin(c, subway);
      drawSubway(c, s, pad);
      press.end(c, subway, radius, save);
    }
    if (!weather.isEmpty()) {
      int save = press.begin(c, weather);
      drawWeather(c, s, pad);
      press.end(c, weather, radius, save);
    }
    for (RectF control : controls) control.setEmpty();
    if (!music.isEmpty()) {
      int save = press.begin(c, music);
      drawMusic(c, s, pad);
      press.end(c, music, radius, save);
    }
    drawLight(c, w, h, s);
    drawUmbrella(c, w, h, s);
  }

  /**
   * The umbrella line, only on a wet commute morning: a pill like the Night light's at the other
   * end of the bottom band, under the train tile. It stops short of the room the band keeps free
   * at the right, and a message over Home may cover it. A tap opens the weather sheet.
   */
  private void drawUmbrella(Canvas c, float w, float h, float s) {
    umbrella.setEmpty();
    if (state.umbrella == null) return;
    Look.type(paint, getContext(), 22 * s, 600);
    String line = Look.fit(paint, state.umbrella, w - Snackbar.HOME_CORNER * s - 56 * s - 96 * s);
    umbrella.set(56 * s, h - 96 * s, 56 * s + 96 * s + paint.measureText(line), h - 32 * s);
    int save = press.begin(c, umbrella);
    Glass.draw(c, umbrella, Glass.PILL, backdrop, false, s);
    Icons.draw(c, UmbrellaLine.ICON, umbrella.left + 24 * s, umbrella.centerY() - 15 * s, 30 * s, Look.ACCENT);
    text(c, line, umbrella.left + 64 * s, umbrella.centerY() + 8 * s, 22 * s, 600, Look.FG);
    press.end(c, umbrella, umbrella.height() / 2, save);
  }

  /**
   * The Night light pill: 64 px high in the bottom band, its right edge on the 56 px margin, 32 px
   * above the screen's bottom so the page dots stay clear. Its touch area runs on to the screen's
   * corner, so it is easy to hit in the dark during the night peek.
   */
  private void drawLight(Canvas c, float w, float h, float s) {
    String label = "Night light";
    Look.type(paint, getContext(), 22 * s, 600);
    float pw = 28 * s + 30 * s + 10 * s + paint.measureText(label) + 28 * s;
    light.set(w - 56 * s - pw, h - 96 * s, w - 56 * s, h - 32 * s);
    lightTouch.set(light.left - 24 * s, light.top - 10 * s, w, h);
    int save = press.begin(c, light);
    Glass.draw(c, light, Glass.PILL, backdrop, false, s);
    Icons.draw(c, Icons.NIGHTLIGHT, light.left + 24 * s, light.centerY() - 15 * s, 30 * s, Look.ACCENT);
    text(c, label, light.left + 64 * s, light.centerY() + 8 * s, 22 * s, 600, Look.FG);
    press.end(c, light, light.height() / 2, save);
  }

  /** The chosen face at 60 px from the left and 40 from the top; returns the bottom of its text. */
  private float drawClock(Canvas c, float s, String face) {
    float left = 60 * s, top = 40 * s;
    clock.set(state.time);
    if ("analog".equals(face)) {
      dial.set(left, top, left + 300 * s, top + 300 * s);
      Glass.draw(c, dial, Glass.PILL, backdrop, false, s);
      drawHands(c, dial, s);
      float x = dial.right + 40 * s;
      Look.type(paint, getContext(), 76 * s, 650).setColor(Look.FG);
      clock.draw(c, paint, x, dial.centerY() + 10 * s);
      text(c, state.date, x + 4 * s, dial.centerY() + 58 * s, 28 * s, 500, Look.MUTED);
      clockTextLeft = x;
      return dial.centerY() + 58 * s; // the Add photos pill goes under the date, beside the dial
    }
    dial.setEmpty();
    clockTextLeft = left;
    boolean light = "light".equals(face);
    Look.type(paint, getContext(), 184 * s, light ? 300 : 700).setColor(Look.FG);
    paint.setLetterSpacing(light ? -0.035f : -0.045f);
    float baseline = top + 136 * s;
    clock.draw(c, paint, left - 6 * s, baseline);
    text(c, state.date, left + 2 * s, baseline + 50 * s, 30 * s, 500, Look.FG);
    return baseline + 50 * s;
  }

  /** Twelve ticks, an amber hour hand and a white minute hand, read from the "h:mm" time. */
  private void drawHands(Canvas c, RectF r, float s) {
    int hour = 0, minute = 0;
    String[] parts = state.time.split(":");
    try {
      hour = Integer.parseInt(parts[0].trim()) % 12;
      minute = Integer.parseInt(parts[1].trim().substring(0, 2));
    } catch (RuntimeException notATime) { /* hands at twelve */ }
    float cx = r.centerX(), cy = r.centerY(), radius = r.width() / 2;
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setColor(Look.MUTED);
    for (int i = 0; i < 12; i++) {
      double a = Math.PI * 2 * i / 12;
      float in = radius - (i % 3 == 0 ? 34 : 26) * s, out = radius - 16 * s;
      paint.setStrokeWidth((i % 3 == 0 ? 5 : 3) * s);
      c.drawLine(cx + (float) Math.sin(a) * in, cy - (float) Math.cos(a) * in,
          cx + (float) Math.sin(a) * out, cy - (float) Math.cos(a) * out, paint);
    }
    hand(c, cx, cy, (hour + minute / 60f) * 30, radius * .5f, 12 * s, Look.ACCENT);
    hand(c, cx, cy, minute * 6, radius * .78f, 7 * s, Look.FG);
    paint.setStrokeWidth(0);
    paint.setColor(Look.FG);
    c.drawCircle(cx, cy, 9 * s, paint);
  }

  private void hand(Canvas c, float cx, float cy, float degrees, float length, float width, int color) {
    double a = Math.toRadians(degrees);
    paint.setColor(color);
    paint.setStrokeWidth(width);
    c.drawLine(cx, cy, cx + (float) Math.sin(a) * length, cy - (float) Math.cos(a) * length, paint);
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    layoutTiles(w, h, BoardSettings.get(getContext()));
  }

  /**
   * One row, 56 px side margins, 236 px tall, its bottom 116 px above the screen's: 20 px over the
   * Night light pill's band. Columns are 1.45 : 1 : 1.3 with 20 px gaps; with a tile off, the rest
   * share the row equally.
   */
  private void layoutTiles(float w, float h, JSONObject settings) {
    float s = h / 800f, bottom = h - 116 * s, top = bottom - 236 * s, gap = 20 * s;
    RectF[] tiles = {subway, weather, music};
    String[] keys = {"tileTrain", "tileWeather", "tileMusic"};
    float[] weights = {1.45f, 1, 1.3f};
    List<Integer> on = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      tiles[i].setEmpty();
      if (settings.optBoolean(keys[i], true)) on.add(i);
    }
    if (on.isEmpty()) return;
    float total = 0;
    for (int i : on) total += on.size() == 3 ? weights[i] : 1;
    float x = 56 * s, room = w - 112 * s - gap * (on.size() - 1);
    for (int i : on) {
      float tw = room * (on.size() == 3 ? weights[i] : 1) / total;
      tiles[i].set(x, top, x + tw, bottom);
      x += tw + gap;
    }
  }

  private void drawSubway(Canvas c, float s, float pad) {
    RectF r = subway;
    float x = r.left + pad;
    BoardView.drawRouteBullet(c, state.route, x + 17 * s, r.top + pad + 17 * s, 17 * s);
    fit(c, state.trip, x + 48 * s, r.top + pad + 25 * s, 22 * s, 600, Look.FG, r.right - pad - x - 48 * s);
    float base = r.top + .7f * r.height();
    if (state.leaveIn == null) {
      fit(c, state.status, x, r.top + .62f * r.height(), 38 * s, 600, Look.FG, r.width() - 2 * pad);
    } else if ("Now".equals(state.leaveIn)) {
      leave.set("Leave now");
      Look.type(paint, getContext(), 64 * s, 700).setColor(Look.FG);
      leave.draw(c, paint, x, base);
    } else {
      text(c, "Leave in", x, base, 24 * s, 500, Look.MUTED);
      float nx = x + paint.measureText("Leave in") + 14 * s;
      leave.set(state.leaveIn);
      Look.type(paint, getContext(), 100 * s, 700).setColor(Look.FG);
      leave.draw(c, paint, nx, base);
      float min = Math.min(nx + paint.measureText(state.leaveIn) + 10 * s, r.right - pad - 50 * s);
      text(c, "min", min, base, 30 * s, 600, Look.FG);
    }
    fit(c, state.nextTrains, x, r.bottom - pad, 20 * s, 500, Look.MUTED, r.width() - 2 * pad);
  }

  private void drawWeather(Canvas c, float s, float pad) {
    RectF r = weather;
    float x = r.left + pad;
    fit(c, state.weatherPlace == null ? "Weather" : state.weatherPlace, x, r.top + pad + 18 * s, 20 * s, 500,
        Look.MUTED, r.width() - 2 * pad);
    if (state.weatherTemp == null) {
      text(c, "—", x, r.top + .58f * r.height(), 64 * s, 700, Look.FG);
      return;
    }
    float base = r.top + .58f * r.height();
    text(c, state.weatherTemp, x, base, 92 * s, 700, Look.FG);
    float iconSize = 52 * s;
    Icons.draw(c, weatherIcon(state.weatherKind), Math.min(x + paint.measureText(state.weatherTemp) + 8 * s,
        r.right - pad - iconSize), base - 66 * s, iconSize, Look.FG);
    fit(c, state.weatherLabel, x, r.bottom - pad - (state.weatherHiLo == null ? 0 : 30 * s), 20 * s, 600,
        Look.FG, r.width() - 2 * pad);
    if (state.weatherHiLo != null) fit(c, state.weatherHiLo, x, r.bottom - pad, 18 * s, 500, Look.MUTED, r.width() - 2 * pad);
  }

  static String weatherIcon(String kind) {
    if (kind == null) return Icons.PARTLY_CLOUDY_DAY;
    switch (kind) {
      case "sun": return Icons.SUNNY;
      case "night": return Icons.CLEAR_NIGHT;
      case "rain": return Icons.RAINY;
      case "storm": return Icons.THUNDERSTORM;
      case "snow": return Icons.SNOWING;
      case "cloud": case "fog": return Icons.CLOUD;
      default: return Icons.PARTLY_CLOUDY_DAY;
    }
  }

  private void drawMusic(Canvas c, float s, float pad) {
    RectF r = music;
    if (state.nowTitle == null) {
      Icons.draw(c, Icons.MUSIC_NOTE, r.left + pad, r.top + pad, 34 * s, Look.FG);
      text(c, "Music", r.left + pad, r.top + .58f * r.height(), 30 * s, 700, Look.FG);
      fit(c, "Nothing playing", r.left + pad, r.bottom - pad, 20 * s, 500, Look.MUTED, r.width() - 2 * pad);
      return;
    }
    float art = Math.min(r.height() - 2 * pad - 40 * s, .4f * r.width());
    RectF box = new RectF(r.left + pad, r.top + pad, r.left + pad + art, r.top + pad + art);
    float x = box.right + 22 * s, width = r.right - pad - x, radius = 14 * s;
    if (state.nowArt != null) {
      clip.reset();
      clip.addRoundRect(box, radius, radius, Path.Direction.CW);
      c.save();
      c.clipPath(clip);
      paint.setFilterBitmap(true);
      c.drawBitmap(state.nowArt, null, box, paint);
      c.restore();
    } else {
      paint.setColor(0x26FFFFFF);
      c.drawRoundRect(box, radius, radius, paint);
      Icons.draw(c, Icons.MUSIC_NOTE, box.centerX() - art / 4, box.centerY() - art / 4, art / 2, Look.MUTED);
    }
    float y = box.top + 18 * s;
    text(c, state.playing ? "Playing" : "Paused", x, y, 16 * s, 500, Look.MUTED);
    fit(c, state.nowTitle, x, y + 34 * s, 24 * s, 700, Look.FG, width);
    if (state.nowArtist != null) fit(c, state.nowArtist, x, y + 60 * s, 18 * s, 500, Look.MUTED, width);
    // Three 64 px controls along the bottom; the glyphs are 34 px.
    float size = 64 * s, icon = 34 * s, cy = r.bottom - pad / 2 - size / 2;
    String[] icons = {Icons.SKIP_PREVIOUS, state.playing ? Icons.PAUSE : Icons.PLAY_ARROW, Icons.SKIP_NEXT};
    for (int i = 0; i < 3; i++) {
      float cx = r.left + pad + size / 2 + i * (size + 8 * s);
      controls[i].set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
      int save = press.begin(c, controls[i]);
      Icons.draw(c, icons[i], cx - icon / 2, cy - icon / 2, icon, Look.FG);
      press.end(c, controls[i], size / 2, save);
    }
  }

  private void text(Canvas c, String value, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    if (value != null) c.drawText(value, x, y, paint);
  }

  private void fit(Canvas c, String value, float x, float y, float size, int weight, int color, float width) {
    if (value == null || value.isEmpty() || width <= 0) return;
    Look.type(paint, getContext(), size, weight);
    text(c, Look.fit(paint, value, width), x, y, size, weight, color);
  }
}
