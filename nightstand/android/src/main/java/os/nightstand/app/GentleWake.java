package os.nightstand.app;

/**
 * The gentle wake as numbers: when the recorded birdsong starts before an alarm and how loud it
 * and the alarm tone are at each moment. Both rise by multiplying their level by the same factor
 * in every step, which is how the ear hears an even rise. Pure, so the policy suite runs it.
 */
final class GentleWake {
  /** The birdsong plays for this long before the alarm's time. */
  static final long BIRDS_MS = 5 * 60_000L;
  /** With "Start quiet and build", the alarm tone takes this long to reach the chosen volume. */
  static final long BUILD_MS = 90_000L;
  /**
   * The birdsong ends at a third of the alarm's volume. It starts at a 32nd of that, which a room
   * hides, so each of its five minutes doubles it.
   */
  static final float BIRDS_TOP = 1 / 3f, BIRDS_START = 1 / 32f;
  /** Where the tone's build starts, as a share of the chosen volume: near silence, doubling every 15 s. */
  static final float QUIET = 1 / 64f;

  private GentleWake() {}

  /** How long before an alarm's time its screen opens: for the sunrise, or for the birdsong alone when that is longer. */
  static long lead(long sunriseMs, boolean birds) {
    return Math.max(sunriseMs, birds ? BIRDS_MS : 0);
  }

  /** The birdsong's level with leftMs to go: nothing before its five minutes, a third of the volume from the alarm's time on. */
  static float birds(float volume, long leftMs) {
    if (leftMs > BIRDS_MS) return 0;
    float top = full(volume) * BIRDS_TOP;
    return leftMs <= 0 ? top : top * (float) Math.pow(BIRDS_START, leftMs / (double) BIRDS_MS);
  }

  /** The tone's level elapsedMs into a build of buildMs (0 = no build: the volume at once). */
  static float tone(float volume, long buildMs, long elapsedMs) {
    float v = full(volume);
    if (buildMs <= 0 || elapsedMs >= buildMs) return v;
    return v * (float) Math.pow(QUIET, 1 - Math.max(0, elapsedMs) / (double) buildMs);
  }

  /** A volume held to 0 .. 1; not a number counts as 0. */
  private static float full(float volume) {
    return volume > 0 ? Math.min(1f, volume) : 0;
  }
}
