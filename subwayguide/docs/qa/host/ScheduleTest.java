package nyc.subway.board;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/** The daily schedule on the board: pages by time of day, Night now and Day off, the wind-down block. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScheduleTest {
  private static final long MINUTE = 60_000L;
  private Application app;
  private final List<ActivityController<?>> open = new ArrayList<>();

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    forget();
  }

  @After
  public void forget() {
    for (ActivityController<?> c : open) if (!c.get().isDestroyed()) c.pause().stop().destroy();
    open.clear();
    if (app == null) return;
    WindDown.cancel(app);
    WindDown.clearNight(app);
    SleepTimer.cancel(app);
    for (String prefs : new String[] {WindDown.PREFS, Schedule.PREFS, BoardSettings.PREFS})
      app.getSharedPreferences(prefs, 0).edit().clear().commit();
    WindDown.clock = System::currentTimeMillis;
  }

  /** The wall clock (WindDown's, which the schedule reads) at that New York time, moving with the looper. */
  private static void at(int month, int day, int hour, int minute) {
    Calendar c = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
    c.clear();
    c.set(2026, month - 1, day, hour, minute);
    long t = c.getTimeInMillis(), from = SystemClock.elapsedRealtime();
    WindDown.clock = () -> t + SystemClock.elapsedRealtime() - from;
  }

  private ActivityController<MainActivity> board(JSONObject settings) throws Exception {
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    open.add(controller);
    MainActivity main = controller.get();
    main.getSharedPreferences("subway-board", 0).edit()
        .putString("settings", settings.put("welcomeDone", true).toString()).commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    return controller;
  }

  private static ScreenHost host(MainActivity main) {
    return HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
  }

  private static NightLightView lightIn(MainActivity main) {
    for (View v : HostUiTest.tree(main.findViewById(android.R.id.content)))
      if (v instanceof NightLightView && ((NightLightView) v).isShowing()) return (NightLightView) v;
    return null;
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  private static void swipe(View v, float fromX, float toX) {
    Echo.layout(v);
    long t = SystemClock.uptimeMillis();
    for (int i = 0; i <= 5; i++) {
      int action = i == 0 ? MotionEvent.ACTION_DOWN : i == 5 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
      MotionEvent e = MotionEvent.obtain(t, t + i * 16, action, fromX + (toX - fromX) * Math.min(1, i / 4f), 400, 0);
      v.dispatchTouchEvent(e);
      e.recycle();
    }
  }

  private static void tap(View v, android.graphics.RectF box) {
    Echo.layout(v);
    long t = SystemClock.uptimeMillis();
    for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent e = MotionEvent.obtain(t, t, action, box.centerX(), box.centerY(), 0);
      v.dispatchTouchEvent(e);
      e.recycle();
    }
  }

  private static String trip(MainActivity main) {
    JSONObject s = BoardSettings.read(main);
    StringBuilder b = new StringBuilder();
    for (String key : SettingsScreen.TRIP_FIELDS) b.append(key).append('=').append(s.opt(key)).append(';');
    return b.toString();
  }

  @Test
  public void theDefaultsMatchTheRuleList() {
    ScenePolicy.Rules shipped = Schedule.rules(BoardSettings.defaults()), plain = new ScenePolicy.Rules();
    assertEquals(plain.commute, shipped.commute);
    assertEquals(plain.commuteDays, shipped.commuteDays);
    assertEquals(plain.commuteStart, shipped.commuteStart);
    assertEquals(plain.commuteEnd, shipped.commuteEnd);
    assertEquals(plain.weekend, shipped.weekend);
    assertEquals(plain.weekendStart, shipped.weekendStart);
    assertEquals(plain.weekendEnd, shipped.weekendEnd);
    assertEquals(plain.nightStart, shipped.nightStart);
    assertEquals(plain.nightEnd, shipped.nightEnd);
    assertEquals(plain.trigger, shipped.trigger);
    assertEquals(plain.windDownMin, shipped.windDownMin);
    assertFalse("the wind-down block is off until someone turns it on", shipped.windDown);
    assertEquals(ScreenHost.HOME, ScenePolicy.PAGE_HOME);
    assertEquals(ScreenHost.SUBWAY, ScenePolicy.PAGE_SUBWAY);
    assertEquals(ScreenHost.MUSIC, ScenePolicy.PAGE_MUSIC);
  }

  @Test
  public void subwayOnAWeekdayMorningThenHome() throws Exception {
    at(12, 14, 6, 28); // a Monday
    MainActivity main = board(new JSONObject()).get();
    ScreenHost host = host(main);
    String trip = trip(main);
    assertEquals(ScreenHost.HOME, host.current());
    idle(110_000);
    assertEquals("not before 6:30", ScreenHost.HOME, host.current());
    idle(15_000); // 6:30, untouched for two minutes
    assertEquals(ScreenHost.SUBWAY, host.current());

    swipe(host, 1000, 200); // to Music by hand
    Echo.until(() -> host.current() == ScreenHost.MUSIC);
    idle(4 * MINUTE + 50_000);
    assertEquals("left alone while someone may be reading it", ScreenHost.MUSIC, host.current());
    idle(15_000);
    assertEquals("back to the morning's page after five minutes", ScreenHost.SUBWAY, host.current());

    at(12, 14, 9, 30);
    idle(1100);
    assertEquals("the morning is over", ScreenHost.HOME, host.current());
    assertEquals("the schedule changes pages, never the trip", trip, trip(main));
  }

  @Test
  public void aDayOffKeepsHomeUntilBackToSchedule() throws Exception {
    at(12, 15, 6, 40); // a Tuesday, inside the morning
    Schedule.dayOff(app);
    MainActivity main = board(new JSONObject()).get();
    ScreenHost host = host(main);
    idle(6 * MINUTE);
    assertEquals(ScreenHost.HOME, host.current());
    assertEquals("Day off today: no Subway this morning", Schedule.describe(app));
    Schedule.backToSchedule(app);
    idle(1100);
    assertEquals(ScreenHost.SUBWAY, host.current());
    Schedule.dayOff(app);
    at(12, 16, 0, 1);
    assertEquals("a day off ends at midnight", "", Schedule.override(app));
  }

  @Test
  public void nightNowAndBackToScheduleFromSettings() throws Exception {
    at(12, 14, 15, 0);
    MainActivity main = board(new JSONObject()).get();
    ScreenHost host = host(main);
    idle(1100);
    assertNull(host.overlay());
    host.go(ScreenHost.SETTINGS);
    SettingsScreen s = HostUiTest.first(main.findViewById(android.R.id.content), SettingsScreen.class);
    HostUiTest.named(s, "Schedule").performClick();
    assertThrows("nothing to go back from", AssertionError.class, () -> HostUiTest.named(s, "Back to schedule"));
    HostUiTest.settle(); // the switches finish their slide
    Echo.save(s, "settings-schedule");
    android.widget.ScrollView scroll = (android.widget.ScrollView) HostUiTest.tree(s).stream()
        .filter(v -> v instanceof android.widget.ScrollView && HostUiTest.tree(v).contains(HostUiTest.named(s, "Bedside clock")))
        .findFirst().get();
    Echo.layout(s);
    int y = 0; // the "Bedside clock" group's top inside the scrolled body
    for (View v = HostUiTest.named(s, "Bedside clock"); v != scroll; v = (View) v.getParent()) y += v.getTop();
    scroll.scrollTo(0, y - 140);
    Echo.save(s, "settings-schedule-bedside");
    scroll.scrollTo(0, 10_000);
    Echo.save(s, "settings-schedule-night");
    scroll.scrollTo(0, 0);
    HostUiTest.named(s, "Night now").performClick();
    HostUiTest.named(s, "Night until 6:00 AM.");
    HostUiTest.named(s, "Back to schedule");
    HostUiTest.settle();
    Echo.save(s, "settings-schedule-night-now");
    HostUiTest.named(s, "Done").performClick();
    idle(16_000); // closing Settings at night shows Home dimly first
    Echo.until(() -> host.overlay() instanceof BedsideView);

    host.go(ScreenHost.SETTINGS);
    SettingsScreen again = HostUiTest.first(main.findViewById(android.R.id.content), SettingsScreen.class);
    HostUiTest.named(again, "Schedule").performClick();
    HostUiTest.named(again, "Back to schedule").performClick();
    assertThrows(AssertionError.class, () -> HostUiTest.named(again, "Back to schedule"));
    HostUiTest.named(again, "Done").performClick();
    idle(1100);
    assertNull("the afternoon again", host.overlay());
  }

  @Test
  public void anAlarmStoppedByHandEndsNightNow() throws Exception {
    at(12, 14, 15, 0);
    Schedule.nightNow(app);
    MainActivity main = board(new JSONObject()).get();
    idle(1100);
    assertTrue(host(main).overlay() instanceof BedsideView);
    main.onNewIntent(new android.content.Intent(main, MainActivity.class).putExtra("page", ScreenHost.SUBWAY)
        .putExtra("wake", true));
    idle(1100);
    assertNull(host(main).overlay());
    assertEquals("", Schedule.override(app));
    idle(Alarms.AWAKE_MS + 3 * MINUTE);
    assertNull("no night clock in the afternoon", host(main).overlay());
    assertEquals("Subway was held, then the afternoon's page", ScreenHost.HOME, host(main).current());
  }

  @Test
  public void theWindDownBlockStartsOnceAndSurvivesARestart() throws Exception {
    JSONObject settings = new JSONObject().put("windDownAuto", true).put("windDownMin", 15);
    at(12, 14, 21, 44); // the night starts at 10:00 PM on a Monday
    ActivityController<MainActivity> first = board(new JSONObject(settings.toString()));
    idle(30_000);
    assertFalse(WindDown.running(app));
    idle(31_000);
    assertTrue("started by itself at 9:45", WindDown.running(app));
    assertNotNull("on the light screen", lightIn(first.get()));
    long start = app.getSharedPreferences(WindDown.PREFS, 0).getLong("start", 0), end = WindDown.endsAt(app);
    assertEquals("it ends dark as the night starts", 15 * MINUTE, end - start, 61_000);
    idle(4 * MINUTE);
    Echo.save(lightIn(first.get()), "echo-schedule-wind-down");

    first.pause().stop().destroy(); // a restart in the middle
    ActivityController<MainActivity> second = board(new JSONObject(settings.toString()));
    idle(1100);
    assertTrue(WindDown.running(app));
    assertEquals("the same wind-down, not a new one", start,
        app.getSharedPreferences(WindDown.PREFS, 0).getLong("start", 0));
    NightLightView light = lightIn(second.get());
    assertNotNull(light);
    Echo.layout(light);
    tap(light, light.word("Night")); // stopped by hand
    assertFalse(WindDown.running(app));
    idle(2 * MINUTE);
    assertFalse("not again this evening", WindDown.running(app));

    at(12, 15, 21, 45);
    idle(1100);
    assertTrue("the next evening's block", WindDown.running(app));
  }

  /**
   * P9's picture showed the eyes small at the top left. Not a layout fault: the eyes open and grow in
   * over their first frames (MascotView re-centres them at frame 15, half a second at 30 fps), and that
   * picture was the first frame. The night clock after a wind-down does exactly what the bedside clock does.
   */
  @Test
  public void theNightClockAfterAWindDownDrawsItsEyesAsTheBedsideClockDoes() throws Exception {
    at(12, 14, 15, 0);
    ActivityController<MainActivity> plain = board(new JSONObject().put("nightTrigger", "schedule")
        .put("nightStart", 0).put("nightEnd", 1440).put("weekendNight", false));
    Echo.until(() -> host(plain.get()).overlay() instanceof BedsideView);
    Rect plainFirst = eyes(Echo.render(host(plain.get())));
    Rect plainSettled = settled(host(plain.get()));
    assertEquals("the bedside clock's eyes end centred", Echo.W / 2, plainSettled.centerX(), 4);
    plain.pause().stop().destroy();
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();

    // As P9's test reaches it: the bedside clock switched off, a wind-down run to its end.
    at(12, 14, 21, 0);
    MainActivity main = board(new JSONObject().put("dim", false).put("windDownMin", 15)).get();
    main.openNightLight();
    NightLightView light = lightIn(main);
    Echo.layout(light);
    tap(light, light.word(WindDown.WORD));
    assertTrue(WindDown.running(app));
    idle(15 * MINUTE + 2000);
    assertFalse(WindDown.running(app));
    assertTrue(host(main).overlay() instanceof BedsideView);
    assertEquals("the same first frame", plainFirst, eyes(Echo.render(host(main))));
    Rect drawn = settled(host(main));
    assertEquals("the same eyes once grown: " + drawn + " vs " + plainSettled, plainSettled, drawn);
    Echo.save(host(main), "echo-schedule-night-clock");
  }

  /** The eyes after the frames a person sees in the first second. */
  private static Rect settled(View host) {
    for (int i = 0; i < 40; i++) Echo.render(host);
    return eyes(Echo.render(host));
  }

  /** The lit pixels in the top part of the bedside clock, where the eyes are. */
  private static Rect eyes(Bitmap b) {
    int left = b.getWidth(), top = b.getHeight(), right = 0, bottom = 0;
    for (int y = 0; y < b.getHeight() * 42 / 100; y++)
      for (int x = 0; x < b.getWidth(); x++)
        if (Echo.luma(b.getPixel(x, y)) > .05f) {
          left = Math.min(left, x);
          right = Math.max(right, x + 1);
          top = Math.min(top, y);
          bottom = Math.max(bottom, y + 1);
        }
    assertTrue("no eyes drawn", right > left);
    return new Rect(left, top, right, bottom);
  }
}
