package os.nightstand.app;

public final class StatusPillTest {
  public static void main(String[] args) {
    // priority: missed alarm, no Wi-Fi, timer, sleep timer, next alarm
    StatusPill all = StatusPill.choose("7:00", true, "8:24", "11:30", "7:00 Mon");
    assert all.kind == StatusPill.MISSED && all.text.equals("Alarm missed 7:00") : all.text;
    StatusPill offline = StatusPill.choose(null, true, "8:24", "11:30", "7:00 Mon");
    assert offline.kind == StatusPill.OFFLINE && offline.text.equals("No Wi-Fi");
    StatusPill timer = StatusPill.choose("", false, "8:24", "11:30", "7:00 Mon");
    assert timer.kind == StatusPill.TIMER && timer.text.equals("8:24");
    StatusPill sleep = StatusPill.choose(null, false, null, "11:30", "7:00 Mon");
    assert sleep.kind == StatusPill.SLEEP && sleep.text.equals("Music stops 11:30");
    StatusPill alarm = StatusPill.choose(null, false, null, null, "7:00 Mon");
    assert alarm.kind == StatusPill.ALARM && alarm.text.equals("7:00 Mon");
    // nothing applies: no pill
    assert StatusPill.choose(null, false, null, null, null) == StatusPill.EMPTY;
    assert StatusPill.choose("", false, "", "", "").kind == StatusPill.NONE;
    assert StatusPill.choose(null, false, null, null, "7:00 Mon").equals(alarm);
    System.out.println("StatusPillTest passed");
  }
}
