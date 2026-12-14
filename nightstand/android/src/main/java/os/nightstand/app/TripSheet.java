package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** The saved trips on a glass sheet, the one showing ticked; a tap on another makes it the trip. */
@SuppressLint("ViewConstructor")
final class TripSheet extends Sheet {
  static final float ROW = 76;
  private final List<String> names = new ArrayList<>();
  private final int active;
  private final IntConsumer pick;
  private final List<RectF> rows = new ArrayList<>();

  private TripSheet(Context c, JSONArray trips, JSONObject current, IntConsumer pick) {
    super(c, 30_000, () -> {});
    this.pick = pick;
    int found = -1;
    StringBuilder spoken = new StringBuilder("Trips");
    for (int i = 0; i < trips.length(); i++) {
      JSONObject trip = trips.optJSONObject(i);
      names.add(trip == null ? "" : trip.optString("name"));
      if (found < 0 && trip != null && same(trip, current)) found = i;
      rows.add(new RectF());
    }
    active = found;
    for (int i = 0; i < names.size(); i++) spoken.append(". ").append(names.get(i)).append(i == active ? ", chosen" : "");
    setContentDescription(spoken.toString());
  }

  static TripSheet show(View from, JSONArray trips, JSONObject current, IntConsumer pick) {
    TripSheet sheet = Sheet.show(from, new TripSheet(from.getContext(), trips, current, pick));
    sheet.requestFocus();
    return sheet;
  }

  /** The same place, line, direction and terminal: what the board shows, so it is the trip now. */
  static boolean same(JSONObject trip, JSONObject current) {
    for (String key : new String[] {"station", "route", "direction", "destinationId"})
      if (!trip.optString(key).equals(current.optString(key))) return false;
    return true;
  }

  /** Row i's bounds on screen, for tests. */
  RectF row(int i) {
    return rows.get(i);
  }

  @Override
  void place(RectF panel, float w, float h, float s) {
    float pw = Math.min(w - 96 * s, 620 * s), pad = 28 * s, title = 70 * s;
    int fit = (int) Math.max(1, (h - 96 * s - title - 2 * pad) / (ROW * s));
    int shown = Math.min(names.size(), fit); // shortcut: more trips than fit are left off; upgrade to scrolling if ever needed
    float ph = title + shown * ROW * s + 2 * pad;
    panel.set((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2);
    for (int i = 0; i < rows.size(); i++) {
      float top = panel.top + pad + title + i * ROW * s;
      if (i < shown) rows.get(i).set(panel.left + pad, top, panel.right - pad, top + ROW * s - 8 * s);
      else rows.get(i).setEmpty();
    }
  }

  @Override
  void drawContent(Canvas c, float s) {
    float pad = 28 * s;
    text(c, "Trips", panel.left + pad + 8 * s, panel.top + pad + 38 * s, 30 * s, 700, Look.FG);
    for (int i = 0; i < rows.size(); i++) {
      RectF r = rows.get(i);
      if (r.isEmpty()) continue;
      int save = press.begin(c, r);
      paint.setColor(i == active ? 0x33FFFFFF : 0x14FFFFFF);
      c.drawRoundRect(r, r.height() / 2, r.height() / 2, paint);
      float icon = 30 * s, room = r.width() - 48 * s - (i == active ? icon + 16 * s : 0);
      Look.type(paint, getContext(), 26 * s, i == active ? 700 : 600);
      text(c, Look.fit(paint, names.get(i), room), r.left + 24 * s, r.centerY() + 9 * s, 26 * s,
          i == active ? 700 : 600, i == active ? Look.FG : Look.MUTED);
      if (i == active) Icons.draw(c, CHECK, r.right - 24 * s - icon, r.centerY() - icon / 2, icon, Look.ACCENT);
      press.end(c, r, r.height() / 2, save);
    }
  }

  @Override
  RectF target(float x, float y) {
    for (RectF r : rows) if (!r.isEmpty() && r.contains(x, y)) return r;
    return null;
  }

  @Override
  void tap(float x, float y) {
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i).isEmpty() || !rows.get(i).contains(x, y)) continue;
      close();
      if (i != active) pick.accept(i);
      return;
    }
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
    if (e.getAction() == KeyEvent.ACTION_UP) close();
    return true;
  }

  /** Material Symbols Rounded "check", FILL 1, weight 300. */
  static final String CHECK =
      "M382-354.38 726.62-699q8.92-8.92 20.88-9.31 11.96-.38 21.27 9.31 9.31 9.31 9.31 21.38t-9.31 21.39L407.31-295.08"
          + "q-10.85 10.85-25.31 10.85-14.46 0-25.31-10.85L190.85-460.92q-8.93-8.93-8.81-21.2.11-12.26 9.42-21.57"
          + " 9.31-9.31 21.39-9.31 12.07 0 21.38 9.31L382-354.38Z";
}
