package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import java.util.Arrays;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AlarmFlowTest {
  private Application app;
  private AlarmManager alarms;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
  }

  private final List<ActivityController<RingActivity>> rings = new java.util.ArrayList<>();

  /** Every ring screen ends paused and destroyed, so RingActivity.showing doesn't leak into later suites. */
  @After
  public void finishRings() {
    for (ActivityController<RingActivity> c : rings) if (!c.get().isDestroyed()) c.pause().stop().destroy();
  }

  private static Alarms.Alarm weekday(int id, int h, int m) {
    return new Alarms.Alarm(id, h, m, 0b0011111, true);
  }

  private long next() {
    AlarmManager.AlarmClockInfo info = alarms.getNextAlarmClock();
    assertNotNull("an alarm clock is armed", info);
    return info.getTriggerTime();
  }

  private ActivityController<RingActivity> ring(String mode, long trigger) {
    Intent i = new Intent(app, RingActivity.class).putExtra("mode", mode).putExtra("trigger", trigger);
    ActivityController<RingActivity> c = Robolectric.buildActivity(RingActivity.class, i);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    rings.add(c);
    return c.setup();
  }

  /** Draws the whole ring screen a few dozen times so the mascot's eyes finish opening. */
  private static void saveRing(RingActivity ring, String file) throws Exception {
    View root = (View) ring.view().getParent();
    for (int i = 0; i < 40; i++) Echo.render(root);
    Echo.save(root, file);
  }

  @Test
  public void savingAlarmArmsDawnTrigger() {
    long now = System.currentTimeMillis();
    List<Alarms.Alarm> list = Arrays.asList(weekday(1, 7, 0), new Alarms.Alarm(2, 6, 15, 0, true));
    AlarmStore.replaceAll(app, list);
    // The sunrise starts DAWN_MS before the ring, or now when the ring is nearer than that.
    assertEquals(Math.max(now, Alarms.nextTrigger(list, now) - Alarms.DAWN_MS), next(), 1500);
  }

  @Test
  public void bootReschedulesNextAlarm() {
    app.getSharedPreferences(AlarmScheduler.PREFS, 0).edit()
        .putString("alarms", Alarms.toJson(Arrays.asList(weekday(1, 7, 0)))).commit();
    assertNull(alarms.getNextAlarmClock());
    new AlarmReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    assertNotNull(alarms.getNextAlarmClock());
  }

  @Test
  public void tapSnoozesNineMinutes() throws Exception {
    long now = System.currentTimeMillis();
    ActivityController<RingActivity> c = ring("alarm", now);
    RingActivity ring = c.get();
    assertTrue(ring.ringing());
    saveRing(ring, "echo-alarm-ringing");
    EchoScreensTest.tap(ring.view(), 640, 300);
    assertFalse(ring.ringing());
    assertEquals(now + Alarms.SNOOZE_MS, next(), 1500);
    assertTrue(ring.view().getContentDescription().toString(),
        ring.view().getContentDescription().toString().contains("Rings again in 9 min"));
    saveRing(ring, "echo-alarm-snoozed");
    c.pause().stop().destroy();
  }

  @Test
  public void homeWhileRingingBringsTheRingBack() {
    ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis());
    ActivityController<MainActivity> home = Robolectric.buildActivity(MainActivity.class);
    home.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    home.setup();
    Intent back = shadowOf(home.get()).getNextStartedActivity();
    assertNotNull("ring screen returns over Home", back);
    assertEquals(RingActivity.class.getName(), back.getComponent().getClassName());
    EchoScreensTest.tap(c.get().view(), 640, 300);
    assertFalse("a snoozed alarm lets Home stay", RingActivity.live);
    c.pause().stop().destroy();
    home.pause().stop().destroy();
  }

  @Test
  public void dawnRampsBrightnessBeforeTheRing() throws Exception {
    long now = System.currentTimeMillis();
    ActivityController<RingActivity> c = ring("alarm", now + Alarms.DAWN_MS / 2);
    RingActivity ring = c.get();
    assertFalse("dawn first, sound at the trigger", ring.ringing());
    assertEquals("half way up the sun curve, which is still dim", SunCurve.brightness(.5f),
        ring.getWindow().getAttributes().screenBrightness, .01f);
    saveRing(ring, "echo-alarm-dawn");
    c.pause().stop().destroy();
  }

  /** Presses the eyes, holds for ms, then lets go; then lets the happy beat pass. */
  static void holdEyes(View v, long ms) {
    long t = android.os.SystemClock.uptimeMillis();
    v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 640, 272, 0));
    v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + ms, android.view.MotionEvent.ACTION_MOVE, 646, 276, 0));
    v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + ms + 10, android.view.MotionEvent.ACTION_UP, 646, 276, 0));
    shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(RingActivity.HAPPY_MS + 50));
  }

  @Test
  public void holdingTheEyesStopsAndOpensSubway() throws Exception {
    ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis());
    RingActivity ring = c.get();
    long t = android.os.SystemClock.uptimeMillis();
    ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 640, 272, 0));
    shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600));
    saveRing(ring, "echo-alarm-holding");
    assertTrue("still ringing part way through the hold", ring.ringing());
    ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 1000, android.view.MotionEvent.ACTION_MOVE, 640, 272, 0));
    assertFalse("the sound stops as the hold completes", RingActivity.live);
    saveRing(ring, "echo-alarm-happy");
    shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(RingActivity.HAPPY_MS + 50));
    Intent started = shadowOf(ring).getNextStartedActivity();
    assertNotNull(started);
    assertEquals(MainActivity.class.getName(), started.getComponent().getClassName());
    assertEquals(ScreenHost.SUBWAY, started.getIntExtra("page", -1));
    assertTrue(ring.isFinishing());
  }

  @Test
  public void shortHoldNeitherStopsNorSnoozes() {
    ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis());
    RingActivity ring = c.get();
    holdEyes(ring.view(), 500);
    assertFalse(ring.isFinishing());
    assertTrue("a half-second press is not a tap", ring.ringing());
    c.pause().stop().destroy();
  }

  @Test
  public void holdingAwayFromTheEyesDoesNotStop() {
    ActivityController<RingActivity> c = ring("alarm", System.currentTimeMillis());
    RingActivity ring = c.get();
    long t = android.os.SystemClock.uptimeMillis();
    ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 640, 700, 0));
    ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 1500, android.view.MotionEvent.ACTION_UP, 640, 700, 0));
    assertFalse(ring.isFinishing());
    assertEquals("a press elsewhere snoozes", RingActivity.SNOOZED, ring.state());
    c.pause().stop().destroy();
  }

  /** A daily alarm a few minutes from now, so its sunrise is under way. */
  private List<Alarms.Alarm> soon(int minutes) {
    java.time.ZonedDateTime t = java.time.ZonedDateTime.now(Alarms.ZONE).plusMinutes(minutes);
    List<Alarms.Alarm> list = Arrays.asList(new Alarms.Alarm(1, t.getHour(), t.getMinute(), 0b1111111, true));
    AlarmStore.replaceAll(app, list);
    return list;
  }

  @Test
  public void aTapDuringTheSunrisePeeksAtTheBoardAndTheSunriseComesBack() {
    List<Alarms.Alarm> list = soon(10);
    long trigger = Alarms.nextTrigger(list, System.currentTimeMillis());
    RingActivity ring = ring("alarm", trigger).get();
    assertTrue(ring.view().getContentDescription().toString().contains("Tap to see the board"));
    EchoScreensTest.tap(ring.view(), 640, 300);
    Intent board = shadowOf(ring).getNextStartedActivity();
    assertNotNull("the board comes forward", board);
    assertEquals(MainActivity.class.getName(), board.getComponent().getClassName());
    assertTrue("as a peek", board.getBooleanExtra("peek", false));
    assertFalse("the alarm is not skipped", ring.isFinishing() || AlarmScheduler.handled(app, trigger));
    assertEquals(RingActivity.DAWN, ring.state());
    AlarmScheduler.reschedule(app); // what the board does when it comes forward
    assertTrue("the board's re-arming does not re-open the sunrise during the peek",
        next() >= System.currentTimeMillis() + RingActivity.PEEK_MS - 1000);
    shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(RingActivity.PEEK_MS - 1000));
    assertNull("not back yet", shadowOf(ring).getNextStartedActivity());
    shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1500));
    Intent back = shadowOf(ring).getNextStartedActivity();
    assertNotNull("the sunrise comes back by itself", back);
    assertEquals(RingActivity.class.getName(), back.getComponent().getClassName());
    assertTrue(back.getBooleanExtra("front", false));
    assertEquals(RingActivity.DAWN, ring.state());
  }

  @Test
  public void sunriseHoldSkipsTodayAndCannotReArm() {
    List<Alarms.Alarm> list = soon(3);
    long trigger = Alarms.nextTrigger(list, System.currentTimeMillis());
    ActivityController<RingActivity> c = ring("alarm", trigger);
    RingActivity ring = c.get();
    assertTrue(ring.view().getContentDescription().toString().contains("Hold the eyes to skip today"));
    EchoScreensTest.tap(ring.view(), 640, 300);
    assertFalse("a tap before the sound peeks, it does not skip", ring.isFinishing());
    assertEquals(RingActivity.DAWN, ring.state());
    holdEyes(ring.view(), RingActivity.HOLD_MS);
    assertTrue(ring.isFinishing());
    assertTrue(AlarmScheduler.handled(app, trigger));
    AlarmScheduler.reschedule(app);
    assertEquals("tomorrow's sunrise, not today's again", Alarms.nextTrigger(list, trigger) - Alarms.DAWN_MS, next());
  }

  @Test
  public void ringShowsTheTimeNowAndTheGreetingForTheHour() {
    long now = System.currentTimeMillis();
    ActivityController<RingActivity> c = ring("alarm", now);
    String said = c.get().view().getContentDescription().toString();
    assertTrue(said, said.contains(RingActivity.greetingAt(now)));
    assertTrue(said, said.contains("Alarm "));
    c.pause().stop().destroy();
  }

  @Test
  public void alarmDueDuringPowerLossIsMissedNotRung() {
    List<Alarms.Alarm> list = soon(-10);
    long due = Alarms.nextTrigger(list, System.currentTimeMillis() - 11 * 60_000L);
    app.getSharedPreferences(AlarmScheduler.PREFS, 0).edit().putLong("armed", due).commit();
    new AlarmReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    assertNotNull(AlarmStore.missedLabel(app));
    assertTrue(AlarmScheduler.handled(app, due));
    assertTrue("nothing rings late", next() > System.currentTimeMillis() + 60 * 60_000L);
    AlarmStore.clearMissed(app);
    assertNull(AlarmStore.missedLabel(app));
  }

  @Test
  public void resumeWhileRingingIsNotMissed() {
    List<Alarms.Alarm> list = soon(-1);
    long due = Alarms.nextTrigger(list, System.currentTimeMillis() - 2 * 60_000L);
    app.getSharedPreferences(AlarmScheduler.PREFS, 0).edit().putLong("armed", due).commit();
    AlarmScheduler.reschedule(app);
    assertNull(AlarmStore.missedLabel(app));
    assertFalse(AlarmScheduler.handled(app, due));
  }

  @Test
  public void lateRingIsReportedNotRung() {
    long late = System.currentTimeMillis() - 5 * 60_000L;
    ActivityController<RingActivity> c = ring("alarm", late);
    assertTrue(c.get().isFinishing());
    assertFalse(c.get().ringing());
    assertNotNull(AlarmStore.missedLabel(app));
  }

  @Test
  public void timerSetAndClear() {
    long end = System.currentTimeMillis() + 5 * 60_000L;
    AlarmScheduler.setTimer(app, end);
    assertEquals(end, next());
    AlarmScheduler.setTimer(app, 0);
    assertNull(alarms.getNextAlarmClock());
  }

  @Test
  public void findPhoneWithoutFindHubOffersIt() {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    ClockView clock = new ClockView(activity, new PhotoBackdrop(new PhotoLibrary(app)));
    Echo.layout(clock);
    assertTrue(clock.findPhone()); // Robolectric resolves no activity for the https view
    assertEquals("Can't open Find Hub", Snackbar.last());
  }

  @Test
  public void deletedAlarmComesBackWithUndo() {
    AlarmStore.replaceAll(app, Arrays.asList(weekday(1, 7, 0)));
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    ClockView clock = new ClockView(activity, new PhotoBackdrop(new PhotoLibrary(app)));
    activity.setContentView(clock);
    clock.refresh();
    Echo.render(clock);
    EchoScreensTest.tap(clock, 200, 220); // the first alarm card opens the editor
    AlarmEditorView editor = HostUiTest.first(activity.findViewById(android.R.id.content), AlarmEditorView.class);
    assertNotNull(editor);
    editor.delete();
    shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue(AlarmStore.load(app).isEmpty());
    assertEquals("Alarm deleted", Snackbar.last());
    Snackbar.runLastAction();
    assertEquals(1, AlarmStore.load(app).size());
  }

  @Test
  public void clockRendersOnPhoto() throws Exception {
    PhotoLibrary library = new PhotoLibrary(app);
    Echo.scene(app.getExternalFilesDir("inbox"), "dusk.jpg", false, 4);
    PhotoLibraryTest.scan(library);
    AlarmStore.replaceAll(app, Arrays.asList(weekday(1, 7, 0), new Alarms.Alarm(2, 9, 30, 0b1100000, false)));
    AlarmScheduler.setTimer(app, System.currentTimeMillis() + 8 * 60_000L + 24_000L);
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    PhotoBackdrop backdrop = new PhotoBackdrop(library);
    ClockView clock = new ClockView(activity, backdrop);
    clock.refresh();
    Echo.render(clock);
    Echo.until(backdrop::hasPhoto);
    Bitmap b = Echo.save(clock, "echo-clock");
    assertEquals("alarm switch uses the accent", Look.ACCENT, b.getPixel(560, 220));
    assertEquals("timer ring uses the accent", Look.ACCENT, b.getPixel(960, 152));
    String said = clock.getContentDescription().toString();
    assertTrue(said, said.contains("7:00 AM") && said.contains("Mon–Fri") && said.contains("9:30 AM, off"));
    assertTrue(said, said.contains("Timer 8:2"));
  }

  @Test
  public void newIntentResetsStoppingHoldAndHappyState() {
    long now = System.currentTimeMillis();
    ActivityController<RingActivity> c = ring("alarm", now);
    RingActivity ring = c.get();
    Echo.layout((View) ring.view().getParent());
    long t = android.os.SystemClock.uptimeMillis();
    ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 640, 272, 0));
    ring.view().dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + RingActivity.HOLD_MS, android.view.MotionEvent.ACTION_MOVE, 640, 272, 0));
    assertTrue("mascot goes happy once hold completes", ring.mascot().happy());
    assertTrue("mascot scaled up by hold", ring.mascot().getScaleX() > 1f);

    // Reusing RingActivity before HAPPY_MS elapses must cancel the pending dismiss and clear hold/stopping/happy.
    c.newIntent(new Intent(app, RingActivity.class).putExtra("mode", "timer").putExtra("trigger", now + 100));
    assertTrue("new timer rings", ring.ringing());
    assertFalse("happy mood cleared", ring.mascot().happy());
    assertEquals("hold scale reset", 1f, ring.mascot().getScaleX(), 0.001f);
    assertEquals("hold scale reset", 1f, ring.mascot().getScaleY(), 0.001f);

    shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(RingActivity.HAPPY_MS + 100));
    assertFalse("pending finishAfterHappy was cancelled", ring.isFinishing());
    assertTrue("new timer stays ringing", ring.ringing());

    // Touch input is no longer blocked by stale stopping = true.
    EchoScreensTest.tap(ring.view(), 640, 300);
    assertTrue("tapping timer dismisses it", ring.isFinishing());
    assertEquals(RingActivity.DONE, ring.state());
  }

  @Test
  public void backKeyIgnoredWhileActiveAndDismissesWhenMissed() {
    long now = System.currentTimeMillis();

    // DAWN: ignored
    ActivityController<RingActivity> dawnC = ring("alarm", now + Alarms.DAWN_MS / 2);
    RingActivity dawn = dawnC.get();
    dawn.onBackPressed();
    assertEquals(RingActivity.DAWN, dawn.state());
    assertFalse(dawn.isFinishing());
    dawnC.pause().stop().destroy();

    // RINGING (alarm) and SNOOZED: ignored
    ActivityController<RingActivity> alarmC = ring("alarm", now);
    RingActivity alarm = alarmC.get();
    alarm.onBackPressed();
    assertEquals(RingActivity.RINGING, alarm.state());
    assertTrue(RingActivity.live);
    assertFalse(alarm.isFinishing());

    alarm.snooze();
    assertEquals(RingActivity.SNOOZED, alarm.state());
    alarm.onBackPressed();
    assertEquals(RingActivity.SNOOZED, alarm.state());
    assertFalse(alarm.isFinishing());
    alarmC.pause().stop().destroy();

    // RINGING (timer): ignored
    ActivityController<RingActivity> timerC = ring("timer", now);
    RingActivity timer = timerC.get();
    timer.onBackPressed();
    assertEquals(RingActivity.RINGING, timer.state());
    assertTrue(RingActivity.live);
    assertFalse(timer.isFinishing());
    timerC.pause().stop().destroy();

    // MISSED: dismisses cleanly; DONE: stays DONE
    ActivityController<RingActivity> missedC = ring("alarm", now);
    RingActivity missed = missedC.get();
    missed.stopRinging();
    assertEquals(RingActivity.MISSED, missed.state());
    missed.onBackPressed();
    assertEquals(RingActivity.DONE, missed.state());
    assertTrue(missed.isFinishing());
    missed.onBackPressed();
    assertEquals(RingActivity.DONE, missed.state());
  }

  @Test
  public void clockRespectsHour24Setting() {
    long afternoon = java.time.ZonedDateTime.of(2026, 12, 7, 14, 5, 0, 0, Alarms.ZONE).toInstant().toEpochMilli();
    long morning = java.time.ZonedDateTime.of(2026, 12, 7, 7, 5, 0, 0, Alarms.ZONE).toInstant().toEpochMilli();
    long now = System.currentTimeMillis();

    BoardSettings.put(app, "hour24", false);
    Intent i = new Intent(app, RingActivity.class).putExtra("mode", "alarm").putExtra("trigger", now)
        .putExtra("occurrence", afternoon);
    ActivityController<RingActivity> c = Robolectric.buildActivity(RingActivity.class, i);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    rings.add(c);
    c.setup();
    RingActivity ring = c.get();
    assertEquals("2:05", ring.clock(afternoon));
    assertEquals("7:05", ring.clock(morning));
    assertTrue(ring.view().getContentDescription().toString(),
        ring.view().getContentDescription().toString().contains("Alarm 2:05"));

    BoardSettings.put(app, "hour24", true);
    assertEquals("14:05", ring.clock(afternoon));
    assertEquals("07:05", ring.clock(morning));
    ring.view().refresh();
    assertTrue(ring.view().getContentDescription().toString(),
        ring.view().getContentDescription().toString().contains("Alarm 14:05"));
    c.pause().stop().destroy();
  }
}
