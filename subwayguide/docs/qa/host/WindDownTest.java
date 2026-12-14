package nyc.subway.board;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.RectF;
import android.media.AudioManager;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/** The wind-down: started from the light screen, the sun curve run downward, the sound fading, the night clock after. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WindDownTest {
  private static final long MINUTE = 60_000L;
  private static final float BARE_X = 200, BARE_Y = 300;
  private Application app;
  private AudioManager audio;
  private final List<ActivityController<?>> open = new ArrayList<>();

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    forget();
    // The wind-down keeps wall-clock times (they outlive a restart); here they move with the test's looper clock.
    long base = System.currentTimeMillis() - SystemClock.elapsedRealtime();
    WindDown.clock = () -> base + SystemClock.elapsedRealtime();
    audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, 12, 0);
  }

  @After
  public void forget() {
    for (ActivityController<?> c : open) if (!c.get().isDestroyed()) c.pause().stop().destroy();
    open.clear();
    if (app == null) return;
    WindDown.cancel(app);
    WindDown.clearNight(app);
    SleepTimer.cancel(app);
    app.getSharedPreferences(WindDown.PREFS, 0).edit().clear().commit();
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
    WindDown.clock = System::currentTimeMillis;
    NightLightView.lamps = NightLightView.ROOM_LIGHTS;
    RingActivity.showing = false;
  }

  /** Room lights that only write down what they are told. */
  private static final class Recorder implements NightLightView.Lamps {
    final List<String> calls = new ArrayList<>();
    final List<Float> winds = new ArrayList<>();

    @Override public boolean any(Context c) {
      return true;
    }

    @Override public void lamp(Context c, float level) {
      calls.add(String.format(Locale.US, "lamp %.3f", level));
    }

    @Override public void windDown(Context c, float progress) {
      assertSame("told on the main thread", Looper.getMainLooper(), Looper.myLooper());
      calls.add(String.format(Locale.US, "windDown %.3f", progress));
      winds.add(progress);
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

  private static NightLightView lightIn(MainActivity main) {
    for (View v : HostUiTest.tree(main.findViewById(android.R.id.content)))
      if (v instanceof NightLightView && ((NightLightView) v).isShowing()) return (NightLightView) v;
    return null;
  }

  private static ScreenHost host(MainActivity main) {
    return HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
  }

  private static float window(MainActivity main) {
    return main.getWindow().getAttributes().screenBrightness;
  }

  private int volume() {
    return audio.getStreamVolume(AudioManager.STREAM_MUSIC);
  }

  private static long now() {
    return WindDown.clock.getAsLong();
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  private static void tap(View v, float x, float y) {
    Echo.layout(v);
    long t = SystemClock.uptimeMillis();
    MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
    v.dispatchTouchEvent(down);
    down.recycle();
    MotionEvent up = MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, x, y, 0);
    v.dispatchTouchEvent(up);
    up.recycle();
  }

  private static void drag(View v, float fromX, float fromY, float toX, float toY) {
    Echo.layout(v);
    long t = SystemClock.uptimeMillis();
    for (int i = 0; i <= 5; i++) {
      int action = i == 0 ? MotionEvent.ACTION_DOWN : i == 5 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
      float f = Math.min(1, i / 4f);
      MotionEvent e = MotionEvent.obtain(t, t, action, fromX + (toX - fromX) * f, fromY + (toY - fromY) * f, 0);
      v.dispatchTouchEvent(e);
      e.recycle();
    }
  }

  private static void tap(View v, RectF box) {
    assertFalse("nothing to tap", box.isEmpty());
    tap(v, box.centerX(), box.centerY());
  }

  /** The light on the board, from Home's pill as a person opens it, at the Echo's size. */
  private static NightLightView openLight(MainActivity main) {
    main.openNightLight();
    NightLightView light = lightIn(main);
    assertNotNull(light);
    Echo.layout(light);
    return light;
  }

  // ---- the whole run

  @Test
  public void fromReadTheLightSinksToDarkTheSoundFadesAndTheNightClockFollows() throws Exception {
    Recorder lamps = lamps();
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false));
    MainActivity main = controller.get();
    NightLightView light = openLight(main);
    assertFalse("Wind down sits in the row", light.word(WindDown.WORD).isEmpty());
    tap(light, light.word("Read"));
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals(1f, light.level(), .001f);

    tap(light, light.word(WindDown.WORD));
    assertEquals(WindDown.WORD, light.on());
    assertTrue(light.windingDown());
    assertTrue(WindDown.running(app));
    long start = now(), end = WindDown.endsAt(app);
    assertEquals("30 minutes unless changed", 30 * MINUTE, end - start);
    assertEquals("the sleep timer runs to the same end", end, SleepTimer.endsAt(), 5000);
    assertEquals("the lamps hear the start", "windDown 0.000", lamps.last());

    idle(Sunset.SETTLE_MS);
    assertEquals("settled into amber within a minute", Sunset.TOP, light.level(), .005f);
    assertEquals(Math.round(SunCurve.brightness(light.level()) * 500) / 500f, window(main), .003f);
    Echo.save(light, "echo-wind-down-start");

    idle(14 * MINUTE);
    assertEquals(Sunset.level(now(), start, end, 1), light.level(), .005f);
    assertEquals("the sound is untouched for the first two thirds", 12, volume());
    Echo.save(light, "echo-wind-down-midway");

    idle(10 * MINUTE); // 25 minutes in
    assertTrue("fading over the last third: " + volume(), volume() < 12 && volume() > 0);
    assertEquals(SleepFade.volumeAt(12, end, now(), Sunset.fadeMs(30 * MINUTE)), volume(), 1);
    idle(4 * MINUTE + 30_000); // half a minute left
    assertTrue(light.level() < .02f);
    Echo.save(light, "echo-wind-down-last");

    idle(32_000);
    assertFalse("over", WindDown.running(app));
    assertNull("the light has gone", lightIn(main));
    assertTrue("the night clock, with the bedside clock switched off", host(main).overlay() instanceof BedsideView);
    assertTrue(WindDown.night(app));
    assertEquals("the volume is put back for tomorrow", 12, volume());
    assertFalse(SleepSounds.playing());
    assertEquals("the lamps end off", "windDown 1.000", lamps.last());
    assertEquals("and are not put back", 0, lamps.restores());
    for (int i = 1; i < lamps.winds.size(); i++) assertTrue(lamps.winds.get(i) >= lamps.winds.get(i - 1));
    assertTrue("about every half percent: " + lamps.winds.size(), lamps.winds.size() >= 150 && lamps.winds.size() <= 260);
    assertEquals(BoardSettings.nightBrightness(main), window(main), .001f);
    for (int i = 0; i < 40; i++) Echo.render(host(main)); // the eyes grow in over their first frames
    Echo.save(host(main), "echo-wind-down-night-clock");

    tap(host(main), 640, 400); // the peek still works
    Echo.until(() -> host(main).overlay() == null);
    idle(16_000);
    Echo.until(() -> host(main).overlay() instanceof BedsideView);
    assertNull("and no wind-down comes back", lightIn(main));
  }

  @Test
  public void nightOrReadStopsItAndPutsTheSoundAndLampsBack() throws Exception {
    Recorder lamps = lamps();
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false).put("windDownMin", 15));
    MainActivity main = controller.get();
    NightLightView light = openLight(main);
    float night = light.level();
    tap(light, light.word(WindDown.WORD));
    assertEquals("the length from Settings", 15 * MINUTE, WindDown.endsAt(app) - now());
    assertEquals("from Night it starts where it is", night, light.level(), .001f);
    idle(12 * MINUTE);
    assertTrue("fading: " + volume(), volume() < 12);
    int before = lamps.calls.size();
    tap(light, light.word("Night"));
    assertFalse(WindDown.running(app));
    assertFalse(light.windingDown());
    assertEquals("Night", light.on());
    assertEquals("the volume back at once", 12, volume());
    assertEquals(0, SleepTimer.endsAt());
    assertEquals("the lamps put back once", "restore", lamps.calls.get(before));
    idle(NightLightView.GLIDE_MS + 50);
    assertEquals(night, light.level(), .001f);
    idle(5 * MINUTE);
    assertTrue("nothing happens at the old end", light.isShowing());
    assertNull(host(main).overlay());
    assertFalse(WindDown.night(app));
  }

  @Test
  public void aTapShowsHomeDimlyThenTheWindDownComesBack() throws Exception {
    lamps();
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false));
    MainActivity main = controller.get();
    NightLightView light = openLight(main);
    tap(light, light.word(WindDown.WORD));
    idle(5 * MINUTE);
    float level = light.level();
    drag(light, 640, 600, 640, 100);
    assertEquals("a drag does not move a wind-down", level, light.level(), .001f);
    assertTrue(light.isShowing());
    tap(light, BARE_X, BARE_Y);
    assertNull("Home shows", lightIn(main));
    assertNull(host(main).overlay());
    assertEquals("dimly", .08f, window(main), .001f);
    assertTrue("and the wind-down runs on", WindDown.running(app));
    idle(16_000);
    NightLightView back = lightIn(main);
    assertNotNull("the wind-down light is back after 15 s", back);
    assertEquals(WindDown.WORD, back.on());
    assertTrue(back.windingDown());
    assertTrue(back.level() < level);
    assertEquals(Sunset.level(now(), WindDown.endsAt(app) - 30 * MINUTE, WindDown.endsAt(app), NightLightView.NIGHT_MAX),
        back.level(), .005f);
  }

  // ---- restarts

  private void savedWindDown(long start, long end, float from, int volume) {
    app.getSharedPreferences(WindDown.PREFS, 0).edit().putLong("start", start).putLong("end", end)
        .putFloat("from", from).putInt("volume", volume).commit();
  }

  @Test
  public void aRestartInTheMiddlePicksItUpWhereItWas() throws Exception {
    Recorder lamps = lamps();
    long now = now(), start = now - 22 * MINUTE, end = now + 8 * MINUTE;
    savedWindDown(start, end, 1f, 12);
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0); // left low by the board that stopped
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false));
    MainActivity main = controller.get();
    idle(1100);
    NightLightView light = lightIn(main);
    assertNotNull("the wind-down light opens by itself", light);
    assertEquals(WindDown.WORD, light.on());
    assertEquals(Sunset.level(now(), start, end, 1f), light.level(), .005f);
    assertEquals("the sleep timer runs to the saved end", end, SleepTimer.endsAt(), 5000);
    assertEquals("the fade goes on from the saved volume",
        SleepFade.volumeAt(12, end, now(), Sunset.fadeMs(end - start)), volume(), 1);
    assertFalse(lamps.winds.isEmpty());
    idle(8 * MINUTE + 2000);
    assertNull(lightIn(main));
    assertTrue(host(main).overlay() instanceof BedsideView);
    assertEquals(12, volume());
    assertEquals("windDown 1.000", lamps.last());
  }

  @Test
  public void aRestartAfterTheEndGoesStraightToTheNightClock() throws Exception {
    Recorder lamps = lamps();
    long now = now();
    savedWindDown(now - 40 * MINUTE, now - 10 * MINUTE, .3f, 12);
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false));
    MainActivity main = controller.get();
    idle(1100);
    assertNull(lightIn(main));
    assertFalse(WindDown.running(app));
    assertEquals("the volume is put back", 12, volume());
    assertEquals("the night after it, until morning",
        Sunset.morningAfter(now - 10 * MINUTE, 6 * 60, java.util.TimeZone.getTimeZone("America/New_York")) > now,
        host(main).overlay() instanceof BedsideView);
    assertTrue("nothing is sent to the lamps that late: " + lamps.calls, lamps.calls.isEmpty());
  }

  // ---- an alarm inside a wind-down

  @Test
  public void anAlarmInsideAWindDownStillRingsAndAStopByHandEndsIt() throws Exception {
    Recorder lamps = lamps();
    ActivityController<MainActivity> controller = board(new JSONObject().put("dim", false));
    MainActivity main = controller.get();
    NightLightView light = openLight(main);
    tap(light, light.word(WindDown.WORD));
    idle(5 * MINUTE);

    long trigger = 0;
    ActivityController<RingActivity> ring = null;
    for (long ahead : new long[] {400, 1500, 5000}) {
      trigger = System.currentTimeMillis() + ahead;
      ring = Robolectric.buildActivity(RingActivity.class,
          new Intent(app, RingActivity.class).putExtra("mode", "alarm").putExtra("trigger", trigger));
      open.add(ring);
      ring.get().setTheme(android.R.style.Theme_Material_NoActionBar);
      ring.setup();
      if (ring.get().state() == RingActivity.DAWN) break;
      ring.pause().stop().destroy();
    }
    controller.pause(); // the alarm's screen takes the front
    assertNull("the light makes way", lightIn(main));
    assertEquals("without handing the lamps back", 0, lamps.restores());
    assertTrue("the wind-down runs on underneath", WindDown.running(app));
    int told = lamps.winds.size();

    Thread.sleep(Math.max(0, trigger - System.currentTimeMillis()) + 5);
    idle(260);
    assertTrue("the alarm rings at its time", ring.get().ringing());
    assertTrue("with its sound", RingActivity.live);
    idle(MINUTE);
    assertEquals("the alarm owns the lamps while it shows", told, lamps.winds.size());

    ring.get().dismiss(); // a stop by hand after the sound
    controller.newIntent(new Intent(app, MainActivity.class).putExtra("page", ScreenHost.SUBWAY).putExtra("wake", true));
    RingActivity.showing = false;
    controller.resume();
    idle(20_000);
    assertFalse("the wind-down is over", WindDown.running(app));
    assertFalse(WindDown.night(app));
    assertNull("Subway in front, not the light", lightIn(main));
    assertEquals(ScreenHost.SUBWAY, host(main).current());
    assertNull(host(main).overlay());
    assertEquals("bright", 1f, window(main), .001f);
    assertEquals("the volume put back", 12, volume());
    assertEquals("the lamps stay as the sunrise left them", 0, lamps.restores());
  }
}
