package nyc.subway.board;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class EchoScreensTest {
  private Activity activity;
  private Application app;

  @Before
  public void start() {
    Echo.useBundledFont();
    var c = Robolectric.buildActivity(Activity.class);
    activity = c.get();
    activity.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.setup();
    app = RuntimeEnvironment.getApplication();
  }

  static void swipe(View v, float fromX, float toX) {
    swipe(v, fromX, toX, 400);
  }

  /** A quick sideways drag that starts at height y. */
  static void swipe(View v, float fromX, float toX, float y) {
    long t = SystemClock.uptimeMillis();
    v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, fromX, y, 0));
    v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_MOVE, (fromX + toX) / 2, y + 4, 0));
    v.dispatchTouchEvent(MotionEvent.obtain(t, t + 80, MotionEvent.ACTION_MOVE, toX, y + 8, 0));
    v.dispatchTouchEvent(MotionEvent.obtain(t, t + 90, MotionEvent.ACTION_UP, toX, y + 8, 0));
  }

  /** Runs what a touch posted (a click is posted, not run inside the touch). */
  static void idle() {
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  }

  /** Lets a page settle after a swipe. */
  static void settle() {
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500));
  }

  static void tap(View v, float x, float y) {
    long t = SystemClock.uptimeMillis();
    v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0));
    v.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0));
  }

  static HomeView.HomeState sample() {
    HomeView.HomeState s = new HomeView.HomeState();
    s.time = "7:42";
    s.date = "Saturday, December 6";
    s.weatherPlace = "Harlem";
    s.weatherTemp = "41°";
    s.weatherLabel = "Rain possible";
    s.weatherKind = "rain";
    s.nextAlarm = "7:00 Mon";
    s.route = "1";
    s.trip = "Downtown · 125 St";
    s.leaveIn = "4";
    s.nextTrains = "then 14 · 21 · 29 min";
    s.nowTitle = "Song title";
    s.nowArtist = "Artist";
    s.playing = true;
    return s;
  }

  @Test
  public void swipeLeftFromHomeShowsSubway() {
    View[] pages = new View[4];
    for (int i = 0; i < 4; i++) pages[i] = new View(activity);
    ScreenHost host = new ScreenHost(activity, pages);
    int[] touches = {0};
    host.setOnUserActivity(() -> touches[0]++);
    Echo.layout(host);
    assertEquals(ScreenHost.HOME, host.current());
    // The page follows the finger: half way through a slow drag both pages show, side by side.
    long t = SystemClock.uptimeMillis();
    host.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 1000, 400, 0));
    host.dispatchTouchEvent(MotionEvent.obtain(t, t + 400, MotionEvent.ACTION_MOVE, 900, 400, 0));
    host.dispatchTouchEvent(MotionEvent.obtain(t, t + 800, MotionEvent.ACTION_MOVE, 600, 400, 0));
    assertEquals(View.VISIBLE, pages[ScreenHost.SUBWAY].getVisibility());
    assertEquals(View.VISIBLE, pages[ScreenHost.HOME].getVisibility());
    assertEquals(-400, pages[ScreenHost.HOME].getTranslationX(), 2);
    assertEquals(Echo.W - 400, pages[ScreenHost.SUBWAY].getTranslationX(), 2);
    host.dispatchTouchEvent(MotionEvent.obtain(t, t + 1600, MotionEvent.ACTION_UP, 600, 400, 0));
    settle();
    assertEquals("released short of half way, slowly: back to Home", ScreenHost.HOME, host.current());
    assertEquals(0, pages[ScreenHost.HOME].getTranslationX(), .5f);
    swipe(host, 1000, 500);
    assertEquals(ScreenHost.SUBWAY, host.current());
    settle();
    assertEquals(View.VISIBLE, pages[ScreenHost.SUBWAY].getVisibility());
    assertNotEquals(View.VISIBLE, pages[ScreenHost.HOME].getVisibility());
    swipe(host, 1000, 960);
    assertEquals("a short drag is not a page turn", ScreenHost.SUBWAY, host.current());
    settle();
    swipe(host, 300, 900);
    assertEquals(ScreenHost.HOME, host.current());
    settle();
    swipe(host, 300, 900);
    assertEquals("no page before Home", ScreenHost.HOME, host.current());
    settle();
    assertEquals("the rubber band springs back", 0, pages[ScreenHost.HOME].getTranslationX(), .5f);
    assertTrue(touches[0] >= 4);
    View overlay = new View(activity);
    host.setOverlay(overlay);
    swipe(host, 1000, 500);
    assertEquals("the overlay takes touches", ScreenHost.HOME, host.current());
    host.setOverlay(null);
    host.show(ScreenHost.CLOCK);
    assertEquals(ScreenHost.CLOCK, host.current());
    int[] opened = {-1};
    host.setOpener(target -> opened[0] = target);
    host.go(ScreenHost.SETTINGS);
    assertEquals(ScreenHost.SETTINGS, opened[0]);
    host.go(ScreenHost.SUBWAY);
    assertEquals(ScreenHost.SUBWAY, host.current());
  }

  @Test
  public void homeShowsLeaveInFromBoardSnapshot() throws Exception {
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    try {
      MainActivity main = controller.get();
      main.setTheme(android.R.style.Theme_Material_NoActionBar);
      controller.setup();
      View root = main.findViewById(android.R.id.content);
      HomeView home = HostUiTest.first(root, HomeView.class);
      ScreenHost host = HostUiTest.first(root, ScreenHost.class);
      assertEquals(ScreenHost.HOME, host.current());
      // The host shim's train is 805 s away and the walk is 10 min: leave in 3 min.
      Echo.until(() -> String.valueOf(home.getContentDescription()).contains("Leave in 3 min"));
      tap(home, 300, 560);
      assertEquals(ScreenHost.SUBWAY, host.current());
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void homeRendersWithoutPhotos() throws Exception {
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> {});
    home.update(sample());
    Bitmap b = Echo.save(home, "echo-home-no-photos");
    assertNotEquals(Color.BLACK, b.getPixel(Echo.W / 2, Echo.H / 2));
    assertTrue(home.getContentDescription().toString().contains("Leave in 4 min"));
  }

  @Test
  public void homeRendersOnBrightAndDarkPhotos() throws Exception {
    PhotoLibrary library = new PhotoLibrary(app);
    Echo.scene(app.getExternalFilesDir("inbox"), "bright.jpg", true, 1);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop backdrop = new PhotoBackdrop(library);
    HomeView bright = new HomeView(activity, backdrop, page -> {});
    bright.update(sample());
    Echo.render(bright);
    Echo.until(backdrop::hasPhoto);
    Bitmap onBright = Echo.save(bright, "echo-home-bright-photo");
    assertTrue("glass stays dark on a bright photo", Echo.meanLuma(onBright, bright.subwayTile()) < 0.55f);

    library.hide(library.photos().get(0));
    Echo.scene(app.getExternalFilesDir("inbox"), "dark.jpg", false, 2);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop darkBackdrop = new PhotoBackdrop(library);
    HomeView dark = new HomeView(activity, darkBackdrop, page -> {});
    HomeView.HomeState s = sample();
    s.nextAlarm = null;
    s.playing = false;
    s.nowTitle = null;
    dark.update(s);
    Echo.render(dark);
    Echo.until(darkBackdrop::hasPhoto);
    Echo.save(dark, "echo-home-dark-photo");
  }

  @Test
  public void stripHidesMissingExtras() throws Exception {
    BoardView board = new BoardView(activity, () -> {}, EchoScreensTest::asset);
    board.bikes().update(new JSONArray());
    assertTrue(board.bikes().getContentDescription().toString().contains("—"));
    long now = 1795500000L;
    Decision d = Decision.evaluate(now, now, "ok", Arrays.asList(
        new Decision.Train("a", now + 840, "South Ferry"),
        new Decision.Train("b", now + 1260, "South Ferry")), 10, 0);
    board.update("116", "125 St", "1", "S", "Downtown", d.headline, d.detail, d.next, "rain", "41°F  Rain possible", "", true, d, now);
    Echo.save(board, "echo-subway-no-bikes");
    board.bikes().update(new JSONArray()
        .put(new JSONObject().put("name", "W 125 St & Broadway").put("bikes", 4).put("ebikes", 2).put("docks", 9).put("meters", 120))
        .put(new JSONObject().put("name", "Amsterdam Av & W 125 St").put("bikes", 0).put("ebikes", 1).put("docks", 21).put("meters", 380)));
    assertTrue(board.bikes().getContentDescription().toString().contains("4 bikes"));
    Bitmap b = Echo.save(board, "echo-subway");
    for (View v : HostUiTest.tree(board))
      if (v.getVisibility() == View.VISIBLE) assertTrue(v + " clipped", v.getRight() <= Echo.W && v.getBottom() <= Echo.H);
  }

  private static InputStream asset(String name) throws java.io.IOException {
    return Files.newInputStream(Paths.get(System.getProperty("assetDir"), name));
  }

  @Test
  public void aTapOnTheBikeStripOpensNothingAndASwipeOverItTurnsThePage() throws Exception {
    BoardView board = new BoardView(activity, () -> {}, EchoScreensTest::asset);
    ScreenHost host = new ScreenHost(activity, new View(activity), board, new View(activity), new View(activity));
    activity.setContentView(host);
    ViewGroup content = activity.findViewById(android.R.id.content);
    long now = 1795500000L;
    Decision d = Decision.evaluate(now, now, "ok", Arrays.asList(
        new Decision.Train("a", now + 840, "South Ferry"),
        new Decision.Train("b", now + 1260, "South Ferry")), 10, 0);
    board.update("116", "125 St", "1", "S", "Downtown", d.headline, d.detail, d.next, "", "", "", true, d, now);
    board.bikes().update(new JSONArray()
        .put(new JSONObject().put("name", "W 125 St & Broadway").put("bikes", 4).put("ebikes", 2).put("docks", 9).put("meters", 120)));
    host.show(ScreenHost.SUBWAY);
    Echo.render(host);
    View strip = board.bikes();
    float x = strip.getLeft() + strip.getWidth() / 2f, y = strip.getTop() + strip.getHeight() / 2f;

    tap(host, x, y);
    idle();
    assertEquals("a tap on the bike strip opens nothing", 1, content.getChildCount());
    // The page re-tints its map only once a finger has lifted; the strip's touch must count as finished.
    board.setRoomDim(true);
    assertTrue("the map still follows the room after a touch on the strip", board.mapIsDark());

    tap(host, 300, 420);
    idle();
    assertTrue("the train text still explains the leave time", content.getChildAt(1) instanceof NoticeSheet);
    ((NoticeSheet) content.getChildAt(1)).close();
    assertTrue("and it stays the screen reader's action", board.getChildAt(0).performClick());
    assertTrue(((NoticeSheet) content.getChildAt(1)).message().contains("Target train"));
    ((NoticeSheet) content.getChildAt(1)).close();

    swipe(host, 1000, 500, y);
    assertEquals("a sideways swipe that starts on the strip turns the page", ScreenHost.MUSIC, host.current());
  }

  /** Settles RoboEyes' tweening over 1.5 s of frames, then saves the last frame. */
  private static Bitmap settle(MascotView m, String file) throws Exception {
    Echo.layout(m);
    Bitmap b = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    for (long t = 0; t <= 1500; t += 16) {
      b.eraseColor(0);
      m.frame(c, t);
    }
    Echo.save(b, file);
    return b;
  }

  @Test
  public void eyesRender() throws Exception {
    MascotView eyes = new MascotView(activity, new java.util.Random(1));
    eyes.setReducedMotion(true); // deterministic frames: no idle wander
    Bitmap b = settle(eyes, "echo-eyes");
    int corner = b.getPixel(4, 4), middle = b.getPixel(Echo.W / 2, Echo.H / 2 - 200);
    assertTrue("soft-glow background is dark at the edge", Echo.luma(corner) < .15f);
    assertTrue("and lighter toward the middle", Echo.luma(middle) > Echo.luma(corner));
    assertTrue("eyes are near white", Echo.luma(b.getPixel(Echo.W / 2 - 185, Echo.H / 2)) > .85f);
    MascotView plum = new MascotView(activity, new java.util.Random(1));
    plum.setReducedMotion(true);
    plum.setColor(0xFF7A4F8F);
    int p = settle(plum, "echo-eyes-plum").getPixel(4, 4);
    assertTrue("plum background", android.graphics.Color.red(p) > android.graphics.Color.green(p));

    MascotView night = new MascotView(activity, new java.util.Random(1));
    night.setReducedMotion(true);
    night.setMode(MascotView.MODE_NIGHT);
    assertEquals(0xff000000, settle(night, "echo-eyes-night").getPixel(20, 20));
    MascotView dawn = new MascotView(activity, new java.util.Random(1));
    dawn.setReducedMotion(true);
    dawn.setMode(MascotView.MODE_DAWN);
    dawn.setDawnProgress(.5f);
    assertEquals("dawn draws over the sunrise, not a colour", 0, settle(dawn, "echo-eyes-dawn").getPixel(20, 20));
  }

  @Test
  public void smallEyesOpenFullScreenEyesThatCloseOnATap() throws Exception {
    ScreenHost[] holder = {null};
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> holder[0].go(page));
    ScreenHost host = new ScreenHost(activity, home, new View(activity), new View(activity), new View(activity));
    holder[0] = host;
    activity.setContentView(host);
    home.update(sample());
    Echo.render(host);
    // Home's eyes capsule: 132 × 72, 40 px down, left of the 72 px gear at the 56 px margin.
    tap(home, Echo.W - 56 - 72 - 14 - 66, 40 + 36);
    assertNotNull("tapping the small eyes shows the full-screen eyes", host.eyes());
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); // lays the eyes out, as a frame would
    tap(host, 640, 400);
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
    assertNull("a tap fades them back", host.eyes());
    host.go(ScreenHost.EYES);
    assertNotNull(host.eyes());
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(12));
    assertNull("they leave by themselves after ten seconds", host.eyes());
  }

  @Test
  public void nightLightPillOpensTheNightLightFromHome() throws Exception {
    java.util.List<Integer> sent = new java.util.ArrayList<>();
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), sent::add);
    home.update(sample());
    Echo.render(home);
    RectF pill = home.nightLightPill(), tile = home.subwayTile();
    assertTrue("a labelled pill, at least 64 px high: " + pill, pill.height() >= 64 && pill.width() >= 160);
    assertEquals("its right edge is on the 56 px margin", Echo.W - 56, pill.right, .5f);
    assertEquals("it sits in the bottom band, above the page dots", Echo.H - 32, pill.bottom, .5f);
    assertEquals("the tile row is 34 px lower, so the photo gets the room", 448, tile.top, .5f);
    assertEquals(684, tile.bottom, .5f);
    assertTrue("the pill is under the tiles", pill.top >= tile.bottom + 16);

    tap(home, pill.centerX(), pill.centerY());
    assertEquals(Arrays.asList(ScreenHost.NIGHT_LIGHT), sent);
    tap(home, Echo.W - 6, Echo.H - 6);
    assertEquals("a near miss into the dark corner still counts",
        Arrays.asList(ScreenHost.NIGHT_LIGHT, ScreenHost.NIGHT_LIGHT), sent);
    tap(home, pill.centerX(), tile.bottom - 20);
    assertEquals("the music tile just above keeps its own tap", ScreenHost.MUSIC, (int) sent.get(sent.size() - 1));

    // In the page host, as the app builds it: a tap opens the light, a swipe from the pill only turns the page.
    java.util.List<Integer> opened = new java.util.ArrayList<>();
    ScreenHost[] holder = {null};
    HomeView hosted = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> holder[0].go(page));
    ScreenHost host = new ScreenHost(activity, hosted, new View(activity), new View(activity), new View(activity));
    holder[0] = host;
    host.setOpener(opened::add);
    activity.setContentView(host);
    hosted.update(sample());
    Echo.save(host, "echo-home-page-dots"); // Home as the app shows it: the page dots sit under the pill's band
    tap(host, pill.centerX(), pill.centerY());
    assertEquals(Arrays.asList(ScreenHost.NIGHT_LIGHT), opened);
    swipe(host, pill.centerX(), pill.centerX() - 500, pill.centerY());
    assertEquals("a swipe that starts on the pill turns the page", ScreenHost.SUBWAY, host.current());
    assertEquals("and opens nothing more", 1, opened.size());
  }

  @Test
  public void nightLightPillWorksDuringTheDimPeek() throws Exception {
    ActivityController<MainActivity> controller = main(0, 1440);
    try {
      MainActivity main = controller.get();
      ViewGroup content = main.findViewById(android.R.id.content);
      ScreenHost host = HostUiTest.first(content, ScreenHost.class);
      Echo.until(() -> host.overlay() instanceof BedsideView);
      Echo.render(host);
      tap(host, 640, 400); // the bedside clock: Home shows dimly for 15 seconds
      Echo.until(() -> host.overlay() == null);
      assertTrue("Home is dim", main.getWindow().getAttributes().screenBrightness < .2f);
      Echo.render(host);   // draws Home, which places the pill
      RectF pill = HostUiTest.first(content, HomeView.class).nightLightPill();
      tap(host, pill.centerX(), pill.centerY());
      NightLightView light = HostUiTest.first(content, NightLightView.class);
      assertTrue("the pill opens the night light during the peek", light.isShowing());
      assertEquals("the light takes over the brightness", SunCurve.brightness(light.level()),
          main.getWindow().getAttributes().screenBrightness, .002f);
    } finally {
      controller.pause().stop().destroy();
    }
  }

  private void settings(String json) throws Exception {
    app.getSharedPreferences("subway-board", 0).edit().putString("settings", json).commit();
  }

  @Test
  public void homeFacesAndTileSwitches() throws Exception {
    try {
      for (String face : new String[] {"light", "analog"}) {
        settings(new JSONObject().put("clockFace", face).toString());
        HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> {});
        home.update(sample());
        Echo.save(home, "echo-home-" + face);
      }
      settings(new JSONObject().put("tileWeather", false).toString());
      HomeView two = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> {});
      two.update(sample());
      Echo.save(two, "echo-home-two-tiles");
      assertEquals("the rest share the row equally", (Echo.W - 112 - 20) / 2f, two.subwayTile().width(), 1);
      settings(new JSONObject().put("tileTrain", false).put("tileWeather", false).put("tileMusic", false).toString());
      HomeView bare = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> {});
      bare.update(sample());
      Echo.save(bare, "echo-home-clock-only");
      assertTrue("no tiles: Home is a clock on a photo", bare.subwayTile().isEmpty());
      assertTrue("the Night light pill is not a tile: it stays", bare.nightLightPill().height() >= 64);
    } finally {
      settings("{}");
    }
  }

  @Test
  public void topBarAndPillOnEveryPage() throws Exception {
    HomeView.HomeState s = sample();
    s.pill = StatusPill.choose("7:00", false, null, null, "7:00 Mon");
    TopBar.current = s;
    try {
      MusicView music = new MusicView(activity, action -> {});
      music.update(null, true);
      Echo.save(music, "echo-music-top-bar");
      ClockView clock = new ClockView(activity, new PhotoBackdrop(new PhotoLibrary(app)));
      Echo.save(clock, "echo-clock-missed");
      s.pill = StatusPill.choose(null, true, "8:24", null, null);
      Echo.save(clock, "echo-clock-offline");
    } finally {
      TopBar.current = new HomeView.HomeState();
    }
  }

  @Test
  public void subwayMapTurnsNavyInTheDark() throws Exception {
    BoardView board = new BoardView(activity, () -> {}, EchoScreensTest::asset);
    long now = 1795500000L;
    Decision d = Decision.evaluate(now, now, "ok", Arrays.asList(
        new Decision.Train("a", now + 840, "South Ferry"),
        new Decision.Train("b", now + 1260, "South Ferry")), 10, 0);
    board.updateContext("1 times unavailable", "", 10, 0, java.util.Collections.emptyList());
    board.update("116", "125 St", "1", "S", "Downtown", d.headline, d.detail, d.next, "", "", "", true, d, now);
    Bitmap day = Echo.save(board, "echo-subway-day-map");
    assertFalse(board.mapIsDark());
    board.setRoomDim(true);
    assertTrue(board.mapIsDark());
    Echo.render(board);
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(700));
    Bitmap night = Echo.save(board, "echo-subway-night-map");
    // A point in the map card, away from the route: cream by day, navy at night.
    int x = Echo.W - 56 - 548 + 40, y = 116 + 14 + 300;
    assertTrue("day tiles are light", Echo.luma(day.getPixel(x, y)) > .6f);
    assertTrue("night tiles are dark", Echo.luma(night.getPixel(x, y)) < .4f);
    assertTrue(board.getChildAt(0).getContentDescription().toString().contains("1 times unavailable"));
  }

  private ActivityController<MainActivity> main(int nightStart, int nightEnd) throws Exception {
    RingActivity.showing = false; // an earlier suite's ring screen may not have paused
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity main = controller.get();
    main.getSharedPreferences("subway-board", 0).edit().putString("settings",
        new JSONObject().put("nightStart", nightStart).put("nightEnd", nightEnd).put("weekendNight", false).put("welcomeDone", true).toString())
        .commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    return controller;
  }

  @Test
  public void bedsideOverlayAtNight() throws Exception {
    // App code reads the real clock, so the night window is set to cover the whole day.
    ActivityController<MainActivity> controller = main(0, 1440);
    try {
      MainActivity main = controller.get();
      ScreenHost host = HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
      Echo.until(() -> host.overlay() instanceof BedsideView);
      assertEquals(.02f, main.getWindow().getAttributes().screenBrightness, .001f);
      for (int i = 0; i < 40; i++) Echo.render(host);
      Echo.save(host, "echo-bedside");
      tap(host, 640, 400);
      Echo.until(() -> host.overlay() == null);
      assertEquals(ScreenHost.HOME, host.current());
      assertTrue("Home stays dim", main.getWindow().getAttributes().screenBrightness < .2f);
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(16));
      Echo.until(() -> host.overlay() instanceof BedsideView);
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void nothingCoversTheDayWhenIdle() throws Exception {
    ActivityController<MainActivity> controller = main(0, 0);
    try {
      MainActivity main = controller.get();
      ScreenHost host = HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
      Echo.until(() -> host.overlay() == null);
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(121));
      Echo.until(() -> true);
      assertNull("no idle mascot", host.overlay());
      assertNull(host.eyes());
    } finally {
      controller.pause().stop().destroy();
    }
  }
}
