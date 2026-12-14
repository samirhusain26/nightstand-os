package nyc.subway.board;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The board's settings: one JSON string "settings" in SharedPreferences "subway-board". Every key
 * and its default lives in {@link #defaults()}; saved values override them, unknown old keys
 * (such as "server") are ignored by every reader. Settings writes; everyone else reads.
 */
final class BoardSettings {
  static final String PREFS = "subway-board", KEY = "settings";
  /** Window brightness for Night's Low / Lower / Lowest. */
  static final float[] NIGHT_LEVELS = {.06f, .02f, .004f};
  private static String cachedRaw;
  private static JSONObject cached;

  private BoardSettings() {}

  static JSONObject defaults() {
    try {
      return new JSONObject()
          // Trip
          .put("station", "116").put("route", "1").put("routes", new JSONArray().put("1"))
          .put("direction", "S").put("walk", 10).put("buffer", 0)
          .put("map", "auto") // auto | light | dark
          // Alarms: options for every alarm
          .put("alarmTone", AlarmTone.CHIME).put("alarmVolume", 100) // 0..100
          .put("alarmRamp", true).put("alarmSnooze", 9)
          .put("alarmSunrise", 30) // minutes, 0 = off
          .put("alarmStopAfter", 10) // minutes, 0 = never
          // Gentle wake: birdsong for the five minutes before an alarm
          .put("alarmWake", true)
          // Home screen
          .put("clockFace", "bold") // bold | light | analog
          .put("hour24", false).put("celsius", false)
          .put("tileTrain", true).put("tileWeather", true).put("tileMusic", true)
          .put("reduceMotion", false)
          // Photos
          .put("photoEveryMin", 5).put("showPhotos", true)
          // Eyes
          .put("smallEyes", true).put("fullEyes", true).put("eyesBop", true)
          .put("eyesColor", "midnight") // midnight | amber | sage | plum
          // Eye moods
          .put("eyesMoods", true)
          // Night
          .put("dim", true) // bedside clock on
          .put("nightTrigger", "either") // schedule | dark | either
          .put("nightStart", 22 * 60).put("nightEnd", 6 * 60) // minutes after midnight
          .put("nightColor", "red") // red | amber | white
          .put("nightLevel", 1) // 0 Low, 1 Lower, 2 Lowest; see NIGHT_LEVELS
          // Wind-down
          .put("windDownMin", 30) // 15 | 30 | 45 | 60
          // Evening extras: bedtime reminder, warmer screen, breathing light (breaths a minute, 0 = off)
          .put("bedtime", false).put("bedtimeAt", 21 * 60 + 30)
          .put("eveningWarm", false).put("eveningWarmFrom", 21 * 60)
          .put("breathe", 0)
          // Schedule: Subway on weekday mornings, later Friday and Saturday nights, the wind-down block (off)
          .put("commute", true).put("commuteDays", 31) // bit 0 = Monday
          .put("commuteStart", 6 * 60 + 30).put("commuteEnd", 9 * 60 + 30)
          .put("weekendNight", true).put("weekendStart", 23 * 60).put("weekendEnd", 7 * 60 + 30)
          .put("windDownAuto", false)
          // Sound: departure chime
          .put("chime", false).put("chimeRepeat", false)
          .put("days", 31) // bit 0 = Monday
          .put("start", 420).put("end", 540)
          // Device
          .put("brightnessAuto", true).put("brightness", 80) // manual daytime level 0..100
          // Side buttons: the sleep sound a hold on the night clock starts, the last one played (Rain until then)
          .put("sleepSound", SleepSounds.RAIN)
          // About
          .put("welcomeDone", false);
    } catch (JSONException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** Defaults merged with what is saved; a fresh copy the caller may change. */
  static JSONObject read(Context c) {
    try {
      return new JSONObject(get(c).toString());
    } catch (JSONException impossible) {
      return defaults();
    }
  }

  /** Defaults merged with what is saved, cached until the saved string changes. Don't modify it. */
  static synchronized JSONObject get(Context c) {
    String raw = prefs(c).getString(KEY, "{}");
    if (cached != null && raw.equals(cachedRaw)) return cached;
    cached = merge(defaults(), raw);
    cachedRaw = raw;
    return cached;
  }

  static boolean bool(Context c, String key) {
    return get(c).optBoolean(key);
  }

  static int integer(Context c, String key) {
    return get(c).optInt(key);
  }

  static String string(Context c, String key) {
    return get(c).optString(key);
  }

  /** Saves one value at once; false if it could not be written. */
  static boolean put(Context c, String key, Object value) {
    try {
      return putAll(c, new JSONObject().put(key, value));
    } catch (JSONException invalid) {
      return false;
    }
  }

  /** Saves several values in one write (Save trip). */
  static synchronized boolean putAll(Context c, JSONObject values) {
    JSONObject saved = merge(new JSONObject(), prefs(c).getString(KEY, "{}"));
    saved.remove("server"); // the home-server source is gone; an old address is dropped on the next write
    for (Iterator<String> keys = values.keys(); keys.hasNext(); ) {
      String key = keys.next();
      try {
        saved.put(key, values.get(key));
      } catch (JSONException impossible) {
        return false;
      }
    }
    return prefs(c).edit().putString(KEY, saved.toString()).commit();
  }

  /** Night clock colour from "nightColor". */
  static int nightColor(Context c) {
    switch (string(c, "nightColor")) {
      case "amber": return Look.ACCENT;
      case "white": return 0x99FFFFFF;
      default: return Look.NIGHT;
    }
  }

  /** Eyes colour from "eyesColor". */
  static int eyesColor(Context c) {
    switch (string(c, "eyesColor")) {
      case "amber": return 0xFFC98F22;
      case "sage": return 0xFF3F6B5A;
      case "plum": return 0xFF7A4F8F;
      default: return Look.MIDNIGHT;
    }
  }

  /** Window brightness for the bedside clock. */
  static float nightBrightness(Context c) {
    return NIGHT_LEVELS[Math.max(0, Math.min(2, integer(c, "nightLevel")))];
  }

  private static JSONObject merge(JSONObject into, String raw) {
    try {
      JSONObject saved = new JSONObject(raw);
      for (Iterator<String> keys = saved.keys(); keys.hasNext(); ) {
        String key = keys.next();
        into.put(key, saved.get(key));
      }
    } catch (JSONException corrupt) { /* Defaults recover unreadable old data. */ }
    return into;
  }

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
  }
}
