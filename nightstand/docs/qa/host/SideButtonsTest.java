package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.nio.ShortBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/**
 * Side buttons: holding a volume button snoozes a ringing alarm, or starts the last sleep sound
 * from the night clock. A press is always left to Android, so the volume changes as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
public class SideButtonsTest {
  private Application app;
  private final List<ActivityController<?>> open = new ArrayList<>();

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    SoundPlayer.opener = (context, file) -> new SleepSounds.Feed() { // a quiet canned recording
      @Override public int rate() {
        return 22050;
      }

      @Override public int frames() {
        return 22050 * 60;
      }

      @Override public ShortBuffer more() {
        try {
          Thread.sleep(5);
        } catch (InterruptedException stopped) {
          return null;
        }
        return ShortBuffer.wrap(new short[2205]);
      }

      @Override public void close() {}
    };
  }

  @After
  public void finish() {
    for (ActivityController<?> c : open) c.pause().stop().destroy();
    SleepSounds.stop();
    SoundPlayer.opener = SoundFile::open;
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
  }

  private static void idle(long ms) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  /** What onKeyDown answered for each event of a press held for heldMs: a first press, then repeats every 50 ms after 500. */
  private static List<Boolean> hold(android.app.Activity a, int code, long heldMs) {
    List<Boolean> eaten = new ArrayList<>();
    long down = SystemClock.uptimeMillis();
    eaten.add(a.onKeyDown(code, new KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0)));
    int repeat = 1;
    for (long t = 500; t <= heldMs; t += 50, repeat++)
      eaten.add(a.onKeyDown(code, new KeyEvent(down, down + t, KeyEvent.ACTION_DOWN, code, repeat)));
    a.onKeyUp(code, new KeyEvent(down, down + heldMs, KeyEvent.ACTION_UP, code, 0));
    idle(heldMs + 10); // the clock moves on, so the next press is a new one
    return eaten;
  }

  private static boolean any(List<Boolean> eaten) {
    return eaten.contains(true);
  }

  private RingActivity ring(String mode, long trigger) {
    Intent i = new Intent(app, RingActivity.class).putExtra("mode", mode).putExtra("trigger", trigger);
    ActivityController<RingActivity> c = Robolectric.buildActivity(RingActivity.class, i);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    open.add(c);
    return c.setup().get();
  }

  private MainActivity board(JSONObject settings) throws Exception {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity main = c.get();
    main.getSharedPreferences(BoardSettings.PREFS, 0).edit()
        .putString(BoardSettings.KEY, settings.put("welcomeDone", true).toString()).commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    open.add(c);
    c.setup();
    return main;
  }

  private static ScreenHost host(MainActivity main) {
    return HostUiTest.first(main.findViewById(android.R.id.content), ScreenHost.class);
  }

  private static JSONObject alwaysNight() throws Exception {
    return new JSONObject().put("nightStart", 0).put("nightEnd", 1440).put("weekendNight", false);
  }

  // ---- a ringing alarm

  @Test
  public void holdingVolumeDownSnoozesARingingAlarm() {
    RingActivity r = ring("alarm", System.currentTimeMillis() - 1000);
    assertTrue(r.ringing());
    List<Boolean> eaten = hold(r, KeyEvent.KEYCODE_VOLUME_DOWN, 1500);
    assertFalse("the press itself is left to Android: the volume changes", eaten.get(0));
    assertTrue("held, the repeats are eaten so the volume does not run down", eaten.subList(1, eaten.size()).stream().allMatch(b -> b));
    assertEquals(RingActivity.SNOOZED, r.state());
  }

  @Test
  public void aNaturalOneSecondHoldSnoozes() {
    // On the Echo a 1.09 s hold missed a 1 s line (the press reaches the board ~150 ms late); owner chose 0.8 s.
    assertEquals(800, SideButtons.HOLD_MS);
    RingActivity r = ring("alarm", System.currentTimeMillis() - 1000);
    hold(r, KeyEvent.KEYCODE_VOLUME_DOWN, 900);
    assertEquals(RingActivity.SNOOZED, r.state());
  }

  @Test
  public void holdingVolumeUpSnoozesToo() {
    RingActivity r = ring("alarm", System.currentTimeMillis() - 1000);
    hold(r, KeyEvent.KEYCODE_VOLUME_UP, SideButtons.HOLD_MS);
    assertEquals(RingActivity.SNOOZED, r.state());
  }

  @Test
  public void aPressOrAShortHoldLeavesTheAlarmRinging() {
    RingActivity r = ring("alarm", System.currentTimeMillis() - 1000);
    assertEquals(List.of(false), hold(r, KeyEvent.KEYCODE_VOLUME_DOWN, 0));
    assertTrue(r.ringing());
    hold(r, KeyEvent.KEYCODE_VOLUME_DOWN, SideButtons.HOLD_MS - 100);
    assertTrue("a shorter press is not a hold", r.ringing());
  }

  @Test
  public void otherKeysAreNotTouched() {
    RingActivity r = ring("alarm", System.currentTimeMillis() - 1000);
    assertFalse(any(hold(r, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1500)));
    assertTrue(r.ringing());
  }

  @Test
  public void beforeTheSoundAndForATimerTheButtonsOnlyChangeTheVolume() {
    RingActivity dawn = ring("alarm", System.currentTimeMillis() + 10 * 60_000L);
    assertEquals(RingActivity.DAWN, dawn.state());
    assertFalse(any(hold(dawn, KeyEvent.KEYCODE_VOLUME_DOWN, 1500)));
    assertEquals("a hold does not skip the alarm", RingActivity.DAWN, dawn.state());

    RingActivity timer = ring("timer", System.currentTimeMillis());
    assertTrue(timer.ringing());
    assertFalse(any(hold(timer, KeyEvent.KEYCODE_VOLUME_DOWN, 1500)));
    assertTrue("a timer has no snooze", timer.ringing());
  }

  @Test
  public void theSnoozedScreenLeavesTheNextPressAlone() {
    RingActivity r = ring("alarm", System.currentTimeMillis() - 1000);
    hold(r, KeyEvent.KEYCODE_VOLUME_DOWN, 1500);
    assertEquals(RingActivity.SNOOZED, r.state());
    assertFalse(any(hold(r, KeyEvent.KEYCODE_VOLUME_DOWN, 1500)));
  }

  // ---- the night clock

  @Test
  public void holdingOnTheNightClockStartsRainTheFirstTimeAndAgainStopsIt() throws Exception {
    MainActivity main = board(alwaysNight());
    Echo.until(() -> host(main).overlay() instanceof BedsideView);
    List<Boolean> eaten = hold(main, KeyEvent.KEYCODE_VOLUME_DOWN, 1500);
    assertFalse("the press is left to Android", eaten.get(0));
    assertTrue(eaten.get(eaten.size() - 1));
    assertTrue(SleepSounds.playing());
    assertEquals(SleepSounds.RAIN, SleepSounds.sound());

    hold(main, KeyEvent.KEYCODE_VOLUME_UP, 1500);
    assertFalse("a second hold stops it", SleepSounds.playing());
  }

  @Test
  public void theNightClockStartsTheSoundLastChosen() throws Exception {
    MainActivity main = board(alwaysNight());
    Echo.until(() -> host(main).overlay() instanceof BedsideView);
    SleepSounds.start(app, SleepSounds.OCEAN); // chosen on the Music page earlier
    SleepSounds.stop();
    hold(main, KeyEvent.KEYCODE_VOLUME_UP, 1500);
    assertEquals(SleepSounds.OCEAN, SleepSounds.sound());
  }

  @Test
  public void byDayAndOverTheLightScreenTheButtonsOnlyChangeTheVolume() throws Exception {
    MainActivity day = board(new JSONObject().put("dim", false));
    idle(100);
    assertNull(host(day).overlay());
    assertFalse(any(hold(day, KeyEvent.KEYCODE_VOLUME_DOWN, 1500)));
    assertFalse(SleepSounds.playing());
    open.remove(open.size() - 1).pause().stop().destroy();

    MainActivity night = board(alwaysNight());
    Echo.until(() -> host(night).overlay() instanceof BedsideView);
    night.openNightLight();
    assertFalse(any(hold(night, KeyEvent.KEYCODE_VOLUME_DOWN, 1500)));
    assertFalse(SleepSounds.playing());
  }
}
