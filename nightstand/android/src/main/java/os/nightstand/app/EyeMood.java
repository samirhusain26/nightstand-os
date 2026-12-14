package os.nightstand.app;

/** Which mood the small eyes wear: one at a time, in a fixed order. Pure, so the policy suite runs it. */
final class EyeMood {
  static final int NONE = 0, SLEEPY = 1, PLEASED = 2, SQUINT = 3;

  private EyeMood() {}

  /** Sleepy first, then pleased that it is time to leave, then a squint in rain, a storm or snow. */
  static int of(boolean sleepy, boolean leaveSoon, String weatherKind) {
    return sleepy ? SLEEPY : leaveSoon ? PLEASED : UmbrellaLine.wet(weatherKind) ? SQUINT : NONE;
  }

  /**
   * Evening and night: while the night clock is on (night; the eyes then show only in the peek),
   * and by the clock from an hour before the night hours start until they end.
   */
  static boolean sleepy(int minuteOfDay, int nightStart, int nightEnd, boolean night) {
    int untilStart = ((nightStart - minuteOfDay) % 1440 + 1440) % 1440;
    return night || nightStart != nightEnd && untilStart > 0 && untilStart <= 60
        || NightPolicy.isNight(minuteOfDay, nightStart, nightEnd, null, "schedule");
  }
}
