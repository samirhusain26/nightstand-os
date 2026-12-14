package os.nightstand.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import java.util.TimeZone;
import java.util.function.LongSupplier;

/**
 * The wind-down, started from the light screen: the sun curve run down to dark over the length in
 * Settings (Sunset), the sound faded to silence over the last third (it owns the sleep timer), the
 * room lights told as it goes, then the bedside clock until morning. Its times are saved, so a
 * board that starts again picks it up where it is. An alarm stopped by hand ends it; an alarm's
 * screen only pauses the lamps. Main thread only.
 */
final class WindDown {
  static final String WORD = "Wind down", PREFS = "wind-down";
  /** Wall-clock millis: the saved times outlive a restart. Tests move it with their looper clock. */
  static volatile LongSupplier clock = System::currentTimeMillis;
  private static final TimeZone ZONE = TimeZone.getTimeZone("America/New_York");
  private static final Handler HANDLER = new Handler(Looper.getMainLooper());
  private static Context app;
  /** The saved start this process runs the sleep timer and the lamps for; 0 for none. */
  private static long armed;

  /** Tells the lamps about every half percent; at the end, 1 and the night after it. */
  private static final Runnable STEP = new Runnable() {
    @Override public void run() {
      SharedPreferences p = prefs(app);
      long start = p.getLong("start", 0), end = p.getLong("end", 0), now = clock.getAsLong();
      if (start == 0) return;
      if (!RingActivity.showing) NightLightView.lamps.windDown(app, Sunset.progress(now, start, end)); // an alarm owns the lamps
      if (now >= end) finish(end);
      else HANDLER.postDelayed(this, Math.min(Math.max(1000, (end - start) / 200), end - now));
    }
  };

  private WindDown() {}

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
  }

  private static AudioManager audio() {
    return (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
  }

  /** Starts a wind-down from the light's level: Settings' length, 30 minutes unless changed. */
  static void start(Context c, float from) {
    app = c.getApplicationContext();
    long now = clock.getAsLong(), end = now + Math.max(1, BoardSettings.integer(c, "windDownMin")) * 60_000L;
    SleepTimer.cancel(app); // a sleep timer already fading puts its volume back first
    int volume = audio().getStreamVolume(AudioManager.STREAM_MUSIC);
    prefs(c).edit().putLong("start", now).putLong("end", end).putFloat("from", from).putInt("volume", volume).commit();
    arm(now, end, volume);
  }

  private static void arm(long start, long end, int volume) {
    armed = start;
    SleepTimer.start(app, end - clock.getAsLong(), Sunset.fadeMs(end - start), volume);
    HANDLER.removeCallbacks(STEP);
    STEP.run();
  }

  /**
   * The board is in front again, perhaps in a new process: a wind-down saved by an earlier one
   * goes on where it is. One that ended meanwhile only puts the volume back and leaves the night after it.
   */
  static void resume(Context c) {
    app = c.getApplicationContext();
    SharedPreferences p = prefs(c);
    long start = p.getLong("start", 0), end = p.getLong("end", 0);
    if (start == 0 || start == armed) return;
    if (clock.getAsLong() < end) {
      arm(start, end, p.getInt("volume", -1));
      return;
    }
    int volume = p.getInt("volume", -1);
    if (volume >= 0) audio().setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0);
    finish(end);
  }

  private static void finish(long end) {
    armed = 0;
    prefs(app).edit().remove("start").remove("end").remove("from").remove("volume")
        .putLong("nightUntil", Sunset.morningAfter(end, BoardSettings.integer(app, "nightEnd"), ZONE)).commit();
  }

  static boolean running(Context c) {
    SharedPreferences p = prefs(c);
    return p.getLong("start", 0) != 0 && clock.getAsLong() < p.getLong("end", 0);
  }

  /** Where the light is on the sun curve now; 0 when no wind-down runs. */
  static float level(Context c) {
    SharedPreferences p = prefs(c);
    long start = p.getLong("start", 0);
    return start == 0 ? 0 : Sunset.level(clock.getAsLong(), start, p.getLong("end", 0), p.getFloat("from", 0));
  }

  /** Wall-clock millis when it is dark, or 0. */
  static long endsAt(Context c) {
    return running(c) ? prefs(c).getLong("end", 0) : 0;
  }

  /** The bedside clock after a wind-down, until the next "Until" time; also from the moment one has passed its end. */
  static boolean night(Context c) {
    SharedPreferences p = prefs(c);
    long now = clock.getAsLong();
    return now < p.getLong("nightUntil", 0) || p.getLong("start", 0) != 0 && now >= p.getLong("end", 0);
  }

  static void clearNight(Context c) {
    prefs(c).edit().remove("nightUntil").commit();
  }

  /** Night or Read on the light screen: it stops at once, the sleep timer goes with it, volume and lamps go back. */
  static void cancel(Context c) {
    if (stop(c)) NightLightView.lamps.restore(app);
  }

  /** An alarm stopped by hand: the wind-down and the night after it are over; the lamps stay as the sunrise left them. */
  static void awake(Context c) {
    stop(c);
    clearNight(c);
  }

  private static boolean stop(Context c) {
    app = c.getApplicationContext();
    if (prefs(c).getLong("start", 0) == 0) return false;
    HANDLER.removeCallbacks(STEP);
    armed = 0;
    prefs(c).edit().remove("start").remove("end").remove("from").remove("volume").commit();
    SleepTimer.cancel(app); // the wind-down owns the sleep timer
    return true;
  }
}
