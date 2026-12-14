package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAudioManager;

/** Sleep sounds, alarm tones and the weather sheet's hourly list. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
public class SoundsTest {
  private Application app;
  private final List<Canned> opened = new CopyOnWriteArrayList<>();
  private final List<String> files = new CopyOnWriteArrayList<>();
  private final CountDownLatch gate = new CountDownLatch(1);
  private volatile boolean inTurn = true;

  @Before
  public void start() {
    app = RuntimeEnvironment.getApplication();
  }

  @After
  public void stop() {
    SleepSounds.stop();
    WakeSound.stop();
    gate.countDown();
    SoundPlayer.opener = SoundFile::open;
    SoundPlayer.limitMs = 3000;
  }

  /** Recordings come from a canned minute of a slow ramp at 32,000 Hz, decoded 0.1 s every 2 ms. */
  private void canned() {
    SoundPlayer.opener = (context, file) -> {
      inTurn &= opened.isEmpty() || opened.get(opened.size() - 1).closed > 0;
      short[] block = new short[3200];
      for (int i = 0; i < block.length; i++) block[i] = (short) (i * 4);
      Canned feed = new Canned(32000, 32000 * 60, block) {
        @Override public ShortBuffer more() {
          try {
            Thread.sleep(2);
          } catch (InterruptedException stopped) {
            return null;
          }
          asked++;
          return ShortBuffer.wrap(block);
        }
      };
      files.add(file);
      opened.add(feed);
      return feed;
    };
  }

  /** Blocks a decoder until the test lets it go (or ends). */
  private void hold() {
    try {
      gate.await();
    } catch (InterruptedException stopped) {
      throw new IllegalStateException(stopped);
    }
  }

  /** Lets the main looper run and real time pass until the check holds. */
  private static void eventually(java.util.function.BooleanSupplier check) throws Exception {
    for (int i = 0; i < 400 && !check.getAsBoolean(); i++) {
      Thread.sleep(10);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
    }
    assertTrue("timed out", check.getAsBoolean());
  }

  private static double rms(float[] v) {
    double sum = 0;
    for (float x : v) sum += x * x;
    return Math.sqrt(sum / v.length);
  }

  private static int crossings(float[] v) {
    int n = 0;
    for (int i = 1; i < v.length; i++) if ((v[i - 1] < 0) != (v[i] < 0)) n++;
    return n;
  }

  private static float[] listen(int sound, int seconds) {
    SleepSounds.Noise noise = new SleepSounds.Noise(sound, 42);
    float[] out = new float[SleepSounds.RATE * seconds];
    for (int i = 0; i < out.length; i++) out[i] = noise.next();
    return out;
  }

  /** A canned recording: hands out its blocks in order and counts what is asked of it. */
  private static class Canned implements SleepSounds.Feed {
    private final int rate, frames;
    private final short[][] blocks;
    volatile int asked, closed;

    Canned(int rate, int frames, short[]... blocks) {
      this.rate = rate;
      this.frames = frames;
      this.blocks = blocks;
    }

    @Override public int rate() {
      return rate;
    }

    @Override public int frames() {
      return frames;
    }

    @Override public ShortBuffer more() {
      return asked < blocks.length ? ShortBuffer.wrap(blocks[asked++]) : null;
    }

    @Override public void close() {
      closed++;
    }
  }

  private static void hears(SleepSounds.Source source, int... samples) {
    for (int i = 0; i < samples.length; i++) assertEquals("sample " + i, samples[i] / 32768f, source.next(), 0f);
  }

  @Test
  public void noiseIsAudibleUnclippedAndShapedBySound() {
    int[] zeroCrossings = new int[SleepSounds.NAMES.length];
    for (int sound : new int[] {SleepSounds.FAN, SleepSounds.PINK}) {
      float[] v = listen(sound, 10);
      double level = rms(v);
      int clipped = 0;
      for (float x : v) if (Math.abs(x) >= 1f) clipped++;
      System.out.printf("%s rms %.3f clipped %d crossings/s %d%n", SleepSounds.NAMES[sound], level, clipped, crossings(v) / 10);
      assertTrue(SleepSounds.NAMES[sound] + " audible", level > .05);
      assertTrue(SleepSounds.NAMES[sound] + " not harsh", level < .4);
      assertTrue(SleepSounds.NAMES[sound] + " rarely clips", clipped < v.length / 1000);
      zeroCrossings[sound] = crossings(v);
    }
    assertTrue("the fan's hiss is darker than pink", zeroCrossings[SleepSounds.FAN] < zeroCrossings[SleepSounds.PINK]);
    assertEquals("Fan", SleepSounds.name(SleepSounds.FAN));
  }

  @Test
  public void loopDecodesItsRecordingOnceAndThenReadsItInACircle() {
    Canned feed = new Canned(32000, 5, new short[] {1000, 2000, 3000}, new short[] {4000, 5000});
    SleepSounds.Loop loop = new SleepSounds.Loop(feed);
    hears(loop, 1000, 2000, 3000);
    assertEquals("decoded only as far as it has played", 1, feed.asked);
    hears(loop, 4000, 5000, 1000, 2000, 3000, 4000, 5000, 1000, 2000);
    assertEquals("each block is decoded once", 2, feed.asked);
    assertEquals("the decoder is let go when the file has ended", 1, feed.closed);
  }

  @Test
  public void loopKeepsToTheLengthTheFileDeclares() {
    // A decoder that hands back padding after the end: the extra never plays.
    hears(new SleepSounds.Loop(new Canned(32000, 4, new short[] {1, 2, 3}, new short[] {4, 5, 6})), 1, 2, 3, 4, 1, 2, 3, 4, 1);
    // A file that ends early loops over what it had.
    Canned cut = new Canned(32000, 5, new short[] {1, 2, 3});
    hears(new SleepSounds.Loop(cut), 1, 2, 3, 1, 2, 3, 1);
    assertEquals(1, cut.closed);
    // An empty block in the middle is not the end.
    hears(new SleepSounds.Loop(new Canned(32000, 3, new short[] {1}, new short[0], new short[] {2, 3})), 1, 2, 3, 1);
    // Nothing to play.
    Canned empty = new Canned(32000, 5);
    assertThrows(IllegalStateException.class, () -> new SleepSounds.Loop(empty).next());
    assertEquals(1, empty.closed);
    assertThrows(IllegalStateException.class, () -> new SleepSounds.Loop(new Canned(32000, 0, new short[] {1})).next());
  }

  @Test
  public void fadesInOverTwoSecondsAndOutOverAThirdOfASecond() {
    SleepSounds.Fader fader = new SleepSounds.Fader(() -> 1f, 1000);
    short[] chunk = new short[100];
    for (int i = 0; i < 10; i++) assertTrue(fader.fill(chunk, true));
    assertEquals("half way after one second", .5f * Short.MAX_VALUE, chunk[99], 40);
    for (int i = 0; i < 10; i++) fader.fill(chunk, true);
    assertEquals("full after two", Short.MAX_VALUE, chunk[99], 2);
    fader.fill(chunk, true);
    assertEquals("and it stays there", Short.MAX_VALUE, chunk[0]);

    assertTrue(fader.fill(chunk, false));
    assertEquals("a third gone after 0.1 s", Short.MAX_VALUE * 2 / 3f, chunk[99], 200);
    assertTrue(fader.fill(chunk, false));
    assertTrue(fader.fill(chunk, false));
    assertEquals("silent after 0.3 s", 0, chunk[99]);
    int extra = 0;
    while (fader.fill(chunk, false)) extra++;
    assertTrue("then there is nothing left to write", extra <= 1);
    assertFalse("stopped before it began", new SleepSounds.Fader(() -> 1f, 1000).fill(chunk, false));
  }

  @Test
  public void startTakesFocusShowsSessionAndStopReleasesIt() throws Exception {
    canned();
    ShadowAudioManager audio = shadowOf((AudioManager) app.getSystemService(Context.AUDIO_SERVICE));
    assertTrue(SleepSounds.start(app, SleepSounds.RAIN));
    assertTrue(SleepSounds.playing());
    assertEquals(SleepSounds.RAIN, SleepSounds.sound());
    eventually(() -> !opened.isEmpty() && opened.get(0).asked > 0);
    assertEquals("the rain recording is what plays", Arrays.asList("rain"), files);
    ShadowAudioManager.AudioFocusRequest request = audio.getLastAudioFocusRequest();
    assertEquals(AudioManager.AUDIOFOCUS_GAIN, request.durationHint);

    // Another app taking focus stops the sound, and the decoder is let go.
    request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
    assertFalse(SleepSounds.playing());
    assertEquals(-1, SleepSounds.sound());
    eventually(() -> opened.get(0).closed > 0);

    assertTrue(SleepSounds.start(app, SleepSounds.FAN));
    assertTrue(SleepSounds.start(app, SleepSounds.PINK)); // switching restarts cleanly
    assertEquals(SleepSounds.PINK, SleepSounds.sound());
    assertTrue(SleepSounds.start(app, SleepSounds.OCEAN));
    eventually(() -> opened.size() == 2);
    new AlarmTone(app).start(); // an alarm ends sleep sounds
    assertFalse(SleepSounds.playing());
    eventually(() -> opened.get(1).closed > 0);
    assertEquals("the generated sounds open no file", Arrays.asList("rain", "ocean_waves"), files);
  }

  @Test
  public void aRecordingIsReleasedWhenItStopsOrIsSwitched() throws Exception {
    canned();
    assertTrue(SleepSounds.start(app, SleepSounds.RAIN));
    eventually(() -> opened.size() == 1 && opened.get(0).asked > 0);
    assertTrue(SleepSounds.start(app, SleepSounds.STREAM));
    eventually(() -> opened.size() == 2 && opened.get(1).asked > 0);
    assertTrue("the first was let go before the next was opened: one decoded recording at a time", inTurn);
    assertTrue("stopped during its first pass, not at its end", opened.get(0).asked < 600);
    assertEquals(SleepSounds.STREAM, SleepSounds.sound());
    SleepSounds.stop();
    eventually(() -> opened.get(1).closed > 0);
    assertEquals(Arrays.asList("rain", "stream"), files);
  }

  @Test
  public void aMissingOrUnreadableRecordingStopsAndSaysSoOnce() throws Exception {
    int[] failed = {0};
    // The host build has no res/raw, so the real decoder finds no file.
    assertTrue(SleepSounds.start(app, SleepSounds.THUNDERSTORM, () -> failed[0]++));
    eventually(() -> failed[0] == 1);
    assertFalse(SleepSounds.playing());
    assertEquals(-1, SleepSounds.sound());

    SoundPlayer.opener = (context, file) -> {
      throw new IOException("unreadable");
    };
    assertTrue(SleepSounds.start(app, SleepSounds.RAIN, () -> failed[0]++));
    eventually(() -> failed[0] == 2);
    assertFalse(SleepSounds.playing());

    // The decoder gives up part-way through.
    SoundPlayer.opener = (context, file) -> new Canned(32000, 32000, new short[3200]) {
      @Override public ShortBuffer more() {
        if (asked > 0) throw new IllegalStateException("decoder stalled");
        return super.more();
      }
    };
    assertTrue(SleepSounds.start(app, SleepSounds.STREAM, () -> failed[0]++));
    eventually(() -> failed[0] == 3);
    assertFalse(SleepSounds.playing());
    assertTrue("with no callback it still stops", SleepSounds.start(app, SleepSounds.STREAM));
    eventually(() -> !SleepSounds.playing());
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
    assertEquals("each failure is reported once", 3, failed[0]);
  }

  @Test
  public void aSoundStoppedBeforeItFailsSaysNothing() throws Exception {
    int[] failed = {0};
    SoundPlayer.opener = (context, file) -> {
      hold();
      throw new IOException("late");
    };
    assertTrue(SleepSounds.start(app, SleepSounds.RAIN, () -> failed[0]++));
    SleepSounds.stop();
    assertTrue(SleepSounds.start(app, SleepSounds.FAN));
    gate.countDown();
    Thread.sleep(200);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
    assertEquals(0, failed[0]);
    assertEquals("the sound chosen after it plays on", SleepSounds.FAN, SleepSounds.sound());
  }

  @Test
  public void aRecordingThatNeverStartsIsGivenUp() throws Exception {
    int[] failed = {0};
    SoundPlayer.limitMs = 1000;
    SoundPlayer.opener = (context, file) -> {
      hold();
      return new Canned(32000, 3200, new short[3200]);
    };
    assertTrue(SleepSounds.start(app, SleepSounds.RAIN, () -> failed[0]++));
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
    assertEquals("the limit is real time: a test's clock running ahead does not count", 0, failed[0]);
    assertTrue(SleepSounds.playing());
    eventually(() -> failed[0] == 1);
    assertFalse(SleepSounds.playing());
    gate.countDown(); // the decoder answers after all: too late to play
    Thread.sleep(200);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
    assertEquals(1, failed[0]);
    assertFalse(SleepSounds.playing());
  }

  @Test
  public void wakeSoundUsesTheAlarmStreamEndsSleepSoundsAndReportsAMissingFile() throws Exception {
    assertEquals(AudioAttributes.USAGE_ALARM, WakeSound.ATTRIBUTES.getUsage());
    canned();
    int[] failed = {0};
    assertTrue(SleepSounds.start(app, SleepSounds.FAN));
    WakeSound.start(app, .2f, () -> failed[0]++);
    assertFalse("the wake sound ends a sleep sound, as the alarm tone does", SleepSounds.playing());
    assertTrue(WakeSound.playing());
    eventually(() -> !opened.isEmpty() && opened.get(0).asked > 0);
    assertEquals(Arrays.asList("dawn_birdsong"), files);
    WakeSound.volume(.6f);
    WakeSound.stop();
    assertFalse(WakeSound.playing());
    eventually(() -> opened.get(0).closed > 0);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
    assertEquals("a sound that played and was stopped has not failed", 0, failed[0]);

    // This build has no such file: the caller hears about it, once, and can fall back to the built-in tone.
    SoundPlayer.opener = SoundFile::open;
    WakeSound.start(app, .2f, () -> failed[0]++);
    eventually(() -> failed[0] == 1);
    assertFalse(WakeSound.playing());
    WakeSound.stop(); // safe when idle
    WakeSound.volume(1f);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
    assertEquals(1, failed[0]);
  }

  @Test
  public void refusedFocusPlaysNothing() {
    ShadowAudioManager audio = shadowOf((AudioManager) app.getSystemService(Context.AUDIO_SERVICE));
    audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED);
    assertFalse(SleepSounds.start(app, SleepSounds.FAN));
    assertFalse(SleepSounds.playing());
  }

  @Test
  public void alarmTonesAreDistinctAndTheRampBuildsToTheChosenVolume() {
    short[] chime = AlarmTone.pcm(AlarmTone.CHIME);
    assertArrayEquals("unknown ids fall back to the chime", chime, AlarmTone.pcm(99));
    assertArrayEquals("the chime is unchanged", AlarmTone.bell(), chime);
    for (int tone = 0; tone < AlarmTone.NAMES.length; tone++) {
      short[] pcm = AlarmTone.pcm(tone);
      int peak = 0;
      for (short s : pcm) peak = Math.max(peak, Math.abs(s));
      assertTrue(AlarmTone.NAMES[tone] + " audible", peak > Short.MAX_VALUE / 4);
      assertTrue(AlarmTone.NAMES[tone] + " not clipped", peak < Short.MAX_VALUE);
      for (int other = 0; other < tone; other++)
        assertFalse(java.util.Arrays.equals(pcm, AlarmTone.pcm(other)));
    }
    assertEquals(.3f, AlarmTone.levelAt(1f, 30_000, 0), 1e-6);
    assertEquals(.65f, AlarmTone.levelAt(1f, 30_000, 15_000), 1e-6);
    assertEquals(1f, AlarmTone.levelAt(1f, 30_000, 31_000), 1e-6);
    assertEquals(.15f, AlarmTone.levelAt(.5f, 60_000, 0), 1e-6);
    assertEquals(.5f, AlarmTone.levelAt(.5f, 0, 0), 1e-6);
    assertEquals(1f, AlarmTone.levelAt(3f, 0, 0), 1e-6);

    // Robolectric can't build a static looping track, so only check the call is safe end to end.
    AlarmTone tone = new AlarmTone(app);
    tone.start(AlarmTone.BIRDSONG, .6f, 0);
    tone.stop();
    assertFalse(tone.playing());
  }

  @Test
  public void everyBundledSoundIsAMonoVorbisLoopWithACredit() throws Exception {
    File raw = new File(System.getProperty("assetDir"), "../../../../src/main/res/raw");
    String credits = new String(Files.readAllBytes(new File(raw, "sounds_credits.txt").toPath()), StandardCharsets.UTF_8);
    assertEquals("a recording for every sound before Fan", SleepSounds.FAN, SleepSounds.FILES.length);
    List<String> names = new java.util.ArrayList<>(Arrays.asList(SleepSounds.FILES));
    names.add(WakeSound.FILE);
    long total = 0;
    for (String name : names) {
      File file = new File(raw, name + ".ogg");
      assertTrue(name + ".ogg is bundled", file.isFile());
      byte[] b = Files.readAllBytes(file.toPath());
      ByteBuffer little = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
      total += b.length;
      // The first Ogg page holds the Vorbis identification header: type 1, "vorbis", version, channels, rate.
      int head = 27 + (b[26] & 0xff);
      assertEquals(name, "OggS", new String(b, 0, 4, StandardCharsets.US_ASCII));
      assertEquals(name, "\u0001vorbis", new String(b, head, 7, StandardCharsets.US_ASCII));
      assertEquals(name + " is mono", 1, b[head + 11]);
      int rate = little.getInt(head + 12);
      assertEquals(name + " is at the prepared rate", 32000, rate);
      // The last page ends the stream; its position is the number of samples the file decodes to.
      int last = new String(b, StandardCharsets.ISO_8859_1).lastIndexOf("OggS");
      assertEquals(name + " ends cleanly", 4, b[last + 5] & 4);
      long frames = little.getLong(last + 6);
      assertEquals(name + " is a whole number of seconds, so its end meets its start exactly", 0, frames % rate);
      assertTrue(name + " fits the decoder's limit: " + frames, frames > 0 && frames <= (long) SoundFile.MAX_SECONDS * rate);
      assertTrue(name + ".ogg is credited", credits.contains(name + ".ogg"));
    }
    assertTrue("the set stays within the size the research allowed: " + total, total < 10_500_000);
    assertTrue(SleepSounds.CREDITS.contains("National Park Service"));
  }

  @Test
  public void hourlyWeatherParsesUpToTwelveColumns() throws Exception {
    assertTrue(ServiceClient.hourly(null).isEmpty());
    assertTrue("an older service sends no list", ServiceClient.hourly(new JSONObject("{\"kind\":\"sun\"}")).isEmpty());
    StringBuilder list = new StringBuilder("[{\"start\":1700000000,\"kind\":\"rain\",\"temperature\":54.4,\"temperatureUnit\":\"F\"},"
        + "{\"start\":1700003600,\"kind\":\"cloud\"},{\"kind\":\"sun\"},\"junk\"");
    for (int h = 2; h < 20; h++) list.append(",{\"start\":").append(1700000000 + h * 3600).append(",\"kind\":\"sun\"}");
    List<ServiceClient.Hour> hours = ServiceClient.hourly(new JSONObject("{\"hourly\":" + list + "]}"));
    assertEquals(12, hours.size());
    assertEquals(1700000000L, hours.get(0).start);
    assertEquals("rain", hours.get(0).kind);
    assertEquals("54°", hours.get(0).temperature);
    assertNull(hours.get(1).temperature);
    assertEquals(1700000000L + 2 * 3600, hours.get(2).start);
  }
}
