package os.nightstand.app;

public final class SleepFadeTest {
  public static void main(String[] args) {
    long end = 1_000_000;
    assert SleepFade.volumeAt(10, end, 0) == 10 : "full volume long before the end";
    assert SleepFade.volumeAt(10, end, end - 60_000) == 10 : "fade starts 60 s before the end";
    assert SleepFade.volumeAt(10, end, end - 30_000) == 5 : "half with 30 s left";
    assert SleepFade.volumeAt(10, end, end) == 0;
    assert SleepFade.volumeAt(10, end, end + 5_000) == 0 : "never negative after the end";
    assert SleepFade.volumeAt(0, end, end - 30_000) == 0;
    assert SleepFade.volumeAt(15, end, end - 1) == 0 || SleepFade.volumeAt(15, end, end - 1) == 1;
    // A wind-down fades over its last third: ten minutes of thirty.
    long fade = 600_000;
    assert SleepFade.volumeAt(12, end, end - fade, fade) == 12 : "unchanged until the last third";
    assert SleepFade.volumeAt(12, end, end - fade / 2, fade) == 6 : "half with half the fade left";
    assert SleepFade.volumeAt(12, end, end, fade) == 0;
    assert SleepFade.volumeAt(10, end, end - 30_000, SleepFade.FADE_MS) == SleepFade.volumeAt(10, end, end - 30_000);
    System.out.println("SleepFadeTest passed");
  }
}
