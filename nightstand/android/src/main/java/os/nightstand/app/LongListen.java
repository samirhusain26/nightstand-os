package os.nightstand.app;

/**
 * Long listening (a podcast episode, an audiobook chapter) on the Music page: when back 15 s and forward 30 s replace
 * skip and the progress line takes a tap, where those land, and how the times read. Pure Java.
 */
final class LongListen {
  /** Most songs are under 10 minutes and most episodes over 20. */
  static final long LONG_MS = 20 * 60_000L, BACK_MS = 15_000, FORWARD_MS = 30_000;
  /** A tap's place on the line, 0 at the start to STEPS at the end: one second's grain on a three-hour item. */
  static final int STEPS = 10_000;

  private LongListen() {}

  /** An item this long, from a player that takes a position. */
  static boolean on(long duration, boolean canSeek) {
    return canSeek && duration >= LONG_MS;
  }

  /** position moved by {@code by} ms, kept inside the item. */
  static long jump(long position, long duration, long by) {
    return Math.max(0, Math.min(duration, position + by));
  }

  static int step(float fraction) {
    return Math.round(Math.max(0, Math.min(1, fraction)) * STEPS);
  }

  static long at(int step, long duration) {
    return Math.max(0, duration) * Math.max(0, Math.min(STEPS, step)) / STEPS;
  }

  /** m:ss under an hour, h:mm:ss from one hour. */
  static String time(long ms) {
    long s = Math.max(0, ms / 1000), h = s / 3600, m = s / 60 % 60;
    String ss = (s % 60 < 10 ? ":0" : ":") + s % 60;
    return h == 0 ? m + ss : h + (m < 10 ? ":0" : ":") + m + ss;
  }

  static String left(long position, long duration) {
    return time(Math.max(0, duration - position)) + " left";
  }
}
