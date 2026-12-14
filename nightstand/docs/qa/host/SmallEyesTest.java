package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Looper;
import android.view.View;
import java.time.Duration;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/**
 * The small eyes' moods: sleepy, pleased and a level squint. Shape only, one at a time, eased
 * over two seconds, at the eyes' usual low redraw rate.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SmallEyesTest {
  /** Home's capsule at the Echo's size, and the eyes in it. A top bar's eyes are 16 x 30. */
  private static final int W = 132, H = 72, EYE_W = 20, EYE_H = 38, BAR_EYE_H = 30;
  /** A squinting eye is this much of its open height: a level oval, wider than high. */
  private static final float SQUINT = .42f;
  private static final int[] MOODS = {EyeMood.SLEEPY, EyeMood.PLEASED, EyeMood.SQUINT};
  private Activity activity;
  private Application app;

  @Before
  public void start() {
    Echo.useBundledFont();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    app = RuntimeEnvironment.getApplication();
    TopBar.current = new HomeView.HomeState();
  }

  @After
  public void reset() {
    TopBar.current = new HomeView.HomeState();
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  /** Eyes that hold still (no drift) and wear the mood at once. */
  private static SmallEyes still(int mood) {
    SmallEyes eyes = new SmallEyes();
    eyes.setReducedMotion(true);
    eyes.set(false, false, mood, false);
    return eyes;
  }

  /** The eyes alone on a clear bitmap the size of Home's capsule. */
  private static Bitmap draw(SmallEyes eyes) {
    Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    eyes.drawPills(new Canvas(b), new RectF(0, 0, W, H), 1);
    return b;
  }

  private static boolean on(Bitmap b, int x, int y) {
    return Color.alpha(b.getPixel(x, y)) >= 128;
  }

  /** {left, top, right, bottom}, all inclusive, of the left eye's pixels, or the right eye's. */
  private static int[] box(Bitmap b, boolean left) {
    int from = left ? 0 : b.getWidth() / 2, to = left ? b.getWidth() / 2 : b.getWidth();
    int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, -1, -1};
    for (int y = 0; y < b.getHeight(); y++)
      for (int x = from; x < to; x++) {
        if (!on(b, x, y)) continue;
        box[0] = Math.min(box[0], x);
        box[1] = Math.min(box[1], y);
        box[2] = Math.max(box[2], x);
        box[3] = Math.max(box[3], y);
      }
    return box;
  }

  private static int height(Bitmap b) {
    int[] eye = box(b, true);
    return eye[3] - eye[1] + 1;
  }

  /** How much of row y the left eye covers. */
  private static int rowWidth(Bitmap b, int y) {
    int n = 0;
    for (int x = 0; x < b.getWidth() / 2; x++) if (on(b, x, y)) n++;
    return n;
  }

  /** The lowest covered pixel of column x. */
  private static int lowest(Bitmap b, int x) {
    for (int y = b.getHeight() - 1; y >= 0; y--) if (on(b, x, y)) return y;
    return -1;
  }

  private static int drawn(Bitmap b) {
    int n = 0;
    for (int y = 0; y < b.getHeight(); y++) for (int x = 0; x < b.getWidth(); x++) if (Color.alpha(b.getPixel(x, y)) > 0) n++;
    return n;
  }

  @Test
  public void eachMoodChangesTheShapeAndNothingElse() {
    Bitmap neutral = draw(still(EyeMood.NONE)), sleepy = draw(still(EyeMood.SLEEPY)),
        pleased = draw(still(EyeMood.PLEASED)), squint = draw(still(EyeMood.SQUINT));
    for (Bitmap b : new Bitmap[] {neutral, sleepy, pleased, squint}) {
      for (int y = 0; y < H; y++)
        for (int x = 0; x < W; x++)
          if (Color.alpha(b.getPixel(x, y)) > 0) assertEquals("one colour: white", 0xFFFFFF, b.getPixel(x, y) & 0xFFFFFF);
      int[] l = box(b, true), r = box(b, false);
      assertEquals("both eyes are as high", l[3] - l[1], r[3] - r[1]);
      assertEquals("at the same height", l[1], r[1]);
      assertEquals("and as wide", l[2] - l[0], r[2] - r[0], 1);
    }
    int[] n = box(neutral, true);
    assertEquals(EYE_H, n[3] - n[1] + 1, 1);
    assertEquals(EYE_W, n[2] - n[0] + 1, 1);
    assertTrue("a neutral eye's top is round", rowWidth(neutral, n[1]) < EYE_W - 6);

    // Sleepy: a level lid over the top third; the rest of the eye is where it was.
    int[] s = box(sleepy, true);
    assertEquals("the lid covers the top third", n[1] + Math.round(EYE_H / 3f), s[1], 1);
    assertEquals("the bottom stays", n[3], s[3]);
    assertTrue("the lid is level: its edge runs the eye's whole width", rowWidth(sleepy, s[1]) >= EYE_W - 2);

    // Pleased: the lower edge lifts in a soft curve, highest in the middle; the top stays.
    int[] p = box(pleased, true);
    int mid = (n[0] + n[2]) / 2;
    assertEquals("the top stays", n[1], p[1]);
    assertTrue("the lower edge lifts", lowest(pleased, mid) <= n[3] - 8);
    assertTrue("more in the middle than at the sides, like a smile",
        lowest(pleased, n[0] + 1) >= lowest(pleased, mid) + 2 && lowest(pleased, n[2] - 1) >= lowest(pleased, mid) + 2);
    assertTrue("only a little: most of the eye is still there", p[3] - p[1] + 1 >= EYE_H * .6f);

    // Squint: under half as high, so wider than high; centred, round-ended and level.
    int[] q = box(squint, true);
    assertEquals(SQUINT * EYE_H, q[3] - q[1] + 1, 1.5f);
    assertTrue("wider than high, so it reads as narrowed eyes", q[2] - q[0] > q[3] - q[1]);
    assertEquals("centred", n[1] + n[3], q[1] + q[3], 1);
    for (int y = q[1]; y <= q[3]; y++) {
      int first = -1, last = -1;
      for (int x = q[0]; x <= q[2]; x++) {
        if (!on(squint, x, y)) continue;
        if (first < 0) first = x;
        last = x;
      }
      assertEquals("row " + y + " is the same on both sides: level, never slanted", first - q[0], q[2] - last, 1);
    }
    assertTrue("its ends stay round, like a neutral eye's", rowWidth(squint, q[1]) < EYE_W - 6);
  }

  @Test
  public void aMoodEasesInAndOutOverTwoSeconds() {
    SmallEyes eyes = new SmallEyes();
    eyes.set(false, false, EyeMood.NONE, true);
    int open = height(draw(eyes));
    eyes.set(false, false, EyeMood.SLEEPY, true);
    assertEquals("the first frame is still the old shape", open, height(draw(eyes)));
    assertEquals("it looks every frame while it eases", 16, eyes.delay());
    idle(1000);
    int half = height(draw(eyes));
    assertTrue("part-way after a second: " + half, half < open - 3 && half > open - 10);
    idle(1000);
    int lidded = height(draw(eyes));
    assertEquals("the whole lid after two", open - Math.round(EYE_H / 3f), lidded, 1);
    assertEquals("then back to a few looks a second", 120, eyes.delay());
    idle(1000);
    assertEquals("it lasts as long as its signal", lidded, height(draw(eyes)));

    eyes.set(false, false, EyeMood.NONE, true);
    assertEquals(lidded, height(draw(eyes)));
    idle(1000);
    int opening = height(draw(eyes));
    assertTrue("it eases out the same way: " + opening, opening > lidded + 3 && opening < open - 3);
    idle(1000);
    assertEquals(open, height(draw(eyes)));
    assertEquals(120, eyes.delay());
  }

  @Test
  public void oneMoodHandsOverToTheNext() {
    SmallEyes eyes = new SmallEyes();
    eyes.setReducedMotion(true);
    Bitmap neutral = draw(eyes);
    eyes.setReducedMotion(false);
    eyes.set(false, false, EyeMood.SLEEPY, false);
    eyes.set(false, false, EyeMood.PLEASED, true);
    idle(SmallEyes.MOOD_MS);
    eyes.setReducedMotion(true); // hold still to compare with the neutral outline
    Bitmap pleased = draw(eyes);
    int[] n = box(neutral, true), p = box(pleased, true);
    assertEquals("the lid has gone", n[1], p[1]);
    assertTrue("and the smile has come", lowest(pleased, (n[0] + n[2]) / 2) <= n[3] - 8);
    assertTrue(pleased.sameAs(draw(still(EyeMood.PLEASED))));
  }

  @Test
  public void reduceMotionKeepsTheShapeAndDropsTheEasing() {
    SmallEyes eyes = new SmallEyes();
    eyes.setReducedMotion(true);
    int open = height(draw(eyes));
    eyes.set(false, false, EyeMood.SQUINT, true);
    assertEquals("the whole shape on the first frame", SQUINT * EYE_H, height(draw(eyes)), 1.5f);
    assertEquals(120, eyes.delay());
    eyes.setReducedMotion(false);
    assertEquals("switching it off again does not replay the change", SQUINT * EYE_H, height(draw(eyes)), 1.5f);

    SmallEyes moving = new SmallEyes();
    moving.set(false, false, EyeMood.SLEEPY, true);
    idle(500);
    moving.setReducedMotion(true);
    assertEquals("switched on in the middle of an ease, it ends the ease there",
        open - Math.round(EYE_H / 3f), height(draw(moving)), 1);
    assertEquals(120, moving.delay());
  }

  @Test
  public void aSettledMoodRedrawsNoMoreThanNeutralEyes() {
    SmallEyes plain = new SmallEyes(), moody = new SmallEyes();
    moody.set(false, false, EyeMood.SLEEPY, false);
    draw(plain);
    draw(moody);
    int plainRedraws = 0, moodyRedraws = 0;
    for (int ms = 0; ms < 3000; ms += 16) { // before the first blink, which is 6 to 8 s away
      idle(16);
      if (plain.dirty()) {
        draw(plain);
        plainRedraws++;
      }
      if (moody.dirty()) {
        draw(moody);
        moodyRedraws++;
      }
    }
    assertTrue("the drift moved them, a few times: " + plainRedraws, plainRedraws > 0 && plainRedraws < 20);
    assertEquals("a mood that has settled adds no redraws", plainRedraws, moodyRedraws);
    assertEquals(120, moody.delay());

    moody.set(false, false, EyeMood.NONE, true);
    int eased = 0;
    for (int ms = 0; ms < 2200; ms += 16) {
      idle(16);
      if (!moody.dirty()) continue;
      draw(moody);
      eased++;
    }
    assertTrue("an ease is a short run of redraws, not one every frame: " + eased, eased >= 10 && eased <= 45);
    assertEquals(120, moody.delay());
  }

  @Test
  public void aBlinkInsideAMoodStaysInsideTheEye() {
    Bitmap outline = draw(still(EyeMood.NONE));
    for (int mood : MOODS) {
      SmallEyes eyes = still(mood);
      Bitmap open = draw(eyes);
      idle(8100); // past the 6 to 8 s wait: the next frame starts a blink
      draw(eyes);
      idle(SmallEyes.BLINK_MS / 2);
      Bitmap shut = draw(eyes);
      for (int y = 0; y < H; y++)
        for (int x = 0; x < W; x++)
          if (Color.alpha(shut.getPixel(x, y)) > 0)
            assertTrue("mood " + mood + " drew outside the eye at " + x + ", " + y, Color.alpha(outline.getPixel(x, y)) > 0);
      assertTrue("mood " + mood + " is nearly shut in the middle of a blink: " + drawn(shut),
          drawn(shut) > 0 && drawn(shut) < drawn(open) / 3);
      idle(SmallEyes.BLINK_MS);
      assertTrue("and back to its mood after it", open.sameAs(draw(eyes)));
    }
  }

  @Test
  public void moodsOffIsExactlyTodaysEyes() throws Exception {
    HomeView.HomeState evening = new HomeView.HomeState(), leaving = new HomeView.HomeState(),
        rain = new HomeView.HomeState(), dry = new HomeView.HomeState();
    evening.sleepy = true;
    evening.leaveIn = "Now";
    evening.weatherKind = "storm";
    leaving.leaveIn = "3";
    leaving.weatherKind = "rain";
    rain.leaveIn = "12";
    rain.weatherKind = "snow";
    dry.leaveIn = "12";
    dry.weatherKind = "cloud";
    assertEquals(EyeMood.SLEEPY, TopBar.mood(activity, evening));
    assertEquals(EyeMood.PLEASED, TopBar.mood(activity, leaving));
    assertEquals(EyeMood.SQUINT, TopBar.mood(activity, rain));
    assertEquals(EyeMood.NONE, TopBar.mood(activity, dry));
    try {
      BoardSettings.put(activity, "eyesMoods", false);
      for (HomeView.HomeState s : new HomeView.HomeState[] {evening, leaving, rain, dry})
        assertEquals("Moods is off", EyeMood.NONE, TopBar.mood(activity, s));
    } finally {
      app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
    }

    // With no mood the eyes are drawn exactly as they always were: two plain white pills.
    Bitmap plain = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(plain);
    Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    white.setColor(Look.FG);
    float apart = W * .165f;
    for (int side = -1; side <= 1; side += 2) {
      float x = W / 2f + side * apart;
      c.drawRoundRect(x - EYE_W / 2f, (H - EYE_H) / 2f, x + EYE_W / 2f, (H + EYE_H) / 2f, EYE_W / 2f, EYE_W / 2f, white);
    }
    assertTrue(plain.sameAs(draw(still(EyeMood.NONE))));
  }

  /** The height of the white eye in the left half of a bar's eyes view, as the page host drew it. */
  private static int hosted(Bitmap frame, View eyesView) {
    Rect r = new Rect();
    eyesView.getHitRect(r);
    int top = -1, bottom = -1;
    for (int y = r.top; y < r.bottom; y++)
      for (int x = r.left; x < r.centerX(); x++) {
        if (Echo.luma(frame.getPixel(x, y)) <= .9f) continue;
        if (top < 0) top = y;
        bottom = y;
      }
    return bottom - top + 1;
  }

  private static HomeView.HomeState at(String time, boolean sleepy) {
    HomeView.HomeState s = new HomeView.HomeState();
    s.time = time;
    s.sleepy = sleepy;
    return s;
  }

  @Test
  public void aPageThatWasNotShowingWearsTheMoodAtOnce() {
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), t -> {});
    ClockView clock = new ClockView(activity);
    ScreenHost host = new ScreenHost(activity, home, new View(activity), new View(activity), clock);
    activity.setContentView(host);
    host.update(at("8:59", false));
    int open = hosted(Echo.render(host), home.bar().eyesView);
    assertEquals(EYE_H, open, 2);

    host.update(at("9:00", true));
    assertEquals("Home was showing, so its first frame is still open", open,
        hosted(Echo.render(host), home.bar().eyesView));
    idle(SmallEyes.MOOD_MS + 100);
    assertEquals("and two seconds later it is sleepy", open - Math.round(EYE_H / 3f),
        hosted(Echo.render(host), home.bar().eyesView), 2);

    host.show(ScreenHost.CLOCK);
    idle(600);
    assertEquals("the Clock page was not showing, so it is sleepy on its first frame",
        BAR_EYE_H - Math.round(BAR_EYE_H / 3f), hosted(Echo.render(host), clock.bar().eyesView), 2);

    host.update(at("6:00", false));
    Echo.render(host);
    host.show(ScreenHost.HOME);
    idle(600);
    assertEquals("Home was away when the mood ended, so it is open at once", open,
        hosted(Echo.render(host), home.bar().eyesView), 1);
  }

  private static ActivityController<MainActivity> main(JSONObject settings) throws Exception {
    RingActivity.showing = false; // an earlier suite's ring screen may not have paused
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity main = controller.get();
    main.getSharedPreferences(BoardSettings.PREFS, 0).edit()
        .putString(BoardSettings.KEY, settings.put("welcomeDone", true).put("dim", false).toString()).commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    return controller;
  }

  @Test
  public void theMoodsSwitchIsInSettingsAndOnByDefault() throws Exception {
    assertTrue(BoardSettings.defaults().getBoolean("eyesMoods"));
    ActivityController<MainActivity> controller = main(new JSONObject());
    try {
      MainActivity main = controller.get();
      View root = main.findViewById(android.R.id.content);
      HostUiTest.named(root, "Settings").performClick();
      HostUiTest.named(root, "Eyes").performClick();
      View moods = HostUiTest.named(root, "Moods");
      assertEquals("On", String.valueOf(moods.getStateDescription()));
      moods.performClick();
      assertFalse(BoardSettings.read(main).getBoolean("eyesMoods"));
      HostUiTest.named(root, "Bop to music"); // the switch sits beside the other eyes switches
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void mainActivityHandsTheEveningToTheEyes() throws Exception {
    // App code reads the real clock, so the night hours cover the whole day, or none of it.
    int[][] hours = {{0, 1440}, {0, 0}};
    for (int[] night : hours) {
      TopBar.current = new HomeView.HomeState();
      ActivityController<MainActivity> controller =
          main(new JSONObject().put("nightStart", night[0]).put("nightEnd", night[1]));
      try {
        Echo.until(() -> !TopBar.current.time.isEmpty());
        assertEquals("night hours " + night[0] + " to " + night[1], night[1] > 0, TopBar.current.sleepy);
      } finally {
        controller.pause().stop().destroy();
      }
    }
  }

  @Test
  public void drawsTheMoodsForTheOwner() throws Exception {
    Bitmap sheet = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(sheet);
    PhotoBackdrop backdrop = new PhotoBackdrop(new PhotoLibrary(app));
    backdrop.drawSharp(c, Echo.W, Echo.H);
    Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    String[] names = {"Neutral", "Sleepy", "Pleased", "Squint"};
    for (int mood = 0; mood < 4; mood++) {
      SmallEyes eyes = still(mood);
      // Top row, at the Echo's real size: Home's capsule, then the smaller one in the other pages' top bar.
      float x = 80 + mood * 290;
      eyes.draw(c, new RectF(x, 24, x + W, 24 + H), backdrop, false, 1);
      eyes.draw(c, new RectF(x + W + 14, 28, x + W + 14 + 108, 28 + 64), backdrop, false, 1);
      Look.type(text, activity, 18, 600).setColor(Look.FG);
      c.drawText(names[mood], x + 8, 124, text);
      // Below: Home's again, four times larger.
      float left = 80 + mood % 2 * 592, top = 172 + mood / 2 * 324;
      eyes.draw(c, new RectF(left, top, left + 4 * W, top + 4 * H), backdrop, false, 4);
      Look.type(text, activity, 20, 500).setColor(Look.MUTED);
      c.drawText(names[mood] + ", four times larger", left + 24, top - 12, text);
    }
    Echo.save(sheet, "echo-eyes-moods");
    assertTrue("the big eyes are drawn", Echo.luma(sheet.getPixel(80 + 2 * W - 87, 172 + 2 * H)) > .9f);
  }
}
