package os.nightstand.app;

/** Sleep-timer volume: unchanged until the last 60 s (a wind-down: its last third), then linear to silence at the end. */
final class SleepFade {
  static final long FADE_MS = 60_000;

  private SleepFade() {}

  static int volumeAt(int startVol, long endMillis, long nowMillis) {
    return volumeAt(startVol, endMillis, nowMillis, FADE_MS);
  }

  static int volumeAt(int startVol, long endMillis, long nowMillis, long fadeMs) {
    long left = endMillis - nowMillis;
    if (left >= fadeMs) return startVol;
    if (left <= 0) return 0;
    return Math.max(0, Math.round(startVol * left / (float) fadeMs));
  }
}
