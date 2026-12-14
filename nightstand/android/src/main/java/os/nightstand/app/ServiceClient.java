package os.nightstand.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** Helpers shared with the embedded board service: bounded reads, the hourly forecast, a rejected selection. */
final class ServiceClient {
  /** One column of the weather sheet: an hour's start (epoch s), icon kind, and temperature or null. */
  static final class Hour {
    final long start;
    final String kind, temperature;

    Hour(long start, String kind, String temperature) {
      this.start = start;
      this.kind = kind;
      this.temperature = temperature;
    }
  }

  /** The board weather's next 12 periods; empty for an older service or a malformed list. */
  static java.util.List<Hour> hourly(JSONObject weather) {
    return hourly(weather, false);
  }

  /** The board weather's next 12 periods converted to °C when {@code toCelsius}, else °F. */
  static java.util.List<Hour> hourly(JSONObject weather, boolean toCelsius) {
    java.util.List<Hour> hours = new java.util.ArrayList<>();
    JSONArray list = weather == null ? null : weather.optJSONArray("hourly");
    for (int i = 0; list != null && i < list.length() && hours.size() < 12; i++) {
      JSONObject h = list.optJSONObject(i);
      long start = h == null ? 0 : h.optLong("start");
      String kind = h == null ? "" : h.optString("kind");
      if (start <= 0 || kind.isEmpty()) continue;
      Object degrees = h.opt("temperature");
      String unit = h.optString("temperatureUnit");
      String temperature = null;
      if (degrees instanceof Number && ("F".equals(unit) || "C".equals(unit))) {
        double value = ((Number) degrees).doubleValue();
        if (toCelsius && "F".equals(unit)) value = (value - 32) * 5 / 9;
        else if (!toCelsius && "C".equals(unit)) value = value * 9 / 5 + 32;
        temperature = Math.round(value) + "°";
      }
      hours.add(new Hour(start, kind, temperature));
    }
    return hours;
  }

  static final class UnknownSelection extends IOException {
    UnknownSelection() {
      super("The selected stop or route is no longer available.");
    }
  }

  static String read(InputStream input) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    byte[] chunk = new byte[8192];
    int count;
    while ((count = input.read(chunk)) != -1) {
      if (bytes.size() + count > 2_000_000) throw new IOException("Response too large");
      bytes.write(chunk, 0, count);
    }
    return bytes.toString("UTF-8");
  }
}
