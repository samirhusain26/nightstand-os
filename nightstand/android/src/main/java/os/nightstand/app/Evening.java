package os.nightstand.app;

import java.util.Calendar;
import java.util.Locale;

/** The evening extras' clock: when the bedtime reminder may show and how warm the screen is. Pure, for the policy suite. */
final class Evening {
  /** The reminder may show for this long after its time, if the board was not in front at the minute. */
  static final int WINDOW_MIN = 30;
  /** The warmth grows to full over this long from its start. */
  static final int RAMP_MIN = 30;
  /** The full warm wash, multiplied over the pages: red kept, green to 83 %, blue to 66 %. */
  static final int WARM = 0xFFFFD4A8;

  private Evening() {}

  /** True inside [at, at + WINDOW_MIN), across midnight. */
  static boolean remind(int minuteOfDay, int at) {
    return since(minuteOfDay, at) < WINDOW_MIN;
  }

  /** The day ("yyyy-MM-dd") of the reminder this moment belongs to, so 12:10 am after an 11:50 pm reminder is the evening before. */
  static String eveningOf(Calendar now, int at) {
    Calendar c = (Calendar) now.clone();
    c.add(Calendar.MINUTE, -since(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE), at));
    return String.format(Locale.US, "%04d-%02d-%02d",
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
  }

  /** 0 to 1: full at night, otherwise growing over RAMP_MIN from `from` and gone at `until`. */
  static float warmth(int minuteOfDay, int from, int until, boolean night) {
    if (night) return 1;
    if (from == until) return 0;
    int in = since(minuteOfDay, from);
    if (in >= since(until, from)) return 0;
    return Math.min(1, in / (float) RAMP_MIN);
  }

  /** The multiply colour for an amount of warmth: white (no change) to WARM. */
  static int tint(float amount) {
    return SunCurve.mix(0xFFFFFFFF, WARM, Math.max(0, Math.min(1, amount)));
  }

  /** Minutes from start to minute, 0 to 1439. */
  private static int since(int minute, int start) {
    return ((minute - start) % 1440 + 1440) % 1440;
  }
}
