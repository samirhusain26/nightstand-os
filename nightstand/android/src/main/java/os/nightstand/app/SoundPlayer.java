package os.nightstand.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * Plays one sound from its own thread: a recording read in a circle, or a generated one. It opens
 * the sound, builds a streaming track at the sound's rate and writes 0.1 s chunks, fading in over
 * 2 s; told to finish, it fades out over 0.3 s and lets everything go. Only this thread touches
 * the track and the decoder. Made, finished and given a volume on the main thread.
 */
final class SoundPlayer extends Thread {
  /** Opens a recording from res/raw. */
  interface Opener {
    SleepSounds.Feed open(Context c, String file) throws IOException;
  }

  /** Tests replace this to feed canned samples. */
  static volatile Opener opener = SoundFile::open;
  /** A sound that has written nothing this long after it was made has failed. */
  static volatile long limitMs = 3000;
  private static final Handler HANDLER = new Handler(Looper.getMainLooper());
  private static SoundPlayer last;

  /** 0 to 1 of the stream's volume. */
  volatile float volume = 1f;
  private volatile boolean running = true, started;
  private final Context app;
  private final String file;
  private final int noise;
  private final AudioAttributes attributes;
  private Consumer<SoundPlayer> failed; // main thread; let go on finish, so a finished player holds no screen
  private SoundPlayer before;
  private final long born = System.nanoTime();
  private final Runnable watch = this::watch;

  /**
   * file is a res/raw name, or null for the generated sound {@code noise}. failed runs on the main
   * thread, at most once and never after finish(): the file is missing or unreadable, audio could
   * not be written, or nothing was written within limitMs. This player has stopped by then.
   */
  SoundPlayer(Context app, String file, int noise, AudioAttributes attributes, Consumer<SoundPlayer> failed) {
    super("SoundPlayer");
    this.app = app;
    this.file = file;
    this.noise = noise;
    this.attributes = attributes;
    this.failed = failed;
    before = last != null && !last.running ? last : null;
    last = this;
    HANDLER.postDelayed(watch, limitMs);
  }

  /** Fades out over 0.3 s and releases the track and the decoder. */
  void finish() {
    running = false;
    failed = null;
    HANDLER.removeCallbacks(watch);
  }

  private void watch() {
    if (started || !running) return;
    long left = limitMs - (System.nanoTime() - born) / 1_000_000;
    if (left > 0) HANDLER.postDelayed(watch, left); // a test's clock can run ahead of the real wait
    else fail();
  }

  private void fail() {
    Consumer<SoundPlayer> report = failed;
    if (report == null) return; // finished by its owner, or already reported
    finish();
    report.accept(this);
  }

  @Override public void run() {
    SleepSounds.Feed feed = null;
    AudioTrack track = null;
    try {
      if (before != null) before.join(1000); // one sound, and one decoded recording, at a time
      before = null;
      if (!running) return; // finished before it began
      SleepSounds.Source source;
      int rate = SleepSounds.RATE;
      if (file == null) {
        source = new SleepSounds.Noise(noise, System.nanoTime());
      } else {
        feed = opener.open(app, file);
        rate = feed.rate();
        source = new SleepSounds.Loop(feed);
      }
      int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
      track = new AudioTrack.Builder()
          .setAudioAttributes(attributes)
          .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
          .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min, rate / 5 * 2) * 2).build();
      SleepSounds.Fader fader = new SleepSounds.Fader(source, rate);
      short[] chunk = new short[rate / 10];
      float set = 1f;
      track.play();
      while (fader.fill(chunk, running)) {
        if (set != volume) track.setVolume(set = volume);
        if (track.write(chunk, 0, chunk.length) < 0) throw new IllegalStateException("audio write failed");
        started = true;
      }
      track.stop(); // a streaming track plays out what was written, then stops
    } catch (Exception | OutOfMemoryError cannotPlay) {
      HANDLER.post(this::fail);
    } finally {
      if (feed != null) feed.close();
      if (track != null) track.release();
    }
  }
}
