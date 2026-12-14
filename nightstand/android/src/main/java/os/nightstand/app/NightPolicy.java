package os.nightstand.app;

/** When the bedside clock covers the pages. Nothing else ever covers them unasked. Pure, so the host suite runs it. */
final class NightPolicy {
  static final int NONE = 0, BEDSIDE = 2;
  static final float DARK_LUX = 3f;

  private NightPolicy() {}

  /** Inside the window (which may wrap past midnight), or a dark room when the sensor reads. */
  static boolean isNight(int minuteOfDay, int startMin, int endMin, Float lux) {
    return isNight(minuteOfDay, startMin, endMin, lux, "either");
  }

  /** Trigger is "schedule", "dark", or "either" (default). */
  static boolean isNight(int minuteOfDay, int startMin, int endMin, Float lux, String trigger) {
    boolean window = startMin <= endMin ? minuteOfDay >= startMin && minuteOfDay < endMin
        : minuteOfDay >= startMin || minuteOfDay < endMin;
    boolean dark = lux != null && lux < DARK_LUX;
    if ("schedule".equals(trigger)) return window;
    if ("dark".equals(trigger)) return dark;
    return window || dark;
  }

  /** Never over an alarm, nor for the minutes after one is stopped by hand (Alarms.AWAKE_MS): then Subway stays in front. */
  static int overlayFor(boolean night, boolean ringing, boolean justStopped) {
    return night && !ringing && !justStopped ? BEDSIDE : NONE;
  }
}
