package os.nightstand.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONObject;

/**
 * The daily schedule on the board: the rules from Settings → Schedule, the override ("Night now"
 * or "Day off") kept in its own preferences so it outlives a restart, and the
 * scheduled wind-down started once per block. ScenePolicy decides; this only reads and stores.
 */
final class Schedule {
  static final String PREFS = "schedule"; // override, until, windDownStarted
  static final TimeZone ZONE = TimeZone.getTimeZone("America/New_York");

  private Schedule() {}

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
  }

  private static long now() {
    return WindDown.clock.getAsLong();
  }

  static ScenePolicy.Rules rules(JSONObject s) {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    r.dim = s.optBoolean("dim", r.dim);
    r.trigger = s.optString("nightTrigger", r.trigger);
    r.nightStart = s.optInt("nightStart", r.nightStart);
    r.nightEnd = s.optInt("nightEnd", r.nightEnd);
    r.weekend = s.optBoolean("weekendNight", r.weekend);
    r.weekendStart = s.optInt("weekendStart", r.weekendStart);
    r.weekendEnd = s.optInt("weekendEnd", r.weekendEnd);
    r.commute = s.optBoolean("commute", r.commute);
    r.commuteDays = s.optInt("commuteDays", r.commuteDays);
    r.commuteStart = s.optInt("commuteStart", r.commuteStart);
    r.commuteEnd = s.optInt("commuteEnd", r.commuteEnd);
    r.windDown = s.optBoolean("windDownAuto", r.windDown);
    r.windDownMin = s.optInt("windDownMin", r.windDownMin);
    return r;
  }

  /** The override that holds now, or "". */
  static String override(Context c) {
    return now() < prefs(c).getLong("until", 0) ? prefs(c).getString("override", "") : "";
  }

  static long until(Context c) {
    return override(c).isEmpty() ? 0 : prefs(c).getLong("until", 0);
  }

  /** The scene now, in New York. */
  static int scene(Context c, JSONObject settings, Float lux) {
    Calendar time = Calendar.getInstance(ZONE);
    time.setTimeInMillis(now());
    return ScenePolicy.decide(rules(settings), time.get(Calendar.HOUR_OF_DAY) * 60 + time.get(Calendar.MINUTE),
        ScenePolicy.weekday(time), lux, override(c), WindDown.night(c));
  }

  private static void hold(Context c, String override, long until) {
    prefs(c).edit().putString("override", override).putLong("until", until).commit();
  }

  static void nightNow(Context c) {
    hold(c, ScenePolicy.NIGHT_NOW, ScenePolicy.nightNowUntil(rules(BoardSettings.get(c)), now(), ZONE));
  }

  /** No Subway this morning: until midnight. */
  static void dayOff(Context c) {
    hold(c, ScenePolicy.DAY_OFF, ScenePolicy.midnightAfter(now(), ZONE));
  }

  /** Clears the override and the bedside clock after a wind-down; a running wind-down carries on. */
  static void backToSchedule(Context c) {
    prefs(c).edit().remove("override").remove("until").commit();
    WindDown.clearNight(c);
  }

  /** An alarm stopped by hand beats an override: Night now and Day off end (Subway is held by brightUntil). */
  static void awake(Context c) {
    prefs(c).edit().remove("override").remove("until").commit();
  }

  /** The wind-down block: true once per block, and then it is marked started. */
  static boolean windDownDue(Context c, int scene) {
    long now = now();
    long length = Math.max(1, BoardSettings.integer(c, "windDownMin")) * 60_000L;
    boolean running = WindDown.running(c);
    long last = prefs(c).getLong("windDownStarted", 0);
    boolean due = ScenePolicy.startWindDown(scene, running, last, now, length);
    // One started by hand in the block counts too: stopped with Night or Read, it stays stopped this evening.
    if (due || scene == ScenePolicy.WIND_DOWN && running && now - last >= 60_000)
      prefs(c).edit().putLong("windDownStarted", now).commit();
    return due;
  }

  /** For Settings: "Night until 6:00 AM", "Day off today", "Bedside clock until morning", or null. */
  static String describe(Context c) {
    String o = override(c);
    if (ScenePolicy.DAY_OFF.equals(o)) return "Day off today: no Subway this morning";
    if (ScenePolicy.NIGHT_NOW.equals(o)) return "Night until " + clock(c, until(c));
    if (WindDown.night(c)) return "Bedside clock until morning, after the wind-down";
    return null;
  }

  private static String clock(Context c, long t) {
    SimpleDateFormat f = new SimpleDateFormat(BoardSettings.bool(c, "hour24") ? "HH:mm" : "h:mm a", Locale.US);
    f.setTimeZone(ZONE);
    return f.format(new Date(t));
  }
}
