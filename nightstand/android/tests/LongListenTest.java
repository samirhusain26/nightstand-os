package os.nightstand.app;

public final class LongListenTest {
  public static void main(String[] args) {
    long min = 60_000;
    assert !LongListen.on(20 * min - 1000, true) : "19:59 is a song's controls";
    assert LongListen.on(20 * min, true) : "20 minutes is long listening";
    assert !LongListen.on(90 * min, false) : "never without a player that seeks";
    assert !LongListen.on(0, true) : "no length, no jumps";

    long hour = 60 * min;
    assert LongListen.jump(10_000, hour, -LongListen.BACK_MS) == 0 : "back past the start stops at 0";
    assert LongListen.jump(hour - 10_000, hour, LongListen.FORWARD_MS) == hour : "forward past the end stops at the end";
    assert LongListen.jump(60_000, hour, -LongListen.BACK_MS) == 45_000;
    assert LongListen.jump(60_000, hour, LongListen.FORWARD_MS) == 90_000;

    assert LongListen.step(0f) == 0;
    assert LongListen.step(.5f) == LongListen.STEPS / 2;
    assert LongListen.step(1f) == LongListen.STEPS;
    assert LongListen.step(-.2f) == 0 && LongListen.step(1.3f) == LongListen.STEPS : "a tap past either end is clamped";
    assert LongListen.at(LongListen.STEPS / 2, 2 * hour) == hour;
    assert LongListen.at(LongListen.STEPS, hour) == hour;
    assert LongListen.at(LongListen.STEPS * 2, hour) == hour && LongListen.at(-5, hour) == 0;
    assert LongListen.at(5000, 0) == 0;

    assert LongListen.time(0).equals("0:00");
    assert LongListen.time(545_000).equals("9:05");
    assert LongListen.time(hour - 1000).equals("59:59");
    assert LongListen.time(hour).equals("1:00:00") : LongListen.time(hour);
    assert LongListen.time(hour + 15 * min + 30_000).equals("1:15:30");
    assert LongListen.time(10 * hour).equals("10:00:00");
    assert LongListen.time(-5).equals("0:00");

    assert LongListen.left(51 * min + 20_000, 75 * min + 30_000).equals("24:10 left");
    assert LongListen.left(0, 2 * hour).equals("2:00:00 left");
    assert LongListen.left(2 * hour, hour).equals("0:00 left") : "never negative";
    System.out.println("LongListenTest passed");
  }
}
