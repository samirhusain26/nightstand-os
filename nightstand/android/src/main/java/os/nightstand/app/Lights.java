package os.nightstand.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * What the screens tell the room lights, on {@link GoveeLights}. Every call returns at once, never throws, and does
 * nothing on a unit where no light is set up: no socket, no thread, no packet. Each routine touches only the lights
 * picked for it in Settings (all start empty), and before it first changes a light it asks how the light was, so
 * {@link #restore} can put it back.
 *
 * <p>Threads: the alarm calls {@link #sunrise} and {@link #restore} from its own background thread
 * ("sunrise-lamps"), one call at a time and in order, so a lamp can never hold up the ring; the rest is called on the
 * main thread. Everything here is guarded by the class lock, which is never held while waiting on the network.
 */
final class Lights {
  /** The routines a light can be picked for: the sunrise, the light screen's Night and Read, the wind-down, lights off. */
  static final String SUNRISE = "sunrise", LAMP = "lamp", WIND_DOWN = "windDown", OFF = "off";
  /** The light screen's glow below Read: a warm amber. */
  static final int NIGHT_GLOW = 0xFFB36B, WARM_KELVIN = 2700;
  /** The wind-down ends in a deep orange; a light that did not say its level starts the wind-down here. */
  static final int DUSK = 0xFF5A14, WIND_DOWN_FROM = 50;
  /** Lights off is checked this long after it is sent, and said once more if the light still says on. */
  static final long OFF_CHECK_MS = 2000;
  private static final String PREFS = "lights", ROOMS = "rooms", PICKED = "routine.";
  /** A light that did not answer before a routine changed it: put back means off. */
  private static final GoveeLights.State UNKNOWN = new GoveeLights.State(-1, -1, -1, -1);

  /** Where each light is in the routines running now. Belongs to one client: a new client (a test) starts fresh. */
  private static final class Run {
    final GoveeLights client;
    /** How each light was before a routine first changed it; UNKNOWN when it did not answer. */
    final Map<String, GoveeLights.State> was = new HashMap<>();
    final Set<String> asking = new HashSet<>(), leftAlone = new HashSet<>();
    /** What each light should show next: the routine and its level or progress. */
    final Map<String, String> routine = new HashMap<>();
    final Map<String, Float> value = new HashMap<>();
    /** What each light was last sent. */
    final Map<String, SunCurve.Lamp> sent = new HashMap<>();

    Run(GoveeLights client) {
      this.client = client;
    }
  }

  private static Run run;

  private Lights() {}

  /** True when at least one light is set up on this unit; the light screen shows its Rooms button only then. */
  static boolean any(Context c) {
    return !GoveeLights.of(c).saved().isEmpty();
  }

  /**
   * The sunrise's own progress, 0 to 1: about every half percent of the ramp (9 s on a 30-minute
   * sunrise), then 1 once at the ring, held through snooze. "Preview sunrise" runs 0 to 1 in a
   * minute. Nothing is sent when Sunrise is Off. A lamp joins at {@link SunCurve#LAMP_FROM} and follows
   * {@link SunCurve#lamp}.
   */
  static void sunrise(Context c, float progress) {
    boolean joins = SunCurve.lamp(progress).on;
    synchronized (Lights.class) {
      for (String id : picked(c, SUNRISE)) {
        if (joins || current(c).sent.containsKey(id)) aim(c, id, SUNRISE, progress);
      }
    }
  }

  /** The light screen's level, 0 (dim, Night) to 1 (bright, Read), as it changes. */
  static void lamp(Context c, float level) {
    synchronized (Lights.class) {
      for (String id : picked(c, LAMP)) aim(c, id, LAMP, level);
    }
  }

  /**
   * Wind-down progress, 0 to 1; at 1 the lights picked for it go off and stay off, and so do the lights picked for
   * "Lights off". A light already off when the wind-down starts is left alone.
   */
  static void windDown(Context c, float progress) {
    synchronized (Lights.class) {
      for (String id : picked(c, WIND_DOWN)) aim(c, id, WIND_DOWN, progress);
    }
    if (progress >= 1) allOff(c);
  }

  /** "Lights off": every light picked for it, said twice, and once more if it still says on two seconds later. */
  static void allOff(Context c) {
    List<String> ids;
    synchronized (Lights.class) {
      ids = picked(c, OFF);
      if (ids.isEmpty()) return;
      Run r = current(c);
      for (String id : ids) forget(r, id); // off now: a later restore leaves it off
    }
    off(c, ids);
  }

  /** Switches lights off, twice, and checks after OFF_CHECK_MS. Also "All off" on the Rooms panel. */
  static void off(Context c, List<String> ids) {
    GoveeLights client = GoveeLights.of(c);
    for (String id : ids) client.power(id, false, true);
    new Handler(Looper.getMainLooper()).postDelayed(() -> {
      for (String id : ids) client.status(id, now -> {
        if (now != null && now.isOn()) client.power(id, false, true);
      });
    }, OFF_CHECK_MS);
  }

  /**
   * Puts the lights back as they were before the current routine: a missed or skipped sunrise, the
   * light screen closed, a wind-down cancelled. A sunrise stopped by hand calls nothing: lamps stay on.
   * It also follows the end of "Preview sunrise" and a boot that finds the alarm missed, and may
   * come when the lamp never joined (progress stayed under .35): then nothing was changed and nothing is sent.
   */
  static void restore(Context c) {
    synchronized (Lights.class) {
      Run r = run;
      if (r == null || r.client != GoveeLights.of(c)) return;
      for (Map.Entry<String, SunCurve.Lamp> sent : r.sent.entrySet()) {
        GoveeLights.State was = r.was.get(sent.getKey());
        if (was == UNKNOWN) r.client.power(sent.getKey(), false, true);
        else if (was != null) r.client.restore(sent.getKey(), was);
      }
      run = new Run(r.client); // answers still on their way belong to the old run and are dropped
    }
  }

  /**
   * Blink, to tell lights apart in Settings: a flash of brightness and back, or off and on for a model that only
   * switches. answered gets false when the light did not answer (then nothing is sent), on the main thread.
   */
  static void blink(Context c, String id, Consumer<Boolean> answered) {
    GoveeLights client = GoveeLights.of(c);
    GoveeLights.Light light = client.light(id);
    boolean dims = light != null && GoveeModels.of(light.sku).dim;
    client.status(id, was -> {
      answered.accept(was != null);
      if (was == null) return;
      if (dims && was.isOn() && was.brightness > 0) {
        client.brightness(id, was.brightness > 40 ? 5 : 100, false);
        client.brightness(id, was.brightness, true);
      } else {
        client.power(id, !was.isOn(), false);
        client.power(id, was.isOn(), true);
      }
    });
  }

  // ---- what a light shows: pure

  /** The light screen: amber at the screen's level (Night is at most 30 %), warm white from the sun curve's top. */
  static SunCurve.Lamp nightLamp(float level) {
    float l = level >= 0 ? Math.min(1, level) : 0;
    int percent = Math.max(1, Math.round(l * 100));
    return l >= SunCurve.TOP ? new SunCurve.Lamp(true, percent, 0xFFAA55, WARM_KELVIN)
        : new SunCurve.Lamp(true, percent, NIGHT_GLOW, 0);
  }

  /** The wind-down from a light's own level: dimmer and deeper orange as it goes, off at 1. */
  static SunCurve.Lamp windDownLamp(int fromPercent, float progress) {
    float p = progress >= 0 ? progress : 0;
    if (p >= 1) return new SunCurve.Lamp(false, 0, DUSK, 0);
    int percent = Math.max(1, Math.round(fromPercent * (1 - p)));
    return new SunCurve.Lamp(true, percent, SunCurve.mix(0xFF000000 | NIGHT_GLOW, 0xFF000000 | DUSK, p) & 0xFFFFFF, 0);
  }

  // ---- the routines' moving parts (class lock held)

  private static Run current(Context c) {
    GoveeLights client = GoveeLights.of(c);
    if (run == null || run.client != client) run = new Run(client);
    return run;
  }

  /** Asks the light how it is the first time, then sends what the routine wants as soon as that is known. */
  private static void aim(Context c, String id, String routine, float value) {
    Run r = current(c);
    if (r.leftAlone.contains(id) && routine.equals(WIND_DOWN)) return;
    r.leftAlone.remove(id);
    r.routine.put(id, routine);
    r.value.put(id, value);
    if (r.was.containsKey(id)) {
      send(r, id);
      return;
    }
    if (!r.asking.add(id)) return;
    r.client.status(id, state -> { // the main thread; null = no answer in 1.5 s, sent to anyway
      synchronized (Lights.class) {
        if (run != r) return;
        r.asking.remove(id);
        r.was.put(id, state == null ? UNKNOWN : state);
        if (WIND_DOWN.equals(r.routine.get(id)) && state != null && !state.isOn()) {
          r.leftAlone.add(id); // nothing to wind down
          r.was.remove(id);
          return;
        }
        send(r, id);
      }
    });
  }

  private static void send(Run r, String id) {
    String routine = r.routine.get(id);
    float value = r.value.get(id);
    GoveeLights.State was = r.was.get(id);
    SunCurve.Lamp want = SUNRISE.equals(routine) ? SunCurve.lamp(value)
        : LAMP.equals(routine) ? nightLamp(value)
        : windDownLamp(was != null && was.isOn() && was.brightness > 0 ? was.brightness : WIND_DOWN_FROM, value);
    SunCurve.Lamp last = r.sent.get(id);
    GoveeLights client = r.client;
    if (!want.on) {
      if (last == null || last.on) client.power(id, false, true);
      if (WIND_DOWN.equals(routine)) forget(r, id); // dark at the end of a wind-down, and left dark
      else r.sent.put(id, want);
      return;
    }
    if (last != null && last.on && last.kelvin == want.kelvin && last.percent == want.percent
        && close(last.rgb, want.rgb)) return; // a step nobody would see: fewer packets
    GoveeLights.Light light = client.light(id);
    boolean white = want.kelvin > 0 && light != null && GoveeModels.of(light.sku).white;
    boolean top = want.kelvin > 0 && want.percent == 100; // a routine's last word: said twice
    if (white) {
      if (last == null || last.kelvin != want.kelvin) client.white(id, want.kelvin, top);
    } else if (last == null || last.kelvin != 0 || last.rgb != want.rgb) client.color(id, want.rgb, top);
    if (last == null || last.percent != want.percent) client.brightness(id, want.percent, top);
    if (last == null || !last.on) client.power(id, true, false);
    r.sent.put(id, want);
  }

  /** Every channel within 8 of 255. */
  private static boolean close(int a, int b) {
    for (int shift = 0; shift < 24; shift += 8) if (Math.abs((a >> shift & 255) - (b >> shift & 255)) >= 8) return false;
    return true;
  }

  /** The routine is done with this light: a later restore leaves it as it is. */
  private static void forget(Run r, String id) {
    r.sent.remove(id);
    r.was.remove(id);
    r.routine.remove(id);
    r.value.remove(id);
  }

  // ---- what is stored: rooms by name, and which lights each routine uses (any thread, never the network)

  private static SharedPreferences prefs(Context c) {
    return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
  }

  private static List<String> list(Context c, String key) {
    List<String> out = new ArrayList<>();
    try {
      JSONArray saved = new JSONArray(prefs(c).getString(key, "[]"));
      for (int i = 0; i < saved.length(); i++) if (!saved.optString(i).isEmpty()) out.add(saved.optString(i));
    } catch (JSONException unreadable) {
      // Reads as empty; the next change writes a good list.
    }
    return out;
  }

  private static void keep(Context c, String key, List<String> values) {
    prefs(c).edit().putString(key, new JSONArray(values).toString()).commit();
  }

  /** The rooms typed in Settings, in the order they were added. */
  static synchronized List<String> rooms(Context c) {
    return list(c, ROOMS);
  }

  /** False for a blank name or one already there (case aside). */
  static synchronized boolean addRoom(Context c, String name) {
    String room = name == null ? "" : name.trim();
    List<String> rooms = list(c, ROOMS);
    if (room.isEmpty()) return false;
    for (String r : rooms) if (r.toLowerCase(Locale.US).equals(room.toLowerCase(Locale.US))) return false;
    rooms.add(room);
    keep(c, ROOMS, rooms);
    return true;
  }

  /** Removes a room; its lights keep their names and have no room. */
  static synchronized void removeRoom(Context c, String name) {
    List<String> rooms = list(c, ROOMS);
    if (!rooms.remove(name)) return;
    keep(c, ROOMS, rooms);
    GoveeLights client = GoveeLights.of(c);
    for (GoveeLights.Light light : client.saved())
      if (light.room.equals(name)) client.remember(client.light(light.id).named(light.name, ""));
  }

  /** The remembered lights picked for a routine, in the order they were picked. */
  static synchronized List<String> picked(Context c, String routine) {
    List<String> out = new ArrayList<>();
    GoveeLights client = GoveeLights.of(c);
    for (String id : list(c, PICKED + routine)) if (client.light(id) != null) out.add(id);
    return out;
  }

  static synchronized void pick(Context c, String routine, String id, boolean on) {
    List<String> ids = list(c, PICKED + routine);
    ids.remove(id);
    if (on) ids.add(id);
    keep(c, PICKED + routine, ids);
  }
}
