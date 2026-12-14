package os.nightstand.app;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class AlarmsTest {
  private static final int WEEKDAYS = 0b0011111, DAILY = 0b1111111;

  private static long at(String local) {
    return ZonedDateTime.of(java.time.LocalDateTime.parse(local), Alarms.ZONE).toInstant().toEpochMilli();
  }

  private static Alarms.Alarm alarm(int id, int h, int m, int days) {
    return new Alarms.Alarm(id, h, m, days, true);
  }

  public static void main(String[] args) {
    // weekdayAlarmSkipsWeekend: Friday 2026-12-04 08:00 → Monday 07:00.
    assert Alarms.nextTrigger(List.of(alarm(1, 7, 0, WEEKDAYS)), at("2026-12-04T08:00")) == at("2026-12-07T07:00");
    // ... and Friday before 07:00 still rings Friday.
    assert Alarms.nextTrigger(List.of(alarm(1, 7, 0, WEEKDAYS)), at("2026-12-04T06:59")) == at("2026-12-04T07:00");

    // onceAlarmTomorrowIfPassed
    assert Alarms.nextTrigger(List.of(alarm(2, 7, 0, 0)), at("2026-12-06T07:30")) == at("2026-12-07T07:00");
    assert Alarms.nextTrigger(List.of(alarm(2, 7, 0, 0)), at("2026-12-06T06:30")) == at("2026-12-06T07:00");

    // disabledIgnored
    assert Alarms.nextTrigger(List.of(new Alarms.Alarm(3, 7, 0, DAILY, false)), at("2026-12-06T06:00")) == null;
    assert Alarms.nextTrigger(Collections.emptyList(), 0) == null;

    // earliestOfSeveral
    List<Alarms.Alarm> several = Arrays.asList(alarm(4, 9, 30, 0b1100000), alarm(5, 7, 0, WEEKDAYS), alarm(6, 6, 45, 0));
    long sat = at("2026-12-05T20:00");
    assert Alarms.nextTrigger(several, sat) == at("2026-12-06T06:45");
    assert Alarms.dueAt(several, at("2026-12-06T06:45")).id == 6;
    assert Alarms.dueAt(several, at("2026-12-06T09:30")).id == 4;
    assert Alarms.dueAt(several, at("2026-12-06T09:31")) == null;

    // springForwardSkipsMissingMinute: 02:30 doesn't exist on 2027-03-14; the ring lands at 03:30 EDT.
    long spring = Alarms.nextTrigger(List.of(alarm(7, 2, 30, DAILY)), at("2027-03-14T01:00"));
    assert spring == Instant.parse("2027-03-14T07:30:00Z").toEpochMilli() : Instant.ofEpochMilli(spring);

    // fallBackRingsOnce: 01:30 happens twice on 2026-11-01; ring at the first, then not again that night.
    long first = Alarms.nextTrigger(List.of(alarm(8, 1, 30, DAILY)), at("2026-11-01T00:00"));
    assert first == Instant.parse("2026-11-01T05:30:00Z").toEpochMilli() : Instant.ofEpochMilli(first);
    long after = Alarms.nextTrigger(List.of(alarm(8, 1, 30, DAILY)), first);
    assert after == Instant.parse("2026-11-02T06:30:00Z").toEpochMilli() : Instant.ofEpochMilli(after);

    // jsonRoundTripAndBadEntrySkipped
    List<Alarms.Alarm> back = Alarms.fromJson(Alarms.toJson(several));
    assert back.size() == 3 && back.get(1).hour == 7 && back.get(1).days == WEEKDAYS;
    List<Alarms.Alarm> off = Alarms.fromJson(Alarms.toJson(List.of(new Alarms.Alarm(9, 6, 0, 0, false))));
    assert !off.get(0).enabled;
    // Alarms saved before the chime-only change still load; their old "music" key is ignored.
    assert Alarms.fromJson("[{\"id\":1,\"hour\":7,\"minute\":0,\"days\":31,\"enabled\":true,\"music\":\"mix\"}]").size() == 1;
    String mixed = "[{\"id\":1,\"hour\":7,\"minute\":0,\"days\":31,\"enabled\":true},"
        + "{\"id\":2,\"hour\":25,\"minute\":0},{\"bogus\":true},\"text\",{\"id\":3,\"hour\":6,\"minute\":61}]";
    assert Alarms.fromJson(mixed).size() == 1;
    // parseTellsUnreadableFromEmpty
    assert Alarms.parse(null).isEmpty() && Alarms.parse("[]").isEmpty();
    assert Alarms.parse("") == null && Alarms.parse("not json") == null && Alarms.parse("[{\"id\":1") == null;
    assert Alarms.parse(mixed).size() == 1;
    assert Alarms.fromJson("not json").isEmpty();
    assert Alarms.fromJson(null).isEmpty();
    // handledOccurrenceCannotArmAgain: a sunrise slide at 06:57 skips 07:00 today; next is tomorrow.
    List<Alarms.Alarm> daily = List.of(alarm(10, 7, 0, DAILY));
    long seven = at("2026-12-07T07:00");
    String skipped = Alarms.withHandled("", seven);
    assert Alarms.nextTrigger(daily, at("2026-12-07T06:57"), "") == seven;
    assert Alarms.nextTrigger(daily, at("2026-12-07T06:57"), skipped) == at("2026-12-08T07:00");
    assert Alarms.isHandled(skipped, seven) && !Alarms.isHandled(skipped, seven + 1) && !Alarms.isHandled("", seven);
    String record = "";
    for (int i = 0; i < 20; i++) record = Alarms.withHandled(record, i);
    assert record.split(",").length == Alarms.HANDLED_KEPT && !Alarms.isHandled(record, 3) && Alarms.isHandled(record, 19);
    assert Alarms.withHandled(record, 19).equals(record);

    // missedAtStart: due and unhandled is missed; handled, future or none is not.
    assert Alarms.missedAtStart(seven, at("2026-12-07T07:40"), "") == seven;
    assert Alarms.missedAtStart(seven, at("2026-12-07T07:40"), skipped) == 0;
    assert Alarms.missedAtStart(seven, at("2026-12-07T06:40"), "") == 0;
    assert Alarms.missedAtStart(0, at("2026-12-07T07:40"), "") == 0;

    // greetingFollowsTheHour
    assert Alarms.greeting(4).equals("Good morning") && Alarms.greeting(11).equals("Good morning");
    assert Alarms.greeting(12).equals("Good afternoon") && Alarms.greeting(17).equals("Good afternoon");
    assert Alarms.greeting(18).equals("Good evening") && Alarms.greeting(3).equals("Good evening")
        && Alarms.greeting(0).equals("Good evening");

    // optionsDefaultAndClamp: the sunrise is 30 minutes unless changed.
    Alarms.Options d = Alarms.Options.defaults();
    assert d.tone == 0 && d.volume == 100 && d.ramp && d.snoozeMin == 9 && d.sunriseMin == 30 && d.stopMin == 10;
    assert Alarms.DAWN_MS == d.sunriseMs() && Alarms.DAWN_MS == 30 * 60_000L;
    Alarms.Options odd = new Alarms.Options(7, 140, false, 8, 12, 3);
    assert odd.tone == 0 && odd.volume == 100 && odd.snoozeMin == 9 && odd.sunriseMin == 30 && odd.stopMin == 10;
    Alarms.Options set = new Alarms.Options(2, 40, true, 15, 0, 0);
    assert set.tone == 2 && set.snoozeMs() == 15 * 60_000L && set.sunriseMs() == 0 && set.stopMs() == 0;
    // A length someone chose is kept, Off included.
    for (int chosen : new int[] {0, 5, 15, 30}) assert new Alarms.Options(0, 100, true, 9, chosen, 10).sunriseMin == chosen;

    long half = Alarms.DAWN_MS;
    // sunriseOnTheSpringForwardNight: on 2027-03-14 the clock goes from 2:00 to 3:00. A 3:10 alarm rings at 07:10Z,
    // and its sunrise starts 30 real minutes before, while the clock still says 1:40.
    List<Alarms.Alarm> threeTen = List.of(alarm(11, 3, 10, DAILY));
    long springRing = Alarms.nextTrigger(threeTen, at("2027-03-14T00:30"));
    assert springRing == Instant.parse("2027-03-14T07:10:00Z").toEpochMilli() : Instant.ofEpochMilli(springRing);
    long springStart = Alarms.sunriseStart(springRing, half, 0);
    assert springStart == Instant.parse("2027-03-14T06:40:00Z").toEpochMilli() : Instant.ofEpochMilli(springStart);
    assert Instant.ofEpochMilli(springStart).atZone(Alarms.ZONE).toLocalTime().equals(java.time.LocalTime.of(1, 40));
    long jump = Instant.parse("2027-03-14T07:00:00Z").toEpochMilli();
    assert Math.abs(Alarms.sunriseProgress(jump, springRing, half) - 2 / 3f) < 1e-4f;
    // The light does not leap when the clock does.
    assert Alarms.sunriseProgress(jump + 1000, springRing, half) - Alarms.sunriseProgress(jump - 1000, springRing, half) < .002f;
    assert Alarms.sunriseProgress(springStart, springRing, half) == 0 && Alarms.sunriseProgress(springRing, springRing, half) == 1;
    // The 2:30 alarm, a time that night does not have, rings at 3:30; its sunrise starts as the clock jumps.
    assert Alarms.sunriseStart(spring, half, 0) == jump;
    // It rings once: the next ring is the following day.
    assert Alarms.nextTrigger(threeTen, springRing) == Instant.parse("2027-03-15T07:10:00Z").toEpochMilli();

    // sunriseOnTheFallBackNight: on 2026-11-01 the hour from 1:00 to 2:00 happens twice. The 1:10 alarm rings at the
    // first (05:10Z) after 30 real minutes of sunrise; the second 1:10 brings neither a ring nor a sunrise.
    List<Alarms.Alarm> oneTen = List.of(alarm(12, 1, 10, DAILY));
    long fallRing = Alarms.nextTrigger(oneTen, at("2026-11-01T00:00"));
    assert fallRing == Instant.parse("2026-11-01T05:10:00Z").toEpochMilli() : Instant.ofEpochMilli(fallRing);
    assert Alarms.sunriseStart(fallRing, half, 0) == Instant.parse("2026-11-01T04:40:00Z").toEpochMilli();
    long dayAfter = Alarms.nextTrigger(oneTen, fallRing);
    assert dayAfter == Instant.parse("2026-11-02T06:10:00Z").toEpochMilli() : Instant.ofEpochMilli(dayAfter);
    long secondPass = Instant.parse("2026-11-01T06:10:00Z").toEpochMilli(); // the clock says 1:10 again
    assert Alarms.sunriseProgress(secondPass, dayAfter, half) == 0 && Alarms.sunriseStart(dayAfter, half, 0) > secondPass;
    // The first alarm after the repeated hour, 2:05, rings at 07:05Z with its sunrise 30 real minutes before.
    long twoOhFive = Alarms.nextTrigger(List.of(alarm(13, 2, 5, DAILY)), at("2026-11-01T00:00"));
    assert twoOhFive == Instant.parse("2026-11-01T07:05:00Z").toEpochMilli() : Instant.ofEpochMilli(twoOhFive);
    assert Alarms.sunriseStart(twoOhFive, half, 0) == Instant.parse("2026-11-01T06:35:00Z").toEpochMilli();

    // anAlarmNearerThanTheSunriseStartsPartWay: 10 minutes to go of 30 is two thirds up, and its start is already past.
    long now = at("2026-12-14T06:20"), ring = at("2026-12-14T06:30");
    assert Alarms.sunriseStart(ring, half, 0) < now && Math.abs(Alarms.sunriseProgress(now, ring, half) - 2 / 3f) < 1e-4f;
    // Before its sunrise the level is 0; a ring already past stays at the top.
    assert Alarms.sunriseProgress(at("2026-12-14T05:00"), ring, half) == 0;
    assert Alarms.sunriseProgress(at("2026-12-14T09:00"), ring, half) == 1;
    // Sunrise Off: nothing before the ring.
    assert Alarms.sunriseStart(ring, 0, 0) == ring && Alarms.sunriseProgress(now, ring, 0) == 1;

    // upAfterAStopByHand: for AWAKE_MS no sunrise starts, but a ring is never put off.
    assert Alarms.AWAKE_MS == 10 * 60_000L;
    long upUntil = at("2026-12-14T06:31") + Alarms.AWAKE_MS;
    assert Alarms.sunriseStart(at("2026-12-14T06:45"), half, upUntil) == at("2026-12-14T06:41");
    assert Alarms.sunriseStart(at("2026-12-14T06:38"), half, upUntil) == at("2026-12-14T06:38");
    assert Alarms.sunriseStart(at("2026-12-14T07:30"), half, upUntil) == at("2026-12-14T07:00");
    System.out.println("AlarmsTest passed");
  }
}
