package os.nightstand.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import java.nio.ShortBuffer;

/**
 * Sleep sounds on the music stream: five recordings read in a circle, and a hiss ("Fan") and pink
 * noise generated live. It holds audio focus, so other music pauses and anything else that takes
 * focus stops it. A media session shows it as now playing; the sleep timer's volume fade applies
 * because it plays on the music stream, and pausing the session (as the timer does at the end)
 * stops it. Main thread only. Lives with the process, like SleepTimer.
 */
final class SleepSounds {
  /** Ids are kept in settings by other screens: add at the end, never renumber. Pink noise has no chip. */
  static final int THUNDERSTORM = 0, RAIN = 1, STREAM = 2, FOREST = 3, OCEAN = 4, FAN = 5, PINK = 6;
  static final String[] NAMES = {"Thunderstorm", "Rain", "Stream", "Night forest", "Ocean waves", "Fan", "Pink noise"};
  /** The recordings in res/raw, by id; the sounds after them are generated. */
  static final String[] FILES = {"thunderstorm", "rain", "stream", "night_forest", "ocean_waves"};
  /** For "Licences and credits" in Settings; the details are in res/raw/sounds_credits.txt. */
  static final String CREDITS = "Sounds: U.S. National Park Service (public domain), XeonFolf (CC0) and Luftrum "
      + "(\"Oceanwavescrushing\", CC BY 3.0, edited).";
  // Material Symbols Rounded (FILL 1, wght 300), as in Icons: water_drop, forest, mode_fan.
  private static final String WATER_DROP =
      "M265.73-188.25Q180-276.51 180-407.94q0-58.21 26.39-116.81 26.38-58.59 65.96-112.46 39.57-53.87 85.61-101.34 46.04-47.47 85.5-82.6 7.62-7.23 17.11-10.73 9.49-3.5 19.43-3.5t19.43 3.5q9.49 3.5 17.11 10.73 39.46 35.13 85.5 82.6 46.04 47.47 85.61 101.34 39.58 53.87 65.96 112.46Q780-466.15 780-407.94q0 131.43-85.8 219.69Q608.4-100 479.93-100q-128.47 0-214.2-88.25Zm224.12-17.9q10.46-1 17.23-7.83t6.77-16.47q0-11.24-7.38-17.82t-18.85-5.58q-41 3-89.31-24.03Q350-304.92 338-371.92q-2-10.23-8.58-16.08-6.57-5.85-15.65-5.85-10.92 0-18.19 8.2-7.27 8.19-4.66 21.03 16.23 87.16 78.47 124.62 62.23 37.46 120.46 33.85Z";
  private static final String TREES =
      "M540-136.16v-88.46h120v90q0 14.7-9.96 24.66T625.38-100h-49.22q-15.47 0-25.81-10.35Q540-120.69 540-136.16Zm-240 0V-260H104.16q-21.7 0-31.73-19.08-10.04-19.08 1.8-37.15L194-500h-7.69q-21.08 0-31.62-18.77-10.53-18.77 2.31-36.85L330.08-803q5.61-7.61 13.65-11.54 8.04-3.92 16.27-3.92t16.27 3.92q8.04 3.93 13.65 11.54L563-555.62q12.84 18.08 2.31 36.85Q554.77-500 533.69-500H526l120.38 183.77q11.85 18.07 1.81 37.15T616.46-260H420v125.38q0 14.7-9.96 24.66T385.38-100h-49.22q-15.47 0-25.81-10.35Q300-120.69 300-136.16ZM725.77-260 591.53-464.62H600q21.69 0 32.23-19.38 10.54-19.39-2.31-37.46l-128-182.69L570.08-803q5.61-7.61 13.65-11.54 8.04-3.92 16.27-3.92t16.27 3.92q8.04 3.93 13.65 11.54L803-555.62q12.84 18.08 2.31 36.85Q794.77-500 773.69-500H766l119.77 183.77q11.84 18.07 1.8 37.15Q877.54-260 855.84-260H725.77Z";
  private static final String MODE_FAN =
      "M426.31-103.85q-44.85 0-68.27-26.84-23.42-26.85-23.42-60.85 0-22.92 9.96-44.73 9.96-21.81 31.27-35.88 22.38-14.77 36.65-38.89 14.27-24.11 20.42-52.58-7.92-3.38-15.65-7.34t-14.65-9.89l-92.77 33.39q-15.85 5.61-30.5 9.23-14.66 3.61-30.12 3.61-57.23 0-101.31-50.77-44.07-50.76-44.07-148.3 0-44.85 26.65-68.27 26.66-23.42 60.04-23.42 23.31 0 45.42 9.96 22.12 9.96 36.19 31.27 14.77 22.38 38.89 36.65 24.11 14.27 52.58 20.42 3.38-7.92 7.34-15.65t9.89-14.65l-33.39-92.77q-5.61-15.46-9.23-30.31-3.61-14.85-3.61-29.31 0-62.46 54.03-104.42 54.04-41.96 145.04-41.96 44.85 0 68.27 26.65 23.42 26.66 23.42 60.04 0 22.54-9.96 44.85-9.96 22.3-31.27 36.38-22.38 14.77-36.65 39.08-14.27 24.3-20.42 52.77 8.3 3.77 16.03 7.73 7.74 3.96 14.27 9.5l92.77-34.39q15.85-5.61 30-8.73 14.16-3.11 29.62-3.11 73.69 0 110.04 61.61 36.34 61.62 36.34 137.46 0 44.85-28.15 68.27-28.16 23.42-62.54 23.42-21.92 0-42.73-9.96-20.81-9.96-34.88-31.27-14.77-22.38-38.89-36.65-24.11-14.27-52.58-20.42-3.38 7.92-7.34 15.46-3.96 7.54-9.89 14.84l33.39 92.77q5.61 14.85 9.23 28.39 3.61 13.54 3.61 27.61.23 58.46-50.34 104.23-50.58 45.77-148.73 45.77Zm53.69-310q27.69 0 46.92-19.23T546.15-480q0-27.69-19.23-46.92T480-546.15q-27.69 0-46.92 19.23T413.85-480q0 27.69 19.23 46.92T480-413.85Z";
  static final String[] ICONS =
      {Icons.THUNDERSTORM, Icons.RAINY, WATER_DROP, TREES, Icons.WAVES, MODE_FAN, Icons.WAVES};
  /** The generated sounds' rate; a recording plays at its own. */
  static final int RATE = 22050;
  private static final Handler HANDLER = new Handler(Looper.getMainLooper());
  private static AudioManager audio;
  private static AudioFocusRequest focus;
  private static MediaSession session;
  private static SoundPlayer player;
  private static int sound = -1;

  private SleepSounds() {}

  static boolean start(Context c, int which) {
    return start(c, which, null);
  }

  /**
   * Starts (or switches to) a sound; false when focus is refused. A recording plays while it is
   * still being decoded, so a missing or unreadable file shows up a moment later: the sound is
   * stopped, and then failed, if given, runs on the main thread.
   */
  static boolean start(Context c, int which, Runnable failed) {
    stop();
    Context app = c.getApplicationContext();
    audio = app.getSystemService(AudioManager.class);
    AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener(change -> {
          if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop();
        }, HANDLER)
        .build();
    if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
      focus = null;
      return false;
    }
    sound = which;
    BoardSettings.put(app, "sleepSound", which); // the night clock's side-button shortcut plays it again
    player = new SoundPlayer(app, which >= 0 && which < FILES.length ? FILES[which] : null, which, attributes, p -> {
      if (player != p) return;
      stop();
      if (failed != null) failed.run();
    });
    session = new MediaSession(app, "SleepSounds");
    session.setCallback(new MediaSession.Callback() {
      @Override public void onPause() { stop(); }
      @Override public void onStop() { stop(); }
    });
    session.setMetadata(new MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, name(which))
        .putString(MediaMetadata.METADATA_KEY_ARTIST, "Sleep sounds").build());
    session.setPlaybackState(new PlaybackState.Builder()
        .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP | PlaybackState.ACTION_PLAY_PAUSE)
        .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build());
    session.setActive(true);
    player.start();
    return true;
  }

  /** Fades out over 0.3 s and releases focus and the session. Safe to call when idle. */
  static void stop() {
    if (player != null) player.finish();
    player = null;
    sound = -1;
    if (session != null) {
      session.setActive(false);
      session.release();
      session = null;
    }
    if (focus != null) audio.abandonAudioFocusRequest(focus);
    focus = null;
  }

  static boolean playing() {
    return player != null;
  }

  /** The id of the sound that is playing, or -1 when idle. */
  static int sound() {
    return sound;
  }

  static String name(int which) {
    return which >= 0 && which < NAMES.length ? NAMES[which] : NAMES[FAN];
  }

  /** One mono sample at a time, within ±1. Everything from here down is free of Android, so tests can listen. */
  interface Source {
    float next();
  }

  /** The generated sounds: pink noise, or the low hiss for any other id. */
  static final class Noise implements Source {
    private final int sound;
    private long seed;
    private float brown, p0, p1, p2;

    Noise(int sound, long seed) {
      this.sound = sound;
      this.seed = seed | 1;
    }

    private float white() {
      seed ^= seed << 13;
      seed ^= seed >>> 7;
      seed ^= seed << 17;
      return (seed >>> 40) / (float) (1L << 23) - 1f;
    }

    private float pink(float w) { // Paul Kellet's economy filter
      p0 = .99765f * p0 + w * .0990460f;
      p1 = .96300f * p1 + w * .2965164f;
      p2 = .57000f * p2 + w * 1.0526913f;
      return (p0 + p1 + p2 + w * .1848f) * .09f;
    }

    @Override public float next() {
      float w = white(), v;
      if (sound == PINK) {
        v = pink(w);
      } else {
        brown = (brown + .02f * w) / 1.02f;
        v = brown * 3.5f * .5f;
      }
      return Math.max(-1f, Math.min(1f, v));
    }
  }

  /** A recording as its decoder hands it over: 16-bit mono, a block at a time. */
  interface Feed {
    int rate();

    /** How many samples the file says it holds. */
    int frames();

    /** The next decoded block, or null when the file has ended. */
    ShortBuffer more();

    /** Lets the decoder go; safe to call twice. */
    void close();
  }

  /**
   * A recording decoded once and then read in a circle. The first pass decodes a block whenever it
   * has played all it holds, so the sound starts at once; later passes read the same samples from
   * memory, and the last sample is followed by the first with nothing in between.
   */
  static final class Loop implements Source {
    private final short[] pcm;
    private Feed feed; // null once the whole file is in
    private int filled, at;

    Loop(Feed feed) {
      this.feed = feed;
      pcm = new short[feed.frames()]; // never more than the file declares: padding after its end would be a gap
    }

    @Override public float next() {
      while (at == filled && feed != null) decode();
      if (at == filled) at = 0;
      return pcm[at++] / 32768f;
    }

    private void decode() {
      ShortBuffer block = feed.more();
      int n = block == null ? 0 : Math.min(block.remaining(), pcm.length - filled);
      if (n > 0) block.get(pcm, filled, n);
      filled += n;
      if (block != null && filled < pcm.length) return;
      feed.close();
      feed = null;
      if (filled == 0) throw new IllegalStateException("empty sound file");
    }
  }

  /** The 2 s fade-in and 0.3 s fade-out, a chunk at a time. */
  static final class Fader {
    private final Source source;
    private final float up, down;
    private float gain;

    Fader(Source source, int rate) {
      this.source = source;
      up = 1f / (rate * 2);
      down = 1f / (rate * .3f);
    }

    /** Fills the chunk; false, with nothing written, once a stopped sound has faded to silence. */
    boolean fill(short[] chunk, boolean running) {
      if (!running && gain <= 0) return false;
      for (int i = 0; i < chunk.length; i++) {
        gain = running ? Math.min(1f, gain + up) : Math.max(0f, gain - down);
        chunk[i] = (short) Math.round(source.next() * gain * Short.MAX_VALUE);
      }
      return true;
    }
  }
}
