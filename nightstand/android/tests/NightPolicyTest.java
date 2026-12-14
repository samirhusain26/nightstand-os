package os.nightstand.app;

public final class NightPolicyTest {
  private static final int START = 22 * 60, END = 6 * 60;

  public static void main(String[] args) {
    // windowWrapsMidnight
    assert NightPolicy.isNight(23 * 60 + 30, START, END, null);
    assert NightPolicy.isNight(5 * 60 + 59, START, END, null);
    assert !NightPolicy.isNight(6 * 60, START, END, null);
    assert !NightPolicy.isNight(21 * 60 + 59, START, END, null);
    assert NightPolicy.isNight(22 * 60, START, END, null);
    // a window that doesn't wrap
    assert NightPolicy.isNight(60, 0, 120, null) && !NightPolicy.isNight(120, 0, 120, null);
    // darkRoomTriggersOutsideWindow
    assert NightPolicy.isNight(15 * 60, START, END, 2f);
    assert !NightPolicy.isNight(15 * 60, START, END, 3f);
    assert !NightPolicy.isNight(15 * 60, START, END, 250f);
    // nullLuxIgnored
    assert !NightPolicy.isNight(15 * 60, START, END, null);
    // nightTrigger: schedule | dark | either
    assert NightPolicy.isNight(23 * 60, START, END, 250f, "schedule");
    assert !NightPolicy.isNight(15 * 60, START, END, 1f, "schedule");
    assert NightPolicy.isNight(23 * 60, START, END, null, "schedule");
    assert !NightPolicy.isNight(23 * 60, START, END, 250f, "dark");
    assert !NightPolicy.isNight(23 * 60, START, END, null, "dark");
    assert NightPolicy.isNight(15 * 60, START, END, 2f, "dark");
    assert !NightPolicy.isNight(15 * 60, START, END, 3f, "dark");
    assert NightPolicy.isNight(23 * 60, START, END, 250f, "either");
    assert NightPolicy.isNight(15 * 60, START, END, 2f, "either");
    assert !NightPolicy.isNight(15 * 60, START, END, 250f, "either");
    assert NightPolicy.isNight(15 * 60, START, END, 2f, null);
    assert NightPolicy.isNight(23 * 60, START, END, 250f, "unknown");
    // nothingCoversTheDayUnasked: idle time no longer matters
    assert NightPolicy.overlayFor(false, false, false) == NightPolicy.NONE;
    assert NightPolicy.overlayFor(true, false, false) == NightPolicy.BEDSIDE;
    // ringingSuppressesBedside: an alarm inside the night hours shows over the night clock
    assert NightPolicy.overlayFor(true, true, false) == NightPolicy.NONE;
    // afterAStopByHandSubwayStaysInFront: in a dark room, and before the Night "Until" time (both are "night")
    assert NightPolicy.overlayFor(true, false, true) == NightPolicy.NONE;
    assert NightPolicy.overlayFor(NightPolicy.isNight(5 * 60 + 40, START, END, null, "schedule"), false, true) == NightPolicy.NONE;
    assert NightPolicy.overlayFor(NightPolicy.isNight(15 * 60, START, END, 0f, "dark"), false, true) == NightPolicy.NONE;
    assert NightPolicy.overlayFor(false, false, true) == NightPolicy.NONE;
    // ... and once those minutes are over the night clock is back
    assert NightPolicy.overlayFor(NightPolicy.isNight(5 * 60 + 40, START, END, null, "schedule"), false, false) == NightPolicy.BEDSIDE;
    System.out.println("NightPolicyTest passed");
  }
}
