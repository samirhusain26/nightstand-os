package os.nightstand.app;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Which scene the board is in, from a short fixed rule list where the first match wins (research
 * screen-scheduling.md, section 4): an override, the night after a wind-down, the night hours
 * (later on Friday and Saturday nights), the wind-down block before them, a dark room, Subway on
 * weekday mornings, else Home. Minutes after midnight and weekdays (0 = Monday, the chime's bits)
 * in New York; ends are wall-clock times worked out with the zone. Pure, so the policy suite runs it.
 */
final class ScenePolicy {
  static final int HOME = 0, COMMUTE = 1, WIND_DOWN = 2, NIGHT = 3;
  /** ScreenHost.HOME, SUBWAY and MUSIC (ScreenHost is a View, out of reach of the policy suite). */
  static final int PAGE_HOME = 0, PAGE_SUBWAY = 1, PAGE_MUSIC = 2;
  static final String NIGHT_NOW = "night", DAY_OFF = "dayOff";
  static final long CHANGE_IDLE_MS = 2 * 60_000L, IDLE_MS = 5 * 60_000L, NIGHT_NOW_MAX_MS = 24 * 3_600_000L;
  private static final int WEEKEND = 1 << 4 | 1 << 5, EVERY_DAY = 127; // the nights that start on Friday and Saturday

  /** The rows of Settings → Schedule; the initial values are the board's defaults. */
  static final class Rules {
    boolean dim = true;
    String trigger = "either";
    int nightStart = 22 * 60, nightEnd = 6 * 60;
    boolean weekend = true;
    int weekendStart = 23 * 60, weekendEnd = 7 * 60 + 30;
    boolean commute = true;
    int commuteDays = 31, commuteStart = 6 * 60 + 30, commuteEnd = 9 * 60 + 30;
    boolean windDown;
    int windDownMin = 30;
  }

  private ScenePolicy() {}

  /** override: "", NIGHT_NOW or DAY_OFF, already checked against its end. afterWindDown: WindDown.night. */
  static int decide(Rules r, int minute, int weekday, Float lux, String override, boolean afterWindDown) {
    if (NIGHT_NOW.equals(override) || afterWindDown) return NIGHT;
    if (r.dim && !"dark".equals(r.trigger) && inNight(r, minute, weekday)) return NIGHT;
    if (r.windDown && inWindDown(r, minute, weekday)) return WIND_DOWN;
    if (r.dim && !"schedule".equals(r.trigger) && lux != null && lux < NightPolicy.DARK_LUX) return NIGHT;
    if (r.commute && !DAY_OFF.equals(override) && inWindow(minute, weekday, r.commuteDays, r.commuteStart, r.commuteEnd))
      return COMMUTE;
    return HOME;
  }

  /** In [start, end) on a day in days; a window that wraps midnight belongs to the day it starts. */
  static boolean inWindow(int minute, int weekday, int days, int start, int end) {
    boolean today = (days & 1 << weekday) != 0, yesterday = (days & 1 << (weekday + 6) % 7) != 0;
    if (start < end) return today && minute >= start && minute < end;
    if (start > end) return today && minute >= start || yesterday && minute < end;
    return false;
  }

  private static int weekendDays(Rules r) {
    return r.weekend ? WEEKEND : 0;
  }

  private static boolean inNight(Rules r, int minute, int weekday) {
    int weekend = weekendDays(r);
    return inWindow(minute, weekday, EVERY_DAY & ~weekend, r.nightStart, r.nightEnd)
        || inWindow(minute, weekday, weekend, r.weekendStart, r.weekendEnd);
  }

  /** The wind-down's length just before the night starts; one that starts the evening before shifts its days back. */
  private static boolean inWindDown(Rules r, int minute, int weekday) {
    int weekend = weekendDays(r);
    return before(minute, weekday, EVERY_DAY & ~weekend, r.nightStart, r.windDownMin)
        || before(minute, weekday, weekend, r.weekendStart, r.windDownMin);
  }

  private static boolean before(int minute, int weekday, int days, int start, int length) {
    int from = start - Math.max(1, Math.min(length, 1439));
    if (from >= 0) return inWindow(minute, weekday, days, from, start);
    int earlier = (days >> 1 | (days & 1) << 6) & EVERY_DAY;
    return inWindow(minute, weekday, earlier, from + 1440, start);
  }

  static int weekday(Calendar time) {
    return (time.get(Calendar.DAY_OF_WEEK) + 5) % 7;
  }

  static int page(int scene) {
    return scene == COMMUTE ? PAGE_SUBWAY : PAGE_HOME;
  }

  /**
   * The page to show now, or -1. held: an alarm rings, is snoozed, or was stopped by hand a few
   * minutes ago (Subway stays). changed: the scene is new since the board last went to its page.
   */
  static int move(int current, int scene, boolean changed, long idleMs, boolean held, boolean musicPlaying) {
    int target = page(scene);
    if (target == current || held || current == PAGE_MUSIC && musicPlaying) return -1;
    return idleMs >= (changed ? CHANGE_IDLE_MS : IDLE_MS) ? target : -1;
  }

  /** The block starts its wind-down once: not over a running one, nor again after a stop by hand in the same block. */
  static boolean startWindDown(int scene, boolean running, long lastStart, long now, long lengthMs) {
    return scene == WIND_DOWN && !running && now - lastStart >= lengthMs;
  }

  /** Night now: until the night that holds now ends, or else the next one; never more than a day. */
  static long nightNowUntil(Rules r, long now, TimeZone zone) {
    return Math.min(nightEnd(r, now, zone), now + NIGHT_NOW_MAX_MS);
  }

  static long midnightAfter(long now, TimeZone zone) {
    return at(now, zone, 1, 0);
  }

  /** The end of the first night (by the rows' hours) that ends after now. */
  private static long nightEnd(Rules r, long now, TimeZone zone) {
    Calendar c = Calendar.getInstance(zone);
    c.setTimeInMillis(now);
    int today = weekday(c);
    for (int d = -1; d <= 1; d++) {
      boolean weekend = (weekendDays(r) & 1 << (today + d + 7) % 7) != 0;
      int start = weekend ? r.weekendStart : r.nightStart, end = weekend ? r.weekendEnd : r.nightEnd;
      if (start == end) continue;
      long to = at(now, zone, d + (end < start ? 1 : 0), end);
      if (to > now) return to;
    }
    return Long.MAX_VALUE;
  }

  /** That wall-clock minute, days after now's date; a minute the spring change skips comes out an hour later. */
  private static long at(long now, TimeZone zone, int days, int minute) {
    Calendar c = Calendar.getInstance(zone);
    c.setTimeInMillis(now);
    c.add(Calendar.DAY_OF_MONTH, days);
    c.set(Calendar.HOUR_OF_DAY, minute / 60);
    c.set(Calendar.MINUTE, minute % 60);
    c.set(Calendar.SECOND, 0);
    c.set(Calendar.MILLISECOND, 0);
    return c.getTimeInMillis();
  }
}
