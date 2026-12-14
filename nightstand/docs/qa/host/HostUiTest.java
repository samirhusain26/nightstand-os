package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = "w640dp-h360dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HostUiTest {
  private Activity activity;
  private static final int W = 1280, H = 720;

  @Before
  public void start() {
    var c = Robolectric.buildActivity(Activity.class);
    activity = c.get();
    activity.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.setup();
  }

  static List<View> tree(View root) {
    List<View> all = new ArrayList<>();
    all.add(root);
    if (root instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) root;
      for (int i = 0; i < group.getChildCount(); i++) all.addAll(tree(group.getChildAt(i)));
    }
    return all;
  }

  static View named(View v, String s) {
    for (View item : tree(v))
      if (s.contentEquals(item.getContentDescription() == null ? "" : item.getContentDescription())
          || (item instanceof TextView && s.contentEquals(((TextView) item).getText())))
        return item;
    throw new AssertionError("Missing control " + s);
  }

  static <T> T first(View root, Class<T> type) {
    for (View v : tree(root)) if (type.isInstance(v)) return type.cast(v);
    throw new AssertionError(type);
  }

  void show(View v) {
    measure(v);
  }

  static void measure(View v) {
    v.measure(
        View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
    v.layout(0, 0, W, H);
  }

  static void save(View view, String file) throws Exception {
    measure(view);
    Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    view.draw(new Canvas(b));
    assertNotEquals("empty screen", 0, b.getPixel(300, 300));
    try (OutputStream s =
        Files.newOutputStream(Paths.get(System.getProperty("outDir"), file + ".png"))) {
      assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, s));
    }
    b.recycle();
  }

  private static InputStream asset(String name) throws IOException {
    return Files.newInputStream(Paths.get(System.getProperty("assetDir"), name));
  }

  @Test
  public void board() throws Exception {
    final int[] clicks = {0};
    BoardView b = new BoardView(activity, () -> clicks[0]++, HostUiTest::asset);
    show(b);
    long now = 1795500000L;
    List<Decision.Train> t =
        Arrays.asList(
            new Decision.Train("a", now + 240, "South Ferry"),
            new Decision.Train("b", now + 780, "South Ferry"),
            new Decision.Train("c", now + 1260, "South Ferry"));
    Decision d = Decision.evaluate(now, now, "ok", t, 10, 0);
    assertEquals("Leave in 3 min", d.headline);
    b.update("116", "125 St", "1", "S", "Downtown", d.headline, d.detail, d.next, "rain", "Rain possible", "", true, d, now);
    assertTrue(b.getChildAt(0).getContentDescription().toString().contains("Train in 13 min · South Ferry"));
    String map = b.getChildAt(1).getContentDescription().toString();
    assertTrue(map, map.contains("Previous: 137 St-City College"));
    assertTrue(map, map.contains("Next: 116 St-Columbia University"));
    save(b, "board-rain");
    assertTrue(b.getChildAt(1).performClick());
    assertTrue(b.getChildAt(1).getContentDescription().toString().startsWith("Show nearby stops"));
    save(b, "board-full-route");
    assertTrue(b.getChildAt(1).performClick());
    d = Decision.evaluate(now + 180, now + 180, "ok", t, 10, 0);
    assertEquals("Leave now", d.headline);
    b.update("116", "125 St", "1", "S", "Downtown", d.headline, d.detail, d.next, "sun", "Sunny", "", true, d, now + 180);
    save(b, "board-leave-now");
    d = Decision.evaluate(now, now - 61, "ok", t, 10, 0);
    assertNull(d.targetId);
    b.update(
        "116", "125 St", "1", "S", "Downtown", d.headline, "Last train update 8:09 AM", d.next, "", "", "", true, null, now);
    save(b, "board-delayed");

    List<Decision.Train> branches = Arrays.asList(
        new Decision.Train("d", now + 300, "Kings Hwy"),
        new Decision.Train("e", now + 780, "Coney Island-Stillwell Av"),
        new Decision.Train("f", now + 1020, "Kings Hwy"));
    d = Decision.evaluate(now, now, "ok", branches, 10, 0);
    b.update("A41", "Jay St-MetroTech", "FX", "S", "Outbound", d.headline, d.detail, d.next, "night", "Clear night", "", true, d, now);
    String spoken = b.getChildAt(0).getContentDescription().toString();
    assertTrue(spoken.contains("F express Outbound"));
    assertTrue(spoken.contains("Train in 13 min · Coney Island-Stillwell Av"));
    save(b, "board-express");

    assertTrue(spoken.contains("Following train in 17 min, Kings Hwy"));
    d = Decision.evaluate(now, now, "ok", Arrays.asList(
        new Decision.Train("a", now + 600, "Kings Hwy"),
        new Decision.Train("b", now + 600, "Coney Island-Stillwell Av")), 10, 0);
    b.update("A41", "Jay St-MetroTech", "FX", "S", "Outbound", d.headline, d.detail, d.next,
        "", "", "", true, d, now);
    assertTrue(b.getChildAt(0).getContentDescription().toString()
        .contains("Following train in 10 min, Coney Island-Stillwell Av"));
    save(b, "board-equal-eta");

    String[][] layouts = {
      {"A27", "42 St-Port Authority Bus Terminal", "A", "Downtown & Brooklyn"},
      {"902", "Times Sq-42 St", "GS", "Grand Central"},
      {"S01", "Franklin Av", "FS", "Prospect Park"},
      {"H04", "Broad Channel", "H", "Rockaway Park"},
      {"S09", "Tottenville", "SI", "St George"}
    };
    d = Decision.evaluate(now, now, "ok", Collections.singletonList(
        new Decision.Train("long-eta", now + 6600, "Far Rockaway-Mott Av")), 10, 1);
    for (String[] selection : layouts) {
      b.update(selection[0], selection[1], selection[2], selection[0].equals("S09") || selection[0].equals("902") ? "N" : "S", selection[3], d.headline,
          d.detail, d.next, "", "", "", true, d, now);
      assertFalse(b.getChildAt(0).getContentDescription().toString().contains("Or leave"));
      save(b, "symbolic-" + selection[2]);
    }
    b.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
    b.layout(0, 0, 640, 480);
    Bitmap narrow = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
    b.draw(new Canvas(narrow));
    assertNotEquals(0, narrow.getPixel(300, 240));
    narrow.recycle();
    show(b);

    Bitmap badge = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888);
    Canvas badgeCanvas = new Canvas(badge);
    BoardView.drawRouteBullet(badgeCanvas, "FX", 30, 30, 25);
    assertEquals("express diamond excludes corner", 0, badge.getPixel(14, 14));
    assertEquals("F uses the orange trunk color", 0xffeb6800, badge.getPixel(30, 12));
    BoardView.drawRouteBullet(badgeCanvas, "F", 30, 30, 25);
    assertEquals("local circle includes corner", 0xffeb6800, badge.getPixel(14, 14));
    badge.recycle();
    View settings = named(b, "Settings");
    assertTrue(settings.getWidth() >= 96);
    assertTrue(settings.performClick());
    assertEquals(1, clicks[0]);
  }

  @Test
  public void mapFillsTheCommuteCard() {
    BoardView board = new BoardView(activity, () -> {}, HostUiTest::asset);
    measure(board);
    board.update("116", "125 St", "1", "S", "Downtown", "Finding trains", "", "", "", "", "",
        true, null, 0);
    Bitmap bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    board.draw(new Canvas(bitmap));
    float s = H / 800f;
    // One map card: the text column fades to dark navy, the cream map shows to its right.
    assertTrue("text column is dark", Echo.luma(bitmap.getPixel(Math.round(300 * s), Math.round(400 * s))) < .3f);
    View map = board.getChildAt(1);
    assertTrue("map target right of the text column", map.getLeft() > W / 3 && map.getRight() >= W - 80 * s);
    assertTrue("cream map tiles", Echo.luma(bitmap.getPixel(map.getRight() - Math.round(260 * s), map.getBottom() - 60)) > .6f);
    bitmap.recycle();
  }

  @Test
  public void choosesExpressAndBranchStopsFromArrival() {
    BoardView board = new BoardView(activity, () -> {}, HostUiTest::asset);
    long now = 12345678;
    for (String[] trip : new String[][] {
        {"712", "7", "7X", "707N", "Flushing-Main St", "Junction Blvd"},
        {"S22", "SI", "SI", "S31N", "St George", "St George"},
        {"S22", "SI", "SI", "S23N", "St George", "Grant City"}}) {
      Decision.Train train = new Decision.Train("target", now+800, trip[4], trip[2], trip[3]);
      Decision d = Decision.evaluate(now, now, "ok", Collections.singletonList(train), 10, 0);
      board.update(trip[0], "Selected station", trip[1], "N", "Northbound", d.headline,
          d.detail, d.next, "", "", "", true, d, now);
      assertTrue(board.getChildAt(1).getContentDescription().toString().contains("Next: " + trip[5] + "."));
    }
  }

  @Test
  public void catalogBoardSelections() throws Exception {
    BoardView board = new BoardView(activity, () -> {}, HostUiTest::asset);
    show(board);
    JSONArray stations = catalog();
    long now = 1795500000L;
    for (int i = 0; i < stations.length(); i++) {
      JSONObject station = stations.getJSONObject(i);
      JSONObject labels = station.getJSONObject("directions");
      JSONObject routes = station.getJSONObject("routeDirections");
      String id = station.getString("id"), name = station.getString("name");
      for (Iterator<String> keys = routes.keys(); keys.hasNext();) {
        String route = keys.next();
        JSONArray directions = routes.getJSONArray(route);
        for (int j = 0; j < directions.length(); j++) {
          String label = labels.getString(directions.getString(j));
          for (int count : new int[] {0, 1, 2, 5}) {
            List<Decision.Train> predictions = new ArrayList<>();
            for (int k = 0; k < count; k++)
              predictions.add(new Decision.Train("train-" + k, now + 780 + 240L * k, "Terminal " + k));
            Decision d = Decision.evaluate(now, now, "ok", predictions, 10, 1);
            board.update(id, name, route, directions.getString(j), label, d.headline, d.detail, d.next, "", "", "", true, d, now);
            String spoken = board.getChildAt(0).getContentDescription().toString();
            assertTrue(id + "/" + route + "/" + label, spoken.contains("Scheduled stops.")
                || spoken.contains("Representative scheduled route."));
            assertTrue(spoken.startsWith(name + ", " + BoardView.displayRoute(route)
                + (BoardView.isExpress(route) ? " express" : "") + " " + label));
            assertEquals(count > 0, spoken.contains("Train in 13 min · Terminal 0"));
            assertEquals(count > 1, spoken.contains("Following train in 17 min, Terminal 1"));
          }
        }
      }
    }
  }

  JSONObject prefs() throws Exception {
    return new JSONObject()
        .put("station", "116")
        .put("route", "1")
        .put("direction", "S")
        .put("walk", 10)
        .put("buffer", 0)
        .put("chime", false)
        .put("chimeRepeat", false)
        .put("days", 31)
        .put("start", 420)
        .put("end", 540)
        .put("dim", true)
        .put("reduceMotion", false);
  }

  JSONArray catalog() throws Exception {
    return new JSONObject(Files.readString(Paths.get(System.getProperty("catalogFile"))))
        .getJSONArray("stations");
  }

  final JSONObject[] saved = {null};
  boolean canceled;
  boolean updateDownloadRequested;
  boolean updateInstallRequested;
  SettingsScreen.Listener listener =
      new SettingsScreen.Listener() {
        public void testChime() {}

        public void save(JSONObject c) {
          saved[0] = c;
        }

        public void cancel() {
          canceled = true;
        }

        public void loadStations() {}

        public void downloadUpdate() { updateDownloadRequested = true; }

        public void installUpdate() { updateInstallRequested = true; }

        public void addPhotos() {}

        public void showWelcome() {}
      };

  /** Opens the station search, types query and picks the first matching station. */
  static void pickStation(SettingsScreen s, String query, String lines) {
    named(s, "Station").performClick();
    first(s, EditText.class).setText(query);
    tree(s).stream().filter(v -> v instanceof SettingsRow && v.isClickable() && v.getStateDescription() != null
        && v.getStateDescription().toString().contains(lines)).findFirst()
        .orElseThrow(() -> new AssertionError("No station for " + query)).performClick();
  }

  static void settle() {
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(Toggle.MS + 40));
  }

  @Test
  public void settings() throws Exception {
    SettingsScreen s = new SettingsScreen(activity, catalog(), prefs(), listener);
    show(s);
    save(s, "settings-trip");
    for (String section : SettingsScreen.SECTIONS) named(s, section);
    for (View v : tree(s))
      assertFalse("no stock widgets: " + v, v instanceof android.widget.Spinner || v instanceof android.widget.Button
          || v instanceof android.widget.ListView);
    named(s, "About & update").performClick();
    String credits = tree(s).stream().filter(v -> v instanceof TextView
        && ((TextView) v).getText().toString().startsWith("Subway data: MTA"))
        .map(v -> ((TextView) v).getText().toString()).findFirst().orElseThrow(() -> new AssertionError("no credits"));
    assertFalse(credits, credits.contains("Headlines") || credits.contains("Gothamist") || credits.contains("NPR"));
    assertTrue(credits, credits.contains("Sounds: U.S. National Park Service (public domain), XeonFolf (CC0) and "
        + "Luftrum (\"Oceanwavescrushing\", CC BY 3.0, edited). Nightstand OS is free software"));
    named(s, "Update app").performClick();
    named(s, "Download latest update").performClick();
    assertTrue(updateDownloadRequested);
    s.setUpdateState("The latest update is downloaded and ready to install.", true);
    named(s, "Install update").performClick();
    assertTrue(updateInstallRequested);
    assertTrue("Back leaves the update page", s.back());
    assertFalse("then Back leaves Settings", s.back());
    named(s, "Trip").performClick();
    pickStation(s, "Columbus Circle", "A B C D");
    named(s, "C").performClick();
    named(s, "Uptown").performClick();
    named(s, "Increase Walk to the platform").performClick();
    named(s, "Increase Extra boarding time").performClick();
    named(s, "Save trip").performClick();
    assertEquals("Trip saved", Snackbar.last());
    assertEquals("A24", saved[0].getString("station"));
    assertEquals("[\"C\"]", saved[0].getJSONArray("routes").toString());
    assertEquals("N", saved[0].getString("direction"));
    assertEquals("N", saved[0].getString("tripDirection"));
    assertEquals(11, saved[0].getInt("walk"));
    assertEquals(1, saved[0].getInt("buffer"));
    assertEquals("A24", BoardSettings.read(activity).getString("station"));

    named(s, "Sound").performClick();
    named(s, "Departure chime").performClick();
    settle();
    save(s, "settings-sound");
    named(s, "Sat").performClick();
    named(s, "Repeat for the next recommended train").performClick();
    settle();
    named(s, "Home screen").performClick();
    for (String gone : new String[] {"Headlines", "HEADLINE SOURCES", "Gothamist", "NPR"})
      assertThrows(gone + " is gone from Settings", AssertionError.class, () -> named(s, gone));
    named(s, "Reduce motion").performClick();
    named(s, "24-hour").performClick();
    named(s, "Analog").performClick();
    settle(); // the switches finish their slide, so the picture shows them as they are
    save(s, "settings-home");
    named(s, "Alarms").performClick();
    named(s, "Never").performClick();
    named(s, "Off").performClick(); // Sunrise
    named(s, "Schedule").performClick();
    named(s, "Amber").performClick();
    named(s, "Lowest").performClick();
    save(s, "settings-night");
    named(s, "Device").performClick();
    save(s, "settings-device");
    named(s, "Manual").performClick();
    ((Slider) tree(s).stream().filter(v -> v instanceof Slider && "Daytime level".contentEquals(v.getContentDescription()))
        .findFirst().get()).set(40);
    named(s, "Eyes").performClick();
    named(s, "Plum").performClick();
    named(s, "Bop to music").performClick();
    named(s, "Photos").performClick();
    named(s, "60 min").performClick();
    save(s, "settings-photos");

    JSONObject now = BoardSettings.read(activity);
    assertTrue("changes apply at once", now.getBoolean("chime"));
    assertTrue(now.getBoolean("chimeRepeat"));
    assertEquals(31 | 32, now.getInt("days"));
    assertTrue(now.getBoolean("reduceMotion"));
    assertTrue(now.getBoolean("hour24"));
    assertEquals("analog", now.getString("clockFace"));
    assertEquals(0, now.getInt("alarmStopAfter"));
    assertEquals(0, now.getInt("alarmSunrise"));
    assertEquals("amber", now.getString("nightColor"));
    assertEquals(2, now.getInt("nightLevel"));
    assertFalse(now.getBoolean("brightnessAuto"));
    assertEquals(40, now.getInt("brightness"));
    assertEquals("plum", now.getString("eyesColor"));
    assertFalse(now.getBoolean("eyesBop"));
    assertEquals(60, now.getInt("photoEveryMin"));
    assertEquals("A24", now.getString("station"));
    assertFalse("no home-server setting", now.has("server"));

    SettingsScreen reopened = new SettingsScreen(activity, catalog(), saved[0], listener);
    show(reopened);
    assertTrue(named(reopened, "Uptown").isSelected());
    assertTrue(named(reopened, "C").isSelected());
    named(reopened, "Done").performClick();
    assertTrue(canceled);
  }

  @Test
  public void settingsRowsComponents() throws Exception {
    int[] got = {-1};
    Stepper stepper = new Stepper(activity, "Walk", 1, 0, 2, 1, "min", v -> got[0] = v);
    named(stepper, "Decrease Walk").performClick();
    assertEquals(0, got[0]);
    assertFalse("stops at the minimum", named(stepper, "Decrease Walk").isEnabled());
    named(stepper, "Increase Walk").performClick();
    named(stepper, "Increase Walk").performClick();
    assertEquals(2, stepper.value());
    assertFalse(named(stepper, "Increase Walk").isEnabled());
    Segmented seg = new Segmented(activity, new String[] {"A", "B"}, 0, i -> got[0] = i);
    named(seg, "B").performClick();
    assertEquals(1, got[0]);
    assertTrue(named(seg, "B").isSelected());
    assertFalse(named(seg, "A").isSelected());
    assertEquals(0, Slider.valueAt(-5, 10, 110));
    assertEquals(50, Slider.valueAt(60, 10, 110));
    assertEquals(100, Slider.valueAt(500, 10, 110));
    assertEquals(DeviceBrightness.FLOOR, DeviceBrightness.curve(0), 1e-6);
    assertTrue("brighter rooms, brighter screen", DeviceBrightness.curve(50) < DeviceBrightness.curve(500));
    assertEquals(1f, DeviceBrightness.curve(5000), 1e-6);
    BoardSettings.put(activity, "brightnessAuto", false);
    BoardSettings.put(activity, "brightness", 30);
    assertEquals(.3f, DeviceBrightness.daytime(activity, 900f), 1e-6);
    BoardSettings.put(activity, "brightnessAuto", true);
    assertEquals(-1f, DeviceBrightness.daytime(activity, null), 1e-6);
    activity.getSharedPreferences(BoardSettings.PREFS, 0).edit()
        .putString(BoardSettings.KEY, "{\"server\":\"old-host:8765\",\"walk\":7}").commit();
    assertEquals(7, BoardSettings.integer(activity, "walk"));
    assertEquals("bold", BoardSettings.string(activity, "clockFace"));
    BoardSettings.put(activity, "walk", 8);
    assertFalse("an old server address is dropped", new JSONObject(activity.getSharedPreferences(BoardSettings.PREFS, 0)
        .getString(BoardSettings.KEY, "{}")).has("server"));
  }

  @Test
  public void appsGridShowsLaunchableApps() throws Exception {
    AppsGrid grid = new AppsGrid(activity, Arrays.asList(
        new AppsGrid.App("Play Store", "com.android.vending", "Main", null),
        new AppsGrid.App("YouTube Music", "com.google.android.apps.youtube.music", "Main", null)));
    measure(grid);
    assertTrue(named(grid, "Play Store").isClickable());
    named(grid, "YouTube Music").performClick();
    Intent started = Shadows.shadowOf(activity).getNextStartedActivity();
    assertEquals("com.google.android.apps.youtube.music", started.getComponent().getPackageName());
  }

  @Test
  public void changedDirectoryRequiresAValidRoute() throws Exception {
    JSONObject trip = prefs();
    SettingsScreen s = new SettingsScreen(activity, catalog(), trip, listener);
    JSONArray replacement = new JSONArray().put(new JSONObject()
        .put("id", "116").put("name", "Station").put("routes", new JSONArray().put("2"))
        .put("routeDirections", new JSONObject().put("2", new JSONArray().put("S")))
        .put("directions", new JSONObject().put("S", "Downtown")));
    s.setStations(replacement);
    named(s, "Save trip").performClick();
    assertNull(saved[0]);
    named(s, "2").performClick();
    named(s, "Save trip").performClick();
    assertEquals("2", saved[0].getString("route"));
  }

  @Test
  public void tripChoicesMigratePerServiceAndFilterExactDestination() throws Exception {
    JSONObject station = new JSONObject().put("id", "M16")
        .put("routes", new JSONArray().put("J").put("M").put("Z"))
        .put("directions", new JSONObject().put("N", "Outbound").put("S", "Manhattan"))
        .put("routeDirections", new JSONObject()
            .put("J", new JSONArray().put("N").put("S"))
            .put("M", new JSONArray().put("N").put("S"))
            .put("Z", new JSONArray().put("N").put("S")));
    JSONObject evidence = new JSONObject().put("tripDirectionOverrides", new JSONObject()
        .put("M16", new JSONObject().put("directions", new JSONObject()
            .put("Manhattan", new JSONObject().put("J", "S").put("M", "N").put("Z", "S"))
            .put("Outbound", new JSONObject().put("J", "N").put("M", "S").put("Z", "N")))));
    TripChoices choices = new TripChoices(evidence);
    JSONObject legacy = new JSONObject().put("station", "M16").put("route", "J")
        .put("routes", new JSONArray().put("J").put("M").put("Z")).put("direction", "S");
    choices.migrate(legacy, station);
    assertEquals("S", legacy.getString("direction"));
    assertEquals("Manhattan", legacy.getString("tripDirection"));
    assertEquals("S", TripChoices.platformDirection(legacy, "J"));
    assertEquals("N", TripChoices.platformDirection(legacy, "M"));
    assertEquals("S", TripChoices.platformDirection(legacy, "Z"));
    String first = legacy.getJSONObject("directionsByRoute").toString();
    choices.migrate(legacy, station);
    assertEquals(first, legacy.getJSONObject("directionsByRoute").toString());
    JSONObject unavailable = new JSONObject().put("routes", new JSONArray().put("J").put("M"))
        .put("route", "J").put("direction", "S");
    new TripChoices(new JSONObject()).migrate(unavailable, station);
    assertEquals("S", unavailable.getString("direction"));
    assertEquals("", TripChoices.platformDirection(unavailable, "J"));

    JSONObject mOnly = new JSONObject().put("route", "M").put("routes", new JSONArray().put("M"))
        .put("direction", "S");
    choices.migrate(mOnly, station);
    assertEquals("S", mOnly.getString("direction"));
    assertEquals("N", TripChoices.platformDirection(mOnly, "M"));
    JSONObject switched = new JSONObject().put("tripDirection", "Outbound")
        .put("direction", "S");
    JSONObject outboundMap = choices.directionsFor(station, "Outbound", new JSONArray().put("J").put("M"));
    assertEquals("N", outboundMap.getString("J"));
    assertEquals("S", outboundMap.getString("M"));
    assertEquals("S", switched.getString("direction"));

    JSONObject destination = new JSONObject().put("destinationId", "D16").put("destination", "Broad St");
    JSONObject terminal = new JSONObject().put("terminalId", "D16").put("terminalName", "Broad St");
    assertTrue(TripChoices.acceptsDestination(destination, terminal));
    assertFalse(TripChoices.acceptsDestination(destination, new JSONObject()
        .put("terminalId", "J12").put("terminalName", "Broad St")));
    assertFalse(TripChoices.acceptsDestination(destination, new JSONObject().put("destination", "Broad St")));
    assertTrue(TripChoices.acceptsDestination(new JSONObject().put("destination", "Broad St"), terminal));
    assertTrue(TripChoices.acceptsDestination(new JSONObject(), new JSONObject().put("destination", "anything")));
  }

  @Test
  public void stationSearchMatchesWordsAcrossFieldsAndRouteTokens() throws Exception {
    JSONArray routes = new JSONArray().put("N").put("Q").put("R").put("W");
    assertTrue(SettingsScreen.matchesStationQuery("Union Square", "14 St-Union Sq · Broadway · Manhattan", routes));
    assertTrue(SettingsScreen.matchesStationQuery("Times Square", "Times Sq-42 St · Broadway · Manhattan", routes));
    assertTrue(SettingsScreen.matchesStationQuery("125 St Broadway", "125 St · Broadway · Manhattan", new JSONArray().put("1")));
    assertFalse(SettingsScreen.matchesStationQuery("N", "Union Sq · Broadway · Manhattan", new JSONArray().put("1")));
    assertTrue(SettingsScreen.matchesStationQuery("N", "Union Sq · Broadway · Manhattan", routes));
  }

  @Test
  public void scheduledTerminalChoicesUseLastServedStationAndExcludeShortTurns() throws Exception {
    JSONObject atlas = new JSONObject(Files.readString(Paths.get(System.getProperty("assetDir"), "nyc/network.json")));
    JSONArray stations = catalog();
    TripChoices choices = new TripChoices(atlas);
    JSONObject one = findStation(stations, "116");
    JSONObject south = new JSONObject().put("routes", new JSONArray().put("1"))
        .put("directionsByRoute", new JSONObject().put("1", "S"));
    JSONArray southChoices = choices.destinationsFor(one, south);
    assertTrue(containsTerminal(southChoices, "142", "South Ferry"));

    JSONObject seven = findStation(stations, "702");
    JSONObject sevenTrip = new JSONObject().put("routes", new JSONArray().put("7"))
        .put("directionsByRoute", new JSONObject().put("7", "N"));
    JSONArray sevenChoices = choices.destinationsFor(seven, sevenTrip);
    assertTrue(containsTerminal(sevenChoices, "701", "Flushing-Main St"));
    assertFalse("short-turn destination must differ from the selected origin",
        containsTerminal(sevenChoices, "702", "Mets-Willets Point"));
    assertTrue(choices.onwardSummary(one, south).contains("116 St-Columbia University"));
  }

  private static JSONObject findStation(JSONArray stations, String id) {
    for (int i = 0; i < stations.length(); i++) {
      JSONObject station = stations.optJSONObject(i);
      if (station != null && id.equals(station.optString("id"))) return station;
    }
    throw new AssertionError("Missing station " + id);
  }

  private static boolean containsTerminal(JSONArray options, String id, String name) {
    for (int i = 0; i < options.length(); i++) {
      JSONObject option = options.optJSONObject(i);
      if (option != null && id.equals(option.optString("terminalId"))
          && name.equals(option.optString("terminalName"))) return true;
    }
    return false;
  }

  @Test
  public void namedTripSwitchingDoesNotReplaceGlobalPreferencesOrDestination() throws Exception {
    JSONObject prefs = prefs().put("destination", "Broad St");
    JSONObject savedTrip = new JSONObject().put("name", "Home")
        .put("station", "116").put("route", "1").put("routes", new JSONArray().put("1"))
        .put("direction", "S").put("tripDirection", "S")
        .put("directionsByRoute", new JSONObject().put("1", "S"))
        .put("walk", 12).put("buffer", 2);
    prefs.put("namedTrips", new JSONArray().put(savedTrip));
    SettingsScreen screen = new SettingsScreen(activity, catalog(), prefs, listener);
    named(screen, "Home").performClick();
    JSONObject changed = screen.draft();
    assertEquals("116", changed.getString("station"));
    assertEquals("", changed.optString("destination"));
    assertEquals(prefs.getBoolean("chime"), changed.getBoolean("chime"));
    assertEquals(12, changed.getInt("walk"));
    assertEquals(2, changed.getInt("buffer"));
    assertEquals("a saved trip applies at once", 12, saved[0].getInt("walk"));
    named(screen, "Manage saved trips").performClick();
    named(screen, "Delete Home").performClick();
    assertEquals(0, screen.draft().getJSONArray("namedTrips").length());
    Snackbar.runLastAction();
    assertEquals("Undo puts it back", 1, screen.draft().getJSONArray("namedTrips").length());
    assertEquals(1, BoardSettings.read(activity).getJSONArray("namedTrips").length());
  }

  @Test
  public void settingsRecreationRestoresDraftAndPage() throws Exception {
    JSONObject draft = prefs().put("walk", 23);
    JSONObject ui = new JSONObject().put("draft", draft).put("section", SettingsScreen.TRIP)
        .put("sub", "station").put("query", "Times").put("scrollY", 0);
    SettingsScreen restored = new SettingsScreen(activity, catalog(), prefs(), listener, ui);
    assertEquals("Times", first(restored, EditText.class).getText().toString());
    JSONObject state = restored.uiState();
    assertEquals("station", state.getString("sub"));
    assertEquals(23, state.getJSONObject("draft").getInt("walk"));
  }

  @Test
  public void unlistedDestinationFilterSurvivesSettingsRedraw() throws Exception {
    JSONObject current = prefs().put("destinationId", "legacy-terminal")
        .put("destination", "Old Terminal Name");
    SettingsScreen screen = new SettingsScreen(activity, catalog(), current, listener);
    assertEquals("legacy-terminal", screen.draft().getString("destinationId"));
    assertEquals("Old Terminal Name", screen.draft().getString("destination"));
    named(screen, "Sound").performClick();
    named(screen, "Trip").performClick();
    assertEquals("legacy-terminal", screen.draft().getString("destinationId"));
    assertEquals("Old Terminal Name", screen.draft().getString("destination"));
  }

  @Test
  public void reselectingCurrentStationKeepsNewTerminalFilter() throws Exception {
    SettingsScreen screen = new SettingsScreen(activity, catalog(), prefs(), listener);
    named(screen, "Destination").performClick();
    named(screen, "South Ferry").performClick();
    pickStation(screen, "125 St Broadway", "1");
    named(screen, "Save trip").performClick();
    assertEquals("142", saved[0].getString("destinationId"));
    assertEquals("South Ferry", saved[0].getString("destination"));
  }

  @Test
  public void stationPickerRequiresDirectionBeforeAddingReversedJAndMServices() throws Exception {
    SettingsScreen screen = new SettingsScreen(activity, catalog(), prefs(), listener);
    pickStation(screen, "Marcy Av", "J");
    assertTrue(screen.draft().getJSONArray("routes").length() == 0);
    assertFalse(named(screen, "J").isEnabled());
    assertFalse(named(screen, "M").isEnabled());
    named(screen, "Save trip").performClick();
    assertNull("unresolved Marcy directions cannot become a saved trip", saved[0]);
    named(screen, "Toward Manhattan").performClick();
    named(screen, "J").performClick();
    named(screen, "M").performClick();
    named(screen, "Save trip").performClick();
    assertEquals("S", saved[0].getString("direction"));
    assertEquals("Manhattan", saved[0].getString("tripDirection"));
    assertEquals("S", TripChoices.platformDirection(saved[0], "J"));
    assertEquals("N", TripChoices.platformDirection(saved[0], "M"));
    SettingsScreen reopened = new SettingsScreen(activity, catalog(), saved[0], listener);
    assertTrue(named(reopened, "Toward Manhattan").isSelected());
    assertTrue(named(reopened, "J").isSelected());
    assertTrue(named(reopened, "M").isSelected());

    JSONObject mOnly = new JSONObject().put("station", "M16").put("route", "M")
        .put("routes", new JSONArray().put("M")).put("direction", "S");
    SettingsScreen singleM = new SettingsScreen(activity, catalog(), mOnly, listener);
    assertEquals("S", singleM.draft().getString("direction"));
    assertEquals("Manhattan", singleM.draft().getString("tripDirection"));
    assertEquals("N", TripChoices.platformDirection(singleM.draft(), "M"));
  }

  @Test
  public void settingsTargetsAreAtLeast64EchoPixels() throws Exception {
    SettingsScreen s = new SettingsScreen(activity, catalog(), prefs(), listener);
    show(s);
    float min = 64 * SettingsRow.s(activity) - 1;
    assertTrue(named(s, "Done").getHeight() >= min);
    for (String section : SettingsScreen.SECTIONS) assertTrue(section, named(s, section).getHeight() >= min);
    assertTrue(named(s, "Increase Walk to the platform").getHeight() >= min);
  }

  @Test
  @Config(qualifiers = Echo.QUALIFIERS)
  public void boardFillsEchoScreen() throws Exception {
    Echo.useBundledFont();
    android.graphics.Paint inter = new android.graphics.Paint(), plain = new android.graphics.Paint();
    inter.setTypeface(Look.inter(activity, 500));
    plain.setTypeface(android.graphics.Typeface.SANS_SERIF);
    assertNotEquals("Inter did not load", plain.measureText("Leave in 4 min"), inter.measureText("Leave in 4 min"), .5f);
    BoardView b = new BoardView(activity, () -> {}, HostUiTest::asset);
    long now = 1795500000L;
    Decision d = Decision.evaluate(now, now, "ok", Arrays.asList(
        new Decision.Train("a", now + 840, "South Ferry"),
        new Decision.Train("b", now + 1260, "South Ferry")), 10, 0);
    b.update("116", "125 St", "1", "S", "Downtown", d.headline, d.detail, d.next, "rain", "41°F  Rain possible", "", true, d, now);
    Bitmap shot = Echo.save(b, "echo-board");
    assertEquals(Echo.W, b.getWidth());
    assertEquals(Echo.H, b.getHeight());
    for (View v : tree(b))
      if (v.getVisibility() == View.VISIBLE) assertTrue(v + " clipped", v.getRight() <= Echo.W);
    assertTrue("map card reaches the right margin", b.getChildAt(1).getRight() >= Echo.W - 80);
    assertTrue("bike shelf along the bottom", b.bikes().getBottom() <= Echo.H - 60
        && b.bikes().getBottom() >= Echo.H - 80 && b.bikes().getHeight() >= 80
        && b.bikes().getWidth() >= Echo.W - 120);
  }
}
