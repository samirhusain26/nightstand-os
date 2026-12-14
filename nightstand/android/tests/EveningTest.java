package os.nightstand.app;

import java.util.Calendar;
import java.util.TimeZone;

public final class EveningTest {
  private static final TimeZone NY = TimeZone.getTimeZone("America/New_York");

  private static Calendar at(int year, int month, int day, int hour, int minute) {
    Calendar c = Calendar.getInstance(NY);
    c.clear();
    c.set(year, month - 1, day, hour, minute);
    return c;
  }

  public static void main(String[] args) {
    // remindForHalfAnHourFromItsTime
    int at = 21 * 60 + 30;
    assert !Evening.remind(at - 1, at);
    assert Evening.remind(at, at) && Evening.remind(at + 29, at);
    assert !Evening.remind(at + 30, at);
    // a time just before midnight runs into the next day
    assert Evening.remind(23 * 60 + 50, 23 * 60 + 50) && Evening.remind(10, 23 * 60 + 50);
    assert !Evening.remind(20, 23 * 60 + 50) && !Evening.remind(23 * 60 + 49, 23 * 60 + 50);

    // oneEveningIsTheDayTheReminderStarted
    assert "2026-12-12".equals(Evening.eveningOf(at(2026, 12, 12, 21, 40), at));
    assert "2026-12-12".equals(Evening.eveningOf(at(2026, 12, 13, 0, 10), 23 * 60 + 50));
    assert "2026-12-13".equals(Evening.eveningOf(at(2026, 12, 13, 23, 55), 23 * 60 + 50));
    assert "2026-12-31".equals(Evening.eveningOf(at(2027, 1, 1, 0, 5), 23 * 60 + 45));
    // the night the clocks go back (2026-11-01) and forward (2026-03-08) keep their own day
    assert "2026-11-01".equals(Evening.eveningOf(at(2026, 11, 1, 21, 45), at));
    assert "2026-03-08".equals(Evening.eveningOf(at(2026, 3, 8, 21, 45), at));

    // warmthGrowsOverHalfAnHourAndLastsUntilTheMorning
    int from = 21 * 60, until = 6 * 60;
    assert Evening.warmth(from - 1, from, until, false) == 0;
    assert Evening.warmth(from, from, until, false) == 0;
    assert Math.abs(Evening.warmth(from + 15, from, until, false) - .5f) < 1e-6;
    assert Evening.warmth(from + 30, from, until, false) == 1;
    assert Evening.warmth(23 * 60, from, until, false) == 1 && Evening.warmth(3 * 60, from, until, false) == 1;
    assert Evening.warmth(until - 1, from, until, false) == 1 && Evening.warmth(until, from, until, false) == 0;
    assert Evening.warmth(12 * 60, from, until, false) == 0;
    // night (the night block, a dark room, a wind-down and its night) is always full warmth
    assert Evening.warmth(15 * 60, from, until, true) == 1;
    // a start after midnight that does not wrap
    assert Evening.warmth(90, 60, 420, false) == 1 && Evening.warmth(23 * 60, 60, 420, false) == 0;
    // the same start and end: never by the clock
    for (int m = 0; m < 1440; m += 15) assert Evening.warmth(m, from, from, false) == 0 : m;

    // theTintRunsFromWhiteToWarm
    assert Evening.tint(0) == 0xFFFFFFFF;
    assert Evening.tint(1) == Evening.WARM && Evening.tint(2) == Evening.WARM && Evening.tint(-1) == 0xFFFFFFFF;
    int half = Evening.tint(.5f);
    assert (half >>> 24) == 0xFF && (half >> 16 & 0xFF) == 0xFF;
    assert (half & 0xFF) > (Evening.WARM & 0xFF) && (half & 0xFF) < 0xFF;
    // warm: red stays, blue drops most
    assert (Evening.WARM >> 16 & 0xFF) == 0xFF && (Evening.WARM & 0xFF) < (Evening.WARM >> 8 & 0xFF);
    System.out.println("EveningTest passed");
  }
}
