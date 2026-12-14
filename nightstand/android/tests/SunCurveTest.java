package os.nightstand.app;

public final class SunCurveTest {
  /** How clearly one colour stands out on another, 1 (not at all) to 21 (black on white). */
  private static float contrast(int a, int b) {
    float x = SunCurve.luminance(a), y = SunCurve.luminance(b);
    return (Math.max(x, y) + .05f) / (Math.min(x, y) + .05f);
  }

  public static void main(String[] args) {
    // theTable: deep red first, red-orange where a lamp joins, amber, then plain warm white held for the last tenth.
    assert SunCurve.color(0) == SunCurve.DEEP_RED;
    assert SunCurve.color(.35f) == SunCurve.RED_ORANGE : Integer.toHexString(SunCurve.color(.35f));
    assert SunCurve.color(.7f) == SunCurve.AMBER : Integer.toHexString(SunCurve.color(.7f));
    assert SunCurve.color(.9f) == SunCurve.WARM_WHITE && SunCurve.color(.95f) == SunCurve.WARM_WHITE
        && SunCurve.color(1) == SunCurve.WARM_WHITE;
    // An odd level gives an end of the table, never a crash or a black screen.
    assert SunCurve.color(-1) == SunCurve.DEEP_RED && SunCurve.color(Float.NaN) == SunCurve.DEEP_RED
        && SunCurve.color(7) == SunCurve.WARM_WHITE;
    assert SunCurve.brightness(-1) == SunCurve.LOW && SunCurve.brightness(Float.NaN) == SunCurve.LOW
        && SunCurve.brightness(7) == 1;

    // theLightOnlyGrows: redder and darker never comes back on the way up.
    for (int i = 1; i <= 200; i++) {
      float a = (i - 1) / 200f, b = i / 200f;
      assert (SunCurve.color(b) >> 16 & 0xff) >= (SunCurve.color(a) >> 16 & 0xff) : b;
      assert SunCurve.luminance(SunCurve.color(b)) >= SunCurve.luminance(SunCurve.color(a)) : b;
      assert SunCurve.brightness(b) >= SunCurve.brightness(a) : b;
      assert SunCurve.luminance(SunCurve.sky(b)) >= SunCurve.luminance(SunCurve.sky(a)) : b;
      assert SunCurve.reach(b) >= SunCurve.reach(a) : b;
    }

    // eachStepMultipliesTheLightByTheSameFactor within each part: the dim first third (owner Q12), then up to full at the top.
    assert SunCurve.brightness(0) == SunCurve.LOW && SunCurve.LOW == .01f;
    assert SunCurve.brightness(.9f) == 1 && SunCurve.brightness(1) == 1;
    float early = SunCurve.brightness(.05f) / SunCurve.brightness(0);
    float late = SunCurve.brightness(.4f) / SunCurve.brightness(.35f);
    assert early > 1.3f && early < 1.45f : early;
    assert late > 1.2f && late < 1.3f : late;
    for (int i = 0; i < 17; i++) {
      float step = SunCurve.brightness((i + 1) * .05f) / SunCurve.brightness(i * .05f);
      assert Math.abs(step - (i < 7 ? early : late)) < .001f : i + " " + step;
    }
    // The research table: about 10 % where the lamp joins, about 45 % at amber.
    assert SunCurve.brightness(.35f) > .08f && SunCurve.brightness(.35f) < .12f : SunCurve.brightness(.35f);
    assert SunCurve.brightness(.7f) > .38f && SunCurve.brightness(.7f) < .48f : SunCurve.brightness(.7f);

    // theTopIsThreeAndAHalfTimesTodaysSunrise, which sent out 19 % of a white screen's light.
    assert SunCurve.luminance(0xFFFFFFFF) > .999f && SunCurve.luminance(0xFF000000) == 0;
    assert SunCurve.luminance(SunCurve.WARM_WHITE) >= .66f : SunCurve.luminance(SunCurve.WARM_WHITE);
    assert SunCurve.luminance(SunCurve.WARM_WHITE) * SunCurve.brightness(1) >= 3.4f * .19f;

    // thePicture: a sun in the light's colour fading into a sky that starts as night and ends as the light itself.
    assert SunCurve.sky(0) == SunCurve.NIGHT;
    for (int i = 0; i <= 200; i++) {
      float l = i / 200f;
      assert SunCurve.at(l, 0) == SunCurve.color(l) : l;
      assert SunCurve.at(l, SunCurve.reach(l)) == SunCurve.sky(l) && SunCurve.at(l, 9) == SunCurve.sky(l) : l;
      if (l >= .9f) assert SunCurve.sky(l) == SunCurve.WARM_WHITE : l;
      // The gradient that draws it: from the sun's own colour to the sky, never lighter further out.
      int[] glow = SunCurve.glow(l);
      assert glow.length == 5 && glow[0] == SunCurve.color(l) && glow[4] == SunCurve.sky(l) : l;
      for (int stop = 1; stop < glow.length; stop++) {
        assert glow[stop] == SunCurve.at(l, SunCurve.reach(l) * stop / 4) : l;
        assert SunCurve.luminance(glow[stop]) <= SunCurve.luminance(glow[stop - 1]) : l;
      }
    }
    // The glow has no edge: it has all but settled into the sky well before its reach.
    assert SunCurve.luminance(SunCurve.at(.5f, .9f * SunCurve.reach(.5f))) - SunCurve.luminance(SunCurve.sky(.5f)) < .005f;
    // The last frame is plain: the same warm white however far from the sun.
    for (float d = 0; d < 2; d += .05f) assert SunCurve.at(1, d) == SunCurve.WARM_WHITE && SunCurve.at(.9f, d) == SunCurve.WARM_WHITE;

    // textStaysReadable: wherever it is drawn and whatever the level, the ink stands out at least 3.5 to 1,
    // and it turns dark once, never back.
    assert contrast(SunCurve.LIGHT_INK, SunCurve.NIGHT) > 15 && contrast(SunCurve.DARK_INK, SunCurve.WARM_WHITE) > 10;
    for (float d = 0; d <= 1.4f; d += .02f) {
      boolean dark = false;
      for (int i = 0; i <= 200; i++) {
        float l = i / 200f;
        int backdrop = SunCurve.at(l, d), ink = SunCurve.inkOn(backdrop);
        assert ink == SunCurve.LIGHT_INK || ink == SunCurve.DARK_INK;
        assert contrast(ink, backdrop) >= 3.5f : "level " + l + " distance " + d + " contrast " + contrast(ink, backdrop);
        assert !(dark && ink == SunCurve.LIGHT_INK) : "back to light at level " + l + " distance " + d;
        dark = ink == SunCurve.DARK_INK;
      }
      assert dark : d;
    }
    // Where the clock (.5 of the height from the sun) and the eyes (.74) sit: cream through first light, dark on the plain light.
    for (float d : new float[] {.5f, .74f}) {
      assert SunCurve.inkOn(SunCurve.at(0, d)) == SunCurve.LIGHT_INK && SunCurve.inkOn(SunCurve.at(.35f, d)) == SunCurve.LIGHT_INK;
      assert SunCurve.inkOn(SunCurve.at(.9f, d)) == SunCurve.DARK_INK && SunCurve.inkOn(SunCurve.at(1, d)) == SunCurve.DARK_INK;
    }

    // theLamp: off while the screen does first light alone, then on at 1 % in warm white (owner, session B: one colour,
    // only the brightness climbs), doubling evenly to 100 % at the alarm.
    for (float l : new float[] {0, .1f, .34f}) assert !SunCurve.lamp(l).on && SunCurve.lamp(l).percent == 0 : l;
    SunCurve.Lamp joins = SunCurve.lamp(.35f);
    assert joins.on && joins.percent == 1 && joins.rgb == 0xFFAA55 && joins.kelvin == 2700;
    assert SunCurve.lamp(.675f).percent == 10 : SunCurve.lamp(.675f).percent; // half-way in level is ten times, not half
    assert SunCurve.lamp(.7f).rgb == 0xFFAA55 && SunCurve.lamp(.7f).kelvin == 2700 : Integer.toHexString(SunCurve.lamp(.7f).rgb);
    SunCurve.Lamp nearly = SunCurve.lamp(.99f), full = SunCurve.lamp(1);
    assert nearly.on && nearly.kelvin == 2700 && nearly.percent > 85 && nearly.percent < 100 : nearly.percent;
    assert full.on && full.percent == 100 && full.kelvin == 2700 && full.rgb == 0xFFAA55 : Integer.toHexString(full.rgb);
    for (int i = 1; i <= 200; i++) assert SunCurve.lamp(i / 200f).percent >= SunCurve.lamp((i - 1) / 200f).percent : i;
    assert !SunCurve.lamp(Float.NaN).on && SunCurve.lamp(7).percent == 100;
    System.out.println("SunCurveTest passed");
  }
}
