package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

/**
 * The Govee client against pretend lights on a clock wound by hand. Every id, name and address
 * is made up, and nothing here opens a socket.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GoveeLightsTest {
  private static final String ROPE = "AA:BB:CC:DD:EE:FF:00:11", PANEL = "AA:BB:CC:DD:EE:FF:00:12";
  private static final String PLAIN = "AA:BB:CC:DD:EE:FF:00:13";
  private static final String ROPE_AT = "10.20.30.41", PANEL_AT = "10.20.30.42", PLAIN_AT = "10.20.30.43";
  private static final String GROUP = "239.255.255.250";
  private static final String SCAN = "{\"msg\":{\"cmd\":\"scan\",\"data\":{\"account_topic\":\"reserve\"}}}";
  private static final String STATUS = "{\"msg\":{\"cmd\":\"devStatus\",\"data\":{}}}";

  private Application app;
  private PretendLights home;
  private GoveeLights lights;

  @Before public void start() {
    app = RuntimeEnvironment.getApplication();
    home = new PretendLights(app);
    lights = home.client;
  }

  @After public void stop() {
    home.close();
  }

  private static String turn(int value) {
    return "{\"msg\":{\"cmd\":\"turn\",\"data\":{\"value\":" + value + "}}}";
  }

  private static String level(int value) {
    return "{\"msg\":{\"cmd\":\"brightness\",\"data\":{\"value\":" + value + "}}}";
  }

  private static String colorwc(int r, int g, int b, int kelvin) {
    return "{\"msg\":{\"cmd\":\"colorwc\",\"data\":{\"color\":{\"r\":" + r + ",\"g\":" + g + ",\"b\":" + b
        + "},\"colorTemInKelvin\":" + kelvin + "}}}";
  }

  private static String scanReply(String id, String sku) {
    return "{\"msg\":{\"cmd\":\"scan\",\"data\":{\"ip\":\"10.20.30.99\",\"device\":\"" + id + "\",\"sku\":\"" + sku + "\"}}}";
  }

  private PretendLights.Lamp rope() {
    return home.remembered(ROPE, "H61A0", ROPE_AT, "Lamp one", "Room A");
  }

  private PretendLights.Lamp panel() {
    return home.remembered(PANEL, "H6066", PANEL_AT, "Lamp two", "Room B");
  }

  /** Asks once and lets the answer arrive; fails unless exactly one answer came. */
  private GoveeLights.State ask(String id) {
    List<GoveeLights.State> answers = new ArrayList<>();
    lights.status(id, answers::add);
    home.advance(0);
    assertEquals("answered exactly once", 1, answers.size());
    return answers.get(0);
  }

  private List<GoveeLights.Light> find() {
    List<List<GoveeLights.Light>> found = new ArrayList<>();
    lights.find(found::add);
    home.advance(0);
    assertEquals("answered exactly once", 1, found.size());
    return found.get(0);
  }

  private GoveeLights.Light add(String address) {
    List<GoveeLights.Light> found = new ArrayList<>();
    lights.add(address, found::add);
    home.advance(0);
    assertEquals("answered exactly once", 1, found.size());
    return found.get(0);
  }

  private int locksHeld() {
    return Shadows.shadowOf((WifiManager) app.getSystemService(Context.WIFI_SERVICE)).getActiveLockCount();
  }

  private static void same(GoveeLights.Light light, String id, String sku, String address, String name, String room) {
    assertEquals(id, light.id);
    assertEquals(sku, light.sku);
    assertEquals(address, light.address);
    assertEquals(name, light.name);
    assertEquals(room, light.room);
  }

  // Remembered lights

  @Test public void rememberedLightsSurviveARestart() {
    lights.remember(new GoveeLights.Light(ROPE, "H61A0", ROPE_AT, "Lamp one", "Room A"));
    lights.remember(new GoveeLights.Light(PANEL, "H6066", PANEL_AT, "Lamp \"two\"", "Room B"));
    lights.remember(new GoveeLights.Light("", "H61A0", PLAIN_AT, "No id", "Room A"));
    List<GoveeLights.Light> again = new GoveeLights(app, home).saved();
    assertEquals(2, again.size());
    same(again.get(0), ROPE, "H61A0", ROPE_AT, "Lamp one", "Room A");
    same(again.get(1), PANEL, "H6066", PANEL_AT, "Lamp \"two\"", "Room B");

    lights.remember(lights.light(ROPE).named("Renamed", "Room B"));
    again = new GoveeLights(app, home).saved();
    assertEquals("a renamed light keeps its place", 2, again.size());
    same(again.get(0), ROPE, "H61A0", ROPE_AT, "Renamed", "Room B");

    lights.forget(PANEL);
    assertNull(lights.light(PANEL));
    assertEquals(1, new GoveeLights(app, home).saved().size());
    assertTrue("remembering never touches the network", home.sent.isEmpty());
    assertEquals(0, home.asked);
  }

  @Test public void aBrokenListReadsAsNoLights() {
    app.getSharedPreferences("lights", 0).edit().putString("govee", "{broken").commit();
    assertTrue(new GoveeLights(app, home).saved().isEmpty());
    app.getSharedPreferences("lights", 0).edit().putString("govee",
        "[7,{\"sku\":\"no id\"},{\"id\":\"" + ROPE + "\",\"sku\":\"H61A0\",\"address\":\"" + ROPE_AT + "\"}]").commit();
    List<GoveeLights.Light> saved = new GoveeLights(app, home).saved();
    assertEquals("a bad entry is skipped", 1, saved.size());
    same(saved.get(0), ROPE, "H61A0", ROPE_AT, "", "");
  }

  @Test public void aUnitWhereNothingIsSetUpNeverTouchesTheNetwork() {
    ScheduledThreadPoolExecutor thread = (ScheduledThreadPoolExecutor) HomeNet.io();
    long tasksBefore = thread.getTaskCount();
    GoveeLights.shared = null;
    GoveeLights real = GoveeLights.of(app); // the client the app itself gets, on the real clock and thread
    assertSame(real, GoveeLights.of(app));
    for (GoveeLights client : new GoveeLights[] {lights, real}) {
      assertTrue(client.saved().isEmpty());
      assertNull(client.light(ROPE));
      client.power(ROPE, true, true);
      client.brightness(ROPE, 50, true);
      client.color(ROPE, 0xFF0000, true);
      client.white(ROPE, 2700, true);
      client.restore(ROPE, new GoveeLights.State(1, 50, 0xFF0000, 0));
      client.forget(ROPE);
      List<GoveeLights.State> answers = new ArrayList<>();
      client.status(ROPE, answers::add);
      home.advance(60_000);
      assertEquals("status still answers: nothing there", Collections.singletonList(null), answers);
    }
    assertTrue("no packet", home.sent.isEmpty());
    assertEquals("no work queued", 0, home.asked);
    assertEquals("nothing handed to the network thread", tasksBefore, thread.getTaskCount());
    assertEquals("no lock", 0, locksHeld());
  }

  // Commands

  @Test public void commandsAreTheProtocolsExactText() {
    PretendLights.Lamp rope = rope();
    lights.power(ROPE, false, false);
    home.advance(1000);
    lights.power(ROPE, true, false);
    home.advance(1000);
    lights.brightness(ROPE, 80, false);
    home.advance(1000);
    lights.color(ROPE, 0xFF6400, false);
    home.advance(1000);
    lights.white(ROPE, 2700, false);
    home.advance(1000);
    assertEquals(Arrays.asList(
        "0 {\"msg\":{\"cmd\":\"turn\",\"data\":{\"value\":0}}}",
        "1000 {\"msg\":{\"cmd\":\"turn\",\"data\":{\"value\":1}}}",
        "2000 {\"msg\":{\"cmd\":\"brightness\",\"data\":{\"value\":80}}}",
        "3000 {\"msg\":{\"cmd\":\"colorwc\",\"data\":{\"color\":{\"r\":255,\"g\":100,\"b\":0},\"colorTemInKelvin\":0}}}",
        "4000 {\"msg\":{\"cmd\":\"colorwc\",\"data\":{\"color\":{\"r\":0,\"g\":0,\"b\":0},\"colorTemInKelvin\":2700}}}"),
        home.log(ROPE_AT));
    for (PretendLights.Sent packet : home.sent) {
      assertEquals("commands go to the light's port 4003", 4003, packet.port);
      assertEquals("and wait for nothing", 0, packet.windowMs);
      assertFalse("a command needs no multicast lock", packet.locked);
    }
    assertTrue(rope.on);
    assertEquals(80, rope.brightness);
    assertEquals(2700, rope.kelvin);
  }

  @Test public void valuesAreKeptInsideWhatALightAccepts() {
    PretendLights.Lamp rope = rope();
    lights.brightness(ROPE, 0, false);
    home.advance(1000);
    lights.brightness(ROPE, 250, false);
    home.advance(1000);
    lights.color(ROPE, 0xFF123456, false);
    home.advance(1000);
    assertEquals(Arrays.asList("0 " + level(1), "1000 " + level(100), "2000 " + colorwc(0x12, 0x34, 0x56, 0)),
        home.log(ROPE_AT));
    assertEquals(0x34, rope.g);
  }

  @Test public void oneCommandASecondPerLightAndTheLatestWins() {
    PretendLights.Lamp rope = rope();
    panel();
    for (int level : new int[] {10, 20, 30, 40, 50}) { // a finger dragging a slider
      lights.brightness(ROPE, level, false);
      home.advance(100);
    }
    lights.brightness(PANEL, 60, false);
    home.advance(5000);
    assertEquals(Arrays.asList("0 " + level(10), "1000 " + level(50)), home.log(ROPE_AT));
    assertEquals("each light keeps its own second", Collections.singletonList("500 " + level(60)), home.log(PANEL_AT));
    assertEquals(50, rope.brightness);
    home.assertOneCommandASecond();
  }

  @Test public void colourBrightnessThenOnKeepTheirOrder() {
    rope();
    lights.color(ROPE, 0xFF0000, false);
    lights.brightness(ROPE, 1, false);
    lights.power(ROPE, true, false);
    home.advance(5000);
    assertEquals(Arrays.asList("0 " + colorwc(255, 0, 0, 0), "1000 " + level(1), "2000 " + turn(1)), home.log(ROPE_AT));

    home.sent.clear();
    lights.brightness(ROPE, 5, false); // goes out at once
    lights.power(ROPE, false, false);  // waits its second
    lights.color(ROPE, 0x00FF00, false);
    lights.brightness(ROPE, 9, false);
    lights.power(ROPE, true, false);   // takes the waiting "off"'s place, at the back
    home.advance(10_000);
    assertEquals(Arrays.asList("5000 " + level(5), "6000 " + colorwc(0, 255, 0, 0), "7000 " + level(9), "8000 " + turn(1)),
        home.log(ROPE_AT));
    home.assertOneCommandASecond();
  }

  @Test public void theFinalCommandIsSentTwice() {
    PretendLights.Lamp rope = rope();
    rope.dropNext = 1; // the first copy is lost on the way
    lights.power(ROPE, false, true);
    home.advance(0);
    assertTrue("the lost packet changed nothing", rope.on);
    home.advance(20_000);
    assertFalse("the second copy landed", rope.on);
    assertEquals(Arrays.asList("0 " + turn(0), "1000 " + turn(0)), home.log(ROPE_AT));

    home.sent.clear();
    lights.color(ROPE, 0xFF0000, true);
    lights.brightness(ROPE, 30, true);
    home.advance(20_000);
    assertEquals("each goes out twice before the next kind",
        Arrays.asList("20000 " + colorwc(255, 0, 0, 0), "21000 " + colorwc(255, 0, 0, 0), "22000 " + level(30), "23000 " + level(30)),
        home.log(ROPE_AT));

    home.sent.clear();
    lights.power(ROPE, true, true);
    home.advance(300);
    lights.power(ROPE, false, false); // changed their mind inside the second
    home.advance(20_000);
    assertEquals("a newer command of the kind takes the repeat's place",
        Arrays.asList("40000 " + turn(1), "41000 " + turn(0)), home.log(ROPE_AT));
    assertFalse(rope.on);
    home.assertOneCommandASecond();
  }

  @Test public void aLightTheModelTableDoesNotKnowGetsOnAndOffOnly() {
    PretendLights.Lamp plain = home.remembered(PLAIN, "H0000", PLAIN_AT, "Lamp three", "Room A");
    lights.brightness(PLAIN, 50, true);
    lights.color(PLAIN, 0xFF0000, true);
    lights.white(PLAIN, 2700, true);
    home.advance(5000);
    assertTrue(home.sent.isEmpty());
    lights.power(PLAIN, false, false);
    home.advance(5000);
    assertEquals(Collections.singletonList("5000 " + turn(0)), home.log(PLAIN_AT));
    assertFalse(plain.on);

    home.remembered("AA:BB:CC:DD:EE:FF:00:14", "H6093", "10.20.30.44", "White only", "Room A");
    lights.color("AA:BB:CC:DD:EE:FF:00:14", 0xFF0000, false);
    lights.white("AA:BB:CC:DD:EE:FF:00:14", 3000, false);
    home.remembered("AA:BB:CC:DD:EE:FF:00:15", "H6043", "10.20.30.45", "Colour only", "Room A");
    lights.white("AA:BB:CC:DD:EE:FF:00:15", 3000, false);
    lights.color("AA:BB:CC:DD:EE:FF:00:15", 0xFF0000, false);
    home.advance(5000);
    assertEquals(Collections.singletonList("10000 " + colorwc(0, 0, 0, 3000)), home.log("10.20.30.44"));
    assertEquals(Collections.singletonList("10000 " + colorwc(255, 0, 0, 0)), home.log("10.20.30.45"));
  }

  @Test public void whiteStaysInsideTheModelsRange() {
    rope(); // 2000 to 9000 K
    home.remembered("AA:BB:CC:DD:EE:FF:00:16", "H6010", "10.20.30.46", "Narrow white", "Room A"); // 2700 to 6500 K
    lights.white(ROPE, 1000, false);
    lights.white("AA:BB:CC:DD:EE:FF:00:16", 2000, false);
    home.advance(1000);
    lights.white(ROPE, 20_000, false);
    lights.white("AA:BB:CC:DD:EE:FF:00:16", 9000, false);
    home.advance(1000);
    assertEquals(Arrays.asList("0 " + colorwc(0, 0, 0, 2000), "1000 " + colorwc(0, 0, 0, 9000)), home.log(ROPE_AT));
    assertEquals(Arrays.asList("0 " + colorwc(0, 0, 0, 2700), "1000 " + colorwc(0, 0, 0, 6500)), home.log("10.20.30.46"));
  }

  @Test public void aForgottenLightGetsNothingMore() {
    rope();
    lights.power(ROPE, true, false);
    lights.brightness(ROPE, 40, true);
    home.advance(0);
    lights.forget(ROPE);
    home.advance(10_000);
    assertEquals(Collections.singletonList("0 " + turn(1)), home.log(ROPE_AT));
  }

  @Test public void noCallBlocksItsCaller() {
    rope();
    lights.power(ROPE, true, true);
    lights.brightness(ROPE, 40, false);
    lights.color(ROPE, 0x102030, false);
    lights.white(ROPE, 2700, false);
    lights.restore(ROPE, new GoveeLights.State(1, 50, 0x112233, 0));
    lights.status(ROPE, state -> {});
    lights.find(found -> {});
    lights.add("10.20.30.50", found -> {});
    assertTrue("nothing reaches the network on the caller's thread", home.sent.isEmpty());
    assertEquals(0, home.now);
    assertTrue("the work is queued for the network thread", home.asked >= 8);
    home.advance(60_000);
    assertFalse(home.sent.isEmpty());
  }

  @Test public void theRealClientWorksOnHomeNetsThreadAndAnswersOnTheMainThread() throws Exception {
    GoveeLights.shared = null;
    GoveeLights real = GoveeLights.of(app);
    real.remember(new GoveeLights.Light(ROPE, "H61A0", ROPE_AT, "Lamp one", "Room A"));
    CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    AtomicInteger calls = new AtomicInteger();
    List<String> threads = Collections.synchronizedList(new ArrayList<>());
    HomeNet.transport = (host, port, packet, sends, listenPort, windowMs, reply) -> { // a network that hangs
      threads.add(Thread.currentThread().getName());
      entered.countDown();
      try {
        release.await(10, TimeUnit.SECONDS);
      } catch (InterruptedException stop) {
        Thread.currentThread().interrupt();
      }
      calls.incrementAndGet();
    };
    List<GoveeLights.State> answers = new ArrayList<>();
    Thread[] answeredOn = {null};
    long start = System.nanoTime();
    real.status(ROPE, state -> {
      answers.add(state);
      answeredOn[0] = Thread.currentThread();
    });
    real.power(ROPE, true, false);
    long took = (System.nanoTime() - start) / 1_000_000L;
    assertTrue("the calls returned while the network hung, took " + took + " ms", took < 2000);
    assertTrue(entered.await(10, TimeUnit.SECONDS));
    assertTrue("no answer yet", answers.isEmpty());
    release.countDown();
    // The status, the search that follows a missing answer, and the command.
    for (int tries = 0; (calls.get() < 3 || answers.isEmpty()) && tries < 1000; tries++) {
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      Thread.sleep(10);
    }
    assertEquals(Collections.singletonList(null), answers);
    assertSame("answers arrive on the main thread", Looper.getMainLooper().getThread(), answeredOn[0]);
    assertEquals(3, calls.get());
    for (String thread : threads) assertEquals("home-net", thread);
  }

  // Status and restore

  @Test public void statusReadsWhiteAndColourTheWaySection91Says() {
    rope(); // on, 100 %, colour 139,0,255, white 0 K
    PretendLights.Lamp panel = panel();
    panel.on = false;
    panel.brightness = 50;
    panel.r = panel.g = panel.b = 0;
    panel.kelvin = 3400;

    GoveeLights.State violet = ask(ROPE);
    assertEquals("the answer ends the wait: 50 ms, not the whole 1.5 s", 50, home.now);
    assertEquals(1, violet.on);
    assertTrue(violet.isOn());
    assertEquals(100, violet.brightness);
    assertEquals("white 0 K means the colour counts", 0x8B00FF, violet.color);
    assertEquals(0, violet.kelvin);
    assertFalse(violet.isWhite());

    GoveeLights.State warm = ask(PANEL);
    assertEquals(0, warm.on);
    assertFalse(warm.isOn());
    assertEquals(50, warm.brightness);
    assertEquals("white above 0 K means white; the zeros are unused, not black", 3400, warm.kelvin);
    assertTrue(warm.isWhite());

    assertEquals(2, home.sent.size());
    PretendLights.Sent question = home.sent.get(0);
    assertEquals(STATUS, question.text);
    assertEquals(ROPE_AT, question.host);
    assertEquals(4003, question.port);
    assertEquals("the answer comes to port 4002", 4002, question.listenPort);
    assertEquals(1500, question.windowMs);
    assertFalse(question.locked);
  }

  @Test public void statusSaysWhatTheLightSaysEvenWhenItLagsBehindACommand() {
    PretendLights.Lamp rope = rope();
    rope.lagMs = 5000; // real lights go on reporting the old values for some seconds after a command
    lights.brightness(ROPE, 30, false);
    home.advance(1000);
    assertEquals(30, rope.brightness);
    assertEquals("the old value, as the light reports it", 100, ask(ROPE).brightness);
    home.advance(5000);
    assertEquals(30, ask(ROPE).brightness);
  }

  @Test public void statusAnswersWithinItsLimit() {
    rope().silent = true;
    List<GoveeLights.State> answers = new ArrayList<>();
    List<Long> answeredAt = new ArrayList<>();
    lights.status(ROPE, state -> {
      answers.add(state);
      answeredAt.add(home.now);
    });
    home.advance(60_000);
    assertEquals("no answer, said once", Collections.singletonList(null), answers);
    assertEquals("after 1.5 s, before the search for the light begins", Collections.singletonList(1500L), answeredAt);
  }

  @Test public void aLateAnswerIsNeverSomeoneElsesAnswer() {
    PretendLights.Lamp slow = rope(); // 100 %
    slow.replyAfterMs = 2000;
    PretendLights.Lamp other = panel();
    other.brightness = 50;
    other.replyAfterMs = 800;
    List<GoveeLights.State> slowSaid = new ArrayList<>(), otherSaid = new ArrayList<>();
    lights.status(ROPE, slowSaid::add);
    lights.status(PANEL, otherSaid::add); // its window is open when the slow light's answer finally lands
    home.advance(60_000);
    assertEquals("the late answer never becomes a second answer", Collections.singletonList(null), slowSaid);
    assertEquals(1, otherSaid.size());
    assertEquals("and is not taken for the other light's", 50, otherSaid.get(0).brightness);

    // A newer command, then a new question: the old answer is long gone and the new one is read.
    slow.replyAfterMs = 50;
    lights.brightness(ROPE, 30, false);
    home.advance(1000);
    assertEquals(30, ask(ROPE).brightness);
  }

  @Test public void aStatusReplyMissingAFieldDoesNotCrash() {
    PretendLights.Lamp rope = rope(); // on, 100 %, colour 139,0,255, white 0 K
    for (String field : new String[] {"onOff", "brightness", "color", "colorTemInKelvin"}) {
      rope.leaveOut = field;
      GoveeLights.State state = ask(ROPE);
      assertEquals(field, field.equals("onOff") ? -1 : 1, state.on);
      assertEquals(field, field.equals("brightness") ? -1 : 100, state.brightness);
      assertEquals(field, field.equals("color") ? -1 : 0x8B00FF, state.color);
      assertEquals(field, field.equals("colorTemInKelvin") ? -1 : 0, state.kelvin);
      assertFalse(state.isWhite());
    }
    rope.silent = true; // only the canned answers below arrive
    home.junk(100, ROPE_AT, "{\"msg\":{\"cmd\":\"devStatus\",\"data\":{\"onOff\":7,\"brightness\":\"bright\","
        + "\"color\":{\"r\":300,\"g\":0,\"b\":0},\"colorTemInKelvin\":-5}}}");
    GoveeLights.State odd = ask(ROPE);
    assertEquals(-1, odd.on);
    assertFalse(odd.isOn());
    assertEquals(-1, odd.brightness);
    assertEquals(-1, odd.color);
    assertEquals(-1, odd.kelvin);
    home.junk(100, ROPE_AT, "{\"msg\":{\"cmd\":\"devStatus\",\"data\":{}}}");
    GoveeLights.State empty = ask(ROPE);
    assertNotNull("it answered, so it is reachable", empty);
    assertEquals(-1, empty.brightness);
  }

  @Test public void junkOnThePortIsIgnored() {
    PretendLights.Lamp rope = rope();
    rope.brightness = 42;
    rope.replyAfterMs = 600;
    home.junk(10, "10.20.30.99", new byte[0]);
    home.junk(20, "10.20.30.99", new byte[] {0, (byte) 0xFF, (byte) 0xFE, 7});
    home.junk(30, ROPE_AT, "not json at all");
    home.junk(40, ROPE_AT, "[1,2,3]");
    home.junk(50, ROPE_AT, "{\"msg\":\"hello\"}");
    home.junk(60, ROPE_AT, "{\"msg\":{\"cmd\":\"devStatus\",\"data\":5}}");
    home.junk(70, ROPE_AT, scanReply(ROPE, "H61A0"));
    home.junk(80, "10.20.30.99", "{\"msg\":{\"cmd\":\"devStatus\",\"data\":{\"onOff\":0,\"brightness\":1,"
        + "\"color\":{\"r\":1,\"g\":1,\"b\":1},\"colorTemInKelvin\":0}}}"); // some other device's answer
    home.junk(90, ROPE_AT, "{\"msg\":" + "[".repeat(3000));
    home.junk(95, ROPE_AT, new byte[9000]);
    GoveeLights.State state = ask(ROPE);
    assertEquals("only the light's own answer counts", 42, state.brightness);
    assertEquals(600, home.now);
  }

  @Test public void aLightWhoseAddressChangedIsFoundAgainByItsId() {
    PretendLights.Lamp rope = rope();
    rope.address = "10.20.30.77"; // the router gave it a new address
    List<GoveeLights.State> answers = new ArrayList<>();
    lights.status(ROPE, state -> {
      answers.add(state);
      lights.power(ROPE, false, false); // what a routine does next
    });
    home.advance(10_000);
    assertEquals("the old address is silent", Collections.singletonList(null), answers);

    same(lights.light(ROPE), ROPE, "H61A0", "10.20.30.77", "Lamp one", "Room A");
    assertEquals("and the new address is saved", "10.20.30.77", new GoveeLights(app, home).light(ROPE).address);
    List<PretendLights.Sent> scans = home.to(GROUP);
    assertEquals("one scan was enough: the search stops when the light answers", 1, scans.size());
    assertEquals(1500, scans.get(0).at);
    assertEquals(SCAN, scans.get(0).text);
    assertEquals(4001, scans.get(0).port);
    assertEquals(4002, scans.get(0).listenPort);
    assertEquals(3000, scans.get(0).windowMs);
    assertTrue("a search holds the multicast lock", scans.get(0).locked);
    assertEquals(0, locksHeld());

    assertEquals("the next command reaches it", Collections.singletonList("1550 " + turn(0)), home.log("10.20.30.77"));
    assertFalse(rope.on);
    assertEquals(Collections.singletonList("0 " + STATUS), home.log(ROPE_AT));
    assertNotNull(ask(ROPE));
  }

  @Test public void aLightThatIsGoneIsLookedForOnceAMinuteAtMost() {
    PretendLights.Lamp rope = rope();
    rope.silent = true; // switched off at the wall
    assertNull(ask(ROPE));
    assertEquals(Arrays.asList("1500 " + SCAN, "2500 " + SCAN, "3500 " + SCAN), home.log(GROUP));
    assertEquals("the search gives up after 3 s", 4500, home.now);

    home.advance(5500);
    assertNull(ask(ROPE));
    assertEquals("no second search inside the minute", 3, home.to(GROUP).size());
    assertEquals(11_500, home.now);

    home.advance(60_000);
    assertNull(ask(ROPE));
    assertEquals(6, home.to(GROUP).size());

    rope.silent = false; // power is back: same address, last state
    GoveeLights.State back = ask(ROPE);
    assertEquals(100, back.brightness);
    assertEquals(0x8B00FF, back.color);
  }

  @Test public void aLightRememberedWithABadAddressIsFoundByItsId() {
    lights.remember(new GoveeLights.Light(ROPE, "H61A0", "not an address", "Lamp one", "Room A"));
    PretendLights.Lamp rope = home.add(ROPE, "H61A0", ROPE_AT);
    lights.power(ROPE, false, false);
    home.advance(1000);
    assertTrue("nothing is sent to an address that is not one", home.sent.isEmpty());
    assertNull(ask(ROPE));
    assertEquals(ROPE_AT, lights.light(ROPE).address);
    lights.power(ROPE, false, false);
    home.advance(1000);
    assertFalse(rope.on);
  }

  @Test public void anAddressHandedToAnotherLightIsNotTrusted() {
    PretendLights.Lamp rope = rope(), panel = panel();
    rope.silent = true;        // unplugged for a while
    panel.address = ROPE_AT;   // and the router gave its address to the other light
    List<GoveeLights.Light> found = find();
    assertEquals(1, found.size());
    assertEquals(ROPE_AT, lights.light(PANEL).address);
    assertEquals("the unplugged light is no longer believed to be there", "", lights.light(ROPE).address);
    home.sent.clear();
    lights.power(ROPE, false, true);
    home.advance(5000);
    assertTrue("so its commands do not switch the other light", home.sent.isEmpty());
    assertTrue(panel.on);

    rope.silent = false;       // plugged back in, at a new address
    rope.address = "10.20.30.50";
    home.advance(60_000);
    assertNull(ask(ROPE));     // no address to ask: it is looked for by its id
    assertEquals("10.20.30.50", lights.light(ROPE).address);
    assertEquals(ROPE_AT, lights.light(PANEL).address);
    assertNotNull(ask(ROPE));

    rope.address = PANEL_AT;   // two lights swap addresses: both are heard, both move
    panel.address = "10.20.30.50";
    find();
    assertEquals(PANEL_AT, lights.light(ROPE).address);
    assertEquals("10.20.30.50", new GoveeLights(app, home).light(PANEL).address);

    panel.address = PANEL_AT;  // two lights that both answer from one address are both believed
    find();
    assertEquals(PANEL_AT, lights.light(ROPE).address);
    assertEquals(PANEL_AT, lights.light(PANEL).address);
  }

  @Test public void aLightThatStopsAnsweringHalfwayNeverBlocksTheOthers() {
    PretendLights.Lamp rope = rope(), panel = panel();
    List<GoveeLights.State> ropeSaid = new ArrayList<>();
    List<Long> steps = new ArrayList<>();
    for (int step = 1; step <= 10; step++) { // a ramp, one step every 15 s
      if (step == 6) rope.silent = true;     // unplugged halfway
      steps.add(home.now);
      lights.status(ROPE, ropeSaid::add);    // the dead light's work is always ahead of the live one's
      lights.brightness(ROPE, step * 10, step == 10);
      lights.brightness(PANEL, step * 10, step == 10);
      home.advance(15_000);
    }
    home.advance(60_000);
    assertEquals(10, ropeSaid.size());
    for (int step = 1; step <= 10; step++)
      assertEquals("step " + step, step < 6, ropeSaid.get(step - 1) != null);

    List<PretendLights.Sent> toPanel = home.to(PANEL_AT);
    assertEquals("ten steps and the final one again", 11, toPanel.size());
    for (int step = 1; step <= 10; step++) {
      PretendLights.Sent packet = toPanel.get(step - 1);
      assertEquals(level(step * 10), packet.text);
      long late = packet.at - steps.get(step - 1);
      assertTrue("step " + step + " left " + late + " ms late", late <= 2000);
    }
    assertEquals(level(100), toPanel.get(10).text);
    assertEquals(100, panel.brightness);
    assertEquals("the unplugged light kept the last level it heard", 50, rope.brightness);
    assertEquals("its commands still went out", 11, home.to(ROPE_AT).stream().filter(PretendLights.Sent::control).count());
    home.assertOneCommandASecond();
  }

  @Test public void restoreFollowsSection91() {
    PretendLights.Lamp rope = rope(); // on, 100 %, colour 139,0,255, white 0 K
    GoveeLights.State was = ask(ROPE);
    lights.white(ROPE, 2700, false); // a routine changes everything
    lights.brightness(ROPE, 20, false);
    lights.power(ROPE, false, false);
    home.advance(10_000);
    assertFalse(rope.on);
    assertEquals(2700, rope.kelvin);

    home.sent.clear();
    long t = home.now;
    lights.restore(ROPE, was);
    home.advance(20_000);
    assertEquals("colour, then brightness, then on or off, each sent twice", Arrays.asList(
        t + " " + colorwc(139, 0, 255, 0), (t + 1000) + " " + colorwc(139, 0, 255, 0),
        (t + 2000) + " " + level(100), (t + 3000) + " " + level(100),
        (t + 4000) + " " + turn(1), (t + 5000) + " " + turn(1)), home.log(ROPE_AT));
    assertTrue(rope.on);
    assertEquals(100, rope.brightness);
    assertEquals(139, rope.r);
    assertEquals(255, rope.b);
    assertEquals(0, rope.kelvin);

    home.sent.clear();
    t = home.now;
    lights.restore(ROPE, new GoveeLights.State(0, 50, 0, 3400)); // it was white: colour 0,0,0 and that kelvin
    home.advance(20_000);
    assertEquals(Arrays.asList(
        t + " " + colorwc(0, 0, 0, 3400), (t + 1000) + " " + colorwc(0, 0, 0, 3400),
        (t + 2000) + " " + level(50), (t + 3000) + " " + level(50),
        (t + 4000) + " " + turn(0), (t + 5000) + " " + turn(0)), home.log(ROPE_AT));
    assertFalse(rope.on);
    assertEquals(3400, rope.kelvin);

    home.sent.clear();
    t = home.now;
    lights.restore(ROPE, null);                                    // nothing was read
    lights.restore(ROPE, new GoveeLights.State(-1, -1, -1, -1));   // the light said nothing
    lights.restore(ROPE, new GoveeLights.State(1, 0, -1, 0));      // only on or off is known
    home.advance(20_000);
    assertEquals(Arrays.asList(t + " " + turn(1), (t + 1000) + " " + turn(1)), home.log(ROPE_AT));

    home.remembered(PLAIN, "H0000", PLAIN_AT, "Lamp three", "Room A");
    t = home.now;
    lights.restore(PLAIN, new GoveeLights.State(0, 50, 0x112233, 0));
    home.advance(20_000);
    assertEquals("a light that only switches gets on or off alone",
        Arrays.asList(t + " " + turn(0), (t + 1000) + " " + turn(0)), home.log(PLAIN_AT));
    home.assertOneCommandASecond();
  }

  // Find and add by address

  @Test public void findSendsThreeScansAndListensEightSecondsOn4002() {
    home.add(ROPE, "H61A0", ROPE_AT);
    home.add(PANEL, "H6066", PANEL_AT);
    List<GoveeLights.Light> found = find();
    assertEquals("the search lasts 8 s", 8000, home.now);
    assertEquals(Arrays.asList("0 " + SCAN, "1000 " + SCAN, "2000 " + SCAN), home.log(GROUP));
    assertEquals(3, home.sent.size());
    for (PretendLights.Sent scan : home.sent) {
      assertEquals(4001, scan.port);
      assertEquals(4002, scan.listenPort);
      assertEquals(8000, scan.windowMs);
      assertTrue("a search holds the multicast lock", scan.locked);
    }
    assertEquals("and lets it go", 0, locksHeld());
    assertEquals(2, found.size());
    same(found.get(0), ROPE, "H61A0", ROPE_AT, "", "");
    same(found.get(1), PANEL, "H6066", PANEL_AT, "", "");
    assertTrue("finding remembers nothing by itself", lights.saved().isEmpty());
  }

  @Test public void findIgnoresJunkAndDuplicateReplies() {
    home.add(ROPE, "H61A0", ROPE_AT).repeats = 2; // six answers to three scans
    home.junk(100, "10.20.30.90", SCAN); // another controller searching
    home.junk(110, "10.20.30.91", scanReply("", "H61A0"));
    home.junk(120, "10.20.30.92", scanReply("A".repeat(200), "H61A0"));
    home.junk(130, "10.20.30.93", "{\"msg\":{\"cmd\":\"devStatus\",\"data\":{\"onOff\":1}}}");
    home.junk(140, "10.20.30.94", "garbage");
    home.junk(150, "8.8.8.8", scanReply("AA:BB:CC:DD:EE:FF:00:66", "H61A0")); // not an address inside a home
    home.junk(160, "10.20.30.95", "{\"msg\":{\"cmd\":\"scan\",\"data\":{\"device\":\"AA:BB:CC:DD:EE:FF:00:67\"}}}");
    List<GoveeLights.Light> found = find();
    assertEquals(2, found.size());
    same(found.get(0), ROPE, "H61A0", ROPE_AT, "", "");
    same(found.get(1), "AA:BB:CC:DD:EE:FF:00:67", "", "10.20.30.95", "", ""); // no model given: on and off only
    assertFalse(GoveeModels.of(found.get(1).sku).dim);
  }

  @Test public void findKeepsRememberedNamesAndMovesChangedAddresses() {
    PretendLights.Lamp rope = rope();
    rope.address = "10.20.30.77";
    home.add(PANEL, "H6066", PANEL_AT);
    List<GoveeLights.Light> found = find();
    assertEquals(2, found.size());
    same(found.get(0), ROPE, "H61A0", "10.20.30.77", "Lamp one", "Room A");
    same(found.get(1), PANEL, "H6066", PANEL_AT, "", "");
    assertEquals("10.20.30.77", new GoveeLights(app, home).light(ROPE).address);
    assertEquals(1, lights.saved().size());
  }

  @Test public void findWithNoAnswerGivesAnEmptyList() {
    assertTrue(find().isEmpty());
    assertEquals(8000, home.now);
    home.offline = true; // Wi-Fi down: the search fails at once and still answers
    assertTrue(find().isEmpty());
    assertEquals(8000, home.now);
    assertEquals(0, locksHeld());
  }

  @Test public void addByAddressNeedsNoSearch() {
    home.add(ROPE, "H61A0", ROPE_AT);
    GoveeLights.Light added = add(" " + ROPE_AT + " ");
    same(added, ROPE, "H61A0", ROPE_AT, "", "");
    assertEquals("the answer ends the wait", 50, home.now);
    assertEquals(1, home.sent.size());
    PretendLights.Sent scan = home.sent.get(0);
    assertEquals(SCAN, scan.text);
    assertEquals("straight to the light, never to the search group", ROPE_AT, scan.host);
    assertEquals(4001, scan.port);
    assertEquals(4002, scan.listenPort);
    assertEquals(1500, scan.windowMs);
    assertFalse(scan.locked);
    assertTrue("adding remembers nothing by itself", lights.saved().isEmpty());

    home.sent.clear();
    assertNull("nothing there", add("10.20.30.60"));
    assertEquals("two tries inside 1.5 s", Arrays.asList("50 " + SCAN, "800 " + SCAN), home.log("10.20.30.60"));
    assertEquals(1550, home.now);
  }

  @Test public void aLightOnItsOwnPortTakesEverythingThere() {
    PretendLights.Lamp lamp = home.add(PANEL, "H6066", "10.20.30.51:4013"); // how the simulator reaches a pretend light
    GoveeLights.Light added = add("10.20.30.51:4013");
    same(added, PANEL, "H6066", "10.20.30.51:4013", "", "");
    lights.remember(added);
    lights.power(PANEL, false, false);
    home.advance(1000);
    assertFalse(lamp.on);
    assertNotNull(ask(PANEL));
    for (PretendLights.Sent packet : home.sent) {
      assertEquals("10.20.30.51", packet.host);
      assertEquals(4013, packet.port);
    }
  }

  @Test public void addMovesARememberedLight() {
    PretendLights.Lamp rope = rope();
    rope.address = "10.20.30.77";
    same(add("10.20.30.77"), ROPE, "H61A0", "10.20.30.77", "Lamp one", "Room A");
    assertEquals("10.20.30.77", new GoveeLights(app, home).light(ROPE).address);
  }

  @Test public void addRefusesAnythingThatIsNotAHomeAddress() {
    for (String address : new String[] {"8.8.8.8", "example.com", "", "   ", null, "10.20.30", "10.20.30.41.5", "256.1.1.1",
        "10.20.30.41:99999", "10.20.30.41:0", "10.20.30.41:", "239.255.255.250", "255.255.255.255", "0.0.0.0",
        "172.32.0.1", "fe80::1", "10.20.30.41 ; reboot"}) {
      assertNull(String.valueOf(address), add(address));
    }
    assertTrue("nothing was sent anywhere", home.sent.isEmpty());
    assertEquals(0, home.asked);
    for (String address : new String[] {"10.0.2.2", "172.16.0.9", "172.31.255.9", "192.168.1.50", "169.254.10.10", "127.0.0.1"}) {
      home.sent.clear();
      add(address);
      assertEquals(address, address, home.sent.get(0).host);
    }
  }

  @Test public void twoLightsWithTheSameNameStayTwoLights() {
    PretendLights.Lamp first = home.remembered(ROPE, "H61A0", ROPE_AT, "Lamp", "Room A");
    PretendLights.Lamp second = home.remembered(PANEL, "H61A0", PANEL_AT, "Lamp", "Room A");
    assertEquals(2, lights.saved().size());
    lights.power(PANEL, false, false);
    home.advance(1000);
    assertTrue(first.on);
    assertFalse(second.on);
  }

  @Test public void withWifiDownEveryCallStillComesBack() {
    PretendLights.Lamp rope = rope();
    home.offline = true;
    lights.power(ROPE, false, true);
    lights.brightness(ROPE, 10, false);
    assertNull(ask(ROPE));
    assertTrue(find().isEmpty());
    assertNull(add("10.20.30.50"));
    home.advance(60_000);
    assertTrue(home.sent.isEmpty());
    assertTrue(rope.on);
    assertEquals(0, locksHeld());

    home.offline = false;
    lights.power(ROPE, false, false);
    home.advance(1000);
    assertFalse(rope.on);
  }
}
