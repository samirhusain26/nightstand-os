package os.nightstand.app;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;

public final class GentleWakeTest {
  private static final long MIN = 60_000L, BIRDS = GentleWake.BIRDS_MS, BUILD = GentleWake.BUILD_MS;

  private static long at(String local) {
    return ZonedDateTime.of(java.time.LocalDateTime.parse(local), Alarms.ZONE).toInstant().toEpochMilli();
  }

  private static long utc(String instant) {
    return Instant.parse(instant).toEpochMilli();
  }

  private static List<Alarms.Alarm> daily(int hour, int minute) {
    return List.of(new Alarms.Alarm(1, hour, minute, 0b1111111, true));
  }

  private static boolean near(float a, float b, float within) {
    return Math.abs(a - b) <= within;
  }

  public static void main(String[] args) {
    // theBirdsongFadesInFromSilenceToAThirdOverFiveMinutes
    assert BIRDS == 5 * MIN && GentleWake.BIRDS_TOP == 1 / 3f;
    assert GentleWake.birds(1, BIRDS + 1) == 0 && GentleWake.birds(1, 60 * MIN) == 0 : "silent before its five minutes";
    float first = GentleWake.birds(1, BIRDS);
    assert near(first, GentleWake.BIRDS_TOP * GentleWake.BIRDS_START, 1e-6f) && first > 0 && first < .011f : first;
    assert GentleWake.birds(1, 0) == GentleWake.BIRDS_TOP : GentleWake.birds(1, 0);
    assert GentleWake.birds(1, -MIN) == GentleWake.BIRDS_TOP : "held at its top once the alarm's time has come";
    // Each half minute multiplies the level by the same factor, which is how the ear hears an even rise.
    float factor = GentleWake.birds(1, BIRDS - 30_000) / first;
    assert factor > 1.3f && factor < 1.5f : factor;
    for (long left = BIRDS; left >= 30_000; left -= 30_000) {
      float step = GentleWake.birds(1, left - 30_000) / GentleWake.birds(1, left);
      assert near(step, factor, .001f) : left + " " + step;
    }
    assert near(GentleWake.birds(1, 4 * MIN) / GentleWake.birds(1, 5 * MIN), 2, .01f) : "a minute doubles it";
    for (long left = BIRDS; left > -5_000; left -= 1000)
      assert GentleWake.birds(1, left - 1000) >= GentleWake.birds(1, left) : "never falls, at " + left;
    // It is a share of the alarm's volume, whatever that is set to.
    for (long left : new long[] {BIRDS, 3 * MIN, 1, 0})
      assert near(GentleWake.birds(.6f, left), .6f * GentleWake.birds(1, left), 1e-6f) : left;
    assert GentleWake.birds(-1, MIN) == 0 && GentleWake.birds(Float.NaN, MIN) == 0;
    assert GentleWake.birds(7, 0) == GentleWake.BIRDS_TOP : "a volume above full counts as full";

    // theToneBuildsFromNearSilenceToFullInEvenSteps
    assert BUILD == 90_000L;
    assert GentleWake.tone(1, BUILD, 0) == GentleWake.QUIET && GentleWake.QUIET > 0 && GentleWake.QUIET <= .02f : "near silence";
    assert GentleWake.tone(1, BUILD, BUILD) == 1 && GentleWake.tone(1, BUILD, 10 * BUILD) == 1;
    float up = GentleWake.tone(1, BUILD, 5000) / GentleWake.tone(1, BUILD, 0);
    assert up > 1.2f && up < 1.3f : up;
    for (long t = 0; t < BUILD; t += 5000) {
      float step = GentleWake.tone(1, BUILD, t + 5000) / GentleWake.tone(1, BUILD, t);
      assert near(step, up, .001f) : t + " " + step;
    }
    assert near(GentleWake.tone(1, BUILD, 15_000) / GentleWake.tone(1, BUILD, 0), 2, .01f) : "fifteen seconds double it";
    for (long t = -2000; t < BUILD + 2000; t += 500) {
      assert GentleWake.tone(1, BUILD, t + 500) >= GentleWake.tone(1, BUILD, t) : "never falls, at " + t;
      assert GentleWake.tone(.7f, BUILD, t) <= .7f : "never past the chosen volume, at " + t;
    }
    for (long t : new long[] {0, 30_000, 89_999, BUILD})
      assert near(GentleWake.tone(.5f, BUILD, t), .5f * GentleWake.tone(1, BUILD, t), 1e-6f) : t;
    assert GentleWake.tone(.8f, 0, 0) == .8f : "no build: the chosen volume at once";
    assert GentleWake.tone(1, BUILD, -5000) == GentleWake.QUIET : "a time before the start counts as the start";
    assert GentleWake.tone(-1, BUILD, 0) == 0 && GentleWake.tone(Float.NaN, BUILD, BUILD) == 0 && GentleWake.tone(3, 0, 0) == 1;
    // Slower than the old build, which began at 30 % and was full after 30 s.
    assert GentleWake.tone(1, BUILD, 0) < .3f / 10 && GentleWake.tone(1, BUILD, 30_000) < .1f;

    // howEarlyTheRingScreenOpens: for the sunrise, or five minutes for the birdsong alone.
    assert GentleWake.lead(0, true) == BIRDS && GentleWake.lead(0, false) == 0;
    assert GentleWake.lead(5 * MIN, true) == 5 * MIN && GentleWake.lead(15 * MIN, true) == 15 * MIN;
    assert GentleWake.lead(30 * MIN, true) == 30 * MIN && GentleWake.lead(30 * MIN, false) == 30 * MIN;
    long alone = GentleWake.lead(0, true);

    // theSpringForwardNight: on 2027-03-14 the clock goes from 2:00 to 3:00. The 3:02 alarm rings at 07:02Z, and with
    // Sunrise Off its birdsong starts five real minutes before, while the clock still says 1:57.
    long springRing = Alarms.nextTrigger(daily(3, 2), at("2027-03-14T00:30"));
    assert springRing == utc("2027-03-14T07:02:00Z") : Instant.ofEpochMilli(springRing);
    long springStart = Alarms.sunriseStart(springRing, alone, 0);
    assert springStart == utc("2027-03-14T06:57:00Z") : Instant.ofEpochMilli(springStart);
    assert Instant.ofEpochMilli(springStart).atZone(Alarms.ZONE).toLocalTime().equals(LocalTime.of(1, 57));
    long jump = utc("2027-03-14T07:00:00Z");
    assert GentleWake.birds(1, springRing - jump) == GentleWake.birds(1, 2 * MIN);
    // The sound does not leap when the clock does.
    assert GentleWake.birds(1, springRing - jump - 1000) / GentleWake.birds(1, springRing - jump + 1000) < 1.03f;
    // The 2:30 alarm, a time that night does not have, rings at 3:30 with its birdsong from 3:25, once.
    long missing = Alarms.nextTrigger(daily(2, 30), at("2027-03-14T01:00"));
    assert missing == utc("2027-03-14T07:30:00Z") && Alarms.sunriseStart(missing, alone, 0) == utc("2027-03-14T07:25:00Z");
    assert Alarms.nextTrigger(daily(2, 30), missing) == utc("2027-03-15T06:30:00Z");

    // theFallBackNight: on 2026-11-01 the hour from 1:00 to 2:00 happens twice. The 1:02 alarm rings at the first
    // (05:02Z) after five real minutes of birdsong; the second 1:02 brings neither a ring nor a note.
    long fallRing = Alarms.nextTrigger(daily(1, 2), at("2026-11-01T00:00"));
    assert fallRing == utc("2026-11-01T05:02:00Z") : Instant.ofEpochMilli(fallRing);
    assert Alarms.sunriseStart(fallRing, alone, 0) == utc("2026-11-01T04:57:00Z");
    long dayAfter = Alarms.nextTrigger(daily(1, 2), fallRing), secondPass = utc("2026-11-01T06:02:00Z");
    assert dayAfter == utc("2026-11-02T06:02:00Z") : Instant.ofEpochMilli(dayAfter);
    assert GentleWake.birds(1, dayAfter - secondPass) == 0 && Alarms.sunriseStart(dayAfter, alone, 0) > secondPass;
    // The first alarm after the repeated hour, 2:02, has its birdsong while the clock says 1:57 for the second time.
    long twoOhTwo = Alarms.nextTrigger(daily(2, 2), at("2026-11-01T00:00"));
    assert twoOhTwo == utc("2026-11-01T07:02:00Z") && Alarms.sunriseStart(twoOhTwo, alone, 0) == utc("2026-11-01T06:57:00Z");

    // anAlarmNearerThanFiveMinutesStartsPartWay: two minutes to go, its start is already past, and it is not at the top.
    long now = at("2026-12-14T06:28"), ring = at("2026-12-14T06:30");
    assert Alarms.sunriseStart(ring, alone, 0) < now;
    float partWay = GentleWake.birds(1, ring - now);
    assert near(partWay, .0833f, .003f) && partWay > first && partWay < GentleWake.BIRDS_TOP : partWay;
    // Under a sunrise the five minutes are its last ones: the screen opens for the sunrise, the birdsong joins later.
    assert Alarms.sunriseStart(ring, GentleWake.lead(30 * MIN, true), 0) == at("2026-12-14T06:00");
    assert GentleWake.birds(1, ring - at("2026-12-14T06:10")) == 0 && GentleWake.birds(1, ring - at("2026-12-14T06:26")) > 0;

    // upAfterAStopByHand: for Alarms.AWAKE_MS no screen opens, so no birdsong either; a ring is never put off.
    long upUntil = at("2026-12-14T06:31") + Alarms.AWAKE_MS;
    assert Alarms.sunriseStart(at("2026-12-14T06:35"), alone, upUntil) == at("2026-12-14T06:35");
    assert Alarms.sunriseStart(at("2026-12-14T06:45"), alone, upUntil) == at("2026-12-14T06:41");
    assert Alarms.sunriseStart(at("2026-12-14T07:30"), alone, upUntil) == at("2026-12-14T07:25");
    System.out.println("GentleWakeTest passed");
  }
}
