package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.view.View;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/**
 * The umbrella line on Home: a pill at the left of the bottom band on a wet commute morning,
 * nothing at all on any other day.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class UmbrellaHomeTest {
  private static final String LINE = "Rain around 8, take the umbrella";
  /** 7:10 in New York on a Tuesday, and on the Saturday after. */
  private static final long TUESDAY = Instant.parse("2026-11-24T12:10:00Z").getEpochSecond(),
      SATURDAY = Instant.parse("2026-11-28T12:10:00Z").getEpochSecond();
  private final List<Integer> sent = new ArrayList<>();
  private Activity activity;
  private Application app;
  private ActivityController<MainActivity> controller;
  private View root;

  @Before
  public void start() {
    Echo.useBundledFont();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    app = RuntimeEnvironment.getApplication();
    TopBar.current = new HomeView.HomeState();
  }

  @After
  public void stop() {
    if (controller != null) controller.pause().stop().destroy();
    LocalBoard.responder = null;
    TopBar.current = new HomeView.HomeState();
  }

  private static HomeView.HomeState state(String umbrella) {
    HomeView.HomeState s = EchoScreensTest.sample();
    s.umbrella = umbrella;
    return s;
  }

  private HomeView home(String umbrella) {
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), sent::add);
    home.update(state(umbrella));
    return home;
  }

  /** Pixels of the pill that are nearly white: its words and nothing else (the umbrella is amber). */
  private static int words(Bitmap b, RectF pill) {
    int n = 0;
    for (int y = (int) pill.top; y < pill.bottom; y++)
      for (int x = (int) pill.left; x < pill.right; x++) if (Echo.luma(b.getPixel(x, y)) > .9f) n++;
    return n;
  }

  @Test
  public void noLineTakesNoSpace() {
    HomeView dry = home(null);
    Bitmap before = Echo.render(dry);
    assertTrue("no line, no pill", dry.umbrellaPill().isEmpty());
    assertFalse(String.valueOf(dry.getContentDescription()).contains("umbrella"));
    RectF tile = dry.subwayTile(), light = dry.nightLightPill();

    dry.update(state(LINE));
    Echo.render(dry);
    assertFalse(dry.umbrellaPill().isEmpty());
    assertEquals("the line moves nothing else", tile, dry.subwayTile());
    assertEquals(light, dry.nightLightPill());

    dry.update(state(null));
    assertTrue("and when it goes, Home is exactly as it was", before.sameAs(Echo.render(dry)));
    assertTrue(dry.umbrellaPill().isEmpty());
  }

  @Test
  public void theLineIsAPillUnderTheTrainTile() {
    HomeView wet = home(LINE);
    Bitmap b = Echo.render(wet);
    RectF pill = wet.umbrellaPill(), tile = wet.subwayTile(), light = wet.nightLightPill();
    assertEquals("its left edge is on the 56 px margin, under the train tile", 56, pill.left, .5f);
    assertEquals(tile.left, pill.left, .5f);
    assertEquals("it sits in the bottom band beside the Night light pill", light.bottom, pill.bottom, .5f);
    assertEquals(light.top, pill.top, .5f);
    assertEquals(64, pill.height(), .5f);
    assertTrue("under the tiles", pill.top >= tile.bottom + 16);
    assertTrue("clear of the room the band keeps at the right: " + pill, pill.right <= Echo.W - Snackbar.HOME_CORNER);
    assertTrue("dark glass on any photo", Echo.meanLuma(b, pill) < .55f);
    assertTrue("with its words in white: " + words(b, pill), words(b, pill) > 400);
    assertTrue("a screen reader hears it", String.valueOf(wet.getContentDescription()).contains(LINE + "."));

    EchoScreensTest.tap(wet, pill.centerX(), pill.centerY());
    assertEquals("a tap opens the weather sheet", Arrays.asList(ScreenHost.WEATHER), sent);
    EchoScreensTest.tap(wet, light.centerX(), light.centerY());
    EchoScreensTest.tap(wet, pill.centerX(), tile.bottom - 20);
    assertEquals("the Night light pill and the train tile keep their own taps",
        Arrays.asList(ScreenHost.WEATHER, ScreenHost.NIGHT_LIGHT, ScreenHost.SUBWAY), sent);
  }

  @Test
  public void aLongLineStopsShortOfTheNightLightPill() {
    StringBuilder words = new StringBuilder("Storm around 12:00, take the umbrella");
    while (words.length() < 120) words.append(" and the umbrella");
    HomeView wet = home(words.toString());
    Echo.render(wet);
    RectF pill = wet.umbrellaPill();
    assertTrue("cut short, it stops where the band's free room begins: " + pill,
        pill.right <= Echo.W - Snackbar.HOME_CORNER && pill.right > Echo.W - Snackbar.HOME_CORNER - 40);
    assertTrue("the Night light pill is untouched", pill.right < wet.nightLightPill().left - 24);
    assertTrue("a screen reader still hears all of it", String.valueOf(wet.getContentDescription()).contains(words));
  }

  /** Starts the board on its default trip with the stand-in service at `now`: cloudy, rain from 8:00. */
  private void open(long now, long forecastEnds) throws Exception {
    LocalBoard.responder = (station, route, direction) -> {
      JSONObject train = new JSONObject().put("id", "sample").put("time", now + 805).put("destination", "South Ferry");
      JSONObject weather = new JSONObject().put("kind", "cloud").put("label", "Cloudy").put("expiresAt", forecastEnds)
          .put("temperature", 41).put("temperatureUnit", "F").put("hourly", new JSONArray()
              .put(new JSONObject().put("start", now + 50 * 60).put("kind", "rain"))
              .put(new JSONObject().put("start", now + 110 * 60).put("kind", "sun")));
      return new JSONObject().put("status", "ok").put("serverTime", now).put("feedTime", now)
          .put("noticesReady", true).put("arrivals", new JSONArray().put(train)).put("weather", weather);
    };
    RingActivity.showing = false; // an earlier suite's ring screen may not have paused
    controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity main = controller.get();
    main.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().putString(BoardSettings.KEY,
        new JSONObject().put("welcomeDone", true).put("dim", false).toString()).commit();
    main.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    root = main.findViewById(android.R.id.content);
  }

  private boolean says(String text) {
    return String.valueOf(HostUiTest.first(root, HomeView.class).getContentDescription()).contains(text);
  }

  @Test
  public void mainActivityShowsTheLineOnAWetCommuteMorning() throws Exception {
    open(TUESDAY, TUESDAY + 50 * 60);
    Echo.until(() -> says("Leave in 3 min"));
    assertTrue("a weekday inside the commute hours, rain at 8: " + HostUiTest.first(root, HomeView.class)
        .getContentDescription(), says(LINE + "."));
    assertTrue("the weather tile still says what it is now", says("Weather 41°, Cloudy."));
  }

  @Test
  public void aWeekendMorningHasNoLine() throws Exception {
    open(SATURDAY, SATURDAY + 50 * 60);
    Echo.until(() -> says("Leave in 3 min"));
    assertTrue(says("Weather 41°, Cloudy."));
    assertFalse("the same forecast on a Saturday", says("umbrella"));
  }

  @Test
  public void aForecastThatHasExpiredGivesNoLine() throws Exception {
    open(TUESDAY, TUESDAY - 3600);
    Echo.until(() -> says("Leave in 3 min"));
    assertFalse("an old forecast is no forecast", says("umbrella"));
    assertFalse(says("Cloudy"));
  }

  @Test
  public void drawsHomeWithTheLineForTheOwner() throws Exception {
    PhotoLibrary library = new PhotoLibrary(app);
    Echo.scene(app.getExternalFilesDir("inbox"), "bright.jpg", true, 1);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop backdrop = new PhotoBackdrop(library);
    HomeView bright = new HomeView(activity, backdrop, page -> {});
    HomeView.HomeState rain = state("Rain this hour, take the umbrella");
    rain.date = "Tuesday, November 24";
    rain.leaveIn = "12";
    rain.nextTrains = "Train in 22 · then 31 min";
    TopBar.current = rain; // the eyes read the state every bar shares: it rains, so they squint
    bright.update(rain);
    Echo.render(bright);
    Echo.until(backdrop::hasPhoto);
    Bitmap onBright = Echo.save(bright, "echo-home-umbrella");
    RectF pill = bright.umbrellaPill();
    assertTrue("glass stays dark on a bright photo", Echo.meanLuma(onBright, pill) < .55f);
    assertTrue("and the words stand out", words(onBright, pill) > 400);

    library.hide(library.photos().get(0));
    Echo.scene(app.getExternalFilesDir("inbox"), "dark.jpg", false, 2);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop darkBackdrop = new PhotoBackdrop(library);
    HomeView dark = new HomeView(activity, darkBackdrop, page -> {});
    HomeView.HomeState snow = state("Snow around 8, take the umbrella");
    snow.date = "Tuesday, November 24";
    snow.time = "7:10";
    snow.weatherTemp = "30°";
    snow.weatherLabel = "Cloudy";
    snow.weatherKind = "cloud";
    snow.leaveIn = "12";
    snow.nextTrains = "Train in 22 · then 31 min";
    snow.nowTitle = null;
    snow.playing = false;
    TopBar.current = snow;
    dark.update(snow);
    Echo.render(dark);
    Echo.until(darkBackdrop::hasPhoto);
    Bitmap onDark = Echo.save(dark, "echo-home-umbrella-dark");
    assertTrue(words(onDark, dark.umbrellaPill()) > 400);
  }
}
