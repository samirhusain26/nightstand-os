package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Rooms panel, opened from the light screen's Rooms button: a tab per room (lights with no room under "Other"),
 * the room's On and Off, brightness, warm to cool, six colours, a row per light with its own switch, and All off.
 * Each light is asked how it is when the panel opens and every REFRESH_MS while it is open, never more; a light that
 * does not answer says "Not reachable" in its row and nothing else pops up. A control the room's lights cannot follow
 * (a model the tables do not know: on and off only) is not drawn. It closes with the light screen.
 */
@SuppressLint("ViewConstructor")
final class RoomsPanel extends Sheet {
  static final long IDLE_MS = 2 * 60_000L, REFRESH_MS = 30_000L;
  /** A dragged bar sends at most this often; its resting place always. */
  static final long DRAG_SEND_MS = 200;
  /** Status is not trusted this long after a command: real lights go on reporting the old values for a while. */
  static final long TRUST_AFTER_MS = 10_000L;
  static final String OTHER = "Other";
  /** The six colours, 0xRRGGBB: red, orange, yellow, green, blue, purple. */
  static final int[] COLORS = {0xFF2A1F, 0xFF7A1A, 0xFFD23C, 0x3CD25A, 0x2D6BFF, 0x9B3CFF};
  static final String[] COLOR_NAMES = {"Red", "Orange", "Yellow", "Green", "Blue", "Purple"};
  private static final int WARM = 0xFFFFA54F, COOL = 0xFFDCE8FF;
  /** At most this many rows fit beside the controls; more are counted below the last. */
  private static final int ROWS = 6;

  private final GoveeLights client;
  private final List<String> tabs = new ArrayList<>();
  private final Map<String, RectF> tabBoxes = new LinkedHashMap<>(), rowBoxes = new LinkedHashMap<>();
  private final RectF on = new RectF(), off = new RectF(), allOff = new RectF(), done = new RectF();
  private final RectF brightness = new RectF(), warmth = new RectF();
  private final RectF[] colors = new RectF[COLORS.length];
  /** What each light last said, or null for no answer; missing while it has not answered yet. */
  private final Map<String, GoveeLights.State> states = new HashMap<>();
  private final Map<String, Long> commandAt = new HashMap<>();
  private final Map<String, Integer> levels = new HashMap<>(), warmths = new HashMap<>();
  private String room;
  /** The bar being dragged: brightness or warmth; null when none. */
  private RectF dragging;
  private long sentAt;
  private final Runnable refresh = new Runnable() {
    @Override public void run() {
      ask();
      postDelayed(this, REFRESH_MS);
    }
  };

  private RoomsPanel(Context c, Runnable onClose) {
    super(c, IDLE_MS, onClose);
    client = GoveeLights.of(c);
    for (int i = 0; i < colors.length; i++) colors[i] = new RectF();
    for (String r : Lights.rooms(c)) if (!lightsIn(r).isEmpty()) tabs.add(r);
    if (!lightsIn(OTHER).isEmpty()) tabs.add(OTHER);
    room = tabs.isEmpty() ? OTHER : tabs.get(0);
    describe();
  }

  /** Opens the panel over the light screen; it closes when the light screen does. */
  static RoomsPanel show(View light) {
    View.OnAttachStateChangeListener[] watch = {null};
    RoomsPanel panel = new RoomsPanel(light.getContext(), () -> light.removeOnAttachStateChangeListener(watch[0]));
    watch[0] = new View.OnAttachStateChangeListener() {
      @Override public void onViewAttachedToWindow(View v) {}

      @Override public void onViewDetachedFromWindow(View v) {
        panel.close();
      }
    };
    light.addOnAttachStateChangeListener(watch[0]);
    return Sheet.show(light, panel);
  }

  // ---- for tests and the screen reader

  List<String> tabs() {
    return new ArrayList<>(tabs);
  }

  String room() {
    return room;
  }

  RectF tab(String name) {
    return box(() -> tabBoxes.get(name));
  }

  RectF row(String id) {
    return box(() -> rowBoxes.get(id));
  }

  RectF on() {
    return box(() -> on);
  }

  RectF off() {
    return box(() -> off);
  }

  RectF allOff() {
    return box(() -> allOff);
  }

  RectF brightnessTrack() {
    return box(() -> brightness);
  }

  RectF warmthTrack() {
    return box(() -> warmth);
  }

  RectF color(int i) {
    return box(() -> colors[i]);
  }

  /** A copy of a box as drawn at the view's size now; empty when it is not drawn. */
  private RectF box(java.util.function.Supplier<RectF> which) {
    float w = getWidth(), h = getHeight();
    if (w > 0 && h > 0) layout(w, h, h / 800f);
    RectF r = which.get();
    return r == null ? new RectF() : new RectF(r);
  }

  /** The words in a light's row. */
  String said(String id) {
    if (!states.containsKey(id)) return "Checking…";
    GoveeLights.State s = states.get(id);
    if (s == null) return "Not reachable";
    if (!s.isOn()) return "Off";
    GoveeLights.Light light = client.light(id);
    boolean dims = light != null && GoveeModels.of(light.sku).dim;
    return dims && s.brightness > 0 ? "On · " + s.brightness + " %" : "On";
  }

  // ---- the lights

  private List<GoveeLights.Light> lightsIn(String name) {
    List<String> rooms = Lights.rooms(getContext());
    List<GoveeLights.Light> in = new ArrayList<>();
    for (GoveeLights.Light light : client.saved()) {
      boolean other = light.room.isEmpty() || !rooms.contains(light.room);
      if (OTHER.equals(name) ? other : light.room.equals(name)) in.add(light);
    }
    return in;
  }

  /** Asks every light how it is; a light a command went to lately keeps what the panel showed. */
  private void ask() {
    for (GoveeLights.Light light : client.saved()) {
      client.status(light.id, state -> {
        Long at = commandAt.get(light.id);
        if (state != null && at != null && SystemClock.uptimeMillis() - at < TRUST_AFTER_MS) return;
        states.put(light.id, state);
        describe();
        invalidate();
      });
    }
  }

  private void sent(String id, int on, int level, int color, int kelvin) {
    commandAt.put(id, SystemClock.uptimeMillis());
    GoveeLights.State was = states.get(id);
    if (was == null) was = new GoveeLights.State(-1, -1, -1, -1);
    states.put(id, new GoveeLights.State(on >= 0 ? on : was.on, level >= 0 ? level : was.brightness,
        color >= 0 ? color : was.color, kelvin >= 0 ? kelvin : was.kelvin));
  }

  private boolean isOn(String id) {
    GoveeLights.State s = states.get(id);
    return s != null && s.isOn();
  }

  private void power(String id, boolean on) {
    client.power(id, on, false);
    sent(id, on ? 1 : 0, -1, -1, -1);
  }

  private void roomPower(boolean on) {
    for (GoveeLights.Light light : lightsIn(room)) power(light.id, on);
  }

  private void level(int percent) {
    levels.put(room, percent);
    for (GoveeLights.Light light : lightsIn(room)) {
      if (!GoveeModels.of(light.sku).dim) continue;
      client.brightness(light.id, Math.max(1, percent), false);
      sent(light.id, -1, Math.max(1, percent), -1, -1);
      if (!isOn(light.id)) power(light.id, true);
    }
  }

  private void warmth(int t) {
    warmths.put(room, t);
    for (GoveeLights.Light light : lightsIn(room)) {
      GoveeModels.Can can = GoveeModels.of(light.sku);
      if (!can.white) continue;
      int kelvin = Math.round(can.warmest + (can.coolest - can.warmest) * t / 100f);
      client.white(light.id, kelvin, false);
      sent(light.id, -1, -1, 0, kelvin);
      if (!isOn(light.id)) power(light.id, true);
    }
  }

  private void paint(int rgb) {
    for (GoveeLights.Light light : lightsIn(room)) {
      if (!GoveeModels.of(light.sku).color) continue;
      client.color(light.id, rgb, false);
      sent(light.id, -1, -1, rgb, 0);
      if (!isOn(light.id)) power(light.id, true);
    }
  }

  private void everythingOff() {
    List<String> wereOn = new ArrayList<>(), all = new ArrayList<>();
    for (GoveeLights.Light light : client.saved()) {
      all.add(light.id);
      if (isOn(light.id)) wereOn.add(light.id);
      sent(light.id, 0, -1, -1, -1);
    }
    Lights.off(getContext(), all);
    invalidate();
    if (wereOn.isEmpty()) Snackbar.show(this, "Lights off");
    else Snackbar.show(this, "Lights off", "Undo", () -> {
      for (String id : wereOn) power(id, true);
      invalidate();
    });
  }

  private boolean any(String room, boolean dim, boolean white, boolean color) {
    for (GoveeLights.Light light : lightsIn(room)) {
      GoveeModels.Can can = GoveeModels.of(light.sku);
      if (dim && can.dim || white && can.white || color && can.color) return true;
    }
    return false;
  }

  /** The room's bar positions: what was set here, else the brightest light that answered. */
  private int levelOf(String room) {
    Integer set = levels.get(room);
    if (set != null) return set;
    int best = -1;
    for (GoveeLights.Light light : lightsIn(room)) {
      GoveeLights.State s = states.get(light.id);
      if (s != null && s.isOn()) best = Math.max(best, s.brightness);
    }
    return best >= 0 ? best : 50;
  }

  private int warmthOf(String room) {
    Integer set = warmths.get(room);
    return set != null ? set : 15;
  }

  private void describe() {
    StringBuilder d = new StringBuilder("Rooms. ").append(room).append('.');
    for (GoveeLights.Light light : lightsIn(room)) d.append(' ').append(LightSettings.name(light)).append(", ").append(said(light.id)).append('.');
    setContentDescription(d);
  }

  // ---- the screen

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    refresh.run();
  }

  @Override
  protected void onDetachedFromWindow() {
    super.onDetachedFromWindow();
    removeCallbacks(refresh);
  }

  @Override
  void place(RectF panel, float w, float h, float s) {
    panel.set(56 * s, 40 * s, w - 56 * s, h - 40 * s);
  }

  /** Every box, from the panel's size. */
  private void layout(float w, float h, float s) {
    place(panel, w, h, s);
    float left = panel.left + 40 * s, top = panel.top;
    done.set(panel.right - 40 * s - 136 * s, top + 24 * s, panel.right - 40 * s, top + 24 * s + 64 * s);
    allOff.set(done.left - 16 * s - 152 * s, done.top, done.left - 16 * s, done.bottom);
    float x = left;
    Look.type(paint, getContext(), 24 * s, 600);
    tabBoxes.clear();
    for (String t : tabs) {
      RectF box = new RectF(x, top + 112 * s, x + paint.measureText(t) + 56 * s, top + 184 * s);
      tabBoxes.put(t, box);
      x = box.right + 10 * s;
    }
    float colRight = left + 500 * s;
    off.set(colRight - 104 * s, top + 212 * s, colRight, top + 276 * s);
    on.set(off.left - 12 * s - 104 * s, off.top, off.left - 12 * s, off.bottom);
    if (any(room, true, false, false)) brightness.set(left, top + 324 * s, colRight, top + 388 * s);
    else brightness.setEmpty();
    if (any(room, false, true, false)) warmth.set(left, top + 436 * s, colRight, top + 500 * s);
    else warmth.setEmpty();
    float spacing = (colRight - left) / COLORS.length;
    for (int i = 0; i < COLORS.length; i++) {
      if (!any(room, false, false, true)) colors[i].setEmpty();
      else colors[i].set(left + spacing * i + (spacing - 64 * s) / 2, top + 532 * s, left + spacing * i + (spacing + 64 * s) / 2,
          top + 596 * s);
    }
    rowBoxes.clear();
    float rowLeft = left + 548 * s, rowRight = panel.right - 40 * s, y = top + 212 * s;
    List<GoveeLights.Light> lights = lightsIn(room);
    for (int i = 0; i < lights.size() && i < ROWS; i++, y += 80 * s)
      rowBoxes.put(lights.get(i).id, new RectF(rowLeft, y, rowRight, y + 72 * s));
  }

  @Override
  void drawContent(Canvas c, float s) {
    layout(getWidth(), getHeight(), s);
    float left = panel.left + 40 * s, top = panel.top;
    text(c, "Rooms", left, top + 70 * s, 34 * s, 700, Look.FG);
    pill(c, allOff, "All off", false, s);
    pill(c, done, "Done", false, s);
    if (tabs.isEmpty()) {
      text(c, "No lights yet. Add them in Settings, Lights.", left, top + 160 * s, 24 * s, 500, Look.MUTED);
      return;
    }
    for (Map.Entry<String, RectF> t : tabBoxes.entrySet()) {
      RectF box = t.getValue();
      boolean chosen = t.getKey().equals(room);
      int save = press.begin(c, box);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(chosen ? 0x38FFFFFF : 0x14FFFFFF);
      c.drawRoundRect(box, box.height() / 2, box.height() / 2, paint);
      centered(c, t.getKey(), box.centerX(), box.centerY() + 8.5f * s, 24 * s, chosen ? 700 : 500, chosen ? Look.FG : Look.MUTED);
      press.end(c, box, box.height() / 2, save);
    }
    text(c, room, left, on.centerY() + 10 * s, 28 * s, 700, Look.FG);
    pill(c, on, "On", false, s);
    pill(c, off, "Off", false, s);
    boolean controls = false;
    if (!brightness.isEmpty()) {
      controls = true;
      int v = levelOf(room);
      text(c, "Brightness", left, brightness.top - 8 * s, 20 * s, 500, Look.MUTED);
      Look.type(paint, getContext(), 20 * s, 600);
      paint.setTextAlign(Paint.Align.RIGHT);
      c.drawText(v + " %", brightness.right, brightness.top - 8 * s, paint);
      paint.setTextAlign(Paint.Align.LEFT);
      bar(c, brightness, v, Look.ACCENT, s);
    }
    if (!warmth.isEmpty()) {
      controls = true;
      text(c, "Warm", left, warmth.top - 8 * s, 20 * s, 500, Look.MUTED);
      Look.type(paint, getContext(), 20 * s, 500).setColor(Look.MUTED);
      paint.setTextAlign(Paint.Align.RIGHT);
      c.drawText("Cool", warmth.right, warmth.top - 8 * s, paint);
      paint.setTextAlign(Paint.Align.LEFT);
      bar(c, warmth, warmthOf(room), 0, s);
    }
    if (!colors[0].isEmpty()) {
      controls = true;
      for (int i = 0; i < COLORS.length; i++) {
        RectF dot = colors[i];
        int save = press.begin(c, dot);
        paint.setColor(0xFF000000 | COLORS[i]);
        c.drawCircle(dot.centerX(), dot.centerY(), 26 * s, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * s);
        paint.setColor(0x59FFFFFF);
        c.drawCircle(dot.centerX(), dot.centerY(), 26 * s, paint);
        paint.setStyle(Paint.Style.FILL);
        press.end(c, dot, dot.height() / 2, save);
      }
    }
    if (!controls)
      text(c, "These lights switch on and off only.", left, top + 330 * s, 22 * s, 500, Look.MUTED);

    List<GoveeLights.Light> lights = lightsIn(room);
    for (GoveeLights.Light light : lights) {
      RectF box = rowBoxes.get(light.id);
      if (box == null) continue;
      int save = press.begin(c, box);
      paint.setColor(0x14FFFFFF);
      c.drawRoundRect(box, 20 * s, 20 * s, paint);
      Look.type(paint, getContext(), 24 * s, 600);
      float textWidth = box.width() - 24 * s - Toggle.W * s - 36 * s;
      text(c, Look.fit(paint, LightSettings.name(light), textWidth), box.left + 24 * s, box.top + 32 * s, 24 * s, 600, Look.FG);
      String said = said(light.id);
      text(c, said, box.left + 24 * s, box.top + 58 * s, 19 * s, 500, "Not reachable".equals(said) ? Look.FAINT : Look.MUTED);
      RectF knob = new RectF(box.right - 20 * s - Toggle.W * s, box.centerY() - Toggle.H * s / 2, box.right - 20 * s,
          box.centerY() + Toggle.H * s / 2);
      Toggle.draw(c, knob, isOn(light.id) ? 1 : 0, s);
      press.end(c, box, 20 * s, save);
    }
    if (lights.size() > ROWS) {
      RectF last = rowBoxes.get(lights.get(ROWS - 1).id);
      text(c, "and " + (lights.size() - ROWS) + " more: give them a room of their own in Settings", last.left,
          last.bottom + 28 * s, 19 * s, 500, Look.FAINT);
    }
  }

  private void pill(Canvas c, RectF box, String label, boolean primary, float s) {
    int save = press.begin(c, box);
    RectF shape = new RectF(box.left, box.centerY() - 28 * s, box.right, box.centerY() + 28 * s);
    Buttons.draw(c, shape, label, primary, s);
    press.end(c, shape, shape.height() / 2, save);
  }

  /** A bar like Settings' slider; the warm-to-cool one is filled with its own gradient and has no accent part. */
  private void bar(Canvas c, RectF box, int value, int fill, float s) {
    float knob = 17 * s, l = box.left + knob, r = box.right - knob, cy = box.centerY(), t = 5 * s;
    float x = l + (r - l) * value / 100f;
    if (fill == 0) {
      paint.setColor(0xFFFFFFFF); // the shader takes the paint's alpha
      paint.setShader(new LinearGradient(l, 0, r, 0, WARM, COOL, Shader.TileMode.CLAMP));
      c.drawRoundRect(l, cy - t, r, cy + t, t, t, paint);
      paint.setShader(null);
    } else {
      paint.setColor(0x40FFFFFF);
      c.drawRoundRect(l, cy - t, r, cy + t, t, t, paint);
      paint.setColor(fill);
      c.drawRoundRect(l, cy - t, x, cy + t, t, t, paint);
    }
    paint.setColor(0xFFFFFFFF);
    paint.setShadowLayer(6 * s, 0, 2 * s, 0x4D000000);
    c.drawCircle(x, cy, knob, paint);
    paint.clearShadowLayer();
  }

  @Override
  RectF target(float x, float y) {
    float s = getHeight() / 800f;
    List<RectF> all = new ArrayList<>(tabBoxes.values());
    all.addAll(rowBoxes.values());
    all.add(on);
    all.add(off);
    all.add(allOff);
    all.add(done);
    for (RectF dot : colors) all.add(dot);
    for (RectF r : all) if (!r.isEmpty() && Press.hitRect(r, Press.MIN * s).contains(x, y)) return r;
    return null;
  }

  @Override
  void tap(float x, float y) {
    RectF hit = target(x, y);
    if (hit == null) return;
    if (hit == done) {
      close();
      return;
    }
    if (hit == allOff) everythingOff();
    else if (hit == on) roomPower(true);
    else if (hit == off) roomPower(false);
    for (int i = 0; i < colors.length; i++) if (hit == colors[i]) paint(COLORS[i]);
    for (Map.Entry<String, RectF> t : tabBoxes.entrySet()) if (hit == t.getValue()) room = t.getKey();
    for (Map.Entry<String, RectF> r : rowBoxes.entrySet()) if (hit == r.getValue()) power(r.getKey(), !isOn(r.getKey()));
    describe();
    invalidate();
  }

  /** The two bars take a drag; everything else is a tap, handled by Sheet. */
  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    float s = getHeight() / 800f, x = e.getX(), y = e.getY();
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      layout(getWidth(), getHeight(), s);
      dragging = !brightness.isEmpty() && brightness.contains(x, y) ? brightness
          : !warmth.isEmpty() && warmth.contains(x, y) ? warmth : null;
      if (dragging == null) return super.onTouchEvent(e);
      sentAt = 0;
    }
    if (dragging == null) return super.onTouchEvent(e);
    float knob = 17 * s;
    int value = Slider.valueAt(x, dragging.left + knob, dragging.right - knob);
    boolean up = e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL;
    long now = SystemClock.uptimeMillis();
    if (dragging == brightness) levels.put(room, value);
    else warmths.put(room, value);
    if (up || sentAt == 0 || now - sentAt >= DRAG_SEND_MS) {
      sentAt = Math.max(1, now);
      if (dragging == brightness) level(value);
      else warmth(value);
    }
    if (up) dragging = null;
    describe();
    invalidate();
    return true;
  }
}
