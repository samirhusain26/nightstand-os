package os.nightstand.app;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * The wind-down's sun curve run downward, as pure arithmetic on wall-clock times. A light above
 * amber settles into it within a minute; then the level sinks evenly to 0 at the end. The sound
 * fades over the last third, and the night clock that follows lasts until the next morning.
 */
final class Sunset {
  /** The warm light a wind-down starts from at most: amber. */
  static final float TOP = SunCurve.AMBER_AT;
  static final long SETTLE_MS = 60_000;

  private Sunset() {}

  /** The light's level at now, for a wind-down from start to end that began at level from. */
  static float level(long now, long start, long end, float from) {
    from = Math.max(0, Math.min(1, from));
    float top = Math.min(from, TOP);
    long settle = from > top ? Math.min(SETTLE_MS, (end - start) / 2) : 0;
    if (now <= start) return from;
    if (now >= end) return 0;
    if (now < start + settle) {
      float t = (now - start) / (float) settle;
      return from + (top - from) * t * t * (3 - 2 * t);
    }
    return top * (end - now) / (float) (end - start - settle);
  }

  /** 0 at the start to 1 at the end, for the room lights. */
  static float progress(long now, long start, long end) {
    if (end <= start || now >= end) return 1;
    return now <= start ? 0 : (now - start) / (float) (end - start);
  }

  /** The sound fades over the last third of a wind-down, never over less than the sleep timer's minute. */
  static long fadeMs(long length) {
    return Math.max(SleepFade.FADE_MS, length / 3);
  }

  /** The next time after now that the clock in zone shows endMinute (minutes after midnight). */
  static long morningAfter(long now, int endMinute, TimeZone zone) {
    Calendar c = Calendar.getInstance(zone);
    for (int day = 0; ; day++) {
      c.setTimeInMillis(now);
      c.add(Calendar.DAY_OF_MONTH, day);
      c.set(Calendar.HOUR_OF_DAY, endMinute / 60);
      c.set(Calendar.MINUTE, endMinute % 60);
      c.set(Calendar.SECOND, 0);
      c.set(Calendar.MILLISECOND, 0);
      if (c.getTimeInMillis() > now) return c.getTimeInMillis();
    }
  }
}
