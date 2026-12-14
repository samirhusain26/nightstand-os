package nyc.subway.board;

import static org.junit.Assert.*;

import android.media.AudioManager;
import android.os.Looper;
import android.view.View;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToneGenerator;

/**
 * The service-notices gate. A short wait says "Checking service" and asks again within seconds; a
 * check that stays missing ends in train times only, with no leave time and no chime.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NoticesGateTest {
  private static final long MORNING = Instant.parse("2026-11-24T13:00:00Z").getEpochSecond();

  /** The stand-in service's clock, moved in step with the board's. */
  private final AtomicLong seconds = new AtomicLong();
  private final AtomicBoolean noticesReady = new AtomicBoolean(), trains = new AtomicBoolean(true);
  private final AtomicInteger requests = new AtomicInteger();
  private ActivityController<MainActivity> controller;
  private View root;

  @After public void stop() {
    if (controller != null) controller.pause().stop().destroy();
    LocalBoard.responder = null;
  }

  @Test public void noticesMissingForAMinuteEndInTrainTimesOnly() throws Exception {
    open();
    Echo.until(() -> says("Checking service"));
    advance(30);
    int firstHalfMinute = requests.get();
    advance(30);

    assertTrue(says("Train times only"));
    assertFalse(says("Checking service"));
    assertFalse(says("Leave in"));
    assertFalse(says("Leave now"));
    assertFalse("the words already say it for the whole trip", says("service unconfirmed"));
    assertTrue("the Subway page lists the trains", says("Platform arrivals: 4 min · 1 · South Ferry"));
    assertTrue("Home's train tile shows the next train",
        says("Train times only, Next train in 4 min · 1 · South Ferry"));
    assertEquals("the 2-minute chime fell inside the outage and stays silent", 0,
        ShadowToneGenerator.getPlayedTones().size());
    assertTrue("back to the usual pace once the board stops waiting: " + (requests.get() - firstHalfMinute),
        requests.get() - firstHalfMinute <= 3);
    BoardView board = HostUiTest.first(root, BoardView.class);
    Echo.layout(board);
    Echo.until(board::isMapCompositionReady);
    Echo.save(board, "board-train-times-only");
    Echo.save(HostUiTest.first(root, HomeView.class), "home-train-times-only");

    noticesReady.set(true);
    advance(16);
    Echo.until(() -> says("Leave in 1 min"));
    assertFalse(says("Train times only"));
    assertEquals("the missed 2-minute chime is not played late", 0, ShadowToneGenerator.getPlayedTones().size());
    advance(50);
    Echo.until(() -> ShadowToneGenerator.getPlayedTones().size() == 1);
    assertEquals("the 30-second chime sounds once the check is back", 1,
        ShadowToneGenerator.getPlayedTones().size());
  }

  @Test public void asksAgainWithinSecondsWhenNoticesAreNotReady() throws Exception {
    open();
    Echo.until(() -> says("Checking service"));
    assertTrue("train times show while it checks", says("Platform arrivals: 5 min · 1 · South Ferry"));
    assertFalse(says("Leave in"));
    BoardView board = HostUiTest.first(root, BoardView.class);
    Echo.layout(board);
    Echo.until(board::isMapCompositionReady);
    Echo.save(board, "board-checking-service");

    noticesReady.set(true);
    advance(5);
    Echo.until(() -> says("Leave in 2 min"));
    assertFalse(says("Checking service"));
    assertEquals("one early question, then the answer", 2, requests.get());
    advance(10);
    assertEquals("the usual 15-second pace afterwards", 2, requests.get());
  }

  @Test public void aLongVisitToSettingsChecksAfreshInsteadOfGivingUp() throws Exception {
    open();
    Echo.until(() -> says("Checking service"));
    HostUiTest.named(root, "Settings").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(6));
    HostUiTest.named(root, "Done").performClick();

    Echo.until(() -> says("Checking service"));
    assertFalse(says("Train times only"));
    noticesReady.set(true);
    advance(5);
    Echo.until(() -> says("Leave in 2 min"));
  }

  @Test public void noTrainsAndNoNoticesNeverSaysTrainTimesOnly() throws Exception {
    trains.set(false);
    open();
    Echo.until(() -> says("Checking service"));
    advance(35);
    assertTrue(says("No upcoming trains"));
    assertFalse(says("Train times only"));
    assertFalse(says("Checking service"));
  }

  /** Starts the board on its default trip (125 St, downtown 1, a 10-minute walk) with the chime on all day. */
  private void open() throws Exception {
    Echo.useBundledFont();
    LocalBoard.responder = (station, route, direction) -> {
      requests.incrementAndGet();
      long now = MORNING + seconds.get();
      JSONArray arrivals = new JSONArray();
      // The first train cannot be reached on foot; the second means "leave in 2 min" at the start.
      if (trains.get())
        for (int away : new int[] {270, 750, 1290})
          arrivals.put(new JSONObject().put("id", "trip-" + away).put("time", MORNING + away)
              .put("destination", "South Ferry"));
      return new JSONObject().put("status", "ok").put("serverTime", now).put("feedTime", now)
          .put("noticesReady", noticesReady.get()).put("arrivals", arrivals);
    };
    controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity app = controller.get();
    app.getSharedPreferences("subway-board", 0).edit().clear().putString("settings", new JSONObject()
        .put("welcomeDone", true).put("dim", false).put("chime", true)
        .put("days", 127).put("start", 0).put("end", 1439).toString()).commit();
    app.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    AudioManager audio = (AudioManager) app.getSystemService(MainActivity.AUDIO_SERVICE);
    audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
    audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 5, 0);
    root = app.findViewById(android.R.id.content);
  }

  /** Moves the board's clock and the service's forward together, a second at a time, so each poll can land. */
  private void advance(int secs) throws Exception {
    for (int i = 0; i < secs; i++) {
      seconds.incrementAndGet();
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
      Thread.sleep(30);
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }

  private boolean says(String text) {
    for (View v : HostUiTest.tree(root))
      if (v.getContentDescription() != null && v.getContentDescription().toString().contains(text)) return true;
    return false;
  }
}
