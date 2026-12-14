package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

/**
 * Settings, "Lights": the rows and pages at the Echo's size, against pretend lights on a clock the
 * test winds. Every id, address, room and name is made up; nothing leaves this test.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LightSettingsTest {
  private static final String BED = "10.20.30.41", DESK = "10.20.30.42";
  private Application app;
  private Activity activity;
  private PretendLights home;

  private final SettingsScreen.Listener listener = new SettingsScreen.Listener() {
    public void save(JSONObject settings) {}

    public void cancel() {}

    public void testChime() {}

    public void loadStations() {}

    public void downloadUpdate() {}

    public void installUpdate() {}

    public void addPhotos() {}

    public void showWelcome() {}
  };

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    app.getSharedPreferences("lights", 0).edit().clear().commit();
    var c = Robolectric.buildActivity(Activity.class);
    activity = c.get();
    activity.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.setup();
    home = new PretendLights(app);
  }

  @After
  public void stop() {
    home.close();
    app.getSharedPreferences("lights", 0).edit().clear().commit();
  }

  private static JSONArray catalog() throws Exception {
    return new JSONObject(Files.readString(Paths.get(System.getProperty("catalogFile")))).getJSONArray("stations");
  }

  private SettingsScreen lights() throws Exception {
    SettingsScreen s = new SettingsScreen(activity, catalog(), BoardSettings.read(activity), listener);
    Echo.layout(s);
    HostUiTest.named(s, "Lights").performClick();
    Echo.layout(s);
    return s;
  }

  private static void tap(SettingsScreen s, String name) {
    HostUiTest.named(s, name).performClick();
    Echo.layout(s);
  }

  private static List<String> values(SettingsScreen s, String label) {
    List<String> values = new ArrayList<>();
    for (View v : HostUiTest.tree(s))
      if (v instanceof SettingsRow && label.contentEquals(v.getContentDescription()))
        values.add(String.valueOf(v.getStateDescription()));
    return values;
  }

  private static String words(SettingsScreen s) {
    StringBuilder words = new StringBuilder();
    for (View v : HostUiTest.tree(s)) if (v instanceof TextView) words.append(((TextView) v).getText()).append('\n');
    return words.toString();
  }

  private static boolean has(SettingsScreen s, String name) {
    for (View v : HostUiTest.tree(s)) if (v.getContentDescription() != null && name.contentEquals(v.getContentDescription())) return true;
    return false;
  }

  // Review Focus 5: looking at the section asks nothing.
  @Test
  public void withNothingSetUpThereIsOnlyFindLightsAndOpeningAsksNothing() throws Exception {
    SettingsScreen s = lights();
    HostUiTest.named(s, "LIGHTS");
    assertTrue(HostUiTest.named(s, "Find lights").isClickable());
    assertFalse("no rooms or routines until a light is there", has(s, "Add a room") || has(s, "Sunrise"));
    home.advance(60_000);
    assertEquals("nothing for the network thread", 0, home.asked);
    assertTrue(home.sent.isEmpty());
    Echo.save(s, "echo-settings-lights-empty");
  }

  @Test
  public void findLightsListsWhatAnswersAndASwitchRemembersIt() throws Exception {
    home.add("AA:BB:CC:DD:EE:01", "H61A0", BED);
    home.add("AA:BB:CC:DD:EE:02", "H6066", DESK);
    SettingsScreen s = lights();
    tap(s, "Find lights");
    assertTrue(words(s), words(s).contains("Looking for lights"));
    home.advance(GoveeLights.FIND_MS + 1000);
    Echo.layout(s);
    assertEquals("[Off]", values(s, "H61A0 light EE:01").toString());
    assertEquals("[Off]", values(s, "H6066 light EE:02").toString());
    assertTrue("finding alone keeps nothing", home.client.saved().isEmpty());
    Echo.save(s, "echo-settings-lights-found");
    HostUiTest.named(s, "H61A0 light EE:01").performClick();
    assertEquals(1, home.client.saved().size());
    assertEquals(BED, home.client.saved().get(0).address);
    HostUiTest.named(s, "H61A0 light EE:01").performClick();
    assertTrue("switched off: forgotten", home.client.saved().isEmpty());
    HostUiTest.named(s, "H61A0 light EE:01").performClick();
    assertTrue(s.back());
    Echo.layout(s);
    assertEquals("[No room]", values(s, "H61A0 light EE:01").toString());
    assertTrue("rooms and routines now", has(s, "Add a room") && has(s, "Sunrise"));
  }

  @Test
  public void nobodyAnsweringSaysWhatToCheckAndALightCanBeAddedByAddress() throws Exception {
    home.add("AA:BB:CC:DD:EE:01", "H61A0", BED).silent = true;
    SettingsScreen s = lights();
    tap(s, "Find lights");
    home.advance(GoveeLights.FIND_MS + 1000);
    Echo.layout(s);
    assertTrue(words(s), words(s).contains("LAN Control"));
    tap(s, "Add by address");
    tap(s, "Add");
    assertEquals("Type the light's address", Snackbar.last());
    HostUiTest.first(s, EditText.class).setText(BED);
    tap(s, "Add");
    home.advance(3000);
    assertEquals("No light answered at " + BED, Snackbar.last());
    home.lamps.get(0).silent = false;
    tap(s, "Add");
    home.advance(3000);
    Echo.layout(s);
    assertEquals(1, home.client.saved().size());
    assertEquals("its own page opens to name it", "light:AA:BB:CC:DD:EE:01", s.uiState().optString("sub"));
    assertTrue(HostUiTest.named(s, "Save name").isClickable());
  }

  @Test
  public void aLightIsNamedPutInARoomBlinkedAndForgotten() throws Exception {
    Lights.addRoom(app, "Room A");
    Lights.addRoom(app, "Room B");
    PretendLights.Lamp lamp = home.remembered("AA:01", "H61A0", BED, "Test lamp", "Room A");
    lamp.brightness = 60;
    SettingsScreen s = lights();
    assertEquals("[Room A]", values(s, "Test lamp").toString());
    tap(s, "Test lamp");
    EditText name = HostUiTest.first(s, EditText.class);
    assertEquals("Test lamp", name.getText().toString());
    name.setText("  Desk glow ");
    tap(s, "Save name");
    assertEquals("Desk glow", home.client.light("AA:01").name);
    tap(s, "Room B");
    assertEquals("Room B", home.client.light("AA:01").room);
    assertEquals("the name stays", "Desk glow", home.client.light("AA:01").name);
    tap(s, "Blink");
    home.advance(5000);
    Echo.layout(s);
    assertEquals("[Working]", values(s, "Status").toString());
    assertTrue("a flash and back: " + home.log(BED), home.log(BED).toString().contains("\"value\":5"));
    assertEquals(60, lamp.brightness);
    Echo.save(s, "echo-settings-light");
    lamp.silent = true;
    tap(s, "Blink");
    home.advance(5000);
    Echo.layout(s);
    assertEquals("[Not reachable]", values(s, "Status").toString());

    tap(s, "Forget this light");
    assertTrue(home.client.saved().isEmpty());
    assertEquals("Forgot Desk glow", Snackbar.last());
    Snackbar.runLastAction();
    assertEquals("Undo brings it back", "Desk glow", home.client.light("AA:01").name);
    assertEquals("Room B", home.client.light("AA:01").room);
  }

  @Test
  public void aModelTheTablesDoNotKnowIsOnAndOffOnly() throws Exception {
    home.remembered("AA:09", "H0000", BED, "Odd lamp", "");
    SettingsScreen s = lights();
    tap(s, "Odd lamp");
    assertTrue(words(s), words(s).contains("switched on and off only"));
  }

  @Test
  public void roomsAreTypedAndRemoved() throws Exception {
    home.remembered("AA:01", "H61A0", BED, "Test lamp", "");
    SettingsScreen s = lights();
    tap(s, "Add a room");
    HostUiTest.first(s, EditText.class).setText("Room C");
    tap(s, "Add");
    assertEquals(Arrays.asList("Room C"), Lights.rooms(app));
    assertEquals("[0 lights]", values(s, "Room C").toString());
    tap(s, "Add a room");
    HostUiTest.first(s, EditText.class).setText("room c");
    tap(s, "Add");
    assertEquals("That room is already there", Snackbar.last());
    s.back();
    Echo.layout(s);
    tap(s, "Test lamp");
    tap(s, "Room C");
    s.back();
    Echo.layout(s);
    assertEquals("[1 light]", values(s, "Room C").toString());
    tap(s, "Room C");
    tap(s, "Remove this room");
    assertTrue(Lights.rooms(app).isEmpty());
    assertEquals("", home.client.light("AA:01").room);
    Snackbar.runLastAction();
    assertEquals(Arrays.asList("Room C"), Lights.rooms(app));
    assertEquals("Undo puts its lights back in it", "Room C", home.client.light("AA:01").room);
  }

  @Test
  public void eachRoutinePicksItsLightsByRoom() throws Exception {
    Lights.addRoom(app, "Room A");
    home.remembered("AA:01", "H61A0", BED, "Test lamp", "Room A");
    home.remembered("AA:02", "H6066", DESK, "Test panels", "");
    SettingsScreen s = lights();
    assertEquals("each starts empty", "[None]", values(s, "Sunrise").toString());
    tap(s, "Sunrise");
    HostUiTest.named(s, "ROOM A");
    HostUiTest.named(s, "NO ROOM");
    HostUiTest.named(s, "Test lamp").performClick();
    assertEquals(Arrays.asList("AA:01"), Lights.picked(app, Lights.SUNRISE));
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(Toggle.MS)); // the switch slides
    Echo.save(s, "echo-settings-lights-routine");
    s.back();
    Echo.layout(s);
    assertEquals("[Test lamp]", values(s, "Sunrise").toString());
    tap(s, "Night light and Read");
    HostUiTest.named(s, "Test lamp").performClick();
    HostUiTest.named(s, "Test panels").performClick();
    s.back();
    Echo.layout(s);
    assertEquals("[2 lights]", values(s, "Night light and Read").toString());
    assertEquals("[None]", values(s, "Wind-down").toString());
    assertEquals("[None]", values(s, "Lights off").toString());
    assertEquals("nothing here asked a light anything", 0, home.asked);
    Echo.save(s, "echo-settings-lights");
  }
}
