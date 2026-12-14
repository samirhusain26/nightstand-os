package nyc.subway.board;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.Arrays;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/**
 * The Rooms panel over the light screen: a tab per room, the room's on and off, brightness, warm to cool, six colours,
 * a row per light, All off. Pretend lights on a clock the test winds; every id, address, room and name is made up.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RoomsPanelTest {
  private static final String A1 = "10.20.30.41", A2 = "10.20.30.42", B1 = "10.20.30.43", X = "10.20.30.44";
  private Application app;
  private Activity activity;
  private FrameLayout root;
  private PretendLights home;
  private PretendLights.Lamp a1, a2, b1, x;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    app.getSharedPreferences("lights", 0).edit().clear().commit();
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
    RingActivity.showing = false;
    ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
    activity = controller.get();
    activity.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    root = new FrameLayout(activity);
    activity.setContentView(root);
    home = new PretendLights(app);
  }

  @After
  public void stop() {
    home.close();
    app.getSharedPreferences("lights", 0).edit().clear().commit();
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
  }

  private void setUp() {
    Lights.addRoom(app, "Room A");
    Lights.addRoom(app, "Room B");
    a1 = home.remembered("AA:01", "H61A0", A1, "Test rope", "Room A");
    a2 = home.remembered("AA:02", "H6066", A2, "Test panels", "Room A");
    b1 = home.remembered("AA:03", "H61A0", B1, "Test lamp", "Room B");
    x = home.remembered("AA:04", "H0000", X, "Test plug", "");
    a2.on = false;
    a2.brightness = 50;
  }

  private static void touch(View v, int action, float x, float y) {
    if (action == MotionEvent.ACTION_DOWN) Echo.layout(v);
    long now = SystemClock.uptimeMillis();
    MotionEvent e = MotionEvent.obtain(now, now, action, x, y, 0);
    v.dispatchTouchEvent(e);
    e.recycle();
  }

  private static void tap(View v, RectF r) {
    assertFalse("a target that is drawn", r.isEmpty());
    assertTrue("at least 64 px: " + r, r.height() >= 64 - .5f);
    touch(v, MotionEvent.ACTION_DOWN, r.centerX(), r.centerY());
    touch(v, MotionEvent.ACTION_UP, r.centerX(), r.centerY());
  }

  /** After an idle the test window lays a view out at its own size: back to the Echo's before reading a box. */
  private static RoomsPanel laid(RoomsPanel panel) {
    Echo.layout(panel);
    return panel;
  }

  private RoomsPanel panel() {
    NightLightView light = NightLightView.show(root, () -> {});
    Echo.layout(light);
    RoomsPanel panel = RoomsPanel.show(light);
    Echo.layout(panel);
    home.advance(3000); // the lights say how they are
    Echo.layout(panel);
    return panel;
  }

  @Test
  public void aTabPerRoomAndARowPerLightSayingHowItIs() throws Exception {
    setUp();
    a1.silent = true;
    RoomsPanel panel = panel();
    assertEquals(Arrays.asList("Room A", "Room B", "Other"), panel.tabs());
    assertEquals("Room A", panel.room());
    assertEquals("Not reachable", panel.said("AA:01"));
    assertEquals("Off", panel.said("AA:02"));
    assertTrue(panel.row("AA:03").isEmpty());
    Echo.save(panel, "echo-lights-rooms-panel");
    tap(panel, laid(panel).tab("Room B"));
    assertEquals("Room B", panel.room());
    assertEquals("On · 100 %", panel.said("AA:03"));
    tap(panel, laid(panel).tab("Other"));
    assertEquals("On", panel.said("AA:04"));
    assertTrue("a model nobody knows: no brightness, warmth or colours", panel.brightnessTrack().isEmpty()
        && panel.warmthTrack().isEmpty() && panel.color(0).isEmpty());
    Echo.save(panel, "echo-lights-rooms-other");
  }

  @Test
  public void theRoomsControlsReachOnlyThatRoomsLights() {
    setUp();
    RoomsPanel panel = panel();
    int before = home.to(B1).size();
    tap(panel, laid(panel).off());
    home.advance(3000);
    assertFalse(a1.on);
    assertFalse(a2.on);
    tap(panel, laid(panel).on());
    home.advance(3000);
    assertTrue(a1.on);
    assertTrue(a2.on);
    tap(panel, laid(panel).color(4));
    home.advance(3000);
    assertEquals(RoomsPanel.COLORS[4], a1.r << 16 | a1.g << 8 | a1.b);
    RectF track = laid(panel).warmthTrack();
    touch(panel, MotionEvent.ACTION_DOWN, track.left + 1, track.centerY());
    touch(panel, MotionEvent.ACTION_UP, track.left + 1, track.centerY());
    home.advance(3000);
    assertEquals("warmest", 2000, a1.kelvin);
    track = laid(panel).brightnessTrack();
    touch(panel, MotionEvent.ACTION_DOWN, track.right - 1, track.centerY());
    for (float x = track.right; x > track.centerX(); x -= 10) touch(panel, MotionEvent.ACTION_MOVE, x, track.centerY());
    touch(panel, MotionEvent.ACTION_UP, track.centerX(), track.centerY());
    home.advance(5000);
    assertEquals("the drag's resting place", 50, a1.brightness, 2);
    assertEquals(50, a2.brightness, 2);
    assertEquals("Room B heard nothing", before, home.to(B1).size());
    home.assertOneCommandASecond();
  }

  @Test
  public void aRowTapSwitchesThatLight() {
    setUp();
    RoomsPanel panel = panel();
    tap(panel, laid(panel).row("AA:02"));
    home.advance(2000);
    assertTrue(a2.on);
    assertEquals("On · 50 %", panel.said("AA:02"));
    tap(panel, laid(panel).row("AA:02"));
    home.advance(2000);
    assertFalse(a2.on);
  }

  @Test
  public void allOffSwitchesEveryLightOffAndUndoBringsBackTheOnesThatWereOn() {
    setUp();
    RoomsPanel panel = panel();
    tap(panel, laid(panel).allOff());
    home.advance(3000);
    assertFalse(a1.on || a2.on || b1.on || x.on);
    assertEquals("Lights off", Snackbar.last());
    Snackbar.runLastAction();
    home.advance(3000);
    assertTrue(a1.on && b1.on && x.on);
    assertFalse("it was off before", a2.on);
  }

  // Review Focus 3: a light that stops answering while the panel is open.
  @Test
  public void aLightThatStopsAnsweringSaysSoAtTheNextLookAndNothingPopsUp() {
    setUp();
    RoomsPanel panel = panel();
    assertEquals("On · 100 %", panel.said("AA:01"));
    String said = Snackbar.last();
    a1.silent = true;
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RoomsPanel.REFRESH_MS));
    home.advance(3000);
    assertEquals("Not reachable", panel.said("AA:01"));
    assertEquals("no message about it", said, Snackbar.last());
    tap(panel, laid(panel).row("AA:01")); // still sent, in case it hears
    home.advance(2000);
    assertTrue(panel.isOpen());
  }

  @Test
  public void itClosesWithTheLightScreen() {
    setUp();
    NightLightView light = NightLightView.show(root, () -> {});
    Echo.layout(light);
    RoomsPanel panel = RoomsPanel.show(light);
    light.close();
    assertFalse(panel.isOpen());
    tap(light, new RectF(0, 0, 64, 64)); // nothing left to touch: no crash
  }

  // Review Focus 5: nothing set up, no button, no panel, no packet.
  @Test
  public void theBoardsLightScreenOpensThePanelOnlyWhenLightsAreSetUp() throws Exception {
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity main = controller.get();
    main.getSharedPreferences("subway-board", 0).edit()
        .putString("settings", new JSONObject().put("welcomeDone", true).put("dim", false).toString()).commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    try {
      main.openNightLight();
      NightLightView light = HostUiTest.first(main.findViewById(android.R.id.content), NightLightView.class);
      Echo.layout(light);
      assertTrue("no Rooms button", light.roomsButton().isEmpty());
      light.close();
      home.advance(60_000);
      assertEquals("and nothing for the network", 0, home.asked);

      setUp();
      main.openNightLight();
      light = HostUiTest.first(main.findViewById(android.R.id.content), NightLightView.class);
      Echo.layout(light);
      RectF button = light.roomsButton();
      tap(light, button);
      RoomsPanel panel = HostUiTest.first(main.findViewById(android.R.id.content), RoomsPanel.class);
      assertTrue(panel.isOpen());
      home.advance(3000);
      Echo.save((View) panel.getParent(), "echo-lights-rooms-over-light");
      controller.pause(); // the light closes, and the panel with it
      assertFalse(panel.isOpen());
    } finally {
      controller.pause().stop().destroy();
    }
  }
}
