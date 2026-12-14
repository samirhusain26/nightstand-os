package os.nightstand.app;

import java.time.Instant;

public final class UmbrellaLineTest {
  /** Weekdays, 7:00 to 9:00: the commute hours a new board starts with. */
  private static final int DAYS = 31, START = 420, END = 540;
  private static final long[] NONE = {};
  private static final String[] NO_KINDS = {};

  /** New York local time on a winter day (UTC-5) as epoch seconds. */
  private static long at(String date, int hour, int minute) {
    return Instant.parse(date + "T00:00:00Z").getEpochSecond() + (hour + 5) * 3600L + minute * 60L;
  }

  private static long tue(int hour, int minute) {
    return at("2026-11-24", hour, minute);
  }

  /** The line at `now` for the default hours, leaving now, 12-hour clock. */
  private static String line(long now, String kindNow, long[] starts, String... kinds) {
    return UmbrellaLine.text(now, DAYS, START, END, now, kindNow, starts, kinds, false);
  }

  private static void same(String expected, String actual) {
    assert expected == null ? actual == null : expected.equals(actual) : "expected " + expected + ", was " + actual;
  }

  public static void main(String[] args) {
    long now = tue(7, 10);
    long[] eightNine = {tue(8, 0), tue(9, 0)};

    // wet: rain, storm and snow, nothing else
    for (String kind : new String[] {"rain", "storm", "snow"}) assert UmbrellaLine.wet(kind) : kind;
    for (String kind : new String[] {"sun", "night", "cloud", "fog", "", null}) assert !UmbrellaLine.wet(kind) : kind;

    // no rain
    same(null, line(now, "cloud", eightNine, "cloud", "sun"));
    // rain later in the day: when the commute hours end, and in the afternoon
    same(null, line(now, "cloud", new long[] {tue(8, 0), tue(9, 0), tue(14, 0)}, "cloud", "rain", "rain"));
    // rain at leaving time
    same("Rain this hour, take the umbrella", line(now, "rain", eightNine, "cloud", "sun"));
    // rain in the next commute hour
    same("Rain around 8, take the umbrella", line(now, "cloud", eightNine, "rain", "sun"));
    same("Storm around 8, take the umbrella", line(now, "cloud", eightNine, "storm", "rain"));
    // snow
    same("Snow around 8, take the umbrella", line(now, "fog", eightNine, "snow", "snow"));
    same("Snow this hour, take the umbrella", line(now, "snow", eightNine, "rain", "rain"));
    // the first wet hour wins
    same("Snow around 8, take the umbrella", line(tue(7, 59), "cloud", eightNine, "snow", "rain"));
    // no forecast
    same(null, line(now, null, NONE, NO_KINDS));
    same(null, line(now, "", NONE, NO_KINDS));
    // the hourly list is missing but this hour is known
    same("Rain this hour, take the umbrella", line(now, "rain", NONE, NO_KINDS));
    // outside the morning window
    same(null, line(tue(6, 59), "rain", new long[] {tue(7, 0), tue(8, 0)}, "rain", "rain"));
    same(null, line(tue(9, 0), "rain", new long[] {tue(10, 0)}, "rain"));
    same("Rain this hour, take the umbrella", line(tue(7, 0), "rain", eightNine, "sun", "sun"));
    same("Rain this hour, take the umbrella", line(tue(8, 59), "rain", new long[] {tue(9, 0)}, "sun"));
    // a weekend
    long saturday = at("2026-11-28", 7, 10);
    same(null, line(saturday, "rain", new long[] {saturday + 3000}, "rain"));
    // the board's own leave time falls after the hours end: that hour counts too
    long late = tue(8, 55);
    long[] nine = {tue(9, 0), tue(10, 0)};
    same("Rain around 9, take the umbrella",
        UmbrellaLine.text(late, DAYS, START, END, tue(9, 2), "cloud", nine, new String[] {"rain", "rain"}, false));
    same(null, UmbrellaLine.text(late, DAYS, START, END, tue(8, 57), "cloud", nine, new String[] {"rain", "rain"}, false));
    same(null, UmbrellaLine.text(late, DAYS, START, END, tue(9, 2), "cloud", nine, new String[] {"sun", "rain"}, false));
    // 24-hour clock
    same("Rain around 08:00, take the umbrella",
        UmbrellaLine.text(now, DAYS, START, END, now, "cloud", eightNine, new String[] {"rain", "sun"}, true));
    same("Rain this hour, take the umbrella",
        UmbrellaLine.text(now, DAYS, START, END, now, "rain", eightNine, new String[] {"sun", "sun"}, true));
    // twelve is 12, not 0
    same("Rain around 12, take the umbrella", UmbrellaLine.text(tue(11, 10), DAYS, 660, 780, tue(11, 10), "cloud",
        new long[] {tue(12, 0)}, new String[] {"rain"}, false));
    same("Rain around 12:00, take the umbrella", UmbrellaLine.text(tue(11, 10), DAYS, 660, 780, tue(11, 10), "cloud",
        new long[] {tue(12, 0)}, new String[] {"rain"}, true));
    // no day picked, or the same start and end: no commute hours, no line
    same(null, UmbrellaLine.text(now, 0, START, END, now, "rain", NONE, NO_KINDS, false));
    same(null, UmbrellaLine.text(now, DAYS, START, START, now, "rain", NONE, NO_KINDS, false));
    // hours that wrap midnight (22:00 to 2:00): Tuesday night runs into Wednesday
    long night = tue(23, 30), midnight = tue(24, 0);
    same("Rain around 12, take the umbrella", UmbrellaLine.text(night, DAYS, 1320, 120, night, "cloud",
        new long[] {midnight, midnight + 3600}, new String[] {"rain", "sun"}, false));
    same("Rain around 00:00, take the umbrella", UmbrellaLine.text(night, DAYS, 1320, 120, night, "cloud",
        new long[] {midnight, midnight + 3600}, new String[] {"rain", "sun"}, true));
    same("Rain around 1, take the umbrella", UmbrellaLine.text(night, DAYS, 1320, 120, night, "cloud",
        new long[] {midnight, midnight + 3600, midnight + 7200}, new String[] {"sun", "rain", "rain"}, false));
    same(null, UmbrellaLine.text(night, DAYS, 1320, 120, night, "cloud",
        new long[] {midnight, midnight + 3600, midnight + 7200}, new String[] {"sun", "sun", "rain"}, false));
    same("Rain this hour, take the umbrella", UmbrellaLine.text(midnight + 1800, DAYS, 1320, 120, midnight + 1800,
        "rain", NONE, NO_KINDS, false));
    // the glyph is drawable path data
    assert UmbrellaLine.ICON.startsWith("m") || UmbrellaLine.ICON.startsWith("M");
    System.out.println("UmbrellaLineTest passed");
  }
}
