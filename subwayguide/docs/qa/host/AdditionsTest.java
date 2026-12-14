package nyc.subway.board;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.RectF;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/** Phase 5 and 6 pieces: Manage photos, the weather and welcome sheets, the night light and their wiring. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AdditionsTest {
  private Application app;
  private Activity activity;
  private FrameLayout root;
  private int closed;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    root = new FrameLayout(activity);
    activity.setContentView(root);
  }

  private static void touch(View v, int action, float x, float y) {
    MotionEvent e = MotionEvent.obtain(0, 0, action, x, y, 0);
    v.dispatchTouchEvent(e);
    e.recycle();
  }

  static void tap(View v, float x, float y) {
    touch(v, MotionEvent.ACTION_DOWN, x, y);
    touch(v, MotionEvent.ACTION_UP, x, y);
  }

  private static void drag(View v, float x, float fromY, float toY) {
    touch(v, MotionEvent.ACTION_DOWN, x, fromY);
    touch(v, MotionEvent.ACTION_MOVE, x, (fromY + toY) / 2);
    touch(v, MotionEvent.ACTION_MOVE, x, toY);
    touch(v, MotionEvent.ACTION_UP, x, toY);
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  private static List<ServiceClient.Hour> hours() throws Exception {
    JSONArray list = new JSONArray();
    long start = 1_795_000_000L;
    for (int i = 0; i < 14; i++)
      list.put(new JSONObject().put("start", start + i * 3600).put("kind", i % 3 == 0 ? "rain" : "cloud")
          .put("temperature", 50 + i).put("temperatureUnit", "F"));
    return ServiceClient.hourly(new JSONObject().put("hourly", list));
  }

  @Test
  public void weatherSheetShowsTwelveHoursAndClosesOutsideOnSwipeAndWhenIdle() throws Exception {
    WeatherSheet sheet = Sheet.show(root, new WeatherSheet(activity, "96 St", "54°", "Rain possible", "rain",
        hours(), () -> closed++));
    Echo.save(sheet, "weather-sheet");
    String said = sheet.getContentDescription().toString();
    assertTrue(said, said.startsWith("Weather. Now 54°, Rain possible."));
    assertTrue(said, said.contains("61°"));
    assertFalse("only the next 12 periods", said.contains("62°"));

    tap(sheet, sheet.panel.centerX(), sheet.panel.centerY());
    assertTrue("a tap inside keeps it open", sheet.isOpen());
    tap(sheet, 20, 20);
    assertFalse(sheet.isOpen());
    assertEquals(1, closed);

    WeatherSheet swiped = Sheet.show(root, new WeatherSheet(activity, "", null, "", "", new ArrayList<>(), () -> closed++));
    Echo.save(swiped, "weather-sheet-empty");
    drag(swiped, 640, 500, 760);
    assertFalse(swiped.isOpen());

    WeatherSheet idle = Sheet.show(root, new WeatherSheet(activity, "", "54°", "Sunny", "sun", hours(), () -> closed++));
    Echo.render(idle); // the panel is placed when drawn
    idle(WeatherSheet.IDLE_MS - 1000);
    assertTrue(idle.isOpen());
    tap(idle, idle.getWidth() / 2f, idle.getHeight() - 100); // a touch restarts the 30 s
    idle(WeatherSheet.IDLE_MS - 1000);
    assertTrue(idle.isOpen());
    idle(2000);
    assertFalse(idle.isOpen());
    assertEquals(3, closed);
  }

  @Test
  public void welcomeRowsOpenTickAndOnlySkipCloses() throws Exception {
    boolean[] done = new boolean[5];
    List<Integer> opened = new ArrayList<>();
    int[] finished = {0};
    WelcomeSheet.Steps steps = new WelcomeSheet.Steps() {
      @Override public boolean done(int step) { return done[step]; }
      @Override public void open(int step) { opened.add(step); }
      @Override public void tick(int step) { done[step] = true; }
      @Override public void finish() { finished[0]++; }
    };
    done[WelcomeSheet.WIFI] = true;
    WelcomeSheet sheet = Sheet.show(root, new WelcomeSheet(activity, steps, () -> closed++));
    Echo.save(sheet, "welcome-sheet");
    assertTrue(sheet.getContentDescription().toString().contains("Join Wi-Fi, done."));
    android.graphics.Paint titlePaint = Look.type(new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
        activity, 26f, 600);
    float appsWidth = sheet.row(WelcomeSheet.APPS).right - (sheet.tickArea(WelcomeSheet.APPS).right + 24f) - 56f;
    assertEquals("row 5 title fits without ellipsis", WelcomeSheet.TITLES[WelcomeSheet.APPS],
        Look.fit(titlePaint, WelcomeSheet.TITLES[WelcomeSheet.APPS], appsWidth));

    RectF row = sheet.row(WelcomeSheet.PHOTOS);
    tap(sheet, row.centerX(), row.centerY());
    assertEquals(List.of(WelcomeSheet.PHOTOS), opened);
    RectF tick = sheet.tickArea(WelcomeSheet.ALARM);
    tap(sheet, tick.centerX(), tick.centerY());
    assertTrue("a tap on the circle ticks it by hand", done[WelcomeSheet.ALARM]);
    assertEquals(1, opened.size());

    tap(sheet, 4, 4);
    drag(sheet, 640, 300, 700);
    assertTrue("the list stays until finished or skipped", sheet.isOpen());

    RectF skip = sheet.button();
    tap(sheet, skip.centerX(), skip.centerY());
    assertFalse(sheet.isOpen());
    assertEquals(1, finished[0]);
    assertEquals(1, closed);
  }

  @Test
  public void managePhotosHidesDeletesWithUndoAndShowsAll() throws Exception {
    PhotoLibrary library = PhotoLibrary.get(app);
    File inbox = PhotoLibraryTest.inbox(app);
    for (int i = 0; i < 7; i++) Echo.scene(inbox, "p" + i + ".jpg", i % 2 == 0, i);
    PhotoLibraryTest.scan(library);
    assertEquals(7, library.photos().size());

    ManagePhotosView view = new ManagePhotosView(activity, () -> closed++);
    root.addView(view, new ViewGroup.LayoutParams(-1, -1));
    Echo.render(view);
    assertTrue(view.getContentDescription().toString(), view.getContentDescription().toString().contains("7 photos"));

    RectF first = view.tile(0);
    tap(view, first.centerX(), first.centerY());
    assertEquals(library.all().get(0), view.selected());
    Echo.render(view);
    RectF hide = view.action(ManagePhotosView.HIDE);
    tap(view, hide.centerX(), hide.centerY());
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(library.isHidden(library.all().get(0)));
    assertEquals(6, library.photos().size());
    Echo.save(view, "manage-photos");
    assertTrue(view.getContentDescription().toString().contains("1 hidden"));

    File second = library.all().get(1);
    RectF tile = view.tile(1);
    tap(view, tile.centerX(), tile.centerY());
    Echo.render(view);
    RectF delete = view.action(ManagePhotosView.DELETE);
    tap(view, delete.centerX(), delete.centerY());
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals("Photo deleted", Snackbar.last());
    assertFalse(library.all().contains(second));
    Snackbar.runLastAction();
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals("Undo puts it back in place", second, library.all().get(1));

    tap(view, tile.centerX(), tile.centerY());
    Echo.render(view);
    tap(view, delete.centerX(), delete.centerY());
    idle(Snackbar.ACTION_MS + 2000);
    assertFalse("the file goes once the Undo window has passed", second.exists());
    assertFalse(PhotoLibrary.blurOf(second).exists());

    Echo.render(view);
    RectF all = view.showAllButton();
    assertFalse(all.isEmpty());
    tap(view, all.centerX(), all.centerY());
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(0, library.hiddenCount());
    assertEquals(6, library.photos().size());

    Echo.render(view);
    RectF close = view.closeButton();
    tap(view, close.centerX(), close.centerY());
    assertEquals(1, closed);
  }

  /**
   * Device bug: Delete vanishes once it has run, so a repeat tap on that spot selected the photo
   * underneath and the next one deleted it, though it was never chosen.
   */
  @Test
  public void managePhotosDeletesOnlyThePhotoShownSelected() throws Exception {
    PhotoLibrary library = PhotoLibrary.get(app);
    File inbox = PhotoLibraryTest.inbox(app);
    for (int i = 0; i < 25; i++) {
      int color = 0xFF000000 | (i * 37 % 256) << 16 | (i * 91 % 256) << 8 | (i * 151 % 256);
      PhotoLibraryTest.photo(inbox, String.format("p%02d.jpg", i), 64, 40, color, color);
    }
    PhotoLibraryTest.scan(library);
    List<File> before = library.all();
    assertEquals(25, before.size());
    ManagePhotosView view = new ManagePhotosView(activity, () -> closed++);
    root.addView(view, new ViewGroup.LayoutParams(-1, -1));
    Echo.render(view);

    RectF first = view.tile(0);
    tap(view, first.centerX(), first.centerY());
    Echo.render(view);
    RectF delete = view.action(ManagePhotosView.DELETE);
    assertTrue("a photo lies under the Delete button", view.tile(17).contains(delete.centerX(), delete.centerY()));
    tap(view, delete.centerX(), delete.centerY());
    tap(view, delete.centerX(), delete.centerY()); // before the next frame: Delete is still in its old place
    Echo.render(view);
    tap(view, delete.centerX(), delete.centerY());
    Echo.render(view);
    tap(view, delete.centerX(), delete.centerY());
    shadowOf(Looper.getMainLooper()).idle();
    assertNull("a tap where Delete was selects nothing", view.selected());
    List<File> after = library.all();
    assertEquals(24, after.size());
    assertFalse(after.contains(before.get(0)));

    // Select one photo, then tap another and Delete before a frame shows the change: nothing goes.
    RectF a = view.tile(1), b = view.tile(2);
    tap(view, a.centerX(), a.centerY());
    Echo.render(view);
    delete = view.action(ManagePhotosView.DELETE);
    tap(view, b.centerX(), b.centerY());
    tap(view, delete.centerX(), delete.centerY());
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals("Delete acts only on the photo drawn selected", after, library.all());
    Echo.render(view);
    tap(view, delete.centerX(), delete.centerY());
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse("once drawn selected, it is the one deleted", library.all().contains(after.get(2)));
    assertEquals(23, library.all().size());
  }

  @Test
  public void managePhotosShutsDownDecoderOnDetachAndRecreatesOnReattach() throws Exception {
    PhotoLibrary library = PhotoLibrary.get(app);
    File inbox = PhotoLibraryTest.inbox(app);
    for (int i = 0; i < 3; i++) Echo.scene(inbox, "leak" + i + ".jpg", true, i);
    PhotoLibraryTest.scan(library);

    long baseline = thumbDecodeThreads();
    for (int round = 0; round < 4; round++) {
      ManagePhotosView view = new ManagePhotosView(activity, () -> {});
      root.addView(view, new ViewGroup.LayoutParams(-1, -1));
      Echo.render(view);
      assertFalse("decoder starts once thumbnails load", view.isDecoderShutdown());
      root.removeView(view);
      assertTrue("detach shuts down the executor", view.isDecoderShutdown());
      // Reattach the same view to verify clean recreation.
      root.addView(view, new ViewGroup.LayoutParams(-1, -1));
      Echo.render(view);
      assertFalse("reattaching and drawing recreates the decoder", view.isDecoderShutdown());
      root.removeView(view);
      assertTrue(view.isDecoderShutdown());
    }
    Echo.until(() -> thumbDecodeThreads() <= baseline);
  }

  private static long thumbDecodeThreads() {
    return Thread.getAllStackTraces().keySet().stream()
        .filter(t -> t.isAlive() && "Thumb-decode".equals(t.getName())).count();
  }

  private ActivityController<MainActivity> board(boolean welcomeDone) throws Exception {
    MainActivity.UPDATE_INSTALLING.set(false);
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity main = controller.get();
    main.getSharedPreferences("subway-board", 0).edit().clear()
        .putString("settings", new JSONObject().put("welcomeDone", welcomeDone).toString()).commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    return controller;
  }

  @Test
  public void firstBootShowsTheWelcomeListUntilSkipped() throws Exception {
    ActivityController<MainActivity> controller = board(false);
    try {
      View content = controller.get().findViewById(android.R.id.content);
      WelcomeSheet welcome = HostUiTest.first(content, WelcomeSheet.class);
      assertNotNull(welcome);
      Echo.render(welcome);
      RectF skip = welcome.button();
      tap(welcome, skip.centerX(), skip.centerY());
      assertTrue(BoardSettings.bool(controller.get(), "welcomeDone"));
      controller.pause().stop().destroy();

      controller = Robolectric.buildActivity(MainActivity.class);
      controller.get().setTheme(android.R.style.Theme_Material_NoActionBar);
      controller.setup();
      View again = controller.get().findViewById(android.R.id.content);
      assertTrue("skipped stays skipped", HostUiTest.tree(again).stream().noneMatch(v -> v instanceof WelcomeSheet));
      controller.get().showWelcome();
      assertNotNull("Settings' Show the welcome list again", HostUiTest.first(again, WelcomeSheet.class));
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void boardOpensWeatherNightLightAndAddPhotosOverTheContent() throws Exception {
    ActivityController<MainActivity> controller = board(true);
    try {
      MainActivity main = controller.get();
      View content = main.findViewById(android.R.id.content);
      main.showWeather();
      WeatherSheet weather = HostUiTest.first(content, WeatherSheet.class);
      assertNotNull(weather);
      weather.close();
      main.openNightLight();
      NightLightView light = HostUiTest.first(content, NightLightView.class);
      assertNotNull(light);
      main.onBackPressed();
      assertFalse(light.isShowing());
      main.addPhotos();
      assertNotNull(HostUiTest.first(content, AddPhotosView.class));
      main.onBackPressed();
      assertTrue(HostUiTest.tree(content).stream().noneMatch(v -> v instanceof AddPhotosView));
    } finally {
      controller.pause().stop().destroy();
    }
  }
}
