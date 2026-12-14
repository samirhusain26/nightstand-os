package os.nightstand.app;

/**
 * The sun curve: one table from a level (0 dark, 1 full) to the screen's colour and brightness.
 * The alarm's sunrise runs it upward, the wind-down downward, and the light screen sits on it.
 * Pure Java, so the policy suite runs it.
 */
final class SunCurve {
  /** A room lamp joins at LAMP_FROM; from TOP to 1 the screen is plain warm white at full level. */
  static final float LAMP_FROM = .35f, AMBER_AT = .7f, TOP = .9f;
  /**
   * The screen's level at 0 (owner Q12: half the night clock's Lower) and where a lamp joins. Within 0 to LAMP_FROM, and
   * within LAMP_FROM to TOP, each equal step multiplies it by the same factor, which looks even.
   */
  static final float LOW = .01f, AT_LAMP = .0916f;
  static final int DEEP_RED = 0xFF961200, RED_ORANGE = 0xFFFF4500, AMBER = 0xFFFFAA50, WARM_WHITE = 0xFFFFCEA6;
  /** The sky before first light, and the two inks for text and eyes drawn on the picture. */
  static final int NIGHT = 0xFF0E0503, LIGHT_INK = 0xFFFFF3DF, DARK_INK = 0xFF2A1020;
  /** A backdrop this light takes dark ink: here both inks stand out the same, about 4 to 1. */
  static final float INK_FLIP = .19f;
  private static final float[] AT = {0, LAMP_FROM, AMBER_AT, TOP};
  private static final int[] COLORS = {DEEP_RED, RED_ORANGE, AMBER, WARM_WHITE};
  private static final float SKY_POWER = 1.8f, REACH_LOW = .6f, REACH_TOP = 1.7f;
  private static final int LAMP_WARM = 0xFFAA55, LAMP_KELVIN = 2700;

  private SunCurve() {}

  /** What a room lamp does at a level. */
  static final class Lamp {
    final boolean on;
    /** 1 to 100; 0 while off. */
    final int percent;
    /** 0xRRGGBB, shown while kelvin is 0 (and by a lamp that has no white). */
    final int rgb;
    /** 0 = show rgb; above 0 = white that warm. */
    final int kelvin;

    Lamp(boolean on, int percent, int rgb, int kelvin) {
      this.on = on;
      this.percent = percent;
      this.rgb = rgb;
      this.kelvin = kelvin;
    }
  }

  /** The light's colour, opaque: deep red, red-orange at .35, amber at .7, warm white from .9. */
  static int color(float level) {
    float l = clamp(level);
    for (int i = 1; i < AT.length; i++)
      if (l <= AT[i]) return mix(COLORS[i - 1], COLORS[i], (l - AT[i - 1]) / (AT[i] - AT[i - 1]));
    return WARM_WHITE;
  }

  /** The window's screen brightness: LOW at 0, AT_LAMP at LAMP_FROM, full from TOP. */
  static float brightness(float level) {
    float l = Math.min(clamp(level), TOP);
    if (l < LAMP_FROM) return LOW * (float) Math.pow(AT_LAMP / LOW, l / LAMP_FROM);
    return (float) Math.pow(AT_LAMP, (TOP - l) / (TOP - LAMP_FROM));
  }

  /** The sunrise picture away from the sun: night at 0, the light's own colour from TOP, so the screen ends plain. */
  static int sky(float level) {
    float l = clamp(level);
    return mix(NIGHT, color(l), (float) Math.pow(Math.min(l, TOP) / TOP, SKY_POWER));
  }

  /** How far the sun's glow reaches from its centre, in screen heights. */
  static float reach(float level) {
    return REACH_LOW + (REACH_TOP - REACH_LOW) * Math.min(clamp(level), TOP) / TOP;
  }

  /**
   * The sunrise picture's colour this far (in screen heights) from the sun's centre: the light falls
   * away quickly near the sun and settles gently into the sky, so the glow has no edge.
   */
  static int at(float level, float distance) {
    float short_ = 1 - Math.max(0, Math.min(1, distance / reach(level)));
    return mix(color(level), sky(level), 1 - short_ * short_);
  }

  /** The picture as the colours of a radial gradient, evenly spaced from the sun's centre out to reach(level). */
  static int[] glow(float level) {
    int[] stops = new int[5];
    for (int i = 0; i < stops.length; i++) stops[i] = at(level, reach(level) * i / (stops.length - 1));
    return stops;
  }

  /** The ink that stands out on a backdrop: cream on the dark, near-black once it is light. */
  static int inkOn(int backdrop) {
    return luminance(backdrop) < INK_FLIP ? LIGHT_INK : DARK_INK;
  }

  /** How much light a colour sends out, 0 to 1 of white, added up the way a light meter does. */
  static float luminance(int argb) {
    return .2126f * linear(argb >> 16 & 0xff) + .7152f * linear(argb >> 8 & 0xff) + .0722f * linear(argb & 0xff);
  }

  /**
   * Off below LAMP_FROM, so the screen does first light alone. Then on at 1 % as white at 2700 K (the
   * colour of a 2700 K bulb where a lamp has no white), the level doubling at even intervals to 100 % at 1.
   */
  static Lamp lamp(float level) {
    float l = clamp(level);
    if (l < LAMP_FROM) return new Lamp(false, 0, LAMP_WARM, 0);
    // One warm white the whole way, only the brightness climbing (owner, session B: colour steps looked jittery).
    return new Lamp(true, (int) Math.round(Math.pow(100, (l - LAMP_FROM) / (1 - LAMP_FROM))), LAMP_WARM, LAMP_KELVIN);
  }

  /** 0 to 1; anything that is not a number counts as 0. */
  private static float clamp(float level) {
    return level >= 0 ? Math.min(1, level) : 0;
  }

  private static float linear(int channel) {
    float c = channel / 255f;
    return c <= .04045f ? c / 12.92f : (float) Math.pow((c + .055f) / 1.055f, 2.4);
  }

  /** Two opaque colours mixed, each channel in the screen's own numbers, as Android's gradients do. */
  static int mix(int from, int to, float t) {
    int out = 0xff000000;
    for (int shift = 0; shift < 24; shift += 8) {
      int a = from >> shift & 0xff, b = to >> shift & 0xff;
      out |= Math.round(a + (b - a) * t) << shift;
    }
    return out;
  }
}
