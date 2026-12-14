package nyc.subway.board;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.media.AudioManager;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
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
 * A PATH trip end to end against the service's reply shape (P14): the board asks PATH, not the subway; shows the
 * leave time with PATH's label and the train's own colours; says when the train reaches the stop where you get off;
 * keeps the leave time under a PATH alert; marks timetable times and never chimes on them; draws PATH on the map.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PathTripTest {
  /** Monday 8:00 am in New York. */
  private static final long MORNING = Instant.parse("2026-12-14T13:00:00Z").getEpochSecond();

  private final AtomicLong seconds = new AtomicLong();
  private final AtomicBoolean scheduled = new AtomicBoolean();
  private ActivityController<MainActivity> controller;
  private View root;

  @After public void stop() {
    if (controller != null) controller.pause().stop().destroy();
    LocalBoard.responder = null;
    LocalBoard.lastTerminal = null;
  }

  @Test public void aPathTripShowsItsLeaveTimeColoursArrivalAndAlert() throws Exception {
    open(true);
    Echo.until(() -> says("Leave in 5 min"));
    assertEquals("PATH is asked, never the subway", "26732/PATH/N", LocalBoard.lastTrip);
    assertEquals("the trip's terminal narrows the service's answer", "26724", LocalBoard.lastTerminal);
    assertTrue(says("Newport, PATH New York"));
    assertTrue("the train to World Trade Center is not this trip's", says("33 St via Hoboken"));
    assertTrue("when the chosen train reaches the get-off stop", says("Arrives 23 St about 8:28"));
    assertTrue("the alert shows and the leave time stays", says("Service notice: 05:16 AM: Delays on the 33rd Street line"));
    assertTrue("PATH is on the map", says("Selected: Newport. Next: Hoboken"));

    BoardView board = HostUiTest.first(root, BoardView.class);
    Echo.layout(board);
    Echo.until(board::isMapCompositionReady);
    Bitmap picture = Echo.save(board, "trips-path-board");
    // The chosen train's chip: a via-Hoboken train is drawn in both its colours, the blue half first.
    Echo.near(0xff4d92fb, picture.getPixel(115, 531), 12);
    Echo.near(0xffff9900, picture.getPixel(123, 531), 12);
    Echo.save(HostUiTest.first(root, HomeView.class), "trips-path-home");

    HostUiTest.named(root, "Show full scheduled route. " + mapDescription(board)).performClick();
    Echo.until(board::isMapCompositionReady);
    Echo.save(board, "trips-path-full-route");
  }

  @Test public void timetableTimesAreMarkedAndNeverChime() throws Exception {
    scheduled.set(true);
    open(true);
    Echo.until(() -> says("Leave in 5 min"));
    assertTrue(says("Timetable times"));
    for (int i = 0; i < 260; i++) step();
    Echo.until(() -> says("Leave now"));
    assertEquals("a timetable time knows nothing of delays, so it never says go", 0,
        ShadowToneGenerator.getPlayedTones().size());
    BoardView board = HostUiTest.first(root, BoardView.class);
    Echo.layout(board);
    Echo.until(board::isMapCompositionReady);
    Echo.save(board, "trips-path-timetable");
  }

  @Test public void liveTrainsStillChime() throws Exception {
    open(true);
    Echo.until(() -> says("Leave in 5 min"));
    for (int i = 0; i < 200; i++) step();
    Echo.until(() -> ShadowToneGenerator.getPlayedTones().size() >= 1);
  }

  @Test public void withoutAGetOffStopThereIsNoArrivalLine() throws Exception {
    open(false);
    Echo.until(() -> says("Leave in 5 min"));
    assertFalse(says("Arrives"));
  }

  @Test public void settingsFindsPathAndOffersItsTerminalsAndStops() throws Exception {
    open(false);
    HostUiTest.named(root, "Settings").performClick();
    SettingsScreen s = HostUiTest.first(root.getRootView(), SettingsScreen.class);
    HostUiTest.measure(s);
    HostUiTest.named(s, "Station").performClick();
    HostUiTest.first(s, EditText.class).setText("Grove");
    View grove = HostUiTest.tree(s).stream().filter(v -> v instanceof SettingsRow && v.isClickable()
        && v.getStateDescription() != null && v.getStateDescription().toString().startsWith("PATH")).findFirst()
        .orElseThrow(() -> new AssertionError("PATH's Grove St is not in the station search"));
    assertEquals("Grove St", grove.getContentDescription().toString());
    grove.performClick();
    HostUiTest.measure(s);
    assertTrue(describes(s, "New York"));
    assertTrue(describes(s, "New Jersey"));
    HostUiTest.named(s, "New York").performClick();
    HostUiTest.named(s, "Destination").performClick();
    HostUiTest.named(s, "33 St");
    HostUiTest.named(s, "World Trade Center");
    HostUiTest.named(s, "33 St").performClick();
    HostUiTest.named(s, "Get off at").performClick();
    for (String stop : new String[] {"Newport", "Hoboken", "Christopher St", "9 St", "14 St", "23 St", "33 St"})
      HostUiTest.named(s, stop);
    HostUiTest.named(s, "23 St").performClick();
    HostUiTest.measure(s);
    HostUiTest.save(s, "trips-settings-path");
    HostUiTest.named(s, "Save trip").performClick();
    JSONObject saved = BoardSettings.read(root.getContext());
    assertEquals("26728", saved.optString("station"));
    assertEquals("PATH", saved.optString("route"));
    assertEquals("26724", saved.optString("destinationId"));
    assertEquals("26723", saved.optString("getOff"));
  }

  /** The board on a PATH trip from Newport toward New York, to 33 St, a 5-minute walk, chime on all day. */
  private void open(boolean getOff) throws Exception {
    Echo.useBundledFont();
    LocalBoard.responder = (station, route, direction) -> reply();
    controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity app = controller.get();
    JSONObject trip = new JSONObject().put("welcomeDone", true).put("dim", false).put("chime", true)
        .put("days", 127).put("start", 0).put("end", 1439)
        .put("station", "26732").put("route", "PATH").put("routes", new JSONArray().put("PATH"))
        .put("direction", "N").put("tripDirection", "N").put("directionsByRoute", new JSONObject().put("PATH", "N"))
        .put("destination", "33 St").put("destinationId", "26724").put("walk", 5);
    if (getOff) trip.put("getOff", "26723");
    app.getSharedPreferences("subway-board", 0).edit().clear().putString("settings", trip.toString()).commit();
    app.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    AudioManager audio = (AudioManager) app.getSystemService(MainActivity.AUDIO_SERVICE);
    audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
    audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 5, 0);
    root = app.findViewById(android.R.id.content);
  }

  /** What P14's service answers for Newport toward New York, every terminal; trains at a fixed clock time. */
  private JSONObject reply() throws Exception {
    long now = MORNING + seconds.get();
    boolean timetable = scheduled.get();
    JSONArray arrivals = new JSONArray()
        // Too close to reach on a 5-minute walk.
        .put(train(timetable ? "" : "P1", 150, "33 St", "26724", new JSONArray().put("FF9900"),
            new String[] {"26726N", "26725N", "26722N", "26723N", "26724N"}, new int[] {630, 720, 810, 900, 1050}))
        // Not this trip's terminal.
        .put(train(timetable ? "" : "P2", 400, "World Trade Center", "26734", new JSONArray().put("65C100"),
            new String[] {"26727N", "26734N"}, new int[] {580, 820}))
        // The one to take: leave in 5 minutes; reaches 23 St at 8:28.
        .put(train(timetable ? "" : "P3", 600, "33 St via Hoboken", "26724",
            new JSONArray().put("4D92FB").put("FF9900"),
            new String[] {"26730N", "26726N", "26725N", "26722N", "26723N", "26724N"},
            new int[] {840, 1380, 1470, 1560, 1680, 1830}))
        .put(train(timetable ? "" : "P4", 1080, "33 St", "26724", new JSONArray().put("FF9900"),
            new String[] {"26726N", "26725N", "26722N", "26723N", "26724N"}, new int[] {1560, 1650, 1740, 1830, 1980}));
    if (!timetable)
      for (int i = 0; i < arrivals.length(); i++) arrivals.getJSONObject(i).put("validUntil", now + 240);
    return new JSONObject().put("status", "ok").put("serverTime", now).put("feedTime", now).put("noticesReady", true)
        .put("scheduled", timetable).put("weather", JSONObject.NULL)
        .put("alert", "05:16 AM: Delays on the 33rd Street line.").put("arrivals", arrivals);
  }

  private static JSONObject train(String id, int in, String destination, String terminal, JSONArray colors,
      String[] stops, int[] at) throws Exception {
    JSONArray times = new JSONArray();
    for (int t : at) times.put(MORNING + t);
    return new JSONObject().put("id", id).put("time", MORNING + in).put("destination", destination)
        .put("terminalId", terminal).put("terminalName", destination.replace(" via Hoboken", ""))
        .put("colors", colors).put("onward", stops[0]).put("onwardStops", new JSONArray(stops))
        .put("onwardTimes", times);
  }

  private static String mapDescription(BoardView board) {
    for (View v : HostUiTest.tree(board)) {
      CharSequence d = v.getContentDescription();
      if (d != null && d.toString().startsWith("Show full scheduled route. "))
        return d.toString().substring("Show full scheduled route. ".length());
    }
    throw new AssertionError("no map control");
  }

  private void step() throws Exception {
    seconds.incrementAndGet();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    Thread.sleep(5);
  }

  private boolean says(String text) {
    return describes(root, text);
  }

  private static boolean describes(View root, String text) {
    for (View v : HostUiTest.tree(root))
      if (v.getContentDescription() != null && v.getContentDescription().toString().contains(text)) return true;
    return false;
  }
}
