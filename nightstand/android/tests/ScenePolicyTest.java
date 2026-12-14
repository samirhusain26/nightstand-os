package os.nightstand.app;

import java.util.Calendar;
import java.util.TimeZone;

public final class ScenePolicyTest {
  private static final TimeZone NY = TimeZone.getTimeZone("America/New_York");
  private static final int MON = 0, THU = 3, FRI = 4, SAT = 5, SUN = 6;
  private static final long MIN = 60_000L, HOUR = 60 * MIN;
  private static final int HOME = ScenePolicy.HOME, COMMUTE = ScenePolicy.COMMUTE, WIND = ScenePolicy.WIND_DOWN,
      NIGHT = ScenePolicy.NIGHT;

  public static void main(String[] args) {
    oldSettingsBehaveAsBefore();
    weekdayMornings();
    weekendNights();
    windDownBlock();
    overrides();
    alarms();
    pageMoves();
    windDownOncePerBlock();
    endTimes();
    daylightSaving();
    System.out.println("ScenePolicyTest passed");
  }

  private static ScenePolicy.Rules plain() {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    r.commute = false;
    r.weekend = false;
    return r;
  }

  private static int at(ScenePolicy.Rules r, int day, int h, int m, Float lux) {
    return ScenePolicy.decide(r, h * 60 + m, day, lux, "", false);
  }

  private static int at(ScenePolicy.Rules r, int day, int h, int m) {
    return at(r, day, h, m, 250f);
  }

  /** Without the new rows the night is exactly NightPolicy.isNight, every minute, sensor and trigger. */
  private static void oldSettingsBehaveAsBefore() {
    for (String trigger : new String[] {"schedule", "dark", "either"})
      for (int[] window : new int[][] {{22 * 60, 6 * 60}, {0, 120}, {21 * 60, 23 * 60}})
        for (Float lux : new Float[] {null, 1f, 3f, 250f})
          for (int day = 0; day < 7; day++)
            for (int m = 0; m < 1440; m++) {
              ScenePolicy.Rules r = plain();
              r.trigger = trigger;
              r.nightStart = window[0];
              r.nightEnd = window[1];
              boolean night = NightPolicy.isNight(m, window[0], window[1], lux, trigger);
              int scene = ScenePolicy.decide(r, m, day, lux, "", false);
              assert (scene == NIGHT) == night : trigger + " " + m + " " + lux;
              assert scene == NIGHT || scene == HOME;
            }
    ScenePolicy.Rules off = plain();
    off.dim = false;
    assert at(off, MON, 23, 0, 1f) == HOME : "the bedside clock switched off";
  }

  private static void weekdayMornings() {
    ScenePolicy.Rules r = new ScenePolicy.Rules(); // as the board ships
    assert r.commute && r.commuteDays == 31 && r.commuteStart == 390 && r.commuteEnd == 570;
    assert at(r, MON, 6, 29) == HOME;
    assert at(r, MON, 6, 30) == COMMUTE;
    assert at(r, FRI, 9, 29) == COMMUTE;
    assert at(r, MON, 9, 30) == HOME;
    assert at(r, SUN, 8, 0) == HOME : "no Subway at the weekend";
    assert at(r, SAT, 7, 0) == NIGHT : "the weekend lie-in";
    assert at(r, MON, 7, 0, null) == COMMUTE : "no reading yet is not dark";
    assert at(r, MON, 7, 0, 1f) == NIGHT : "a dark room keeps the night";
    r.trigger = "schedule";
    assert at(r, MON, 7, 0, 1f) == COMMUTE;
    r = new ScenePolicy.Rules();
    r.nightEnd = 7 * 60;
    assert at(r, MON, 6, 45) == NIGHT : "the night hours beat the morning";
    assert at(r, MON, 7, 0) == COMMUTE;
    r.commuteDays = 1 << SUN;
    assert at(r, MON, 7, 0) == HOME && at(r, SUN, 8, 0) == COMMUTE;
    r.commuteStart = 23 * 60; // a window that wraps midnight belongs to the day it starts
    r.commuteEnd = 60;
    assert at(r, SUN, 23, 30) == NIGHT : "inside the night hours";
    r.trigger = "dark";
    assert at(r, SUN, 23, 30) == COMMUTE && at(r, MON, 0, 30) == COMMUTE && at(r, SAT, 0, 30) == HOME;
  }

  private static void weekendNights() {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    assert r.weekend && r.weekendStart == 23 * 60 && r.weekendEnd == 7 * 60 + 30;
    assert at(r, THU, 22, 0) == NIGHT;
    assert at(r, FRI, 5, 59) == NIGHT && at(r, FRI, 6, 0) == HOME : "Thursday night ends at the weeknight time";
    assert at(r, FRI, 22, 0) == HOME && at(r, FRI, 22, 59) == HOME;
    assert at(r, FRI, 23, 0) == NIGHT;
    assert at(r, SAT, 7, 29) == NIGHT && at(r, SAT, 7, 30) == HOME;
    assert at(r, SAT, 22, 30) == HOME && at(r, SAT, 23, 0) == NIGHT;
    assert at(r, SUN, 7, 29) == NIGHT && at(r, SUN, 7, 30) == HOME;
    assert at(r, SUN, 22, 0) == NIGHT : "Sunday night keeps the weeknight hours";
    assert at(r, MON, 5, 59) == NIGHT && at(r, MON, 6, 0) == HOME;
    r.weekend = false;
    assert at(r, FRI, 22, 0) == NIGHT && at(r, SAT, 6, 0) == HOME;
  }

  private static void windDownBlock() {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    assert !r.windDown && r.windDownMin == 30 : "off until someone turns it on";
    assert at(r, MON, 21, 45) == HOME;
    r.windDown = true;
    assert at(r, MON, 21, 29) == HOME;
    assert at(r, MON, 21, 30) == WIND && at(r, MON, 21, 59) == WIND;
    assert at(r, MON, 22, 0) == NIGHT;
    assert at(r, FRI, 22, 0) == HOME && at(r, FRI, 22, 30) == WIND && at(r, FRI, 23, 0) == NIGHT;
    assert at(r, SUN, 21, 30) == WIND;
    assert at(r, MON, 21, 40, 1f) == WIND : "a dark room does not skip the wind-down";
    r.windDownMin = 60;
    assert at(r, MON, 21, 0) == WIND;
    r.dim = false; // the wind-down's timing comes from the night hours even with the bedside clock off
    assert at(r, MON, 21, 0) == WIND && at(r, MON, 22, 0) == HOME;
    r = new ScenePolicy.Rules(); // a block that wraps midnight
    r.windDown = true;
    r.weekend = false;
    r.nightStart = 15;
    assert at(r, SUN, 23, 44) == HOME && at(r, SUN, 23, 45) == WIND && at(r, MON, 0, 10) == WIND;
    assert at(r, MON, 0, 15) == NIGHT;
  }

  private static void overrides() {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    assert ScenePolicy.decide(r, 15 * 60, MON, 250f, ScenePolicy.NIGHT_NOW, false) == NIGHT;
    assert ScenePolicy.decide(r, 7 * 60, MON, 250f, ScenePolicy.NIGHT_NOW, false) == NIGHT;
    r.dim = false;
    assert ScenePolicy.decide(r, 15 * 60, MON, 250f, ScenePolicy.NIGHT_NOW, false) == NIGHT : "also with the clock off";
    r = new ScenePolicy.Rules();
    assert ScenePolicy.decide(r, 7 * 60, MON, 250f, ScenePolicy.DAY_OFF, false) == HOME;
    assert ScenePolicy.decide(r, 23 * 60, MON, 250f, ScenePolicy.DAY_OFF, false) == NIGHT : "a day off keeps the night";
    assert ScenePolicy.decide(r, 15 * 60, MON, 250f, "", true) == NIGHT : "the night after a wind-down";
  }

  private static void alarms() {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    // An alarm inside the night block: the scene is night, but the ring is never covered and nothing moves.
    int scene = at(r, MON, 5, 30);
    assert scene == NIGHT;
    assert NightPolicy.overlayFor(scene == NIGHT, true, false) == NightPolicy.NONE;
    assert ScenePolicy.move(0, scene, true, HOUR, true, false) == -1;
    // Stopped by hand at 5:30: Subway is held (P6's ten minutes), whatever the scene says.
    assert ScenePolicy.move(ScenePolicy.PAGE_SUBWAY, scene, true, HOUR, true, false) == -1;
    // Snooze across a block boundary: snoozed at 6:25 (home), rings again at 6:34 (commute). Held while it
    // rings and for the minutes after a stop; then Subway is already in front, so nothing moves.
    assert at(r, MON, 6, 25) == HOME && at(r, MON, 6, 34) == COMMUTE;
    assert ScenePolicy.move(ScenePolicy.PAGE_HOME, COMMUTE, true, 9 * MIN, true, false) == -1;
    assert ScenePolicy.move(ScenePolicy.PAGE_SUBWAY, COMMUTE, true, 30 * MIN, false, false) == -1;
    // Stopped at 9:25 (Subway held for ten minutes): the block ends at 9:30, Home comes once the hold is over.
    assert ScenePolicy.move(ScenePolicy.PAGE_SUBWAY, HOME, true, 3 * MIN, true, false) == -1;
    assert ScenePolicy.move(ScenePolicy.PAGE_SUBWAY, HOME, true, 3 * MIN, false, false) == ScenePolicy.PAGE_HOME;
  }

  private static void pageMoves() {
    assert ScenePolicy.page(COMMUTE) == ScenePolicy.PAGE_SUBWAY;
    for (int s : new int[] {HOME, WIND, NIGHT}) assert ScenePolicy.page(s) == ScenePolicy.PAGE_HOME;
    int home = ScenePolicy.PAGE_HOME, subway = ScenePolicy.PAGE_SUBWAY, music = ScenePolicy.PAGE_MUSIC;
    assert ScenePolicy.move(home, COMMUTE, true, 2 * MIN, false, false) == subway : "a change, two minutes untouched";
    assert ScenePolicy.move(home, COMMUTE, true, 2 * MIN - 1, false, false) == -1 : "never under a finger";
    assert ScenePolicy.move(home, COMMUTE, false, 5 * MIN - 1, false, false) == -1;
    assert ScenePolicy.move(home, COMMUTE, false, 5 * MIN, false, false) == subway : "back after five minutes";
    assert ScenePolicy.move(3, HOME, false, 5 * MIN, false, false) == home : "the Clock page too";
    assert ScenePolicy.move(subway, COMMUTE, true, HOUR, false, false) == -1;
    assert ScenePolicy.move(music, HOME, true, HOUR, false, true) == -1 : "music playing stays in front";
    assert ScenePolicy.move(music, HOME, true, HOUR, false, false) == home;
    assert ScenePolicy.move(home, COMMUTE, true, HOUR, true, false) == -1 : "an alarm holds the page";
  }

  private static void windDownOncePerBlock() {
    long now = 1_000 * HOUR, len = 30 * MIN;
    assert ScenePolicy.startWindDown(WIND, false, 0, now, len);
    assert !ScenePolicy.startWindDown(HOME, false, 0, now, len);
    assert !ScenePolicy.startWindDown(WIND, true, 0, now, len) : "a running one is not restarted";
    assert !ScenePolicy.startWindDown(WIND, false, now - 29 * MIN, now, len) : "stopped by hand in this block";
    assert ScenePolicy.startWindDown(WIND, false, now - 24 * HOUR, now, len) : "tomorrow's block";
  }

  private static long at(int y, int month, int d, int h, int m) {
    Calendar c = Calendar.getInstance(NY);
    c.clear();
    c.set(y, month - 1, d, h, m);
    return c.getTimeInMillis();
  }

  private static int[] local(long t) {
    Calendar c = Calendar.getInstance(NY);
    c.setTimeInMillis(t);
    return new int[] {c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)};
  }

  private static void endTimes() {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    Calendar monday = Calendar.getInstance(NY);
    monday.setTimeInMillis(at(2026, 12, 14, 12, 0));
    assert ScenePolicy.weekday(monday) == MON;
    monday.setTimeInMillis(at(2026, 12, 20, 12, 0));
    assert ScenePolicy.weekday(monday) == SUN;
    assert ScenePolicy.nightNowUntil(r, at(2026, 12, 14, 21, 0), NY) == at(2026, 12, 15, 6, 0);
    assert ScenePolicy.nightNowUntil(r, at(2026, 12, 14, 3, 0), NY) == at(2026, 12, 14, 6, 0);
    long seven = at(2026, 12, 14, 7, 0);
    assert ScenePolicy.nightNowUntil(r, seven, NY) == at(2026, 12, 15, 6, 0) : "after the night: the next one";
    ScenePolicy.Rules none = plain();
    none.nightStart = none.nightEnd = 0;
    assert ScenePolicy.nightNowUntil(none, seven, NY) == seven + ScenePolicy.NIGHT_NOW_MAX_MS : "at most a day";
    assert ScenePolicy.nightNowUntil(r, at(2026, 12, 18, 21, 0), NY) == at(2026, 12, 19, 7, 30) : "Friday night";
    assert ScenePolicy.midnightAfter(seven, NY) == at(2026, 12, 15, 0, 0);
    assert ScenePolicy.midnightAfter(at(2026, 12, 14, 0, 0), NY) == at(2026, 12, 15, 0, 0);
  }

  /** 2026-03-08 has no 2:00 to 3:00; on 2026-11-01 1:00 to 2:00 happens twice. Ends are wall-clock times. */
  private static void daylightSaving() {
    ScenePolicy.Rules r = new ScenePolicy.Rules();
    // Saturday night into the spring change: 11 pm to 7:30 is only 7.5 hours.
    long sat = at(2026, 3, 7, 23, 30), end = ScenePolicy.nightNowUntil(r, sat, NY);
    assert java.util.Arrays.equals(local(end), new int[] {8, 7, 30}) && end - sat == 7 * HOUR;
    // ... and into the autumn change it is 9.
    sat = at(2026, 10, 31, 23, 30);
    end = ScenePolicy.nightNowUntil(r, sat, NY);
    assert java.util.Arrays.equals(local(end), new int[] {1, 7, 30}) && end - sat == 9 * HOUR;
    // The day off ends at midnight on a 23- and a 25-hour day.
    assert ScenePolicy.midnightAfter(at(2026, 3, 8, 0, 30), NY) - at(2026, 3, 8, 0, 30) == 22 * HOUR + 30 * MIN;
    assert ScenePolicy.midnightAfter(at(2026, 11, 1, 0, 30), NY) - at(2026, 11, 1, 0, 30) == 24 * HOUR + 30 * MIN;
    // A night ending inside the missing hour ends at the first minute that exists after it, never before.
    ScenePolicy.Rules odd = plain();
    odd.nightEnd = 2 * 60 + 30;
    long one = at(2026, 3, 8, 1, 0);
    end = ScenePolicy.nightNowUntil(odd, one, NY);
    assert local(end)[1] == 3 && end > one && end - one <= 90 * MIN;
    // ... and the scene, read on the clock, agrees: 1:59 is night, 3:00 is not.
    assert ScenePolicy.decide(odd, 119, SUN, 250f, "", false) == NIGHT;
    assert ScenePolicy.decide(odd, 180, SUN, 250f, "", false) == HOME;
    // A night ending inside the repeated hour: the clock reads night again from 1:00 to 1:30 the second
    // time round, so Night now lasts to the second 1:30, when the night is over for good.
    odd.nightEnd = 90;
    long half = at(2026, 11, 1, 0, 30);
    end = ScenePolicy.nightNowUntil(odd, half, NY);
    assert local(end)[1] == 1 && local(end)[2] == 30 && end - half == 2 * HOUR;
    // The scene reads the wall clock, the same both times round.
    for (int m = 60; m < 120; m++) assert ScenePolicy.decide(odd, m, SUN, 250f, "", false) == (m < 90 ? NIGHT : HOME);
  }
}
