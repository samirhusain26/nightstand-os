package nyc.subway.board;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/**
 * The evening extras (P10): the bedtime reminder, the warmer evening screen and the breathing light. Times are set
 * around the real New York minute the test runs at, so the board's own clock needs no seam.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class EveningExtrasTest {
  private Application app;
  private int chimes;
  private final List<ActivityController<?>> open = new ArrayList<>();

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    forget();
    BedtimeReminder.chime = c -> chimes++;
  }

  @After
  public void forget() {
    for (ActivityController<?> c : open) if (!c.get().isDestroyed()) c.pause().stop().destroy();
    open.clear();
    if (app == null) return;
    WindDown.cancel(app);
    WindDown.clearNight(app);
    app.getSharedPreferences(WindDown.PREFS, 0).edit().clear().commit();
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
    BedtimeReminder.chime = BedtimeReminder.BELL;
    NightLightView.lamps = NightLightView.ROOM_LIGHTS;
    RingActivity.showing = false;
  }

  private static int minute(int fromNow) {
    Calendar c = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
    return ((c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE) + fromNow) % 1440 + 1440) % 1440;
  }

  private ActivityController<MainActivity> board(JSONObject settings) throws Exception {
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    open.add(controller);
    MainActivity main = controller.get();
    main.getSharedPreferences("subway-board", 0).edit()
        .putString("settings", settings.put("welcomeDone", true).toString()).commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    idle(1500); // a tick or two
    return controller;
  }

  private static ViewGroup content(Activity a) {
    return a.findViewById(android.R.id.content);
  }

  private static <T> T find(Activity a, Class<T> type) {
    for (View v : HostUiTest.tree(content(a))) if (type.isInstance(v)) return type.cast(v);
    return null;
  }

  private static BedtimeReminder reminder(Activity a) {
    BedtimeReminder r = find(a, BedtimeReminder.class);
    return r != null && r.isOpen() ? r : null;
  }

  private static NightLightView light(Activity a) {
    NightLightView l = find(a, NightLightView.class);
    return l != null && l.isShowing() ? l : null;
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  private static void tap(View v, RectF box) {
    assertFalse("nothing to tap", box.isEmpty());
    Echo.layout(v);
    long t = SystemClock.uptimeMillis();
    for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent e = MotionEvent.obtain(t, t, action, box.centerX(), box.centerY(), 0);
      v.dispatchTouchEvent(e);
      e.recycle();
    }
  }

  private static NightLightView openLight(MainActivity main) {
    main.openNightLight();
    NightLightView light = light(main);
    assertNotNull(light);
    Echo.layout(light);
    return light;
  }

  // ---- nothing set up

  @Test
  public void aUnitWithNothingSetUpShowsNothingNew() throws Exception {
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false)
        .put("bedtimeAt", minute(0)).put("eveningWarmFrom", minute(-40)));
    MainActivity main = controller.get();
    idle(3000);
    assertNull("no reminder", reminder(main));
    assertEquals("no bell", 0, chimes);
    assertNull("no warm view in the window", find(main, WarmTint.class));
    NightLightView light = openLight(main);
    assertTrue("no Breathe word", light.word(Breathing.WORD).isEmpty());
    assertFalse(light.word(WindDown.WORD).isEmpty());
  }

  // ---- the bedtime reminder

  @Test
  public void theReminderShowsOnceAnEveningWithOneQuietBell() throws Exception {
    JSONObject settings = new JSONObject().put("dim", false).put("bedtime", true).put("bedtimeAt", minute(-5));
    ActivityController<MainActivity> controller = board(settings);
    MainActivity main = controller.get();
    BedtimeReminder r = reminder(main);
    assertNotNull("shown five minutes after its time", r);
    assertEquals("one bell", 1, chimes);
    assertTrue(r.getContentDescription().toString().startsWith("Time to wind down"));
    Echo.save(content(main), "echo-evening-reminder");

    r.notNow();
    assertNull(reminder(main));
    idle(5000);
    assertNull("not again this evening", reminder(main));
    assertEquals(1, chimes);

    controller.pause().stop().destroy();
    MainActivity again = board(new JSONObject(settings.toString())).get();
    assertNull("nor after a restart", reminder(again));
    assertEquals(1, chimes);

    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().putString(BedtimeReminder.SHOWN, "2000-01-01").commit();
    idle(1500);
    assertNotNull("a new evening shows it again", reminder(again));
    assertEquals(2, chimes);
  }

  @Test
  public void outsideItsHalfHourItWaitsForTomorrow() throws Exception {
    MainActivity main = board(new JSONObject().put("dim", false).put("bedtime", true).put("bedtimeAt", minute(-31))).get();
    assertNull(reminder(main));
    main = board(new JSONObject().put("dim", false).put("bedtime", true).put("bedtimeAt", minute(10))).get();
    assertNull(reminder(main));
    assertEquals(0, chimes);
  }

  @Test
  public void windDownStartsAWindDownOnTheLightScreen() throws Exception {
    MainActivity main = board(new JSONObject().put("dim", false).put("bedtime", true).put("bedtimeAt", minute(0))).get();
    BedtimeReminder r = reminder(main);
    assertNotNull(r);
    r.windDown();
    assertNull("the card has gone", reminder(main));
    assertTrue(WindDown.running(app));
    NightLightView light = light(main);
    assertNotNull("the light screen shows the wind-down", light);
    assertTrue(light.windingDown());
    assertEquals(WindDown.WORD, light.on());
    assertEquals("from amber", Sunset.TOP, light.level(), .01f);
  }

  @Test
  public void neverInTheNightBlockOrWhileAnAlarmHasTheScreen() throws Exception {
    MainActivity main = board(new JSONObject().put("dim", true).put("nightTrigger", "schedule")
        .put("nightStart", minute(-60)).put("nightEnd", minute(60)).put("weekendNight", false)
        .put("bedtime", true).put("bedtimeAt", minute(0))).get();
    idle(3000);
    assertTrue("the night clock is up", HostUiTest.first(content(main), ScreenHost.class).overlay() instanceof BedsideView);
    assertNull("no reminder at night", reminder(main));
    assertEquals("and no sound", 0, chimes);
    open.get(0).pause().stop().destroy();

    RingActivity.showing = true;
    main = board(new JSONObject().put("dim", false).put("bedtime", true).put("bedtimeAt", minute(0))).get();
    idle(3000);
    assertNull("nothing while an alarm rings", reminder(main));
    assertEquals(0, chimes);
    RingActivity.showing = false;
    idle(1500);
    assertNotNull("it waits for the alarm, inside its half hour", reminder(main));
    assertEquals(1, chimes);
  }

  // ---- the warmer evening screen

  @Test
  public void theWashKeepsBlackAndWarmsWhite() throws Exception {
    Activity a = Robolectric.buildActivity(Activity.class).setup().get();
    for (int under : new int[] {Color.WHITE, Color.BLACK, 0xFF4080C0}) {
      FrameLayout frame = new FrameLayout(a);
      View page = new View(a);
      page.setBackgroundColor(under);
      frame.addView(page, -1, -1);
      WarmTint tint = new WarmTint(a);
      frame.addView(tint, -1, -1);
      tint.set(1);
      Bitmap b = Echo.render(frame);
      int r = (under >> 16 & 0xFF) * 0xFF / 255, g = (under >> 8 & 0xFF) * 0xD4 / 255, bl = (under & 0xFF) * 0xA8 / 255;
      Echo.near(0xFF000000 | r << 16 | g << 8 | bl, b.getPixel(640, 400), 2);
      tint.set(0);
      assertEquals(View.GONE, tint.getVisibility());
      Echo.near(under, Echo.render(frame).getPixel(640, 400), 0);
    }
  }

  @Test
  public void theEveningWarmsThePagesButNotTheLight() throws Exception {
    MainActivity main = board(new JSONObject().put("dim", false).put("eveningWarm", true)
        .put("eveningWarmFrom", minute(-40)).put("nightEnd", minute(120))).get();
    WarmTint tint = find(main, WarmTint.class);
    assertNotNull(tint);
    assertEquals("full after half an hour", 1f, tint.amount(), .001f);
    assertEquals(View.VISIBLE, tint.getVisibility());
    ViewGroup content = content(main);
    assertSame("over everything on the board", tint, content.getChildAt(content.getChildCount() - 1));
    Echo.save(content, "echo-evening-warm-home");

    NightLightView light = openLight(main);
    idle(1500);
    assertEquals("never over the light screen", 0f, tint.amount(), .001f);
    light.close();
    idle(1500);
    assertEquals(1f, tint.amount(), .001f);
    assertSame(tint, content.getChildAt(content.getChildCount() - 1));

    main = board(new JSONObject().put("dim", false).put("eveningWarm", true)
        .put("eveningWarmFrom", minute(-15)).put("nightEnd", minute(120))).get();
    assertEquals("half way in", .5f, find(main, WarmTint.class).amount(), .04f);
    main = board(new JSONObject().put("dim", false).put("eveningWarm", true)
        .put("eveningWarmFrom", minute(60)).put("nightEnd", minute(120))).get();
    assertNull("not before its time", find(main, WarmTint.class));
  }

  @Test
  public void aWindDownWarmsThePeekWhateverTheHour() throws Exception {
    MainActivity main = board(new JSONObject().put("dim", false).put("eveningWarm", true)
        .put("eveningWarmFrom", minute(60)).put("nightEnd", minute(120))).get();
    WindDown.start(app, Sunset.TOP);
    idle(1500);
    NightLightView light = light(main);
    assertNotNull(light);
    light.close(); // a tap on the bare light: Home dimly for a while
    idle(1500);
    WarmTint tint = find(main, WarmTint.class);
    assertNotNull(tint);
    assertEquals(1f, tint.amount(), .001f);
  }

  // ---- the breathing light

  @Test
  public void breatheSwellsAndSinksTheLightThenSinksToDark() throws Exception {
    MainActivity main = board(new JSONObject().put("dim", false).put("breathe", 6)).get();
    NightLightView light = openLight(main);
    tap(light, light.word("Read"));
    idle(NightLightView.GLIDE_MS + 50);
    tap(light, light.word(Breathing.WORD));
    assertEquals(Breathing.WORD, light.on());
    assertTrue(light.breathing());
    idle(NightLightView.GLIDE_MS);
    assertEquals("the top, kept at orange", Breathing.HIGH_TOP, light.level(), .01f);
    assertTrue(light.getContentDescription().toString().contains("Breathe out"));
    Echo.save(light, "echo-evening-breathe-top");
    idle(3000);
    assertEquals(Breathing.level(3000, 6, Breathing.HIGH_TOP), light.level(), .01f);
    idle(3050); // frames land every 33 ms: the first one past six seconds
    assertEquals("the bottom of the out-breath", Breathing.HIGH_TOP - Breathing.DEPTH, light.level(), .01f);
    assertTrue(light.getContentDescription().toString().contains("Breathe in"));
    Echo.save(light, "echo-evening-breathe-bottom");
    idle(3950);
    assertEquals("back at the top", Breathing.HIGH_TOP, light.level(), .01f);

    tap(light, light.word("Night"));
    assertFalse("Night stops it", light.breathing());
    idle(NightLightView.GLIDE_MS + 50);
    float night = light.level();
    idle(5000);
    assertEquals("and the light holds", night, light.level(), .001f);

    tap(light, light.word(Breathing.WORD));
    idle(NightLightView.GLIDE_MS + Breathing.SESSION_MS + 100);
    assertFalse(light.breathing());
    assertTrue("after five minutes it sinks", light.sinking());
    idle(Breathing.SINK_MS + 500);
    assertNull("and closes", light(main));
  }

  // ---- Settings → Night

  @Test
  public void settingsNightHasTheThreeRowsAllOff() throws Exception {
    Activity a = Robolectric.buildActivity(Activity.class).setup().get();
    JSONArray catalog = new JSONObject(Files.readString(Paths.get(System.getProperty("catalogFile")))).getJSONArray("stations");
    SettingsScreen s = new SettingsScreen(a, catalog, BoardSettings.read(a), new SettingsScreen.Listener() {
      public void save(JSONObject settings) {}
      public void cancel() {}
      public void testChime() {}
      public void loadStations() {}
      public void downloadUpdate() {}
      public void installUpdate() {}
      public void addPhotos() {}
      public void showWelcome() {}
    });
    Echo.layout(s);
    HostUiTest.named(s, "Schedule").performClick();
    Echo.layout(s);
    HostUiTest.named(s, "Breathing light");
    HostUiTest.named(s, "Warmer screen in the evening");
    assertThrows("no time until it is on", AssertionError.class, () -> HostUiTest.named(s, "At"));
    HostUiTest.named(s, "Bedtime reminder").performClick();
    HostUiTest.named(s, "Warmer screen in the evening").performClick();
    idle(Toggle.MS + 50);
    Echo.layout(s);
    assertTrue(BoardSettings.bool(a, "bedtime") && BoardSettings.bool(a, "eveningWarm"));
    HostUiTest.named(s, "At");
    HostUiTest.named(s, "6 a min").performClick();
    assertEquals(6, BoardSettings.integer(a, "breathe"));
    idle(Toggle.MS + 50);
    Echo.layout(s);
    for (View v : HostUiTest.tree(s)) // the Night page's own scroll (the second; the first is the section list), at its end
      if (v instanceof android.widget.ScrollView && v.getWidth() > 700) v.scrollTo(0, 10_000);
    Echo.save(s, "echo-settings-evening");
  }
}
