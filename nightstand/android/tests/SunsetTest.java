package os.nightstand.app;

import java.util.Calendar;
import java.util.TimeZone;

public final class SunsetTest {
  private static final long MIN = 60_000L, START = 1_000_000_000L, END = START + 30 * MIN;
  private static final TimeZone NY = TimeZone.getTimeZone("America/New_York");

  private static boolean near(float a, float b) {
    return Math.abs(a - b) < .001f;
  }

  private static long at(int y, int month, int d, int h, int m) {
    Calendar c = Calendar.getInstance(NY);
    c.clear();
    c.set(y, month - 1, d, h, m);
    return c.getTimeInMillis();
  }

  public static void main(String[] args) {
    // From Read: the light settles into amber within a minute, then sinks evenly to dark.
    assert near(Sunset.level(START, START, END, 1), 1) : "starts where it is";
    assert Sunset.level(START + 30_000, START, END, 1) < 1 && Sunset.level(START + 30_000, START, END, 1) > Sunset.TOP;
    assert near(Sunset.level(START + Sunset.SETTLE_MS, START, END, 1), Sunset.TOP) : "amber after a minute";
    long sinking = END - START - Sunset.SETTLE_MS;
    assert near(Sunset.level(START + Sunset.SETTLE_MS + sinking / 2, START, END, 1), Sunset.TOP / 2) : "half way down";
    assert near(Sunset.level(END, START, END, 1), 0) : "dark at the end";
    assert Sunset.level(END + 5 * MIN, START, END, 1) == 0 : "and after it";
    // From Night: no settling, it sinks from where it is over the whole length.
    assert near(Sunset.level(START, START, END, .3f), .3f);
    assert near(Sunset.level(START + 15 * MIN, START, END, .3f), .15f) : "half way over the whole length";
    // Never rises once settled, never leaves 0..1.
    float last = 2;
    for (long t = START - MIN; t <= END + MIN; t += 7_000) {
      float l = Sunset.level(t, START, END, 1);
      assert l >= 0 && l <= 1;
      assert l <= last + 1e-6f : "never brighter than a moment ago at " + (t - START);
      last = l;
    }
    assert near(Sunset.level(START - MIN, START, END, .2f), .2f) : "a clock set back keeps the start";
    // Progress for the room lights.
    assert Sunset.progress(START, START, END) == 0 && Sunset.progress(END, START, END) == 1;
    assert near(Sunset.progress(START + 15 * MIN, START, END), .5f);
    assert Sunset.progress(START - MIN, START, END) == 0 && Sunset.progress(END + MIN, START, END) == 1;
    // The sound fades over the last third, never less than the old minute.
    assert Sunset.fadeMs(30 * MIN) == 10 * MIN && Sunset.fadeMs(15 * MIN) == 5 * MIN;
    assert Sunset.fadeMs(90_000) == SleepFade.FADE_MS;
    // The night after it lasts until the next "Until" time.
    assert Sunset.morningAfter(at(2026, 12, 11, 23, 0), 6 * 60, NY) == at(2026, 12, 12, 6, 0);
    assert Sunset.morningAfter(at(2026, 12, 12, 2, 0), 6 * 60, NY) == at(2026, 12, 12, 6, 0) : "after midnight: this morning";
    assert Sunset.morningAfter(at(2026, 12, 12, 6, 0), 6 * 60, NY) == at(2026, 12, 13, 6, 0) : "at the boundary: the next one";
    assert Sunset.morningAfter(at(2026, 12, 12, 15, 0), 6 * 60, NY) == at(2026, 12, 13, 6, 0) : "3 pm: until tomorrow morning";
    // Both daylight-saving nights: the boundary stays 6:00 on the wall clock.
    assert Sunset.morningAfter(at(2026, 3, 7, 23, 30), 6 * 60, NY) == at(2026, 3, 8, 6, 0);
    assert at(2026, 3, 8, 6, 0) - at(2026, 3, 7, 23, 30) == 5 * 60 * MIN + 30 * MIN : "the spring night is an hour short";
    assert Sunset.morningAfter(at(2026, 10, 31, 23, 30), 6 * 60, NY) == at(2026, 11, 1, 6, 0);
    assert at(2026, 11, 1, 6, 0) - at(2026, 10, 31, 23, 30) == 7 * 60 * MIN + 30 * MIN : "the autumn night is an hour long";
    assert Sunset.morningAfter(at(2026, 11, 1, 1, 30), 6 * 60, NY) == at(2026, 11, 1, 6, 0) : "inside the repeated hour";
    System.out.println("SunsetTest passed");
  }
}
