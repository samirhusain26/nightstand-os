package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Weather detail: now, then the next 12 hours as columns (hour, icon, temperature). */
@SuppressLint("ViewConstructor")
final class WeatherSheet extends Sheet {
  static final long IDLE_MS = 30_000;
  private final String temperature, label, kind, place;
  private final List<ServiceClient.Hour> hours;
  private final SimpleDateFormat hour;
  private final RectF icon = new RectF();

  /** temperature like "54°" or null; label like "Rain possible"; kind as the board's weather kind. */
  WeatherSheet(Context c, String place, String temperature, String label, String kind,
      List<ServiceClient.Hour> hours, Runnable onClose) {
    super(c, IDLE_MS, onClose);
    this.place = place == null ? "" : place;
    this.temperature = temperature;
    this.label = label == null ? "" : label;
    this.kind = kind;
    this.hours = hours;
    hour = new SimpleDateFormat(BoardSettings.bool(c, "hour24") ? "HH:00" : "h a", Locale.US);
    hour.setTimeZone(TimeZone.getTimeZone("America/New_York"));
    StringBuilder d = new StringBuilder("Weather. Now ");
    if (temperature != null) d.append(temperature).append(", ");
    d.append(this.label).append('.');
    for (ServiceClient.Hour h : hours) {
      d.append(' ').append(hour.format(new Date(h.start * 1000L))).append(' ');
      if (h.temperature != null) d.append(h.temperature).append(' ');
      d.append(h.kind).append('.');
    }
    setContentDescription(d);
  }

  @Override
  void place(RectF panel, float w, float h, float s) {
    panel.set(48 * s, h - 48 * s - 340 * s, w - 48 * s, h - 48 * s);
  }

  @Override
  void drawContent(Canvas c, float s) {
    float pad = 36 * s, x = panel.left + pad, top = panel.top + pad;
    text(c, "Now", x, top + 20 * s, 21 * s, 500, Look.MUTED);
    if (!place.isEmpty()) {
      Look.type(paint, getContext(), 18 * s, 500);
      text(c, Look.fit(paint, place, 220 * s), x, panel.bottom - pad, 18 * s, 500, Look.FAINT);
    }
    text(c, temperature == null ? "—" : temperature, x, top + 130 * s, 96 * s, 700, Look.FG);
    icon.set(x, top + 158 * s, x + 56 * s, top + 214 * s);
    Icons.draw(c, HomeView.weatherIcon(kind), icon, Look.FG);
    Look.type(paint, getContext(), 22 * s, 500);
    text(c, Look.fit(paint, label, 220 * s), x, top + 236 * s, 22 * s, 500, Look.FG);

    float left = panel.left + 300 * s, right = panel.right - pad;
    if (hours.isEmpty()) {
      text(c, "The hourly forecast isn't available right now.", left, panel.centerY() + 8 * s, 24 * s, 500, Look.MUTED);
      return;
    }
    float column = (right - left) / 12;
    for (int i = 0; i < hours.size(); i++) {
      ServiceClient.Hour h = hours.get(i);
      float cx = left + column * (i + .5f);
      centered(c, hour.format(new Date(h.start * 1000L)), cx, top + 40 * s, 19 * s, 500, Look.MUTED);
      float size = Math.min(44 * s, column - 8 * s);
      icon.set(cx - size / 2, top + 90 * s, cx + size / 2, top + 90 * s + size);
      Icons.draw(c, HomeView.weatherIcon(h.kind), icon, Look.FG);
      centered(c, h.temperature == null ? "—" : h.temperature, cx, top + 200 * s, 28 * s, 600, Look.FG);
    }
  }

  @Override
  void tap(float x, float y) {
    // Nothing inside is tappable; a tap outside, a swipe down or the idle timer closes it.
  }
}
