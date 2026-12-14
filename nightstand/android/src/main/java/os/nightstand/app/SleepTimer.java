package os.nightstand.app;

import android.content.Context;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Fades music over the last minute (a wind-down: its last third), pauses whatever session is active and stops sleep sounds,
 * then puts his volume back. Cancelling also restores it. Lives with the process, like the music it controls.
 */
final class SleepTimer {
  private static final Handler HANDLER = new Handler(Looper.getMainLooper());
  private static long end; // elapsedRealtime, so a clock change can't move it
  private static int startVol = -1;
  private static long fadeMs = SleepFade.FADE_MS;
  private static Context app;

  private static final Runnable STEP = new Runnable() {
    @Override public void run() {
      long now = SystemClock.elapsedRealtime();
      AudioManager audio = audio();
      if (now >= end) {
        MediaController active = MediaWatcher.active(app);
        if (active != null) MediaWatcher.pause.accept(active);
        SleepSounds.stop(); // its own session may not be the active one we can see
        finish();
        return;
      }
      if (end - now <= fadeMs) {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, SleepFade.volumeAt(startVol, end, now, fadeMs), 0);
        HANDLER.postDelayed(this, 1000);
      } else {
        HANDLER.postDelayed(this, end - fadeMs - now);
      }
    }
  };

  private SleepTimer() {}

  private static AudioManager audio() {
    return (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
  }

  static void start(Context c, int minutes) {
    start(c, minutes * 60_000L, SleepFade.FADE_MS, -1);
  }

  /** Ends in ms, fading over the last fadeMs from volume (-1: the volume now), which is put back after. */
  static void start(Context c, long ms, long fade, int volume) {
    cancel(c);
    app = c.getApplicationContext();
    startVol = volume >= 0 ? volume : audio().getStreamVolume(AudioManager.STREAM_MUSIC);
    fadeMs = fade;
    end = SystemClock.elapsedRealtime() + ms;
    HANDLER.post(STEP);
  }

  static void cancel(Context c) {
    if (app == null) app = c.getApplicationContext();
    finish();
  }

  private static void finish() {
    HANDLER.removeCallbacks(STEP);
    if (startVol >= 0 && app != null) audio().setStreamVolume(AudioManager.STREAM_MUSIC, startVol, 0);
    startVol = -1;
    end = 0;
  }

  /** Epoch millis when the music stops, or 0. */
  static long endsAt() {
    return end == 0 ? 0 : System.currentTimeMillis() + end - SystemClock.elapsedRealtime();
  }
}
