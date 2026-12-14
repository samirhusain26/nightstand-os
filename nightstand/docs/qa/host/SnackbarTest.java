package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.RectF;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SnackbarTest {
  private Application app;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
  }

  @Test public void showsTheMessageAndRunsItsActionOnce() {
    int[] ran = {0};
    Snackbar.show(new View(app), "Alarm deleted", "Undo", () -> ran[0]++);
    assertEquals("Alarm deleted", Snackbar.last());
    Snackbar.runLastAction();
    Snackbar.runLastAction();
    assertEquals(1, ran[0]);
  }

  @Test public void leavesTheWindowAfterSixSeconds() {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    View page = new View(activity);
    activity.setContentView(page);
    Snackbar.show(page, "Photo hidden", "Undo", () -> {});
    ViewGroup content = activity.findViewById(android.R.id.content);
    assertEquals(2, content.getChildCount());
    Snackbar.show(page, "Alarm deleted", "Undo", () -> {});
    assertEquals("a new message replaces the old", 2, content.getChildCount());
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Snackbar.ACTION_MS + 400));
    assertEquals(1, content.getChildCount());
  }

  @Test public void aRepeatTapRightAfterShowingDoesNotRunTheAction() {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    View page = new View(activity);
    activity.setContentView(page);
    int[] ran = {0};
    Snackbar.show(page, "Can't open Find Hub", "Get Find Hub", () -> ran[0]++);
    ViewGroup content = activity.findViewById(android.R.id.content);
    Snackbar bar = (Snackbar) content.getChildAt(1);
    bar.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
    bar.layout(0, 0, 1280, 800);
    bar.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1280, 800,
        android.graphics.Bitmap.Config.ARGB_8888)));
    float x = bar.actionArea().centerX(), y = bar.actionArea().centerY();
    assertEquals("away from Home the message keeps its place", 800 - 146, bar.pillArea().bottom, .5f);
    long now = android.os.SystemClock.uptimeMillis();
    bar.onTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_UP, x, y, 0));
    assertEquals("too soon after it appeared", 0, ran[0]);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Snackbar.ARM_MS));
    now = android.os.SystemClock.uptimeMillis();
    bar.onTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_UP, x, y, 0));
    assertEquals(1, ran[0]);
  }

  @Test public void theMessageSitsUnderHomesTilesAndKeepsOutOfTheNightLightCorner() throws Exception {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> {});
    activity.setContentView(home);
    home.update(EchoScreensTest.sample());
    Echo.render(home);
    ViewGroup content = activity.findViewById(android.R.id.content);
    RectF tiles = home.subwayTile(), light = home.nightLightPill();
    // The longest thing Home can be asked to say is Android's own reason for a failed update.
    StringBuilder longest = new StringBuilder();
    while (longest.length() < 200) longest.append("The update could not be installed. ");
    for (String message : new String[] {"Photo hidden", longest.toString()}) {
      Snackbar.show(home, message, "Undo", () -> {});
      Snackbar bar = (Snackbar) content.getChildAt(1);
      Echo.render(bar);
      RectF pill = bar.pillArea();
      assertEquals(64, pill.height(), .5f);
      assertTrue("under the tiles: " + pill, pill.top >= tiles.bottom);
      assertTrue("above the page dots: " + pill, pill.bottom <= Echo.H - 32);
      assertTrue("inside the left margin: " + pill, pill.left >= 56);
      assertTrue("clear of the Night light pill: " + pill + " and " + light, pill.right <= light.left - 16);
      assertTrue("Undo stays inside the pill", bar.actionArea().right <= pill.right + .5f
          && bar.actionArea().left > pill.left);
      if (message.length() < 20) assertEquals("a short message is centred", Echo.W / 2f, pill.centerX(), 1);
      android.graphics.Bitmap shot = Echo.render(home);
      bar.draw(new android.graphics.Canvas(shot));
      Echo.save(shot, message.length() < 20 ? "echo-home-message" : "echo-home-long-message");
    }

    // The app raises some messages from the page host; they go where the page that shows wants them.
    ScreenHost pages = new ScreenHost(activity, new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)),
        page -> {}), new View(activity));
    activity.setContentView(pages);
    Echo.layout(pages);
    Snackbar.show(pages, "Install YouTube Music from Play");
    assertEquals("over Home: the band under its tiles", Echo.H - 32, drawn(content).bottom, .5f);
    pages.show(1);
    Snackbar.show(pages, "Install YouTube Music from Play");
    RectF elsewhere = drawn(content);
    assertEquals("over any other page: where it always was, above that page's bottom controls",
        Echo.H - 146, elsewhere.bottom, .5f);
    assertEquals(Echo.W / 2f, elsewhere.centerX(), 1);
  }

  /** The message pill of the Snackbar that shows, once drawn at the Echo's size. */
  private static RectF drawn(ViewGroup content) {
    Snackbar bar = (Snackbar) content.getChildAt(content.getChildCount() - 1);
    Echo.render(bar);
    return bar.pillArea();
  }

  @Test public void bikeStripPluralizesProtectsWalkTimeAndFitsTwoColumns() throws Exception {
    org.json.JSONObject singular = new org.json.JSONObject().put("name", "Broadway & Moylan Pl")
        .put("bikes", 1).put("ebikes", 1).put("docks", 1).put("meters", 150);
    org.json.JSONObject crowded = new org.json.JSONObject().put("name", "Central Park West & W 106 St")
        .put("bikes", 1).put("ebikes", 3).put("docks", 36).put("meters", 380);
    assertEquals("1 bike · 1 e-bike · 1 dock", BikeStrip.counts(singular));
    assertEquals("1 bike · 3 e-bikes · 36 docks", BikeStrip.counts(crowded));

    BikeStrip strip = new BikeStrip(app);
    strip.update(new org.json.JSONArray().put(singular).put(crowded));
    assertTrue(strip.getContentDescription().toString().contains("1 bike · 1 e-bike · 1 dock, 2 min walk"));
    assertTrue(strip.getContentDescription().toString().contains("1 bike · 3 e-bikes · 36 docks, 5 min walk"));

    // Commute's bike shelf is 1168 x 130 at 1280x800 (unit 1); each dock column gets the rest halved.
    strip.measure(View.MeasureSpec.makeMeasureSpec(1168, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(130, View.MeasureSpec.EXACTLY));
    strip.layout(0, 0, 1168, 130);
    strip.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1168, 130,
        android.graphics.Bitmap.Config.ARGB_8888)));

    android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    float avail = (1168f - strip.columnsLeft(1) - 40f - 40f) / 2f;
    assertTrue("dock columns have room: " + avail, avail > 380);
    Look.type(p, app, BikeStrip.NAME_SIZE, 600);
    String shortLine1 = BikeStrip.line1(p, "Broadway & Moylan Pl", 2, avail);
    assertTrue(shortLine1, shortLine1.endsWith(" · 2 min") && p.measureText(shortLine1) <= avail);
    assertFalse(shortLine1, shortLine1.contains("…"));
    String longLine1 = BikeStrip.line1(p, "Central Park West & W 106 St", 5, avail);
    assertTrue(longLine1, longLine1.endsWith(" · 5 min") && p.measureText(longLine1) <= avail);
  }

  @Test public void clockViewRespectsSunriseOffAnd24HourSettings() {
    try {
      Alarms.Alarm morning = new Alarms.Alarm(1, 7, 5, 0b0011111, true);
      Alarms.Alarm evening = new Alarms.Alarm(2, 19, 5, 0b1100000, true);
      assertEquals("Mon–Fri · sunrise", ClockView.summary(morning));
      assertEquals("Mon–Fri · sunrise", ClockView.summary(morning, true));
      assertEquals("Mon–Fri", ClockView.summary(morning, false));
      assertEquals("7:05", ClockView.time(morning, false));
      assertEquals("07:05", ClockView.time(morning, true));
      assertEquals("19:05", ClockView.time(evening, true));

      AlarmStore.replaceAll(app, java.util.Arrays.asList(morning, evening));
      Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
      ClockView clock = new ClockView(activity, new PhotoBackdrop(new PhotoLibrary(app)));

      BoardSettings.put(app, "alarmSunrise", 0);
      BoardSettings.put(app, "hour24", false);
      clock.refresh();
      Echo.render(clock);
      String desc12NoSunrise = clock.getContentDescription().toString();
      assertTrue(desc12NoSunrise, desc12NoSunrise.contains("7:05 AM, Mon–Fri, on."));
      assertFalse(desc12NoSunrise, desc12NoSunrise.contains("sunrise"));

      BoardSettings.put(app, "alarmSunrise", 15);
      BoardSettings.put(app, "hour24", true);
      clock.refresh();
      Echo.render(clock);
      String desc24Sunrise = clock.getContentDescription().toString();
      assertTrue(desc24Sunrise, desc24Sunrise.contains("07:05, Mon–Fri · sunrise, on."));
      assertTrue(desc24Sunrise, desc24Sunrise.contains("19:05, Sat, Sun · sunrise, on."));
      assertFalse(desc24Sunrise, desc24Sunrise.contains("AM") || desc24Sunrise.contains("PM"));
    } finally {
      app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
    }
  }

  @Test public void switchSlidesInAHundredAndSixtyMilliseconds() {
    assertEquals(0f, Toggle.position(true, 0, false), 0);
    assertEquals(1f, Toggle.position(true, Toggle.MS, false), 0);
    assertEquals(1f, Toggle.position(false, 0, false), 0);
    float half = Toggle.position(true, Toggle.MS / 2, false);
    assertTrue("eases out", half > 0.5f && half < 1f);
    assertEquals(1f, Toggle.position(true, 0, true), 0);
  }
}
