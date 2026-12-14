package os.nightstand.app;

/**
 * The breathing light: the light sinks as you breathe out and swells as you breathe in, out first,
 * the out-breath the longer. Pure, for the policy suite; NightLightView runs it.
 */
final class Breathing {
  static final String WORD = "Breathe";
  /** How far down the sun curve each breath sinks, and the band its top is kept in (night's top to orange). */
  static final float DEPTH = .3f, LOW_TOP = .3f, HIGH_TOP = .6f;
  /** The out-breath's share of each breath. */
  static final float OUT = .6f;
  static final long SESSION_MS = 5 * 60_000L, SINK_MS = 60_000L, FRAME_MS = 33;

  private Breathing() {}

  /** Where the breaths swell to, from where the light was. */
  static float top(float from) {
    return from > LOW_TOP ? Math.min(HIGH_TOP, from) : LOW_TOP; // NaN lands low too
  }

  /** The light's level ms into the breathing, eased at each turn. */
  static float level(long ms, int perMinute, float top) {
    if (perMinute <= 0) return top;
    float breath = 60_000f / perMinute, at = Math.max(0, ms) % breath, out = breath * OUT;
    float sunk = at < out ? ease(at / out) : 1 - ease((at - out) / (breath - out));
    return Math.max(0, top - DEPTH * sunk);
  }

  static boolean breathingIn(long ms, int perMinute) {
    if (perMinute <= 0) return false;
    float breath = 60_000f / perMinute;
    return Math.max(0, ms) % breath >= breath * OUT;
  }

  private static float ease(float t) {
    return (float) (1 - Math.cos(Math.PI * t)) / 2;
  }
}
