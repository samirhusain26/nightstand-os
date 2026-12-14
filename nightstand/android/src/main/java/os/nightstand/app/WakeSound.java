package os.nightstand.app;

import android.content.Context;
import android.media.AudioAttributes;

/**
 * The recorded dawn birdsong for a gentle wake, looped on the alarm stream. It never blocks the
 * caller: the file is decoded on its own thread while it plays. If it cannot play, the caller is
 * told and falls back to a built-in tone; the alarm never waits on this. Main thread only.
 */
final class WakeSound {
  /** The recording in res/raw. */
  static final String FILE = "dawn_birdsong";
  static final AudioAttributes ATTRIBUTES = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
      .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
  private static SoundPlayer player;

  private WakeSound() {}

  /**
   * Starts the birdsong at volume (0 to 1 of the alarm stream), fading in over 2 s, and ends any
   * sleep sound, as the alarm tone does. If the file is missing or unreadable, or nothing has
   * played within SoundPlayer.limitMs (3 s), or it breaks off later, the sound is stopped and then
   * failed runs on the main thread, once. failed never runs after stop().
   */
  static void start(Context c, float volume, Runnable failed) {
    stop();
    SleepSounds.stop();
    player = new SoundPlayer(c.getApplicationContext(), FILE, 0, ATTRIBUTES, p -> {
      if (player != p) return;
      stop();
      if (failed != null) failed.run();
    });
    volume(volume);
    player.start();
  }

  /** 0 to 1 of the alarm stream; takes effect within 0.1 s. Does nothing when idle. */
  static void volume(float volume) {
    if (player != null) player.volume = Math.max(0f, Math.min(1f, volume));
  }

  /** Fades out over 0.3 s. Safe to call when idle. */
  static void stop() {
    if (player != null) player.finish();
    player = null;
  }

  /** True from start() until stop() or a failure. */
  static boolean playing() {
    return player != null;
  }
}
