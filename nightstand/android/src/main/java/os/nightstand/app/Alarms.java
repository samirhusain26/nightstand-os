package os.nightstand.app;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Alarm times in New York wall time. Pure Java so the policy suite runs on the host. */
final class Alarms {
  static final ZoneId ZONE = ZoneId.of("America/New_York");
  /** The snooze and the sunrise unless changed in Settings. */
  static final long SNOOZE_MS = 9 * 60_000L, DAWN_MS = 30 * 60_000L;
  /** After an alarm is stopped by hand the person is up: Subway stays in front and no sunrise starts for this long. */
  static final long AWAKE_MS = 10 * 60_000L;
  /** How many handled occurrences the record keeps; older ones can't arm again anyway. */
  static final int HANDLED_KEPT = 16;

  /** Settings for every alarm, read from the board's settings; see AlarmScheduler.options. */
  static final class Options {
    final int tone, volume, snoozeMin, sunriseMin, stopMin; // volume 0–100; stopMin 0 = never
    final boolean ramp;

    Options(int tone, int volume, boolean ramp, int snoozeMin, int sunriseMin, int stopMin) {
      this.tone = tone >= 0 && tone <= 2 ? tone : 0;
      this.volume = Math.max(0, Math.min(100, volume));
      this.ramp = ramp;
      this.snoozeMin = oneOf(snoozeMin, new int[] {5, 9, 10, 15}, 9);
      this.sunriseMin = oneOf(sunriseMin, new int[] {0, 5, 15, 30}, 30);
      this.stopMin = oneOf(stopMin, new int[] {5, 10, 20, 0}, 10);
    }

    /** Unless changed: chime, full volume, building, 9 min snooze, 30 min sunrise, stop after 10. */
    static Options defaults() {
      return new Options(0, 100, true, 9, 30, 10);
    }

    long snoozeMs() { return snoozeMin * 60_000L; }
    long sunriseMs() { return sunriseMin * 60_000L; }
    long stopMs() { return stopMin * 60_000L; }

    private static int oneOf(int value, int[] allowed, int fallback) {
      for (int a : allowed) if (a == value) return value;
      return fallback;
    }
  }

  static final class Alarm {
    final int id, hour, minute, days; // days: bit0 = Mon .. bit6 = Sun; 0 = once
    final boolean enabled;

    Alarm(int id, int hour, int minute, int days, boolean enabled) {
      this.id = id;
      this.hour = hour;
      this.minute = minute;
      this.days = days;
      this.enabled = enabled;
    }
  }

  private Alarms() {}

  /** The earliest ring strictly after {@code nowMillis}, or null when nothing is armed. */
  static Long nextTrigger(List<Alarm> alarms, long nowMillis) {
    return nextTrigger(alarms, nowMillis, "");
  }

  /** As above, skipping occurrences already in the handled record (dismissed, skipped or stopped). */
  static Long nextTrigger(List<Alarm> alarms, long nowMillis, String handled) {
    Long best = null;
    for (Alarm a : alarms) {
      Long t = next(a, nowMillis);
      while (t != null && isHandled(handled, t)) t = next(a, t);
      if (t != null && (best == null || t < best)) best = t;
    }
    return best;
  }

  /** The record: occurrence times (epoch ms) joined by commas, newest last. */
  static boolean isHandled(String handled, long trigger) {
    if (handled == null || handled.isEmpty()) return false;
    for (String t : handled.split(",")) if (t.equals(Long.toString(trigger))) return true;
    return false;
  }

  /** The record with trigger added, keeping the newest HANDLED_KEPT. */
  static String withHandled(String handled, long trigger) {
    if (isHandled(handled, trigger)) return handled;
    List<String> kept = new ArrayList<>();
    if (handled != null && !handled.isEmpty()) for (String t : handled.split(",")) kept.add(t);
    kept.add(Long.toString(trigger));
    while (kept.size() > HANDLED_KEPT) kept.remove(0);
    return String.join(",", kept);
  }

  /**
   * The occurrence a fresh start should report as missed: the one last armed, once due and never
   * handled. 0 when there is none. Only call at a start (boot, update), not while it rings.
   */
  static long missedAtStart(long armed, long nowMillis, String handled) {
    return armed > 0 && armed <= nowMillis && !isHandled(handled, armed) ? armed : 0;
  }

  /**
   * When the sunrise for a ring at trigger begins: sunriseMs of real time before it, so a clock
   * change in between alters nothing. Not while the person is up (before awakeUntil), and never
   * after the ring itself.
   */
  static long sunriseStart(long trigger, long sunriseMs, long awakeUntil) {
    return Math.min(trigger, Math.max(trigger - sunriseMs, awakeUntil));
  }

  /** How far through its sunrise a ring at trigger is, 0 to 1; 1 when there is no sunrise. */
  static float sunriseProgress(long nowMillis, long trigger, long sunriseMs) {
    if (sunriseMs <= 0) return 1;
    return Math.max(0, Math.min(1, 1 - (trigger - nowMillis) / (float) sunriseMs));
  }

  /** "Good morning" 4:00–11:59, "Good afternoon" to 17:59, "Good evening" otherwise. */
  static String greeting(int hour) {
    return hour >= 4 && hour < 12 ? "Good morning" : hour >= 12 && hour < 18 ? "Good afternoon" : "Good evening";
  }

  /**
   * ZonedDateTime.of moves a time in the spring gap forward by the gap and picks the earlier
   * offset in the autumn overlap, so a missing minute still rings and a doubled one rings once.
   */
  private static Long next(Alarm a, long nowMillis) {
    if (!a.enabled) return null;
    LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(ZONE).toLocalDate();
    for (int i = 0; i <= 8; i++) {
      LocalDate day = today.plusDays(i);
      if (a.days != 0 && (a.days & (1 << (day.getDayOfWeek().getValue() - 1))) == 0) continue;
      long t = ZonedDateTime.of(day, LocalTime.of(a.hour, a.minute), ZONE).toInstant().toEpochMilli();
      if (t > nowMillis) return t;
    }
    return null;
  }

  /** The alarm that rings at {@code triggerMillis}, or null. */
  static Alarm dueAt(List<Alarm> alarms, long triggerMillis) {
    for (Alarm a : alarms) {
      Long t = next(a, triggerMillis - 1);
      if (t != null && t == triggerMillis) return a;
    }
    return null;
  }

  static String toJson(List<Alarm> alarms) {
    StringBuilder s = new StringBuilder("[");
    for (Alarm a : alarms) {
      if (s.length() > 1) s.append(',');
      s.append("{\"id\":").append(a.id).append(",\"hour\":").append(a.hour).append(",\"minute\":")
          .append(a.minute).append(",\"days\":").append(a.days).append(",\"enabled\":").append(a.enabled)
          .append('}');
    }
    return s.append(']').toString();
  }

  /** Reads what toJson wrote. A bad entry is skipped; bad input gives an empty list. */
  static List<Alarm> fromJson(String json) {
    List<Alarm> out = parse(json);
    return out == null ? new ArrayList<>() : out;
  }

  /** The alarms in json, or null when it can't be read. null and "[]" give an empty list; a bad entry is skipped. */
  static List<Alarm> parse(String json) {
    List<Alarm> out = new ArrayList<>();
    if (json == null) return out;
    try {
      int[] at = {0};
      ws(json, at);
      expect(json, at, '[');
      ws(json, at);
      if (json.charAt(at[0]) == ']') return out;
      while (true) {
        ws(json, at);
        Object value = value(json, at);
        if (value instanceof Map) {
          Alarm a = alarm((Map<?, ?>) value);
          if (a != null) out.add(a);
        }
        ws(json, at);
        if (json.charAt(at[0]) == ']') return out;
        expect(json, at, ',');
      }
    } catch (RuntimeException malformed) {
      return null;
    }
  }

  private static Alarm alarm(Map<?, ?> m) {
    if (!(m.get("id") instanceof Double && m.get("hour") instanceof Double && m.get("minute") instanceof Double))
      return null;
    int hour = ((Double) m.get("hour")).intValue(), minute = ((Double) m.get("minute")).intValue();
    int days = m.get("days") instanceof Double ? ((Double) m.get("days")).intValue() : 0;
    if (hour < 0 || hour > 23 || minute < 0 || minute > 59 || days < 0 || days > 127) return null;
    return new Alarm(((Double) m.get("id")).intValue(), hour, minute, days, !Boolean.FALSE.equals(m.get("enabled")));
  }

  // Minimal JSON for flat objects: strings, numbers, booleans and null.
  private static Object value(String s, int[] at) {
    char c = s.charAt(at[0]);
    if (c == '{') {
      Map<String, Object> m = new HashMap<>();
      at[0]++;
      ws(s, at);
      if (s.charAt(at[0]) == '}') {
        at[0]++;
        return m;
      }
      while (true) {
        ws(s, at);
        String key = string(s, at);
        ws(s, at);
        expect(s, at, ':');
        ws(s, at);
        m.put(key, value(s, at));
        ws(s, at);
        if (s.charAt(at[0]) == '}') {
          at[0]++;
          return m;
        }
        expect(s, at, ',');
      }
    }
    if (c == '"') return string(s, at);
    for (String word : new String[] {"true", "false", "null"})
      if (s.startsWith(word, at[0])) {
        at[0] += word.length();
        return "null".equals(word) ? null : Boolean.valueOf(word);
      }
    int start = at[0];
    while (at[0] < s.length() && "+-0123456789.eE".indexOf(s.charAt(at[0])) >= 0) at[0]++;
    return Double.valueOf(s.substring(start, at[0]));
  }

  private static String string(String s, int[] at) {
    expect(s, at, '"');
    StringBuilder out = new StringBuilder();
    while (true) {
      char c = s.charAt(at[0]++);
      if (c == '"') return out.toString();
      if (c != '\\') {
        out.append(c);
        continue;
      }
      char e = s.charAt(at[0]++);
      if (e == 'u') {
        out.append((char) Integer.parseInt(s.substring(at[0], at[0] + 4), 16));
        at[0] += 4;
      } else out.append(e == 'n' ? '\n' : e == 't' ? '\t' : e == 'r' ? '\r' : e == 'b' ? '\b' : e == 'f' ? '\f' : e);
    }
  }

  private static void ws(String s, int[] at) {
    while (at[0] < s.length() && Character.isWhitespace(s.charAt(at[0]))) at[0]++;
  }

  private static void expect(String s, int[] at, char c) {
    if (s.charAt(at[0]) != c) throw new IllegalArgumentException("expected " + c);
    at[0]++;
  }
}
