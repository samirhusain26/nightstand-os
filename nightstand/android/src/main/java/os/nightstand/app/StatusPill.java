package os.nightstand.app;

/**
 * The one status pill on every page: the first that applies of a missed alarm, no connection, a
 * running timer, the sleep timer, the next alarm. Pure, so the policy suite runs it.
 */
final class StatusPill {
  static final int NONE = 0, MISSED = 1, OFFLINE = 2, TIMER = 3, SLEEP = 4, ALARM = 5;
  static final StatusPill EMPTY = new StatusPill(NONE, "");
  final int kind;
  final String text;

  private StatusPill(int kind, String text) {
    this.kind = kind;
    this.text = text;
  }

  /** Null or empty arguments don't apply. missed and nextAlarm are "7:00 …" labels; sleepUntil is "11:30". */
  static StatusPill choose(String missed, boolean offline, String timerLeft, String sleepUntil, String nextAlarm) {
    if (has(missed)) return new StatusPill(MISSED, "Alarm missed " + missed);
    if (offline) return new StatusPill(OFFLINE, "No Wi-Fi");
    if (has(timerLeft)) return new StatusPill(TIMER, timerLeft);
    if (has(sleepUntil)) return new StatusPill(SLEEP, "Music stops " + sleepUntil);
    if (has(nextAlarm)) return new StatusPill(ALARM, nextAlarm);
    return EMPTY;
  }

  private static boolean has(String s) {
    return s != null && !s.isEmpty();
  }

  @Override public boolean equals(Object o) {
    return o instanceof StatusPill && ((StatusPill) o).kind == kind && ((StatusPill) o).text.equals(text);
  }

  @Override public int hashCode() {
    return kind * 31 + text.hashCode();
  }
}
