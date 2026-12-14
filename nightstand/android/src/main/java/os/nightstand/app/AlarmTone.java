package os.nightstand.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * The alarm's sound. Synthesized tones on the alarm stream, looped: tone 0 is the original two-note
 * bell (C6 then E6 every 2 s). An alarm's tone builds from near silence over GentleWake.BUILD_MS in
 * even steps; the timer keeps its quick build from 30 %. Before an alarm's time, birds() plays the
 * recorded birdsong (WakeSound) on its own: the tone never waits on it, and a birdsong that cannot
 * play is not tried again until the next ring. Main thread only.
 */
final class AlarmTone {
  static final int CHIME = 0, MARIMBA = 1, BIRDSONG = 2;
  static final String[] NAMES = {"Chime", "Marimba", "Birdsong"};
  static final long DEFAULT_RAMP_MS = 30_000;
  static final int RATE = 22050;
  private static final float FLOOR = .3f;

  /** Builds the looping track for one loop of samples. */
  interface Maker {
    AudioTrack make(short[] pcm);
  }

  /** The real one: a static track on the alarm stream, looped for ever. */
  static final Maker LOOP = pcm -> {
    AudioTrack t = new AudioTrack.Builder()
        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length * 2).build();
    t.write(pcm, 0, pcm.length);
    t.setLoopPoints(0, pcm.length, -1);
    return t;
  };
  /** Tests swap this: Robolectric cannot fill a static track. */
  static volatile Maker maker = LOOP;

  private final Context context;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private AudioTrack track;
  private long started, rampMs; // started on SystemClock.elapsedRealtime(), so a clock change cannot jump the build
  private float volume, level;
  private boolean even;
  /** This ring's birdsong was tried (or is switched off); mine: it is playing for this tone. */
  private boolean birdsTried, birdsMine;
  private float birdsLevel;

  private final Runnable ramp = new Runnable() {
    @Override public void run() {
      if (track == null) return;
      long elapsed = SystemClock.elapsedRealtime() - started;
      gain(even ? GentleWake.tone(volume, rampMs, elapsed) : levelAt(volume, rampMs, elapsed));
      if (elapsed < rampMs) handler.postDelayed(this, 500);
    }
  };

  AlarmTone(Context c) {
    context = c;
  }

  /** Track gain after elapsedMs: FLOOR × volume rising linearly to volume over rampMs (0 = no ramp). */
  static float levelAt(float volume, long rampMs, long elapsedMs) {
    float v = Math.max(0f, Math.min(1f, volume));
    if (rampMs <= 0 || elapsedMs >= rampMs) return v;
    return v * (FLOOR + (1 - FLOOR) * Math.max(0, elapsedMs) / (float) rampMs);
  }

  /** One loop of the tone; an unknown id falls back to the chime. */
  static short[] pcm(int tone) {
    switch (tone) {
      case MARIMBA: return marimba();
      case BIRDSONG: return birdsong();
      default: return bell();
    }
  }

  static short[] bell() {
    short[] pcm = new short[RATE * 2];
    double[][] notes = {{1046.50, 0}, {1318.51, .25}};
    for (int i = 0; i < pcm.length; i++) {
      double t = i / (double) RATE, v = 0;
      for (double[] n : notes) {
        double since = t - n[1];
        if (since >= 0) v += Math.sin(2 * Math.PI * n[0] * since) * Math.exp(-since * 3.2);
      }
      pcm[i] = (short) Math.round(v * .45 * Short.MAX_VALUE);
    }
    return pcm;
  }

  /** G5, C6, E6 rising, struck like wooden bars (fundamental plus a fast-fading 4th partial). */
  static short[] marimba() {
    short[] pcm = new short[RATE * 2];
    double[][] notes = {{783.99, 0}, {1046.50, .18}, {1318.51, .36}};
    for (int i = 0; i < pcm.length; i++) {
      double t = i / (double) RATE, v = 0;
      for (double[] n : notes) {
        double since = t - n[1];
        if (since < 0) continue;
        double w = 2 * Math.PI * n[0] * since;
        v += Math.sin(w) * Math.exp(-since * 5) + .35 * Math.sin(4 * w) * Math.exp(-since * 18);
      }
      pcm[i] = (short) Math.round(Math.max(-1, Math.min(1, v * .4)) * Short.MAX_VALUE);
    }
    return pcm;
  }

  /** Three quick rising chirps, a pause, then two falling ones, over 3 s. */
  static short[] birdsong() {
    short[] pcm = new short[RATE * 3];
    // {start s, from Hz, to Hz}; each chirp lasts 90 ms with a sine-shaped envelope.
    double[][] chirps = {{0, 2800, 4200}, {.16, 2900, 4300}, {.32, 3000, 4500},
        {1.2, 4000, 3000}, {1.4, 3900, 2900}};
    double length = .09;
    for (double[] c : chirps) {
      int from = (int) (c[0] * RATE), frames = (int) (length * RATE);
      double phase = 0;
      for (int k = 0; k < frames && from + k < pcm.length; k++) {
        double u = k / (double) frames;
        phase += 2 * Math.PI * (c[1] + (c[2] - c[1]) * u) / RATE;
        pcm[from + k] = (short) Math.round(Math.sin(phase) * Math.sin(Math.PI * u) * .45 * Short.MAX_VALUE);
      }
    }
    return pcm;
  }

  /** The timer: the chime at full volume, building from 30 % over 30 s. */
  void start() {
    play(CHIME, 1f, DEFAULT_RAMP_MS, false);
  }

  /**
   * An alarm (or Settings' test of it): tone CHIME, MARIMBA or BIRDSONG; volume 0–1 of the alarm
   * stream; rampMs 0 starts at the volume, otherwise it builds evenly from near silence over rampMs.
   * A birdsong this tone started plays on at its top.
   */
  void start(int tone, float volume, long rampMs) {
    play(tone, volume, rampMs, true);
    if (birdsMine && WakeSound.playing()) setBirds(GentleWake.birds(volume, 0));
  }

  private void play(int tone, float volume, long rampMs, boolean even) {
    stopTone();
    SleepSounds.stop(); // an alarm ends any sleep sound still playing
    try {
      track = maker.make(pcm(tone));
      started = SystemClock.elapsedRealtime();
      this.volume = volume;
      this.rampMs = rampMs;
      this.even = even;
      gain(even ? GentleWake.tone(volume, rampMs, 0) : levelAt(volume, rampMs, 0));
      track.play();
      handler.post(ramp);
    } catch (RuntimeException unavailable) {
      stopTone();
    }
    knownLevel();
  }

  /**
   * The birdsong before an alarm, with leftMs to its time: call it on every tick. Nothing before
   * its five minutes; the first call inside them starts it once (unless "alarmWake" is off), and
   * every call sets its level on GentleWake.birds. A birdsong that fails stays off until stop().
   */
  void birds(float volume, long leftMs) {
    if (leftMs > GentleWake.BIRDS_MS) return;
    if (!birdsTried) {
      birdsTried = true;
      if (!BoardSettings.bool(context, "alarmWake")) return;
      try {
        WakeSound.start(context, GentleWake.birds(volume, leftMs), () -> {
          birdsMine = false;
          birdsLevel = 0;
        });
        birdsMine = true;
      } catch (RuntimeException cannot) {
        WakeSound.stop();
        return;
      }
      knownLevel();
    }
    if (birdsMine && WakeSound.playing()) setBirds(GentleWake.birds(volume, leftMs));
  }

  private void setBirds(float level) {
    birdsLevel = level;
    WakeSound.volume(level);
  }

  private void gain(float level) {
    this.level = level;
    track.setVolume(level);
  }

  /** Android's alarm volume at its top, so the Volume setting means the same every morning; after the sound has started, never in its way. */
  /** Android's alarm volume at a fixed middle level, so the Volume setting means the same every morning (owner, Q19). */
  private void knownLevel() {
    try {
      AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
      audio.setStreamVolume(AudioManager.STREAM_ALARM, (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) + 1) / 2, 0);
    } catch (RuntimeException refused) { /* the alarm sounds at whatever the volume is */ }
  }

  /** The tone. */
  boolean playing() {
    return track != null;
  }

  /** The tone's gain as last set; 0 when silent. */
  float level() {
    return track == null ? 0 : level;
  }

  /** The birdsong's level as last set; 0 when it is not playing for this tone. */
  float birdsLevel() {
    return birdsMine && WakeSound.playing() ? birdsLevel : 0;
  }

  /** The tone, and the birdsong if this tone started it; the next ring may try the birdsong again. */
  void stop() {
    stopTone();
    if (birdsMine) WakeSound.stop();
    birdsMine = birdsTried = false;
    birdsLevel = 0;
  }

  private void stopTone() {
    handler.removeCallbacks(ramp);
    if (track == null) return;
    try {
      track.stop();
    } catch (IllegalStateException ignored) { /* never started */ }
    track.release();
    track = null;
  }
}
