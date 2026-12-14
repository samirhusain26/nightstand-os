package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Looper;
import java.io.IOException;
import java.nio.ShortBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlarmManager;

/**
 * The gentle wake: recorded birdsong for the five minutes before an alarm, then the tone, building
 * slowly. Above all, the tone starts at the alarm's time whatever the birdsong does.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WakeFlowTest {
  private static final long MIN = 60_000L, BUILD = GentleWake.BUILD_MS;
  private Application app;
  private AlarmManager alarms;
  private AudioManager audio;
  /** Every recording that was opened, by name, and every tone that was asked for, as its samples. */
  private final List<String> opened = new CopyOnWriteArrayList<>();
  private final List<short[]> tones = new CopyOnWriteArrayList<>();
  /** Holds a recording that never starts; let go when the test ends. */
  private final CountDownLatch never = new CountDownLatch(1);
  private final List<ActivityController<RingActivity>> rings = new ArrayList<>();

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
    audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
    // Robolectric cannot fill a static looping track, so none would play: a streaming one stands in, and the
    // samples the alarm asked for are noted.
    AlarmTone.maker = pcm -> {
      tones.add(pcm);
      int min = AudioTrack.getMinBufferSize(22050, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
      return new AudioTrack.Builder().setAudioAttributes(WakeSound.ATTRIBUTES)
          .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(22050)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
          .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min, 8820)).build();
    };
    canned();
  }

  @After
  public void finish() {
    for (ActivityController<RingActivity> c : rings) if (!c.get().isDestroyed()) c.pause().stop().destroy();
    RingActivity.lamps = RingActivity.ROOM_LIGHTS;
    HomeNet.transport = HomeNet.REAL;
    SleepTimer.cancel(app);
    WakeSound.stop();
    SleepSounds.stop();
    never.countDown();
    AlarmTone.maker = AlarmTone.LOOP;
    SoundPlayer.opener = SoundFile::open;
    SoundPlayer.limitMs = 3000;
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
  }

  /** The birdsong comes from a canned two minutes at 32,000 Hz, handed over 0.1 s at a time. */
  private void canned() {
    SoundPlayer.opener = (context, file) -> {
      opened.add(file);
      short[] block = new short[3200];
      for (int i = 0; i < block.length; i++) block[i] = (short) (i * 4);
      return new SleepSounds.Feed() {
        @Override public int rate() {
          return 32000;
        }

        @Override public int frames() {
          return 32000 * 120;
        }

        @Override public ShortBuffer more() {
          try {
            Thread.sleep(5);
          } catch (InterruptedException stopped) {
            return null;
          }
          return ShortBuffer.wrap(block);
        }

        @Override public void close() {}
      };
    };
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  /** Lets real time pass, and a little of the board's clock, until the check holds. */
  private static void eventually(java.util.function.BooleanSupplier check) throws Exception {
    for (int i = 0; i < 600 && !check.getAsBoolean(); i++) {
      Thread.sleep(10);
      idle(20);
    }
    assertTrue("timed out", check.getAsBoolean());
  }

  /** Within a few percent: the level is set a tick at a time. */
  private static void about(String what, float expected, float actual, float share) {
    assertEquals(what, expected, actual, expected * share);
  }

  // ---- the alarm's sound, on its own

  @Test
  public void theToneBuildsEvenlyFromNearSilenceOverNinetySeconds() {
    AlarmTone tone = new AlarmTone(app);
    tone.start(AlarmTone.MARIMBA, .8f, BUILD);
    assertEquals(1, tones.size());
    assertArrayEquals("the tone that was chosen", AlarmTone.pcm(AlarmTone.MARIMBA), tones.get(0));
    assertTrue(tone.playing());
    assertEquals("near silence at first", .8f * GentleWake.QUIET, tone.level(), 1e-6f);
    float last = tone.level();
    for (int seconds = 15; seconds <= 75; seconds += 15) {
      idle(15_000);
      about("after " + seconds + " s", GentleWake.tone(.8f, BUILD, seconds * 1000L), tone.level(), .03f);
      about("each quarter minute doubles it", 2f, tone.level() / last, .04f);
      last = tone.level();
    }
    idle(16_000);
    assertEquals("the chosen volume after a minute and a half", .8f, tone.level(), 0);
    idle(60_000);
    assertEquals("and it stays there", .8f, tone.level(), 0);
    tone.stop();
    assertFalse(tone.playing());
    assertEquals(0f, tone.level(), 0);

    tone.start(AlarmTone.CHIME, .8f, 0);
    assertArrayEquals(AlarmTone.pcm(AlarmTone.CHIME), tones.get(1));
    assertEquals("with no build, the chosen volume at once", .8f, tone.level(), 0);
    idle(10_000);
    assertEquals(.8f, tone.level(), 0);
    tone.stop();
  }

  @Test
  public void theBirdsongStartsOnceInsideItsFiveMinutesAndFollowsItsCurve() throws Exception {
    AlarmTone tone = new AlarmTone(app);
    tone.birds(1f, 6 * MIN);
    idle(1000);
    assertFalse("silent before its five minutes", WakeSound.playing());
    assertEquals(0f, tone.birdsLevel(), 0);
    assertTrue(opened.isEmpty());

    tone.birds(1f, 4 * MIN);
    assertTrue(WakeSound.playing());
    eventually(() -> !opened.isEmpty());
    assertEquals(Arrays.asList(WakeSound.FILE), opened);
    assertEquals(GentleWake.birds(1f, 4 * MIN), tone.birdsLevel(), 1e-6f);
    tone.birds(1f, MIN);
    assertEquals("louder as the time nears", GentleWake.birds(1f, MIN), tone.birdsLevel(), 1e-6f);
    assertTrue(tone.birdsLevel() > 7 * GentleWake.birds(1f, 4 * MIN));

    tone.start(AlarmTone.CHIME, 1f, BUILD);
    assertTrue("the tone joins and the birdsong plays on", tone.playing() && WakeSound.playing());
    assertEquals("at a third of the alarm's volume", 1 / 3f, tone.birdsLevel(), 1e-6f);
    assertEquals("started once", 1, opened.size());

    tone.stop();
    assertFalse(tone.playing());
    assertFalse("the birdsong stops with the tone", WakeSound.playing());
    assertEquals(0f, tone.birdsLevel(), 0);
    // The next ring has its own.
    tone.birds(.5f, 2 * MIN);
    assertTrue(WakeSound.playing());
    assertEquals(GentleWake.birds(.5f, 2 * MIN), tone.birdsLevel(), 1e-6f);
    eventually(() -> opened.size() == 2);
    tone.stop();
  }

  @Test
  public void aBirdsongThatCannotPlayIsNotTriedAgainAndASwitchedOffOneIsNeverOpened() throws Exception {
    SoundPlayer.opener = (context, file) -> {
      opened.add(file);
      throw new IOException("unreadable");
    };
    AlarmTone tone = new AlarmTone(app);
    tone.birds(1f, 3 * MIN);
    eventually(() -> !WakeSound.playing());
    assertEquals(0f, tone.birdsLevel(), 0);
    for (int i = 1; i <= 10; i++) {
      tone.birds(1f, 3 * MIN - i * 250);
      idle(250);
    }
    Thread.sleep(100);
    assertEquals("one attempt, not one on every tick", 1, opened.size());
    assertFalse(WakeSound.playing());
    tone.start(AlarmTone.CHIME, 1f, BUILD);
    assertTrue("the tone starts as ever", tone.playing());
    assertEquals(GentleWake.QUIET, tone.level(), 1e-6f);
    assertEquals(0f, tone.birdsLevel(), 0);
    tone.stop();

    opened.clear();
    canned();
    BoardSettings.put(app, "alarmWake", false);
    tone.birds(1f, 3 * MIN);
    idle(500);
    Thread.sleep(100);
    assertFalse("switched off in Settings: nothing plays", WakeSound.playing());
    assertTrue("and the recording is never opened", opened.isEmpty());
    tone.stop();
  }

  @Test
  public void androidsAlarmVolumeIsAtItsMiddleWheneverAnAlarmSoundStarts() {
    int top = (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) + 1) / 2; // the owner's fixed middle level
    assertTrue(top > 2);
    audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0);
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0);
    AlarmTone tone = new AlarmTone(app);
    tone.birds(1f, 6 * MIN);
    assertEquals("nothing sounds yet, so nothing is touched", 2, audio.getStreamVolume(AudioManager.STREAM_ALARM));
    tone.birds(1f, 4 * MIN);
    assertEquals("the birdsong", top, audio.getStreamVolume(AudioManager.STREAM_ALARM));
    audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0);
    tone.start(AlarmTone.CHIME, 1f, 0);
    assertEquals("an alarm's tone, and Settings' test of it", top, audio.getStreamVolume(AudioManager.STREAM_ALARM));
    tone.stop();
    audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0);
    tone.start();
    assertEquals("the timer", top, audio.getStreamVolume(AudioManager.STREAM_ALARM));
    tone.stop();
    assertEquals("the music volume is never touched", 3, audio.getStreamVolume(AudioManager.STREAM_MUSIC));

    // A system that will not hand over its volume control: the alarm sounds all the same.
    AlarmTone refused = new AlarmTone(new ContextWrapper(app) {
      @Override public Object getSystemService(String name) {
        return Context.AUDIO_SERVICE.equals(name) ? null : super.getSystemService(name);
      }
    });
    refused.birds(1f, 2 * MIN);
    assertTrue(WakeSound.playing());
    refused.start(AlarmTone.CHIME, 1f, 0);
    assertTrue(refused.playing());
    refused.stop();
  }

  // ---- the ring screen

  private ActivityController<RingActivity> ring(String mode, long trigger) {
    Intent i = new Intent(app, RingActivity.class).putExtra("mode", mode).putExtra("trigger", trigger);
    return open(i);
  }

  private ActivityController<RingActivity> open(Intent i) {
    ActivityController<RingActivity> c = Robolectric.buildActivity(RingActivity.class, i);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    rings.add(c);
    return c.setup();
  }

  private static float brightness(RingActivity ring) {
    return ring.getWindow().getAttributes().screenBrightness;
  }

  private void settings(String json) {
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().putString(BoardSettings.KEY, json).commit();
  }

  /** A ring screen whose sound is a moment away, still before it (a busy computer gets a longer wait). */
  private RingActivity aMomentAway() {
    for (long ahead : new long[] {600, 1500, 5000}) {
      ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis() + ahead);
      if (c.get().state() == RingActivity.DAWN) return c.get();
      c.pause().stop().destroy();
    }
    throw new AssertionError("the screen never opened in time");
  }

  /** Waits for the ring's time and the screen's next look at the clock: it rings, with the chosen tone, near silence first. */
  private void ringsOnTime(RingActivity ring, int toneId) throws Exception {
    assertEquals("not yet", RingActivity.DAWN, ring.state());
    long trigger = ring.getIntent().getLongExtra("trigger", 0);
    Thread.sleep(Math.max(0, trigger - System.currentTimeMillis()) + 5);
    idle(260);
    assertTrue("the alarm rings at its time", ring.ringing());
    assertTrue("with its sound", RingActivity.live);
    assertTrue(ring.tone().playing());
    assertArrayEquals("the tone that was chosen", AlarmTone.pcm(toneId), tones.get(tones.size() - 1));
    about("near silence first", GentleWake.QUIET, ring.tone().level(), .05f);
    assertEquals("and the full light", 1f, brightness(ring), 0);
  }

  @Test
  public void theBirdsongFadesInThenTheToneJoinsAndBuilds() throws Exception {
    ActivityController<RingActivity> far = ring("alarm", System.currentTimeMillis() + 6 * MIN);
    idle(300);
    assertEquals(RingActivity.DAWN, far.get().state());
    assertFalse("six minutes before: silent", WakeSound.playing());
    assertTrue(opened.isEmpty());
    far.pause().stop().destroy();

    long trigger = System.currentTimeMillis() + 4 * MIN;
    RingActivity four = ring("alarm", trigger).get();
    idle(300);
    assertTrue("four minutes before: the birdsong", WakeSound.playing());
    about("at its level for the time left", GentleWake.birds(1f, trigger - System.currentTimeMillis()),
        four.tone().birdsLevel(), .03f);
    assertFalse("no tone yet", four.tone().playing());
    rings.get(1).pause().stop().destroy();
    assertFalse("a screen that goes takes its birdsong with it", WakeSound.playing());

    RingActivity ring = aMomentAway();
    idle(300);
    assertTrue(WakeSound.playing());
    float before = ring.tone().birdsLevel();
    assertTrue("nearly at its top: " + before, before > .9f * GentleWake.BIRDS_TOP);
    ringsOnTime(ring, AlarmTone.CHIME);
    assertTrue("the birdsong plays on", WakeSound.playing());
    assertEquals("at a third of the volume", GentleWake.BIRDS_TOP, ring.tone().birdsLevel(), 1e-6f);
    idle(45_000);
    about("the tone builds evenly", GentleWake.tone(1f, BUILD, 45_000), ring.tone().level(), .05f);
    idle(46_000);
    assertEquals("full after a minute and a half", 1f, ring.tone().level(), 0);
  }

  @Test
  public void withStartQuietAndBuildOffTheToneIsFullAtOnceAndTheVolumeSettingScalesBoth() throws Exception {
    settings("{\"alarmRamp\":false,\"alarmVolume\":60,\"alarmTone\":1}");
    RingActivity ring = aMomentAway();
    idle(300);
    float before = ring.tone().birdsLevel();
    assertTrue("a share of the Volume setting: " + before, before > .9f * .2f && before <= .2f + 1e-6f);
    Thread.sleep(Math.max(0, ring.getIntent().getLongExtra("trigger", 0) - System.currentTimeMillis()) + 5);
    idle(260);
    assertTrue(ring.ringing());
    assertArrayEquals(AlarmTone.pcm(AlarmTone.MARIMBA), tones.get(tones.size() - 1));
    assertEquals("the Volume setting at once", .6f, ring.tone().level(), 1e-6f);
    assertEquals("the birdsong at a third of it", .2f, ring.tone().birdsLevel(), 1e-6f);
  }

  @Test(timeout = 30_000)
  public void ringsOnTimeWithTheNetworkOffTheLampsUnreachableAndTheBirdsongUnreadable() throws Exception {
    List<String> failed = Collections.synchronizedList(new ArrayList<>());
    HomeNet.transport = (group, port, packet, sends, listenPort, windowMs, reply) -> {
      throw new IOException("Network is unreachable");
    };
    shadowOf((android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE)).setActiveNetworkInfo(null);
    RingActivity.lamps = new RingActivity.Lamps() {
      @Override public void sunrise(Context c, float progress) {
        try {
          HomeNet.search(c, "239.255.255.250", 4001, new byte[] {1}, 1, 4002, 200, null);
        } catch (IOException down) {
          failed.add(down.getMessage());
          throw new java.io.UncheckedIOException(down);
        }
      }

      @Override public void restore(Context c) {
        sunrise(c, 0);
      }
    };
    SoundPlayer.opener = (context, file) -> {
      opened.add(file);
      throw new IOException("unreadable");
    };
    RingActivity ring = aMomentAway();
    ringsOnTime(ring, AlarmTone.CHIME);
    assertFalse(WakeSound.playing());
    assertEquals("the recording was tried once", 1, opened.size());
    CountDownLatch lampsDone = new CountDownLatch(1);
    RingActivity.lamp(lampsDone::countDown);
    assertTrue(lampsDone.await(5, java.util.concurrent.TimeUnit.SECONDS));
    assertFalse("the lamps did try the network", failed.isEmpty());
  }

  @Test(timeout = 60_000)
  public void ringsOnTimeWhenTheBirdsongIsMissingNeverStartsOrBreaksOff() throws Exception {
    // This build has no res/raw on the host: the real opener finds no file.
    SoundPlayer.opener = (context, file) -> {
      opened.add(file);
      return SoundFile.open(context, file);
    };
    RingActivity missing = aMomentAway();
    ringsOnTime(missing, AlarmTone.CHIME);
    eventually(() -> !WakeSound.playing());
    rings.get(rings.size() - 1).pause().stop().destroy();

    // Still being opened when the alarm's time comes: the tone does not wait.
    SoundPlayer.opener = (context, file) -> {
      opened.add(file);
      try {
        never.await();
      } catch (InterruptedException stopped) { /* the test is over */ }
      throw new IOException("never started");
    };
    RingActivity stuck = aMomentAway();
    ringsOnTime(stuck, AlarmTone.CHIME);
    rings.get(rings.size() - 1).pause().stop().destroy();

    // Breaks off part-way: the tone rings on.
    SoundPlayer.opener = (context, file) -> {
      opened.add(file);
      return new SleepSounds.Feed() {
        int blocks;

        @Override public int rate() {
          return 32000;
        }

        @Override public int frames() {
          return 32000 * 120;
        }

        @Override public ShortBuffer more() {
          if (++blocks > 1) throw new IllegalStateException("broke off");
          return ShortBuffer.wrap(new short[3200]);
        }

        @Override public void close() {}
      };
    };
    RingActivity broken = aMomentAway();
    ringsOnTime(broken, AlarmTone.CHIME);
    eventually(() -> !WakeSound.playing());
    assertTrue("rings on", broken.ringing() && broken.tone().playing());
    assertEquals("each recording was tried once", 3, opened.size());
  }

  @Test
  public void withSunriseOffTheBirdsongPlaysAndTheScreenStaysDark() throws Exception {
    settings("{\"alarmSunrise\":0,\"nightLevel\":2}");
    List<String> told = Collections.synchronizedList(new ArrayList<>());
    RingActivity.lamps = new RingActivity.Lamps() {
      @Override public void sunrise(Context c, float progress) {
        told.add("sunrise " + progress);
      }

      @Override public void restore(Context c) {
        told.add("restore");
      }
    };
    RingActivity ring = ring("alarm", System.currentTimeMillis() + 3 * MIN).get();
    idle(300);
    assertEquals(RingActivity.DAWN, ring.state());
    assertTrue(ring.dark());
    assertTrue("the birdsong plays", WakeSound.playing());
    assertEquals("the night clock's level", .004f, brightness(ring), 0);
    View root = (View) ring.view().getParent();
    for (int i = 0; i < 40; i++) Echo.render(root);
    Bitmap b = Echo.save(root, "echo-wake-sunrise-off");
    for (int x = 8; x < Echo.W; x += 16)
      for (int y : new int[] {8, 60, 120, 640, 660, 770, 792})
        assertEquals("black at " + x + "," + y, 0xff000000, b.getPixel(x, y));
    int ink = SunCurve.mix(0xff000000, BoardSettings.nightColor(app), .55f);
    assertEquals("the night colour, dimmed as on the bedside clock", ink, ring.view().inkAt(.58f));
    boolean inked = false;
    for (int x = 440; x < 840 && !inked; x++) for (int y = 420; y < 505 && !inked; y++) inked = b.getPixel(x, y) == ink;
    assertTrue("the clock is drawn in it", inked);
    CountDownLatch lampsDone = new CountDownLatch(1);
    RingActivity.lamp(lampsDone::countDown);
    assertTrue(lampsDone.await(5, java.util.concurrent.TimeUnit.SECONDS));
    assertTrue("no lamp is told anything: " + told, told.isEmpty());
    rings.get(0).pause().stop().destroy();

    RingActivity soon = aMomentAway();
    assertTrue(soon.dark());
    ringsOnTime(soon, AlarmTone.CHIME); // and at its time, the full warm light as before
    assertFalse(soon.dark());
  }

  @Test
  public void theSleepTimerAndTheMusicVolumeCannotMuteTheWakeSounds() throws Exception {
    assertTrue(SleepSounds.start(app, SleepSounds.FAN));
    SleepTimer.start(app, 1);
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
    audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0);
    RingActivity ring = ring("alarm", System.currentTimeMillis() + 3 * MIN).get();
    idle(300);
    assertFalse("the sleep sound stops", SleepSounds.playing());
    assertTrue("the birdsong plays", WakeSound.playing());
    idle(61_000);
    assertEquals("the sleep timer has ended", 0, SleepTimer.endsAt());
    assertTrue("the birdsong plays on", WakeSound.playing() && ring.tone().birdsLevel() > 0);
    assertEquals("on Android's alarm volume, at its middle", (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) + 1) / 2,
        audio.getStreamVolume(AudioManager.STREAM_ALARM));
    assertEquals(android.media.AudioAttributes.USAGE_ALARM, WakeSound.ATTRIBUTES.getUsage());
  }

  @Test
  public void snoozeSilencesBothAndTheNextRingIsTheToneAlone() throws Exception {
    RingActivity ring = aMomentAway();
    idle(300);
    assertTrue(WakeSound.playing());
    ringsOnTime(ring, AlarmTone.CHIME);
    eventually(() -> opened.size() == 1);
    ring.snooze();
    assertEquals(RingActivity.SNOOZED, ring.state());
    assertFalse("the tone stops", ring.tone().playing());
    assertFalse("and the birdsong", WakeSound.playing());
    AlarmScheduler.snooze(app, System.currentTimeMillis() + 200);
    Thread.sleep(250);
    idle(1000);
    assertTrue("it rings again", ring.ringing());
    about("the tone builds again from near silence", GentleWake.QUIET, ring.tone().level(), .1f);
    assertFalse("the tone alone", WakeSound.playing());
    assertEquals(0f, ring.tone().birdsLevel(), 0);
    assertEquals("the recording was not opened again", 1, opened.size());
  }

  @Test
  public void aSkipAMissAndALateRingLeaveNoBirdsong() throws Exception {
    RingActivity skipped = ring("alarm", System.currentTimeMillis() + 3 * MIN).get();
    idle(300);
    assertTrue(WakeSound.playing());
    skipped.dismiss(); // held before the sound: today is skipped
    assertFalse(WakeSound.playing());

    RingActivity missed = aMomentAway();
    idle(300);
    assertTrue(WakeSound.playing());
    ringsOnTime(missed, AlarmTone.CHIME);
    missed.stopRinging(); // "Stop ringing after"
    assertEquals(RingActivity.MISSED, missed.state());
    assertFalse(missed.tone().playing());
    assertFalse(WakeSound.playing());

    int before = opened.size();
    RingActivity late = ring("alarm", System.currentTimeMillis() - 5 * MIN).get();
    idle(300);
    assertTrue("a late ring is reported, not rung", late.isFinishing());
    assertFalse(WakeSound.playing());
    assertEquals(before, opened.size());
  }

  @Test
  public void theTimerKeepsItsOwnBuildAndThePreviewStaysSilent() throws Exception {
    RingActivity timer = ring("timer", System.currentTimeMillis()).get();
    assertTrue(timer.ringing());
    assertEquals("the timer starts at 30 %", .3f, timer.tone().level(), .01f);
    idle(15_000);
    assertEquals(.65f, timer.tone().level(), .02f);
    idle(16_000);
    assertEquals(1f, timer.tone().level(), 0);
    assertFalse("no birdsong", WakeSound.playing());
    timer.dismiss();

    RingActivity preview = ring("preview", System.currentTimeMillis() + 30_000).get();
    idle(500);
    assertEquals(RingActivity.DAWN, preview.state());
    assertFalse(preview.tone().playing());
    assertFalse(WakeSound.playing());
    assertTrue("nothing opened", opened.isEmpty());
  }

  // ---- the scheduler

  /** A daily alarm some minutes from now (on the minute, so up to a minute nearer); its next ring. */
  private long soon(int minutes) {
    java.time.ZonedDateTime t = java.time.ZonedDateTime.now(Alarms.ZONE).plusMinutes(minutes);
    List<Alarms.Alarm> list = Arrays.asList(new Alarms.Alarm(1, t.getHour(), t.getMinute(), 0b1111111, true));
    AlarmStore.replaceAll(app, list);
    return Alarms.nextTrigger(list, System.currentTimeMillis());
  }

  private long next() {
    AlarmManager.AlarmClockInfo info = alarms.getNextAlarmClock();
    assertNotNull("an alarm clock is armed", info);
    return info.getTriggerTime();
  }

  /** The ring screen's intent armed for exactly that time, or null. */
  private Intent armedAt(long time) {
    for (ShadowAlarmManager.ScheduledAlarm s : shadowOf(alarms).getScheduledAlarms()) {
      Intent i = shadowOf(s.operation).getSavedIntent();
      if (s.getTriggerAtMs() == time && RingActivity.class.getName().equals(i.getComponent().getClassName())) return i;
    }
    return null;
  }

  @Test
  public void withSunriseOffTheScreenOpensFiveMinutesEarlyForTheBirdsong() {
    settings("{\"alarmSunrise\":0}");
    long ring = soon(60);
    assertEquals("five minutes early", ring - GentleWake.BIRDS_MS, next());
    assertNotNull("the sound keeps its own alarm", armedAt(ring));
    BoardSettings.put(app, "alarmWake", false);
    AlarmScheduler.reschedule(app);
    assertEquals("no birdsong: at the alarm's time", ring, next());
    settings("{\"alarmSunrise\":30}");
    AlarmScheduler.reschedule(app);
    assertEquals("under a sunrise, its length", ring - 30 * MIN, next());
    BoardSettings.put(app, "alarmWake", false);
    AlarmScheduler.reschedule(app);
    assertEquals(ring - 30 * MIN, next());
  }

  @Test
  public void anAlarmNearerThanFiveMinutesStartsTheBirdsongPartWay() {
    settings("{\"alarmSunrise\":0}");
    long ring = soon(3);
    assertEquals("armed for now", System.currentTimeMillis(), next(), 1500);
    RingActivity screen = ring("alarm", ring).get();
    idle(300);
    assertEquals(RingActivity.DAWN, screen.state());
    assertTrue(screen.dark());
    assertTrue(WakeSound.playing());
    about("part-way", GentleWake.birds(1f, ring - System.currentTimeMillis()), screen.tone().birdsLevel(), .03f);
  }

  @Test
  public void aRestartDuringTheFiveMinutesResumesPartWayAndStillRingsOnTime() {
    settings("{\"alarmSunrise\":0}");
    long ring = soon(3);
    for (ShadowAlarmManager.ScheduledAlarm s : new ArrayList<>(shadowOf(alarms).getScheduledAlarms())) alarms.cancel(s.operation);
    new AlarmReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    assertNull("not missed", AlarmStore.missedLabel(app));
    assertEquals("the screen comes back at once", System.currentTimeMillis(), next(), 1500);
    Intent sound = armedAt(ring);
    assertNotNull("the sound has its own alarm at the alarm's time", sound);
    assertEquals(ring, sound.getLongExtra("trigger", 0));
    RingActivity screen = ring("alarm", ring).get();
    idle(300);
    assertTrue("the birdsong part-way", WakeSound.playing() && screen.tone().birdsLevel() > GentleWake.birds(1f, GentleWake.BIRDS_MS));
  }

  @Test
  public void aSecondAlarmCloseBehindTheFirst() throws Exception {
    settings("{\"alarmSunrise\":0}");
    // Stopped by hand a moment ago: the person is up, so a second alarm soon after has no birdsong first.
    AlarmScheduler.stopped(app, System.currentTimeMillis() - 1000);
    long near = soon(4);
    assertEquals("four minutes away: at its own time", near, next());
    long later = soon(13);
    assertEquals("thirteen minutes away: once the person has been up ten", System.currentTimeMillis() + Alarms.AWAKE_MS,
        next(), 1500);
    assertTrue(later - GentleWake.BIRDS_MS < next());

    // Still ringing over its birdsong when a repeat of its own ring arrives: nothing changes.
    RingActivity ring = aMomentAway();
    ActivityController<RingActivity> c = rings.get(rings.size() - 1);
    idle(300);
    ringsOnTime(ring, AlarmTone.CHIME);
    long trigger = ring.getIntent().getLongExtra("trigger", 0);
    c.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "alarm").putExtra("trigger", trigger));
    assertTrue(ring.ringing());
    assertTrue(WakeSound.playing());
    eventually(() -> opened.size() == 1);
    Thread.sleep(100);
    assertEquals("the recording was not opened again", 1, opened.size());
  }

  // ---- Settings

  @Test
  public void settingsHasTheBirdsongSwitchAndTheTestButtonStillPlays() throws Exception {
    assertTrue("on for a fresh unit", BoardSettings.bool(app, "alarmWake"));
    android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
    SettingsScreen s = new SettingsScreen(activity, new org.json.JSONArray(), BoardSettings.get(app), new HostUiTest().listener);
    HostUiTest.measure(s);
    HostUiTest.named(s, "Alarms").performClick();
    HostUiTest.measure(s);
    SettingsRow row = (SettingsRow) HostUiTest.named(s, "Birdsong before the alarm");
    assertTrue(row.isOn());
    assertTrue("a finger's width: " + row.getHeight(), row.getHeight() >= 64);
    HostUiTest.settle(); // the switches finish their slide
    android.view.ViewParent up = row.getParent();
    while (!(up instanceof android.widget.ScrollView)) up = up.getParent();
    android.widget.ScrollView scroll = (android.widget.ScrollView) up;
    scroll.scrollTo(0, 260);
    HostUiTest.save(s, "settings-alarms-sound");
    scroll.scrollTo(0, 0);
    settings("{\"alarmSunrise\":0}");
    long ring = soon(60);
    assertEquals(ring - GentleWake.BIRDS_MS, next());
    row.performClick();
    HostUiTest.settle();
    assertFalse(BoardSettings.bool(app, "alarmWake"));
    assertEquals("re-armed for the alarm's time", ring, next());

    audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0);
    settings("{\"alarmTone\":1,\"alarmVolume\":70}");
    HostUiTest.named(s, "Test sound").performClick();
    assertArrayEquals(AlarmTone.pcm(AlarmTone.MARIMBA), tones.get(tones.size() - 1));
    assertFalse("no birdsong", WakeSound.playing());
    assertEquals((audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) + 1) / 2, audio.getStreamVolume(AudioManager.STREAM_ALARM));
    assertTrue(opened.isEmpty());
  }
}
