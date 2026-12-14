package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlarmManager;

/** The sunrise: its timing, its picture, its lamps, and the alarm ringing on time whatever they do. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SunriseTest {
  private Application app;
  private AlarmManager alarms;
  private final List<ActivityController<RingActivity>> rings = new ArrayList<>();
  /** Holds lamps that never answer; let go when the test ends. */
  private final CountDownLatch never = new CountDownLatch(1);

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
  }

  /** Every ring screen ends paused and destroyed, so nothing of it leaks into later suites. */
  @After
  public void finishRings() {
    for (ActivityController<RingActivity> c : rings) if (!c.get().isDestroyed()) c.pause().stop().destroy();
    never.countDown();
    RingActivity.lamps = RingActivity.ROOM_LIGHTS;
    HomeNet.transport = HomeNet.REAL;
    RingActivity.leaveBy = null;
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
  }

  /** A daily alarm some minutes from now (on the minute, so up to a minute nearer). */
  private List<Alarms.Alarm> soon(int minutes) {
    java.time.ZonedDateTime t = java.time.ZonedDateTime.now(Alarms.ZONE).plusMinutes(minutes);
    List<Alarms.Alarm> list = Arrays.asList(new Alarms.Alarm(1, t.getHour(), t.getMinute(), 0b1111111, true));
    AlarmStore.replaceAll(app, list);
    return list;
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

  private ActivityController<RingActivity> ring(String mode, long trigger) {
    Intent i = new Intent(app, RingActivity.class).putExtra("mode", mode).putExtra("trigger", trigger);
    ActivityController<RingActivity> c = Robolectric.buildActivity(RingActivity.class, i);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    rings.add(c);
    return c.setup();
  }

  private static float brightness(RingActivity ring) {
    return ring.getWindow().getAttributes().screenBrightness;
  }

  /** The whole ring screen, drawn a few dozen times so the eyes finish opening; saved when given a name. */
  private static Bitmap frame(RingActivity ring, String file) throws Exception {
    View root = (View) ring.view().getParent();
    for (int i = 0; i < 40; i++) Echo.render(root);
    return file == null ? Echo.render(root) : Echo.save(root, file);
  }

  /** Places with no eyes, text or hint over them: the four edges, and the band between the alarm line and the hint. */
  private static List<int[]> clear() {
    List<int[]> points = new ArrayList<>();
    for (int x = 8; x < Echo.W; x += 16) for (int y : new int[] {8, 60, 120, 640, 660, 770, 792}) points.add(new int[] {x, y});
    for (int y = 8; y < Echo.H; y += 16) for (int x : new int[] {8, 100, 200, 1080, 1180, 1272}) points.add(new int[] {x, y});
    return points;
  }

  /** The drawn picture is the sun curve's: a sun below the bottom edge fading into the sky. */
  private static void matchesTheCurve(Bitmap b, float level) {
    for (int[] at : clear()) {
      float distance = (float) Math.hypot(at[0] - Echo.W / 2f, at[1] - 1.08f * Echo.H) / Echo.H;
      Echo.near(SunCurve.at(level, distance), b.getPixel(at[0], at[1]), 10);
    }
  }

  private static float contrast(int a, int b) {
    float x = SunCurve.luminance(a), y = SunCurve.luminance(b);
    return (Math.max(x, y) + .05f) / (Math.min(x, y) + .05f);
  }

  /** The pixel in the box that stands out most against the backdrop: the inside of a letter or an eye. */
  private static int inked(Bitmap b, int backdrop, int left, int top, int right, int bottom) {
    int best = backdrop;
    for (int y = top; y < bottom; y++)
      for (int x = left; x < right; x++)
        if (contrast(b.getPixel(x, y), backdrop) > contrast(best, backdrop)) best = b.getPixel(x, y);
    return best;
  }

  /** Lamps that only note what they are told. */
  private static final class Recorder implements RingActivity.Lamps {
    final List<String> told = Collections.synchronizedList(new ArrayList<>());

    @Override public void sunrise(Context c, float progress) {
      told.add("sunrise " + progress);
    }

    @Override public void restore(Context c) {
      told.add("restore");
    }
  }

  private Recorder recorder() {
    Recorder lamps = new Recorder();
    RingActivity.lamps = lamps;
    return lamps;
  }

  /** Lamps are told on a thread of their own: waits until everything asked so far has been done. */
  private static void lampsDone() throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    RingActivity.lamp(done::countDown);
    assertTrue("the lamp thread is free", done.await(5, TimeUnit.SECONDS));
  }

  /** A sunrise whose sound is a moment away: waits for that moment and for the screen's next look at the clock. */
  private void assertRingsOnTime() throws Exception {
    long trigger = 0;
    RingActivity ring = null;
    // On a busy computer the screen can take longer to open than the first wait: then try a longer one.
    for (long ahead : new long[] {400, 1500, 5000}) {
      trigger = System.currentTimeMillis() + ahead;
      ActivityController<RingActivity> c = ring("alarm", trigger);
      ring = c.get();
      if (ring.state() == RingActivity.DAWN) break;
      c.pause().stop().destroy();
    }
    assertEquals("not yet", RingActivity.DAWN, ring.state());
    assertFalse(RingActivity.live);
    Thread.sleep(Math.max(0, trigger - System.currentTimeMillis()) + 5);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(260));
    assertTrue("the alarm rings at its time", ring.ringing());
    assertTrue("with its sound", RingActivity.live);
    assertEquals("and its full light", 1f, brightness(ring), 0);
  }

  // ---- the scheduler

  @Test
  public void aFreshUnitGetsThirtyMinutesAndAChosenLengthIsKept() {
    assertEquals(30, AlarmScheduler.options(app).sunriseMin);
    assertEquals(30, BoardSettings.integer(app, "alarmSunrise"));
    for (int chosen : new int[] {15, 5, 0}) {
      app.getSharedPreferences(BoardSettings.PREFS, 0).edit()
          .putString(BoardSettings.KEY, "{\"alarmSunrise\":" + chosen + "}").commit();
      assertEquals("a length someone chose is kept", chosen, AlarmScheduler.options(app).sunriseMin);
    }
  }

  @Test
  public void theSoundHasItsOwnSystemAlarm() {
    List<Alarms.Alarm> list = soon(120);
    long ring = Alarms.nextTrigger(list, System.currentTimeMillis());
    assertEquals("first the sunrise", ring - Alarms.DAWN_MS, next());
    assertEquals(2, shadowOf(alarms).getScheduledAlarms().size());
    for (long time : new long[] {ring - Alarms.DAWN_MS, ring}) {
      Intent armed = armedAt(time);
      assertNotNull("an alarm of its own at " + new java.util.Date(time), armed);
      assertEquals("alarm", armed.getStringExtra("mode"));
      assertEquals("both ring at the alarm's time", ring, armed.getLongExtra("trigger", 0));
      assertEquals(ring, armed.getLongExtra("occurrence", 0));
    }
    AlarmStore.remove(app, 1);
    assertTrue("no alarm, nothing armed", shadowOf(alarms).getScheduledAlarms().isEmpty());
  }

  @Test
  public void anAlarmNearerThanTheSunriseStartsPartWay() {
    List<Alarms.Alarm> list = soon(10);
    long now = System.currentTimeMillis(), ring = Alarms.nextTrigger(list, now);
    assertEquals("the sunrise is armed for now", now, next(), 1500);
    assertNotNull("and the sound for the alarm's own time", armedAt(ring));
    RingActivity screen = ring("alarm", ring).get();
    assertEquals(RingActivity.DAWN, screen.state());
    float p = Alarms.sunriseProgress(System.currentTimeMillis(), ring, Alarms.DAWN_MS);
    assertTrue("two thirds up, not from black: " + p, p > .6f && p < .72f);
    assertEquals(SunCurve.brightness(p), brightness(screen), .01f);
  }

  @Test
  public void aSnoozeIsNotReplacedByTheNextAlarmsSunrise() {
    List<Alarms.Alarm> list = soon(15);
    long now = System.currentTimeMillis(), second = Alarms.nextTrigger(list, now);
    RingActivity first = ring("alarm", now).get();
    EchoScreensTest.tap(first.view(), 640, 300);
    assertEquals(RingActivity.SNOOZED, first.state());
    assertEquals("the snooze rings next; the second alarm's sunrise waits", now + Alarms.SNOOZE_MS, next(), 1500);
    assertNotNull("the second alarm still rings at its own time", armedAt(second));
  }

  @Test
  public void aLateRepeatOfTheRingDoesNotUndoASnooze() {
    long now = System.currentTimeMillis();
    ActivityController<RingActivity> c = ring("alarm", now);
    RingActivity ring = c.get();
    EchoScreensTest.tap(ring.view(), 640, 300);
    assertEquals(RingActivity.SNOOZED, ring.state());
    // The sound's own alarm for the same ring, delivered a moment late.
    c.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "alarm").putExtra("trigger", now));
    assertEquals("still snoozed", RingActivity.SNOOZED, ring.state());
    assertFalse("and quiet", RingActivity.live);
    // The scheduler's ring for the end of the snooze is a different one, and does ring.
    c.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "alarm").putExtra("trigger", now + 1).putExtra("occurrence", now));
    assertTrue(ring.ringing());
  }

  @Test
  public void afterAStopByHandTheNextSunriseWaits() {
    List<Alarms.Alarm> list = soon(15);
    long now = System.currentTimeMillis(), second = Alarms.nextTrigger(list, now);
    assertEquals("asleep, its sunrise would be under way", now, next(), 1500);
    AlarmScheduler.stopped(app, now - 1000);
    assertTrue(AlarmScheduler.handled(app, now - 1000));
    assertEquals("up: Subway stays in front, no sunrise opens for ten minutes", now + Alarms.AWAKE_MS, next(), 1500);
    assertNotNull("the second alarm still rings at its own time", armedAt(second));
    long near = Alarms.nextTrigger(soon(5), System.currentTimeMillis());
    assertEquals("an alarm inside those minutes rings at its time, with no sunrise", near, next());
  }

  @Test
  public void aRestartDuringTheSunriseResumesItPartWayAndStillRingsOnTime() {
    List<Alarms.Alarm> list = soon(10);
    long ring = Alarms.nextTrigger(list, System.currentTimeMillis());
    // The Echo lost power during the sunrise and is back before the alarm time: a boot starts with nothing armed.
    for (ShadowAlarmManager.ScheduledAlarm s : new ArrayList<>(shadowOf(alarms).getScheduledAlarms())) alarms.cancel(s.operation);
    assertNull(alarms.getNextAlarmClock());
    new AlarmReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    assertNull("its time has not come: not missed", AlarmStore.missedLabel(app));
    assertEquals("the sunrise comes back at once", System.currentTimeMillis(), next(), 1500);
    Intent sound = armedAt(ring);
    assertNotNull("and the sound has its own alarm at the alarm time, whatever becomes of the sunrise screen", sound);
    assertEquals(ring, sound.getLongExtra("trigger", 0));
    // The screen that opens picks the sunrise up where it should be by now.
    RingActivity screen = ring("alarm", ring).get();
    assertEquals(RingActivity.DAWN, screen.state());
    float p = Alarms.sunriseProgress(System.currentTimeMillis(), ring, Alarms.DAWN_MS);
    assertTrue("part-way: " + p, p > .6f && p < .72f);
    assertEquals(SunCurve.brightness(p), brightness(screen), .01f);
  }

  // ---- the picture

  @Test
  public void theLastFrameIsPlainWarmLight() throws Exception {
    // An alarm inside the night hours, on a unit set to the dimmest night clock: the ring screen is its own light.
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().putString(BoardSettings.KEY,
        "{\"nightTrigger\":\"schedule\",\"nightStart\":0,\"nightEnd\":1440,\"weekendNight\":false,\"nightLevel\":2}").commit();
    RingActivity ring = ring("alarm", System.currentTimeMillis()).get();
    assertTrue(ring.ringing());
    assertEquals("full brightness", 1f, brightness(ring), 0);
    Bitmap b = frame(ring, "echo-sunrise-last");
    for (int[] at : clear())
      assertEquals("plain warm light at " + at[0] + "," + at[1], SunCurve.WARM_WHITE, b.getPixel(at[0], at[1]));
    assertEquals(SunCurve.DARK_INK, ring.view().inkAt(.58f));
    Echo.near(SunCurve.DARK_INK, inked(b, SunCurve.WARM_WHITE, 440, 420, 840, 505), 12); // inside a digit of the clock
    Echo.near(SunCurve.DARK_INK, inked(b, SunCurve.WARM_WHITE, 400, 205, 880, 340), 12); // inside an eye
    double light = 0;
    for (int[] at : clear()) light += SunCurve.luminance(b.getPixel(at[0], at[1]));
    assertTrue("three and a half times the old sunrise's 19 %", light / clear().size() >= 3.4f * .19f);
  }

  @Test
  public void aFrameMidWay() throws Exception {
    RingActivity ring = ring("alarm", System.currentTimeMillis() + Alarms.DAWN_MS / 2).get();
    assertEquals(RingActivity.DAWN, ring.state());
    assertEquals(.5f, ring.level(), .01f);
    assertEquals(SunCurve.brightness(.5f), brightness(ring), .01f);
    Bitmap b = frame(ring, "echo-sunrise-midway");
    matchesTheCurve(b, ring.level());
    assertTrue("the sun is at the bottom", SunCurve.luminance(b.getPixel(640, 792)) > 4 * SunCurve.luminance(b.getPixel(8, 8)));
    assertEquals("the clock is still cream on the dark", SunCurve.LIGHT_INK, ring.view().inkAt(.58f));
    Echo.near(SunCurve.LIGHT_INK, inked(b, b.getPixel(640, 400), 440, 420, 840, 505), 12);
  }

  @Test
  public void theClockStaysReadableOnEveryFrame() throws Exception {
    String[] names = {"echo-sunrise-first", null, null, null, null, null, "echo-sunrise-three-quarters", null};
    float[] levels = {.01f, .2f, .35f, .5f, .6f, .7f, .75f, .95f};
    for (int i = 0; i < levels.length; i++) {
      ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis() + Math.round((1 - levels[i]) * Alarms.DAWN_MS));
      RingActivity ring = c.get();
      Bitmap b = frame(ring, names[i]);
      float level = ring.level();
      assertEquals(levels[i], level, .01f);
      assertEquals(SunCurve.brightness(level), brightness(ring), .01f);
      matchesTheCurve(b, level);
      // Each thing on the screen takes the ink that stands out where it sits.
      int eyes = ring.view().inkAt(.34f), clock = ring.view().inkAt(.58f);
      assertTrue("eyes at level " + level, contrast(eyes, b.getPixel(640, 272)) >= 3.5f); // between the eyes
      for (int y : new int[] {400, 524}) // just above and just below the digits
        assertTrue("clock at level " + level + ": " + contrast(clock, b.getPixel(640, y)), contrast(clock, b.getPixel(640, y)) >= 3f);
      Echo.near(clock, inked(b, b.getPixel(640, 400), 440, 420, 840, 505), 12);
      Echo.near(eyes, inked(b, b.getPixel(640, 272), 400, 205, 880, 340), 12);
      c.pause().stop().destroy();
    }
  }

  @Test
  public void theLightIsHeldThroughRingingAndSnooze() throws Exception {
    Recorder lamps = recorder();
    RingActivity.leaveBy = "1 train · leave by 7:12";
    RingActivity ring = ring("alarm", System.currentTimeMillis()).get();
    assertEquals(1f, brightness(ring), 0);
    EchoScreensTest.tap(ring.view(), 640, 300);
    assertEquals(RingActivity.SNOOZED, ring.state());
    assertFalse("the sound is off", RingActivity.live);
    assertEquals("the light stays on", 1f, brightness(ring), 0);
    Bitmap b = frame(ring, "echo-sunrise-snoozed");
    for (int[] at : clear())
      assertEquals("plain warm light at " + at[0] + "," + at[1], SunCurve.WARM_WHITE, b.getPixel(at[0], at[1]));
    String said = ring.view().getContentDescription().toString();
    assertTrue(said, said.contains("Rings again in 9 min") && said.contains("leave by 7:12"));
    Echo.near(SunCurve.DARK_INK, inked(b, SunCurve.WARM_WHITE, 340, 470, 940, 515), 12); // "Rings again in 9 min"
    assertTrue("the leave time reads clearly",
        contrast(inked(b, SunCurve.WARM_WHITE, 440, 552, 840, 580), SunCurve.WARM_WHITE) >= 7);
    lampsDone();
    assertEquals("the lamps were told the top once, and never to go back", Arrays.asList("sunrise 1.0"), lamps.told);
    // The snooze runs out: it rings again, in the same light.
    app.getSharedPreferences(AlarmScheduler.PREFS, 0).edit().putLong("snoozeUntil", System.currentTimeMillis() - 1).commit();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1100));
    assertTrue("it rings again", ring.ringing() && RingActivity.live);
    assertEquals(1f, brightness(ring), 0);
    lampsDone();
    assertEquals(Arrays.asList("sunrise 1.0"), lamps.told);
  }

  @Test
  public void theTimerKeepsItsGlow() throws Exception {
    Recorder lamps = recorder();
    RingActivity ring = ring("timer", System.currentTimeMillis()).get();
    assertTrue(ring.ringing());
    assertEquals(1f, brightness(ring), 0);
    assertEquals("a glow, not the alarm's full light", RingActivity.TIMER_LEVEL, ring.level(), 0);
    assertEquals(SunCurve.LIGHT_INK, ring.view().inkAt(.58f));
    matchesTheCurve(frame(ring, "echo-timer-done"), RingActivity.TIMER_LEVEL);
    assertTrue(ring.view().getContentDescription().toString().contains("Timer done"));
    lampsDone();
    assertTrue("a timer is no sunrise", lamps.told.isEmpty());
  }

  // ---- the lamps

  @Test
  public void theLampsFollowTheSunriseAndStayOnAfterAStopByHand() throws Exception {
    Recorder lamps = recorder();
    ActivityController<RingActivity> dawn = ring("alarm", System.currentTimeMillis() + Alarms.DAWN_MS / 2);
    lampsDone();
    assertEquals(1, lamps.told.size());
    float told = Float.parseFloat(lamps.told.get(0).substring("sunrise ".length()));
    assertEquals("half-way up", .5f, told, .01f);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
    lampsDone();
    assertEquals("not told again until the light has moved", 1, lamps.told.size());
    dawn.pause().stop().destroy();

    lamps.told.clear();
    RingActivity ring = ring("alarm", System.currentTimeMillis()).get();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
    AlarmFlowTest.holdEyes(ring.view(), RingActivity.HOLD_MS);
    assertTrue(ring.isFinishing());
    Intent board = shadowOf(ring).getNextStartedActivity();
    assertEquals(MainActivity.class.getName(), board.getComponent().getClassName());
    assertEquals(ScreenHost.SUBWAY, board.getIntExtra("page", -1));
    assertTrue("up: Subway, bright, the night clock held back", board.getBooleanExtra("wake", false));
    lampsDone();
    assertEquals("full at the ring, and left on after a stop by hand", Arrays.asList("sunrise 1.0"), lamps.told);
  }

  @Test
  public void aSkipOrAMissPutsTheLampsBack() throws Exception {
    Recorder lamps = recorder();
    long trigger = Alarms.nextTrigger(soon(3), System.currentTimeMillis());
    RingActivity ring = ring("alarm", trigger).get();
    assertEquals(RingActivity.DAWN, ring.state());
    AlarmFlowTest.holdEyes(ring.view(), RingActivity.HOLD_MS);
    assertTrue(ring.isFinishing());
    assertTrue(AlarmScheduler.handled(app, trigger));
    Intent board = shadowOf(ring).getNextStartedActivity();
    assertEquals(MainActivity.class.getName(), board.getComponent().getClassName());
    assertFalse("skipped to sleep on: no bright Subway", board.getBooleanExtra("wake", false));
    lampsDone();
    assertEquals(2, lamps.told.size());
    assertEquals("restore", lamps.told.get(1));

    lamps.told.clear();
    RingActivity unanswered = ring("alarm", System.currentTimeMillis()).get();
    unanswered.stopRinging();
    assertEquals(RingActivity.MISSED, unanswered.state());
    lampsDone();
    assertEquals(Arrays.asList("sunrise 1.0", "restore"), lamps.told);
  }

  @Test
  public void noLampIsToldWhenSunriseIsOff() throws Exception {
    BoardSettings.put(app, "alarmSunrise", 0);
    Recorder lamps = recorder();
    RingActivity ring = ring("alarm", System.currentTimeMillis()).get();
    assertTrue(ring.ringing());
    assertEquals("the ring screen is still the warm light", 1f, brightness(ring), 0);
    ring.stopRinging();
    lampsDone();
    assertTrue(lamps.told.toString(), lamps.told.isEmpty());
  }

  // ---- the alarm rings on time whatever the lamps do

  @Test(timeout = 20_000)
  public void ringsOnTimeWhenTheLampsThrow() throws Exception {
    RingActivity.lamps = new RingActivity.Lamps() {
      @Override public void sunrise(Context c, float progress) {
        throw new IllegalStateException("the lamp fell over");
      }

      @Override public void restore(Context c) {
        throw new LinkageError("the lamp's code is missing");
      }
    };
    assertRingsOnTime();
    RingActivity.restoreLamps(app);
    lampsDone();
  }

  @Test(timeout = 20_000)
  public void ringsOnTimeWhenTheLampsNeverAnswer() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    RingActivity.lamps = new RingActivity.Lamps() {
      @Override public void sunrise(Context c, float progress) {
        asked.countDown();
        try {
          never.await();
        } catch (InterruptedException stopped) { /* the test is over */ }
      }

      @Override public void restore(Context c) {
        sunrise(c, 0);
      }
    };
    assertRingsOnTime();
    assertTrue("the lamps were asked, and are still thinking", asked.await(5, TimeUnit.SECONDS));
    // Asking again and again never waits either: calls that pile up behind the stuck one are dropped.
    for (int i = 0; i < 50; i++) RingActivity.restoreLamps(app);
  }

  @Test(timeout = 20_000)
  public void ringsOnTimeWithTheNetworkOff() throws Exception {
    List<String> failed = Collections.synchronizedList(new ArrayList<>());
    HomeNet.transport = (group, port, packet, sends, listenPort, windowMs, reply) -> {
      throw new java.io.IOException("Network is unreachable");
    };
    shadowOf((android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE)).setActiveNetworkInfo(null);
    RingActivity.lamps = new RingActivity.Lamps() {
      @Override public void sunrise(Context c, float progress) {
        try {
          HomeNet.search(c, "239.255.255.250", 4001, new byte[] {1}, 1, 4002, 200, null);
        } catch (java.io.IOException down) {
          failed.add(down.getMessage());
          throw new java.io.UncheckedIOException(down);
        }
      }

      @Override public void restore(Context c) {
        sunrise(c, 0);
      }
    };
    assertRingsOnTime();
    lampsDone();
    assertFalse("the lamps did try the network", failed.isEmpty());
  }

  // ---- the preview

  @Test
  public void previewRunsTheRampSilentlyAndClosesItself() throws Exception {
    Recorder lamps = recorder();
    AlarmStore.replaceAll(app, Arrays.asList(new Alarms.Alarm(1, 7, 0, 0b1111111, true)));
    long armed = next();
    ActivityController<RingActivity> c = ring("preview", System.currentTimeMillis() + RingActivity.PREVIEW_MS / 2);
    RingActivity half = c.get();
    assertEquals(RingActivity.DAWN, half.state());
    assertEquals("half-way through its minute", .5f, half.level(), .02f);
    assertEquals(SunCurve.brightness(half.level()), brightness(half), .02f);
    assertFalse("silent", RingActivity.live);
    assertFalse(half.ringing());
    String said = half.view().getContentDescription().toString();
    assertTrue(said, said.contains("Sunrise preview") && said.contains("Tap to close"));
    frame(half, "echo-sunrise-preview");
    c.pause().stop().destroy();

    lamps.told.clear();
    long end = System.currentTimeMillis() + 300;
    RingActivity last = ring("preview", end).get();
    assertEquals("the top is held for the last tenth", 1f, brightness(last), 0);
    Thread.sleep(Math.max(0, end - System.currentTimeMillis()) + 5);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    assertTrue("it closes itself", last.isFinishing());
    assertFalse("it never rang", RingActivity.live);
    assertNull("back to Settings, not on to the board", shadowOf(last).getNextStartedActivity());
    lampsDone();
    assertEquals("the lamps are put back", "restore", lamps.told.get(lamps.told.size() - 1));
    assertTrue(lamps.told.get(0), lamps.told.get(0).startsWith("sunrise "));
    assertEquals("no alarm was touched", armed, next());
    assertEquals(2, shadowOf(alarms).getScheduledAlarms().size());
    assertEquals("", app.getSharedPreferences(AlarmScheduler.PREFS, 0).getString("handled", ""));
    assertEquals(0, AlarmScheduler.snoozeUntil(app));
  }

  @Test
  public void aTapOrBackClosesThePreview() throws Exception {
    Recorder lamps = recorder();
    RingActivity tapped = ring("preview", System.currentTimeMillis() + RingActivity.PREVIEW_MS).get();
    AlarmFlowTest.holdEyes(tapped.view(), RingActivity.HOLD_MS); // holding the eyes is nothing special here
    assertTrue("any touch closes it", tapped.isFinishing());
    RingActivity backed = ring("preview", System.currentTimeMillis() + RingActivity.PREVIEW_MS).get();
    backed.onBackPressed();
    assertTrue(backed.isFinishing());
    lampsDone();
    assertEquals(2, Collections.frequency(lamps.told, "restore"));
  }

  @Test
  public void aPreviewNeverReplacesALiveAlarmAndARealAlarmTakesOverAPreview() {
    long now = System.currentTimeMillis();
    ActivityController<RingActivity> c = ring("alarm", now);
    RingActivity ring = c.get();
    assertTrue(ring.ringing());
    c.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "preview").putExtra("trigger", now + RingActivity.PREVIEW_MS));
    assertTrue("still ringing", ring.ringing() && RingActivity.live);
    ring.snooze();
    c.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "preview").putExtra("trigger", now + RingActivity.PREVIEW_MS));
    assertEquals("still snoozed", RingActivity.SNOOZED, ring.state());
    c.pause().stop().destroy();

    ActivityController<RingActivity> p = ring("preview", System.currentTimeMillis() + RingActivity.PREVIEW_MS);
    RingActivity preview = p.get();
    assertEquals(RingActivity.DAWN, preview.state());
    p.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "alarm").putExtra("trigger", System.currentTimeMillis()));
    assertTrue("the real alarm rings", preview.ringing() && RingActivity.live);
    assertFalse(preview.isFinishing());
    assertTrue(preview.view().getContentDescription().toString().contains("Tap to snooze"));
  }

  @Test
  public void inkTurnsGentlyUnlessMotionIsReduced() throws Exception {
    for (boolean reduce : new boolean[] {false, true}) {
      BoardSettings.put(app, "reduceMotion", reduce);
      // The alarm's dark ink on the full light, then a timer takes the screen: cream ink on its glow.
      ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis());
      RingActivity ring = c.get();
      View root = (View) ring.view().getParent();
      Echo.render(root);
      c.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "timer").putExtra("trigger", System.currentTimeMillis()));
      assertEquals(SunCurve.LIGHT_INK, ring.view().inkAt(.58f));
      Bitmap first = Echo.render(root);
      int shown = inked(first, first.getPixel(640, 400), 360, 420, 920, 505); // inside "Time's up"
      if (reduce) Echo.near(SunCurve.LIGHT_INK, shown, 12);
      else Echo.near(SunCurve.DARK_INK, shown, 12); // still on its way
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RingActivity.INK_MS + 50));
      Bitmap settled = Echo.render(root);
      Echo.near(SunCurve.LIGHT_INK, inked(settled, settled.getPixel(640, 400), 360, 420, 920, 505), 12);
      c.pause().stop().destroy();
    }
  }

  @Test
  public void reduceMotionKeepsTheEyesStillWhileHeld() {
    for (boolean reduce : new boolean[] {false, true}) {
      BoardSettings.put(app, "reduceMotion", reduce);
      ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis());
      RingActivity ring = c.get();
      Echo.layout((View) ring.view().getParent());
      long t = android.os.SystemClock.uptimeMillis();
      ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 640, 272, 0));
      ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 600, android.view.MotionEvent.ACTION_MOVE, 640, 272, 0));
      assertTrue("still ringing part way through the hold", ring.ringing());
      if (reduce) assertEquals("the eyes do not grow", 1f, ring.mascot().getScaleX(), 0);
      else assertTrue("the eyes grow with the hold", ring.mascot().getScaleX() > 1.03f);
      c.pause().stop().destroy();
    }
  }

  // ---- after the stop, and the Settings row

  /** The board as the ring screen opens it, on a unit with these settings. */
  private ActivityController<MainActivity> board(JSONObject settings, Intent intent) throws Exception {
    RingActivity.showing = false; // an earlier ring screen may not have paused
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit()
        .putString(BoardSettings.KEY, settings.put("welcomeDone", true).toString()).commit();
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class, intent);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    c.setup();
    return c;
  }

  private void staysInFrontThenTheNightClockReturns(ActivityController<MainActivity> c, Runnable dark) throws Exception {
    try {
      MainActivity main = c.get();
      ScreenHost host = HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
      dark.run();
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
      assertNull("the night clock is held back", host.overlay());
      assertEquals("Subway is in front", ScreenHost.SUBWAY, host.current());
      assertEquals("at full brightness", 1f, main.getWindow().getAttributes().screenBrightness, .01f);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Alarms.AWAKE_MS - 20_000));
      dark.run();
      assertNull("for the whole ten minutes", host.overlay());
      assertEquals(ScreenHost.SUBWAY, host.current());
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(25));
      Echo.until(() -> host.overlay() instanceof BedsideView);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
      assertEquals("and the night level", .02f, main.getWindow().getAttributes().screenBrightness, .001f);
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void afterAStopByHandSubwayStaysInFrontBeforeTheNightUntilTime() throws Exception {
    // The night hours cover the whole day, as on a morning when "Until" is still to come.
    Intent stopped = new Intent(app, MainActivity.class).putExtra("page", ScreenHost.SUBWAY).putExtra("wake", true);
    staysInFrontThenTheNightClockReturns(board(new JSONObject().put("nightTrigger", "schedule").put("nightStart", 0)
        .put("nightEnd", 1440).put("weekendNight", false), stopped), () -> {});
  }

  @Test
  public void afterAStopByHandSubwayStaysInFrontInADarkRoom() throws Exception {
    android.hardware.SensorManager sensors = (android.hardware.SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
    shadowOf(sensors).addSensor(org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_LIGHT));
    Intent stopped = new Intent(app, MainActivity.class).putExtra("page", ScreenHost.SUBWAY).putExtra("wake", true);
    // Night comes only from the light sensor here, and the room is pitch dark.
    staysInFrontThenTheNightClockReturns(board(new JSONObject().put("nightTrigger", "dark").put("nightStart", 0)
        .put("nightEnd", 0), stopped), () -> {
          android.hardware.SensorEvent lux = org.robolectric.shadows.ShadowSensorManager.createSensorEvent(1,
              android.hardware.Sensor.TYPE_LIGHT);
          lux.values[0] = 0;
          shadowOf(sensors).sendSensorEventToListeners(lux);
        });
  }

  @Test
  public void afterASkipTheNightClockComesBackAtOnce() throws Exception {
    Intent skipped = new Intent(app, MainActivity.class).putExtra("page", ScreenHost.SUBWAY).putExtra("wake", false);
    ActivityController<MainActivity> c = board(new JSONObject().put("nightTrigger", "schedule").put("nightStart", 0)
        .put("nightEnd", 1440).put("weekendNight", false), skipped);
    try {
      ScreenHost host = HostUiTest.first(c.get().findViewById(android.R.id.content), ScreenHost.class);
      Echo.until(() -> host.overlay() instanceof BedsideView);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
      assertEquals("dim, to sleep on", .02f, c.get().getWindow().getAttributes().screenBrightness, .001f);
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void settingsOffersPreviewSunrise() throws Exception {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    SettingsScreen settings = new SettingsScreen(activity, new JSONArray(), BoardSettings.read(activity),
        new SettingsScreen.Listener() {
          @Override public void save(JSONObject saved) {}
          @Override public void cancel() {}
          @Override public void testChime() {}
          @Override public void loadStations() {}
          @Override public void downloadUpdate() {}
          @Override public void installUpdate() {}
          @Override public void addPhotos() {}
          @Override public void showWelcome() {}
        });
    Echo.layout(settings);
    HostUiTest.named(settings, "Alarms").performClick();
    Echo.layout(settings);
    HostUiTest.named(settings, "30 min"); // the Sunrise row, on its new default
    long now = System.currentTimeMillis();
    HostUiTest.named(settings, "Preview sunrise").performClick();
    Intent started = shadowOf(activity).getNextStartedActivity();
    assertNotNull("the row opens the sunrise", started);
    assertEquals(RingActivity.class.getName(), started.getComponent().getClassName());
    assertEquals("preview", started.getStringExtra("mode"));
    assertEquals("a minute from now", now + RingActivity.PREVIEW_MS, started.getLongExtra("trigger", 0), 1500);
    assertNull("nothing is armed by looking", alarms.getNextAlarmClock());
    // The picture: scrolled down to the Sunrise rows, the switches settled.
    for (android.view.ViewParent up = HostUiTest.named(settings, "Preview sunrise").getParent(); up != null; up = up.getParent())
      if (up instanceof android.widget.ScrollView) ((android.widget.ScrollView) up).scrollTo(0, Echo.H);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
    Echo.save(settings, "settings-alarms");
  }
}
