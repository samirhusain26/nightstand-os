package nyc.subway.board;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.json.JSONObject;
import org.robolectric.annotation.*;

/** The light screen: Night and Read on the sun curve, its words and countdowns, the room lights, and the ways in. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LightTest {
  private static final long MINUTE = 60_000L;
  /** Bare light: clear of the words, the hint and the corners. */
  private static final float BARE_X = 200, BARE_Y = 300;
  private Application app;
  private Activity activity;
  private FrameLayout root;
  private int closed;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
    RingActivity.showing = false; // an earlier suite's ring screen may not have paused
    ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
    activity = controller.get();
    activity.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    root = new FrameLayout(activity);
    activity.setContentView(root);
  }

  @After
  public void forget() {
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
    NightLightView.lamps = NightLightView.ROOM_LIGHTS;
  }

  /** Room lights that only write down what they are told. */
  private static final class Recorder implements NightLightView.Lamps {
    boolean any = true;
    final List<String> calls = new ArrayList<>();
    final List<Float> levels = new ArrayList<>();

    @Override public boolean any(Context c) {
      return any;
    }

    @Override public void lamp(Context c, float level) {
      assertSame("told on the main thread", Looper.getMainLooper(), Looper.myLooper());
      calls.add(String.format(Locale.US, "lamp %.3f", level));
      levels.add(level);
    }

    @Override public void restore(Context c) {
      calls.add("restore");
    }

    int restores() {
      return Collections.frequency(calls, "restore");
    }

    String last() {
      return calls.isEmpty() ? "" : calls.get(calls.size() - 1);
    }
  }

  private Recorder lamps() {
    Recorder lamps = new Recorder();
    NightLightView.lamps = lamps;
    return lamps;
  }

  /** The light as the board opens it, at the Echo's size. */
  private NightLightView open() {
    NightLightView light = NightLightView.show(root, () -> closed++);
    Echo.layout(light);
    return light;
  }

  private void save(float level) {
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().putFloat(NightLightView.KEY, level).commit();
  }

  private float window() {
    return activity.getWindow().getAttributes().screenBrightness;
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  /** A gesture starts with the view at the Echo's size: after an idle the test window lays it out at its own. */
  private static void touch(View v, int action, float x, float y) {
    if (action == MotionEvent.ACTION_DOWN) Echo.layout(v);
    long now = SystemClock.uptimeMillis();
    MotionEvent e = MotionEvent.obtain(now, now, action, x, y, 0);
    v.dispatchTouchEvent(e);
    e.recycle();
  }

  private static void tap(View v, float x, float y) {
    touch(v, MotionEvent.ACTION_DOWN, x, y);
    touch(v, MotionEvent.ACTION_UP, x, y);
  }

  private static void tap(View v, RectF box) {
    assertFalse("nothing to tap", box.isEmpty());
    tap(v, box.centerX(), box.centerY());
  }

  /** A straight drag in four moves. */
  private static void drag(View v, float fromX, float fromY, float toX, float toY) {
    touch(v, MotionEvent.ACTION_DOWN, fromX, fromY);
    for (int i = 1; i <= 4; i++)
      touch(v, MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / 4, fromY + (toY - fromY) * i / 4);
    touch(v, MotionEvent.ACTION_UP, toX, toY);
  }

  /** The corners and the centre are the plain colour. */
  private static void field(Bitmap frame, int color) {
    int[][] spots = {{2, 2}, {Echo.W - 3, 2}, {2, Echo.H - 3}, {Echo.W - 3, Echo.H - 3}, {Echo.W / 2, Echo.H / 2}};
    for (int[] spot : spots) Echo.near(color, frame.getPixel(spot[0], spot[1]), 1);
  }

  /** True when a pixel of exactly this colour lies inside the box, away from its edge. */
  private static boolean has(Bitmap frame, RectF box, int color) {
    for (int y = (int) box.top + 6; y < box.bottom - 6; y++)
      for (int x = (int) box.left + 6; x < box.right - 6; x++) if (frame.getPixel(x, y) == color) return true;
    return false;
  }

  @Test
  public void opensOnNightAtTheSavedLevelNeverAboveTheCap() {
    NightLightView light = open();
    assertEquals("Night", light.on());
    assertEquals(NightLightView.NIGHT_MAX, light.level(), .0001f);
    assertEquals(SunCurve.brightness(NightLightView.NIGHT_MAX), window(), .002f);
    light.close();

    save(.12f);
    light = open();
    assertEquals("the saved dim level", .12f, light.level(), .0001f);
    assertEquals(SunCurve.brightness(.12f), window(), .002f);
    light.close();

    save(1f); // the old night light, left at its brightest
    light = open();
    assertEquals("never above the cap", NightLightView.NIGHT_MAX, light.level(), .0001f);
    assertEquals(SunCurve.brightness(NightLightView.NIGHT_MAX), window(), .002f);
    assertEquals("Night", light.on());
  }

  @Test
  public void theScreenIsTheSunCurvesColourWithWordsInItsInk() throws Exception {
    NightLightView light = open();
    String[] files = {"echo-light-night", "echo-light-lowest", null};
    float[] levels = {NightLightView.NIGHT_MAX, 0, 1};
    int[] inks = {SunCurve.DARK_INK, SunCurve.LIGHT_INK, SunCurve.DARK_INK};
    RectF hint = new RectF(200, light.word("Night").top - 70, Echo.W - 200, light.word("Night").top - 14);
    for (int i = 0; i < files.length; i++) {
      if (i == 1) drag(light, BARE_X, 0, BARE_X, Echo.H);  // all the way down
      if (i == 2) drag(light, BARE_X, Echo.H, BARE_X, 0);  // all the way up
      assertEquals(levels[i], light.level(), .0001f);
      Bitmap frame = files[i] == null ? Echo.render(light) : Echo.save(light, files[i]);
      int color = SunCurve.color(levels[i]), ink = SunCurve.inkOn(color);
      assertEquals("the ink at level " + levels[i], inks[i], ink);
      field(frame, color);
      RectF night = light.word("Night"), read = light.word("Read");
      assertTrue("Night is written in the ink", has(frame, night, ink));
      assertTrue("Read is written in the ink", has(frame, read, ink));
      assertEquals("the word that is on has a ring", ink, frame.getPixel((int) night.centerX(), (int) night.top + 1));
      assertEquals("the other has none", color, frame.getPixel((int) read.centerX(), (int) read.top + 1));
      assertTrue("the hint is there at first, in the ink", has(frame, hint, ink));
      assertEquals("the window follows the curve", SunCurve.brightness(levels[i]), window(), .002f);
    }
    idle(NightLightView.HINT_MS);
    Bitmap later = Echo.render(light);
    assertFalse("then the hint goes", has(later, hint, SunCurve.DARK_INK));
    field(later, SunCurve.color(1));
  }

  @Test
  public void aDragGivesTheLevel() {
    NightLightView light = open();
    float start = light.level();
    touch(light, MotionEvent.ACTION_DOWN, BARE_X, 600);
    touch(light, MotionEvent.ACTION_MOVE, BARE_X, 590);
    assertEquals("a finger that has barely moved changes nothing", start, light.level(), 0);
    touch(light, MotionEvent.ACTION_MOVE, BARE_X, 560);
    assertEquals("40 px of 800 is a twentieth of the range", start + .05f, light.level(), .0005f);
    touch(light, MotionEvent.ACTION_MOVE, BARE_X, 200);
    touch(light, MotionEvent.ACTION_UP, BARE_X, 200);
    assertEquals("half the height up", .8f, light.level(), .0005f);
    assertEquals(SunCurve.brightness(.8f), window(), .002f);

    drag(light, BARE_X, 0, BARE_X, Echo.H);
    assertEquals("a full-height drag spans the whole range", 0f, light.level(), 0);
    assertEquals(SunCurve.LOW, window(), .002f);
    drag(light, BARE_X, Echo.H, BARE_X, 0);
    assertEquals(1f, light.level(), 0);
    assertEquals(1f, window(), .002f);

    drag(light, 300, BARE_Y, 600, BARE_Y);
    assertEquals("a sideways drag moves nothing", 1f, light.level(), 0);
    assertTrue("and is not the closing tap", light.isShowing());
  }

  @Test
  public void nightSwitchesOffAfterTenMinutesUntouched() {
    NightLightView light = open();
    idle(NightLightView.NIGHT_OFF_MS - 1000);
    assertTrue(light.isShowing());
    idle(2000);
    assertFalse("off by itself after ten minutes", light.isShowing());
    assertEquals(1, closed);

    light = open();
    idle(9 * MINUTE);
    drag(light, BARE_X, 400, BARE_X, 300);
    idle(9 * MINUTE);
    assertTrue("a touch starts the ten minutes again", light.isShowing());
    idle(MINUTE + 1000);
    assertFalse(light.isShowing());
    assertEquals(2, closed);
  }

  @Test
  public void theNightLevelIsSaved() {
    NightLightView light = open();
    drag(light, BARE_X, 400, BARE_X, 560); // down a fifth of the range
    assertEquals(.1f, light.level(), .0005f);
    tap(light, BARE_X, BARE_Y);
    light = open();
    assertEquals("remembered", .1f, light.level(), .0005f);

    drag(light, BARE_X, 760, BARE_X, 200); // Night can be dragged bright
    assertEquals(.8f, light.level(), .0005f);
    tap(light, BARE_X, BARE_Y);
    assertEquals("but it never opens above the cap", NightLightView.NIGHT_MAX, open().level(), .0001f);
  }

  @Test
  public void aTapClosesButTheWordsAreNotThatTap() {
    NightLightView light = open();
    assertTrue(String.valueOf(light.getContentDescription()).contains("Night"));
    tap(light, light.word("Night"));
    assertTrue("a tap on a word is not the closing tap", light.isShowing());
    tap(light, light.word("Read"));
    assertTrue(light.isShowing());
    assertEquals("Read", light.on());
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals(1f, light.level(), 0);
    tap(light, light.word("Night"));
    assertEquals("Night", light.on());
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals("back at Night's own level", NightLightView.NIGHT_MAX, light.level(), .0001f);
    assertEquals(0, closed);
    tap(light, BARE_X, BARE_Y);
    assertFalse("a tap on the bare light closes it", light.isShowing());
    assertEquals(1, closed);
    light.close();
    assertEquals("closing twice says so once", 1, closed);
  }

  @Test
  public void aDragFromAWordMovesTheLightAndAWobbleIsStillATap() {
    NightLightView light = open();
    RectF read = light.word("Read");
    drag(light, read.centerX(), read.centerY(), read.centerX(), read.centerY() - 200);
    assertEquals("the light moved", NightLightView.NIGHT_MAX + .25f, light.level(), .0005f);
    assertTrue(light.isShowing());
    assertEquals("and nothing switched", "Night", light.on());

    touch(light, MotionEvent.ACTION_DOWN, read.centerX(), read.centerY());
    touch(light, MotionEvent.ACTION_MOVE, read.centerX() + 10, read.centerY() + 6);
    touch(light, MotionEvent.ACTION_UP, read.centerX() + 10, read.centerY() + 6);
    assertEquals("a tap that wobbles is still that word", "Read", light.on());
    assertTrue(light.isShowing());
  }

  /** Taps Read and lets the light glide to the top. */
  private void read(NightLightView light) {
    Echo.layout(light);
    tap(light, light.word("Read"));
    idle(NightLightView.GLIDE_MS + 50);
  }

  @Test
  public void readOpensAtTheTopAndSinksToDarkAfterFortyFiveMinutes() throws Exception {
    NightLightView light = open();
    read(light);
    assertEquals("Read", light.on());
    assertTrue(String.valueOf(light.getContentDescription()).contains("Read"));
    assertEquals(1f, light.level(), 0);
    assertEquals(1f, window(), .002f);
    Bitmap frame = Echo.save(light, "echo-light-read");
    field(frame, SunCurve.WARM_WHITE);
    RectF word = light.word("Read");
    assertEquals("Read has the ring now", SunCurve.DARK_INK, frame.getPixel((int) word.centerX(), (int) word.top + 1));

    idle(NightLightView.READ_MS - NightLightView.GLIDE_MS - 50 - 1000); // 45 minutes less a second since the tap
    assertFalse(light.sinking());
    assertEquals(1f, light.level(), 0);
    idle(1000 + NightLightView.SINK_MS / 2);
    assertTrue("after 45 minutes it starts to sink", light.sinking());
    assertEquals("half-way down half-way through", .5f, light.level(), .01f);
    assertEquals(SunCurve.brightness(light.level()), window(), .002f);
    float last = light.level();
    for (int i = 0; i < 13; i++) { // to 20 s before the end
      idle(10_000);
      assertTrue("the light only sinks", light.level() < last);
      last = light.level();
    }
    idle(18_000);
    assertTrue("it is not snapped off", light.isShowing());
    assertTrue("dark by the end: " + light.level(), light.level() < .02f);
    assertEquals(SunCurve.LOW, window(), .002f);
    assertEquals(0, closed);
    idle(4000);
    assertFalse("then it switches itself off", light.isShowing());
    assertEquals(1, closed);
  }

  @Test
  public void aTouchDuringTheSinkBringsTheLightBack() {
    NightLightView light = open();
    read(light);
    idle(NightLightView.READ_MS + 2 * MINUTE);
    assertTrue(light.sinking());
    assertEquals(.6f, light.level(), .01f);
    tap(light, BARE_X, BARE_Y);
    assertTrue("a touch then is not the closing tap", light.isShowing());
    assertFalse(light.sinking());
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals("back where it was", 1f, light.level(), 0);
    assertEquals("Read", light.on());
    idle(44 * MINUTE);
    assertFalse(light.sinking());
    assertEquals(1f, light.level(), 0);
    idle(2 * MINUTE);
    assertTrue("and the 45 minutes started again", light.sinking());
    assertEquals(0, closed);
    tap(light, light.word("Night"));
    assertFalse("a word stops the sink", light.sinking());
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals(NightLightView.NIGHT_MAX, light.level(), .0001f);
  }

  @Test
  public void readsLevelIsNotSaved() {
    NightLightView light = open();
    drag(light, BARE_X, 400, BARE_X, 560); // Night down to .1
    read(light);
    drag(light, BARE_X, 100, BARE_X, 500); // Read down to the middle
    assertEquals(.5f, light.level(), .0005f);
    assertEquals("Read", light.on());
    tap(light, light.word("Night"));
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals("Night goes back to its own level", .1f, light.level(), .0005f);
    read(light);
    assertEquals("Read always starts at the top", 1f, light.level(), 0);
    drag(light, BARE_X, 100, BARE_X, 500);
    tap(light, BARE_X, BARE_Y);
    light = open();
    assertEquals("it opens on Night", "Night", light.on());
    assertEquals("where Night was left", .1f, light.level(), .0005f);
  }

  @Test
  public void reduceMotionMovesTheLightAtOnce() {
    NightLightView light = open();
    tap(light, light.word("Read"));
    idle(TextFade.REDUCED_MS + 10);
    assertTrue("a glide: " + light.level(), light.level() > NightLightView.NIGHT_MAX && light.level() < 1);
    idle(NightLightView.GLIDE_MS);
    assertEquals(1f, light.level(), 0);
    light.close();

    BoardSettings.put(app, "reduceMotion", true);
    light = open();
    tap(light, light.word("Read"));
    assertEquals("Reduce motion: there at once", 1f, light.level(), 0);
    idle(NightLightView.READ_MS + NightLightView.SINK_MS / 2);
    assertTrue("the sink is the light's job and keeps its five minutes", light.sinking());
    assertEquals(.5f, light.level(), .02f);
  }

  @Test
  public void theRowTakesTwoMoreWordsWithoutARedesign() throws Exception {
    NightLightView light = open();
    RectF night = light.word("Night"), read = light.word("Read");
    int[] ran = new int[2];
    light.addWord("Wind down", () -> ran[0]++);
    light.addWord("Breathe", () -> ran[1]++);
    Bitmap frame = Echo.save(light, "echo-light-four-words");
    int ink = SunCurve.inkOn(SunCurve.color(light.level()));
    float edge = 56;
    for (String label : new String[] {"Night", "Read", "Wind down", "Breathe"}) {
      RectF box = light.word(label);
      assertTrue(label + " is a target of 64 px or more: " + box, box.width() >= 64 && box.height() >= 64);
      assertTrue(label + " comes after the word before it: " + box, box.left >= edge);
      assertTrue(label + " is written in the ink", has(frame, box, ink));
      edge = box.right;
    }
    assertTrue("the row keeps the 56 px margin: " + edge, edge <= Echo.W - 56);
    assertEquals("Night keeps its size", night.width(), light.word("Night").width(), .01f);
    assertEquals(read.width(), light.word("Read").width(), .01f);
    assertEquals("and the row its place", night.top, light.word("Breathe").top, 0);

    tap(light, light.word("Wind down"));
    assertEquals(1, ran[0]);
    assertEquals(0, ran[1]);
    assertEquals("Wind down", light.on());
    assertTrue("a new word is not the closing tap", light.isShowing());
    idle(11 * MINUTE);
    assertTrue("an added word keeps its own time", light.isShowing());
    tap(light, light.word("Night"));
    assertEquals("Night", light.on());
    idle(NightLightView.NIGHT_OFF_MS - 1000);
    assertTrue(light.isShowing());
    idle(2000);
    assertFalse("back on Night its ten minutes apply", light.isShowing());
  }

  @Test
  public void theLampsFollowTheLevelAndArePutBackOnClose() {
    Recorder lamps = lamps();
    NightLightView light = open();
    assertEquals(Arrays.asList("lamp 0.300"), lamps.calls);
    tap(light, light.word("Read"));
    assertEquals("the level a word is going to, once", Arrays.asList("lamp 0.300", "lamp 1.000"), lamps.calls);
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals("not every frame of the glide", 2, lamps.calls.size());

    touch(light, MotionEvent.ACTION_DOWN, BARE_X, 300);
    for (int i = 1; i <= 10; i++) touch(light, MotionEvent.ACTION_MOVE, BARE_X, 300 + 10 * i);
    touch(light, MotionEvent.ACTION_UP, BARE_X, 400);
    assertEquals(.875f, light.level(), .0005f);
    for (int i = 2; i < lamps.levels.size(); i++)
      assertTrue("no flood of small steps: " + lamps.calls,
          Math.abs(lamps.levels.get(i) - lamps.levels.get(i - 1)) >= NightLightView.LAMP_STEP - 1e-6);
    assertEquals("the last word is where the drag came to rest", light.level(),
        lamps.levels.get(lamps.levels.size() - 1), 1e-6);

    tap(light, BARE_X, BARE_Y);
    assertEquals("put back when the screen closes", "restore", lamps.last());
    assertEquals(1, lamps.restores());
  }

  @Test
  public void theLampsArePutBackWhenTheLightSwitchesItselfOff() {
    Recorder lamps = lamps();
    open();
    idle(NightLightView.NIGHT_OFF_MS + 1000);
    assertEquals("restore", lamps.last());
    assertEquals(1, lamps.restores());

    lamps.calls.clear();
    lamps.levels.clear();
    read(open());
    idle(NightLightView.READ_MS + NightLightView.SINK_MS + 5000);
    assertEquals("restore", lamps.last());
    assertEquals(1, lamps.restores());
    assertEquals(1f, lamps.levels.get(1), 0);
    assertTrue("the lamp sinks with the screen: " + lamps.levels.size(), lamps.levels.size() > 20);
    for (int i = 2; i < lamps.levels.size(); i++)
      assertTrue("and never rises", lamps.levels.get(i) < lamps.levels.get(i - 1));
    int told = lamps.calls.size();
    idle(60 * MINUTE);
    assertEquals("nothing after", told, lamps.calls.size());
  }

  @Test
  public void withNoLightsThereIsNoRoomsButtonAndNoGap() {
    Recorder lamps = lamps();
    NightLightView light = open();
    RectF night = light.word("Night"), read = light.word("Read"), button = light.roomsButton();
    assertFalse(button.isEmpty());
    light.close();

    lamps.any = false;
    lamps.calls.clear();
    light = open();
    assertTrue("no Rooms button", light.roomsButton().isEmpty());
    assertEquals("the words stay where they are", night, light.word("Night"));
    assertEquals(read, light.word("Read"));
    Bitmap frame = Echo.render(light);
    int color = SunCurve.color(light.level());
    for (int y = 0; y < 160; y++)
      for (int x = Echo.W - 420; x < Echo.W; x++)
        assertEquals("nothing drawn top right at " + x + "," + y, color, frame.getPixel(x, y));
    tap(light, button.centerX(), button.centerY());
    assertFalse("a tap there is a tap on the bare light", light.isShowing());
    assertTrue("and the lamps hear nothing: " + lamps.calls, lamps.calls.isEmpty());
  }

  @Test
  public void withLightsARoomsButtonRunsItsCallbackAndIsNotTheClosingTap() throws Exception {
    lamps();
    NightLightView light = open();
    light.addWord("Wind down", () -> {});
    light.addWord("Breathe", () -> {});
    RectF button = light.roomsButton();
    assertTrue("a 64 px target: " + button, button.width() >= 64 && button.height() >= 64);
    assertEquals("on the 56 px margin", Echo.W - 56, button.right, 1);
    for (String word : new String[] {"Night", "Read", "Wind down", "Breathe"})
      assertFalse("clear of " + word, RectF.intersects(button, light.word(word)));
    Bitmap frame = Echo.save(light, "echo-light-rooms");
    assertTrue("drawn in the ink", has(frame, button, SunCurve.inkOn(SunCurve.color(light.level()))));

    tap(light, button);
    assertTrue("with nothing to open, a tap there does nothing", light.isShowing());
    int[] opened = {0};
    light.setOnRooms(() -> opened[0]++);
    tap(light, button);
    assertEquals(1, opened[0]);
    assertTrue("the panel opens over the light", light.isShowing());
    tap(light, Echo.W - 4, 4);
    assertEquals("a near miss into the corner counts", 2, opened[0]);
    assertEquals(0, closed);

    read(light);
    idle(NightLightView.READ_MS + MINUTE);
    assertTrue(light.sinking());
    tap(light, button);
    assertFalse("during the sink the first touch brings the light back", light.sinking());
    assertEquals("and opens nothing", 2, opened[0]);
    tap(light, button);
    assertEquals(3, opened[0]);
  }

  // The ways in, on the whole board.

  private ActivityController<MainActivity> board(JSONObject settings) throws Exception {
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity main = controller.get();
    main.getSharedPreferences("subway-board", 0).edit().putString("settings", settings.put("welcomeDone", true).toString())
        .putFloat(NightLightView.KEY, 1f) // the old night light, left at its brightest
        .commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    return controller;
  }

  private static NightLightView lightIn(MainActivity main) {
    for (View v : HostUiTest.tree(main.findViewById(android.R.id.content)))
      if (v instanceof NightLightView) return (NightLightView) v;
    return null;
  }

  private static float window(MainActivity main) {
    return main.getWindow().getAttributes().screenBrightness;
  }

  @Test
  public void homeClockAndTheNightClockAllOpenNight() throws Exception {
    ActivityController<MainActivity> controller = board(new JSONObject().put("nightStart", 0).put("nightEnd", 1440).put("weekendNight", false));
    try {
      MainActivity main = controller.get();
      ScreenHost host = HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
      Echo.until(() -> host.overlay() instanceof BedsideView);
      Echo.render(host);
      touch(host, MotionEvent.ACTION_DOWN, 640, 400); // a press and hold on the night clock
      idle(ViewConfiguration.getLongPressTimeout() + 100);
      touch(host, MotionEvent.ACTION_UP, 640, 400);
      NightLightView light = lightIn(main);
      assertNotNull("the hold opens the light", light);
      assertEquals("Night", light.on());
      assertTrue("dim: " + window(main), window(main) <= SunCurve.brightness(NightLightView.NIGHT_MAX) + .002f);
      tap(light, light.word("Read"));
      idle(NightLightView.GLIDE_MS + 50);
      tap(light, BARE_X, BARE_Y);
      assertNull(lightIn(main));

      Echo.until(() -> host.overlay() instanceof BedsideView);
      Echo.render(host);
      tap(host, 640, 400); // the peek: Home shows dimly
      Echo.until(() -> host.overlay() == null);
      Echo.render(host);
      RectF pill = HostUiTest.first(main.findViewById(android.R.id.content), HomeView.class).nightLightPill();
      tap(host, pill.centerX(), pill.centerY());
      light = lightIn(main);
      assertNotNull("Home's pill opens the light", light);
      assertEquals("on Night, not on Read used last", "Night", light.on());
      assertEquals(NightLightView.NIGHT_MAX, light.level(), .0001f);
    } finally {
      controller.pause().stop().destroy();
    }

    controller = board(new JSONObject().put("dim", false));
    try {
      MainActivity main = controller.get();
      ScreenHost host = HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
      host.go(ScreenHost.CLOCK);
      ClockView clock = HostUiTest.first(main.findViewById(android.R.id.content), ClockView.class);
      Echo.render(clock);
      tap(host, clock.nightLightButton());
      NightLightView light = lightIn(main);
      assertNotNull("the Clock page's button opens the light", light);
      assertEquals("Night", light.on());
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void nothingBrightShowsWhenNightOpens() throws Exception {
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false)
        .put("brightnessAuto", false).put("brightness", 100));
    try {
      MainActivity main = controller.get();
      ScreenHost host = HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
      Echo.render(host);
      RectF pill = HostUiTest.first(main.findViewById(android.R.id.content), HomeView.class).nightLightPill();
      tap(host, pill.centerX(), pill.centerY());
      NightLightView light = lightIn(main);
      float cap = SunCurve.brightness(NightLightView.NIGHT_MAX) + .002f;
      assertTrue("dim at once: " + window(main), window(main) <= cap);
      field(Echo.render(light), SunCurve.color(NightLightView.NIGHT_MAX));
      idle(1500);
      assertTrue("and nothing brings the window back up: " + window(main), window(main) <= cap);
      assertTrue(light.isShowing());
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void anAlarmTakesTheScreenFromTheLight() throws Exception {
    Recorder lamps = lamps();
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false));
    try {
      MainActivity main = controller.get();
      main.openNightLight();
      NightLightView light = lightIn(main);
      read(light);
      controller.pause(); // what an alarm's screen does to the board
      assertFalse("the light is gone", light.isShowing());
      assertNull(lightIn(main));
      assertEquals("the lamps are handed back", "restore", lamps.last());
      assertEquals(1, lamps.restores());
      int told = lamps.calls.size();
      idle(60 * MINUTE);
      assertEquals("and hear nothing more", told, lamps.calls.size());
      main.openNightLight();
      assertNull("nothing opens behind the alarm", lightIn(main));
      controller.resume();
      assertNull("after the alarm the board is in front, not the light", lightIn(main));
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void theWaysInNeverLandOnAControl() throws Exception {
    lamps();
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false));
    try {
      MainActivity main = controller.get();
      ViewGroup content = main.findViewById(android.R.id.content);
      ScreenHost host = HostUiTest.first(content, ScreenHost.class);
      Echo.render(host);
      RectF pill = HostUiTest.first(content, HomeView.class).nightLightPill();
      ClockView clock = HostUiTest.first(content, ClockView.class);
      Echo.render(clock);
      RectF button = clock.nightLightButton();
      assertFalse(button.isEmpty());

      tap(host, pill.centerX(), pill.centerY());
      NightLightView light = lightIn(main);
      light.addWord("Wind down", () -> {});
      light.addWord("Breathe", () -> {});
      int[] opened = {0};
      light.setOnRooms(() -> opened[0]++);
      RectF pillArea = new RectF(pill.left - 24, pill.top - 10, Echo.W, Echo.H);
      List<RectF> controls = new ArrayList<>();
      for (String word : new String[] {"Night", "Read", "Wind down", "Breathe"})
        controls.add(Press.hitRect(light.word(word), Press.MIN));
      controls.add(new RectF(light.roomsButton().left, 0, Echo.W, light.roomsButton().bottom));
      for (RectF control : controls) {
        assertFalse("clear of Home's pill: " + control, RectF.intersects(control, pillArea));
        assertFalse("clear of the Clock page's button: " + control, RectF.intersects(control, button));
      }
      tap(light, pill.centerX(), pill.centerY()); // the second tap of a double tap on the pill
      assertFalse("lands on bare light and closes it", light.isShowing());
      assertEquals(0, opened[0]);
    } finally {
      controller.pause().stop().destroy();
    }
  }
}
