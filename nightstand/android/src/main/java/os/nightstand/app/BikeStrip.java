package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;

/** The two nearest Citi Bike docks, on the Commute page's glass shelf under the map. */
final class BikeStrip extends View {
  private static final int RULE = 0x24FFFFFF;
  static final float NAME_SIZE = 20, COUNT_SIZE = 26, LABEL_SIZE = 15;
  private static final int WALK_METERS_PER_MIN = 80;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private JSONArray docks = new JSONArray();

  BikeStrip(Context context) {
    super(context);
    describe();
  }

  void update(JSONArray bikes) {
    docks = bikes == null ? new JSONArray() : bikes;
    describe();
    invalidate();
  }

  /**
   * A readout, not a button: the strip takes its own touches and does nothing with them, so a tap
   * here never reaches the page's "explain departure" target underneath. A sideways drag is still
   * taken over by the page host.
   */
  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    return true;
  }

  private void describe() {
    StringBuilder s = new StringBuilder("Citi Bike: ");
    if (docks.length() == 0) s.append("—");
    for (int i = 0; i < Math.min(2, docks.length()); i++) {
      JSONObject d = docks.optJSONObject(i);
      if (d == null) continue;
      if (i > 0) s.append(". ");
      s.append(d.optString("name")).append(", ").append(counts(d)).append(", ").append(walk(d));
    }
    setContentDescription(s);
  }

  static String counts(JSONObject d) {
    return count(d.optInt("bikes"), "bike", "bikes") + " · "
        + count(d.optInt("ebikes"), "e-bike", "e-bikes") + " · "
        + count(d.optInt("docks"), "dock", "docks");
  }

  private static String count(int n, String one, String many) {
    return n + " " + (n == 1 ? one : many);
  }

  static int walkMinutes(JSONObject d) {
    return Math.max(1, Math.round(d.optInt("meters") / (float) WALK_METERS_PER_MIN));
  }

  private static String walk(JSONObject d) {
    return walkMinutes(d) + " min walk";
  }

  static String line1(Paint p, String name, int minutes, float width) {
    String suffix = " · " + minutes + " min";
    float suffixW = p.measureText(suffix);
    if (width <= suffixW) return Look.fit(p, suffix.trim(), width);
    return Look.fit(p, name, width - suffixW) + suffix;
  }

  /** Where the dock columns start, after the icon and the CITI BIKE label; px at unit = height / 130. */
  float columnsLeft(float unit) {
    Look.caps(paint, getContext(), 15 * unit);
    return 40 * unit + 34 * unit + 20 * unit + paint.measureText("CITI BIKE") + 40 * unit;
  }

  @Override
  protected void onDraw(Canvas c) {
    float h = getHeight(), unit = h / 130f, pad = 40 * unit, mid = h / 2;
    int icon = Math.round(34 * unit);
    Icons.draw(c, Icons.PEDAL_BIKE, pad, mid - icon / 2f, icon, Look.ACCENT);
    Look.caps(paint, getContext(), 15 * unit).setColor(Look.MUTED);
    c.drawText("CITI BIKE", pad + icon + 20 * unit, mid + 5.5f * unit, paint);
    float x = columnsLeft(unit);
    if (docks.length() == 0) {
      text(c, "—", x, mid + 8 * unit, 22 * unit, 500, Look.MUTED);
      return;
    }
    float gap = 40 * unit, avail = (getWidth() - x - pad - gap) / 2;
    for (int i = 0; i < Math.min(2, docks.length()); i++) {
      JSONObject d = docks.optJSONObject(i);
      if (d == null) continue;
      float left = x + i * (avail + gap);
      if (i > 0) {
        paint.setColor(RULE);
        c.drawRect(left - gap / 2, mid - 34 * unit, left - gap / 2 + Math.max(1, unit), mid + 34 * unit, paint);
      }
      Look.type(paint, getContext(), NAME_SIZE * unit, 600).setColor(Look.FG);
      c.drawText(line1(paint, d.optString("name"), walkMinutes(d), avail), left, mid - 8 * unit, paint);
      float cx = left, base = mid + 28 * unit;
      int bikes = d.optInt("bikes"), ebikes = d.optInt("ebikes"), free = d.optInt("docks");
      cx = count(c, bikes, bikes == 1 ? "bike" : "bikes", cx, base, unit, Look.FG);
      cx = count(c, ebikes, ebikes == 1 ? "e-bike" : "e-bikes", cx, base, unit, ebikes > 0 ? Look.ACCENT : Look.FAINT);
      count(c, free, free == 1 ? "dock" : "docks", cx, base, unit, Look.FG);
    }
  }

  /** A bold number and its small label; returns where the next one starts. */
  private float count(Canvas c, int n, String label, float x, float base, float unit, int color) {
    Look.type(paint, getContext(), COUNT_SIZE * unit, 700).setColor(color);
    c.drawText(Integer.toString(n), x, base, paint);
    x += paint.measureText(Integer.toString(n)) + 6 * unit;
    Look.type(paint, getContext(), LABEL_SIZE * unit, 500).setColor(Look.MUTED);
    c.drawText(label, x, base, paint);
    return x + paint.measureText(label) + 20 * unit;
  }

  private void text(Canvas c, String s, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    c.drawText(s, x, y, paint);
  }
}
