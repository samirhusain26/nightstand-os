package os.nightstand.app;

public final class EyeMoodTest {
  private static final int START = 22 * 60, END = 6 * 60;

  private static boolean sleepy(int hour, int minute) {
    return EyeMood.sleepy(hour * 60 + minute, START, END, false);
  }

  public static void main(String[] args) {
    // oneMoodAtATime, in the fixed order: sleepy, pleased, squint
    assert EyeMood.of(true, true, "rain") == EyeMood.SLEEPY;
    assert EyeMood.of(true, false, "sun") == EyeMood.SLEEPY;
    assert EyeMood.of(false, true, "rain") == EyeMood.PLEASED;
    assert EyeMood.of(false, true, null) == EyeMood.PLEASED;
    for (String wet : new String[] {"rain", "storm", "snow"})
      assert EyeMood.of(false, false, wet) == EyeMood.SQUINT : wet;
    for (String dry : new String[] {"sun", "night", "cloud", "fog", "", null})
      assert EyeMood.of(false, false, dry) == EyeMood.NONE : dry;

    // sleepyFromAnHourBeforeTheNightHoursUntilTheyEnd
    assert !sleepy(12, 0) && !sleepy(20, 59);
    assert sleepy(21, 0) && sleepy(21, 59);
    assert sleepy(22, 0) && sleepy(3, 0) && sleepy(5, 59);
    assert !sleepy(6, 0);
    // the night clock is on in a dark room (the peek), whatever the hour
    assert EyeMood.sleepy(15 * 60, START, END, true);
    // night hours that do not wrap midnight: 1:00 to 7:00
    assert EyeMood.sleepy(0, 60, 420, false) && EyeMood.sleepy(30, 60, 420, false);
    assert EyeMood.sleepy(6 * 60 + 59, 60, 420, false);
    assert !EyeMood.sleepy(23 * 60 + 59, 60, 420, false) && !EyeMood.sleepy(420, 60, 420, false);
    // the hour before a start just after midnight belongs to the evening before
    assert EyeMood.sleepy(23 * 60 + 30, 30, END, false);
    assert !EyeMood.sleepy(23 * 60 + 29, 30, END, false);
    // the same start and end: the night clock never starts by the clock, so neither does the mood
    for (int minute = 0; minute < 1440; minute += 30) assert !EyeMood.sleepy(minute, START, START, false) : minute;
    System.out.println("EyeMoodTest passed");
  }
}
