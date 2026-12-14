package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/**
 * The routines the screens call (Lights) against pretend lights on a clock the test winds: the sunrise, Night and
 * Read, the wind-down, lights off, putting back. Every id, address and name is made up; nothing leaves this test.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
public class LightsTest {
  private static final String BED = "10.20.30.41", DESK = "10.20.30.42";
  private Application app;
  private PretendLights home;
  private final List<ActivityController<RingActivity>> rings = new ArrayList<>();

  @Before
  public void start() {
    app = RuntimeEnvironment.getApplication();
    app.getSharedPreferences("lights", 0).edit().clear().commit();
    home = new PretendLights(app);
  }

  @After
  public void stop() {
    for (ActivityController<RingActivity> c : rings) if (!c.get().isDestroyed()) c.pause().stop().destroy();
    RingActivity.lamps = RingActivity.ROOM_LIGHTS;
    home.close();
    app.getSharedPreferences("lights", 0).edit().clear().commit();
    app.getSharedPreferences(BoardSettings.PREFS, 0).edit().clear().commit();
  }

  /** A lamp in a dark room, picked for the routine. */
  private PretendLights.Lamp lamp(String id, String address, String routine) {
    PretendLights.Lamp lamp = home.remembered(id, "H61A0", address, "Test lamp " + id, "Room A");
    lamp.on = false;
    if (routine != null) Lights.pick(app, routine, id, true);
    return lamp;
  }

  /** The sunrise from one level to another, told every half percent, 9 s apart as on a 30-minute sunrise. */
  private void sunrise(float from, float to) {
    for (int step = Math.round(from * 200); step <= Math.round(to * 200); step++) {
      Lights.sunrise(app, step / 200f);
      home.advance(9000);
    }
  }

  private List<String> commands(String host) {
    List<String> out = new ArrayList<>();
    for (PretendLights.Sent s : home.to(host)) if (s.control()) out.add(s.text);
    return out;
  }

  private static String turn(int on) {
    return "{\"msg\":{\"cmd\":\"turn\",\"data\":{\"value\":" + on + "}}}";
  }

  private static String white(int kelvin) {
    return "{\"msg\":{\"cmd\":\"colorwc\",\"data\":{\"color\":{\"r\":0,\"g\":0,\"b\":0},\"colorTemInKelvin\":" + kelvin + "}}}";
  }

  private static String color(int r, int g, int b) {
    return "{\"msg\":{\"cmd\":\"colorwc\",\"data\":{\"color\":{\"r\":" + r + ",\"g\":" + g + ",\"b\":" + b
        + "},\"colorTemInKelvin\":0}}}";
  }

  private static String brightness(int percent) {
    return "{\"msg\":{\"cmd\":\"brightness\",\"data\":{\"value\":" + percent + "}}}";
  }

  // Review Focus 5: a unit with nothing set up.
  @Test
  public void withNothingSetUpNothingIsAskedOrSent() {
    assertFalse(Lights.any(app));
    Lights.sunrise(app, .5f);
    Lights.sunrise(app, 1);
    Lights.lamp(app, .2f);
    Lights.windDown(app, .5f);
    Lights.windDown(app, 1);
    Lights.allOff(app);
    Lights.restore(app);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
    home.advance(60_000);
    assertEquals("no work for the network thread", 0, home.asked);
    assertTrue(home.sent.isEmpty());
  }

  @Test
  public void aLightNobodyPickedIsNeverTouched() {
    lamp("AA:01", BED, null);
    assertTrue(Lights.any(app));
    sunrise(0, 1);
    Lights.lamp(app, 1);
    Lights.windDown(app, 1);
    Lights.allOff(app);
    Lights.restore(app);
    home.advance(60_000);
    assertTrue(home.sent.toString(), home.sent.isEmpty());
  }

  @Test
  public void theSunriseLampJoinsPartWayInWarmWhiteAndOnlyBrightens() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.SUNRISE);
    PretendLights.Lamp desk = lamp("AA:02", DESK, null);
    sunrise(0, SunCurve.LAMP_FROM - .01f);
    assertTrue("the screen does first light alone: " + home.sent, home.sent.isEmpty());
    sunrise(SunCurve.LAMP_FROM, SunCurve.LAMP_FROM);
    List<String> first = home.log(BED);
    assertTrue(first.get(0), first.get(0).contains("devStatus"));
    // Owner, session B: the colour changes looked jittery on a real rope; one warm white, only the brightness climbs.
    assertEquals("warm white first, then the lowest level, then on",
        Arrays.asList(white(2700), brightness(1), turn(1)), commands(BED).subList(0, 3));
    sunrise(SunCurve.LAMP_FROM + .005f, 1);
    home.advance(10_000);
    assertTrue(bed.on);
    assertEquals(100, bed.brightness);
    assertEquals(2700, bed.kelvin);
    List<String> sent = commands(BED);
    assertEquals("the colour is said once: " + sent, 1, java.util.Collections.frequency(sent, white(2700)));
    assertTrue("never another colour: " + sent, sent.stream().filter(s -> s.contains("colorwc")).allMatch(s -> s.equals(white(2700))));
    assertEquals(brightness(100), sent.get(sent.size() - 1));
    assertEquals(brightness(100), sent.get(sent.size() - 2));
    int last = -1;
    for (String s : sent) {
      if (!s.contains("brightness")) continue;
      int value = Integer.parseInt(s.replaceAll("\\D+", " ").trim().split(" ")[0]);
      assertTrue("brightness never goes down on the way up: " + sent, value >= last);
      last = value;
    }
    assertTrue("few packets: one per change, not one per step: " + sent.size(), sent.size() < 160);
    home.assertOneCommandASecond();
    assertTrue("the lamp nobody picked: " + home.to(DESK), home.to(DESK).isEmpty());
    assertFalse(desk.on);
  }

  @Test
  public void aSkipPutsTheLampBackAsItWas() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.SUNRISE);
    sunrise(0, .6f);
    assertTrue(bed.on);
    Lights.restore(app);
    home.advance(10_000);
    assertFalse("off again", bed.on);
    assertEquals("its own colour back", 139, bed.r);
    assertEquals(255, bed.b);
    assertEquals(100, bed.brightness);
    int sent = home.sent.size();
    Lights.restore(app);
    home.advance(10_000);
    assertEquals("a second restore has nothing to do", sent, home.sent.size());
  }

  @Test
  public void aRestoreBeforeTheLampJoinedSendsNothing() {
    lamp("AA:01", BED, Lights.SUNRISE);
    sunrise(0, .3f);
    Lights.restore(app);
    home.advance(10_000);
    assertTrue(home.sent.isEmpty());
  }

  // Review Focus 1 and 3: a light that never answers, and one that stops answering halfway.
  @Test
  public void aLightThatNeverAnswersStillGetsTheRampAndIsSwitchedOffAfterASkip() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.SUNRISE);
    bed.silent = true;
    sunrise(.4f, .5f);
    assertTrue("sent anyway, in case it hears: " + commands(BED), commands(BED).contains(turn(1)));
    bed.silent = false;
    Lights.restore(app);
    home.advance(10_000);
    assertFalse("nobody knows how it was: off is the guess for a dark room", bed.on);
  }

  @Test
  public void aLightThatStopsAnsweringHalfwayDoesNotStopTheOther() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.SUNRISE);
    PretendLights.Lamp desk = lamp("AA:02", DESK, Lights.SUNRISE);
    sunrise(0, .6f);
    bed.silent = true;
    sunrise(.605f, 1);
    home.advance(10_000);
    assertTrue(desk.on);
    assertEquals(100, desk.brightness);
    assertEquals(2700, desk.kelvin);
    assertTrue("the silent one is still sent to", commands(BED).size() > 4);
    home.assertOneCommandASecond();
  }

  @Test
  public void nightAndReadFollowTheLightScreen() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.LAMP);
    Lights.lamp(app, .2f);
    home.advance(5000);
    assertTrue(bed.on);
    assertEquals(20, bed.brightness);
    assertEquals(0, bed.kelvin);
    assertEquals("a warm amber glow", 0xFF, bed.r);
    Lights.lamp(app, 1);
    home.advance(5000);
    assertEquals(100, bed.brightness);
    assertEquals(2700, bed.kelvin);
    Lights.restore(app);
    home.advance(5000);
    assertFalse("put back when the screen closes", bed.on);
    assertEquals(139, bed.r);
  }

  @Test
  public void theWindDownDimsToOffLeavesAnOffLightAloneAndIsNotUndone() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.WIND_DOWN);
    bed.on = true;
    bed.brightness = 80;
    PretendLights.Lamp desk = lamp("AA:02", DESK, Lights.WIND_DOWN);
    Lights.windDown(app, 0);
    home.advance(5000);
    int last = 101;
    for (float p = .05f; p < 1; p += .05f) {
      Lights.windDown(app, p);
      home.advance(30_000);
      assertTrue("dims as it goes: " + bed.brightness, bed.brightness <= last);
      last = bed.brightness;
    }
    assertTrue(bed.on);
    assertTrue("low by the end: " + bed.brightness, bed.brightness <= 8);
    Lights.windDown(app, 1);
    home.advance(5000);
    assertFalse("dark at the end", bed.on);
    assertTrue("a light that was off is left alone: " + commands(DESK), commands(DESK).isEmpty());
    Lights.restore(app); // the light screen closing at the end of a wind-down
    home.advance(5000);
    assertFalse("and stays dark", bed.on);
    home.assertOneCommandASecond();
  }

  @Test
  public void aCancelledWindDownPutsTheLightBack() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.WIND_DOWN);
    bed.on = true;
    bed.brightness = 80;
    Lights.windDown(app, 0);
    home.advance(5000);
    Lights.windDown(app, .5f);
    home.advance(5000);
    assertTrue(bed.brightness < 80);
    Lights.restore(app);
    home.advance(5000);
    assertTrue(bed.on);
    assertEquals(80, bed.brightness);
  }

  @Test
  public void lightsOffSaysItTwiceAndAgainWhenTheLightStillSaysOn() {
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.OFF);
    PretendLights.Lamp desk = lamp("AA:02", DESK, null);
    bed.on = desk.on = true;
    bed.dropNext = 2;
    Lights.allOff(app);
    home.advance(1500);
    assertTrue("both copies lost", bed.on);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
    home.advance(5000);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    home.advance(5000);
    assertFalse("asked again and switched off", bed.on);
    assertTrue("only the lights picked for it", desk.on);
  }

  @Test
  public void blinkFlashesAndPutsTheLevelBack() {
    PretendLights.Lamp bed = lamp("AA:01", BED, null);
    bed.on = true;
    bed.brightness = 60;
    Boolean[] answered = {null};
    Lights.blink(app, "AA:01", ok -> answered[0] = ok);
    home.advance(5000);
    assertEquals(Boolean.TRUE, answered[0]);
    assertEquals(Arrays.asList(brightness(5), brightness(60), brightness(60)), commands(BED));
    bed.silent = true;
    Lights.blink(app, "AA:01", ok -> answered[0] = ok);
    home.advance(5000);
    assertEquals("not reachable", Boolean.FALSE, answered[0]);
  }

  @Test
  public void roomsAndPicksAreKept() {
    assertTrue(Lights.addRoom(app, "Room B"));
    assertTrue(Lights.addRoom(app, " Room A "));
    assertFalse("no twins", Lights.addRoom(app, "room b"));
    assertFalse("no blanks", Lights.addRoom(app, "  "));
    assertEquals(Arrays.asList("Room B", "Room A"), Lights.rooms(app));
    home.remembered("AA:01", "H61A0", BED, "Lamp", "Room B");
    Lights.removeRoom(app, "Room B");
    assertEquals(Arrays.asList("Room A"), Lights.rooms(app));
    assertEquals("its lights have no room now", "", home.client.light("AA:01").room);
    Lights.pick(app, Lights.SUNRISE, "AA:01", true);
    Lights.pick(app, Lights.SUNRISE, "AA:01", true);
    assertEquals(Arrays.asList("AA:01"), Lights.picked(app, Lights.SUNRISE));
    home.client.forget("AA:01");
    assertTrue("a forgotten light drops out", Lights.picked(app, Lights.SUNRISE).isEmpty());
  }

  // ---- the alarm, with a light that never answers (Review Focus 1)

  private static void lampsDone() throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    RingActivity.lamp(done::countDown);
    assertTrue("the lamp thread is free", done.await(5, TimeUnit.SECONDS));
  }

  @Test(timeout = 30_000)
  public void theAlarmRingsOnTimeWithAPickedLightThatNeverAnswers() throws Exception {
    Echo.useBundledFont();
    PretendLights.Lamp bed = lamp("AA:01", BED, Lights.SUNRISE);
    bed.silent = true;
    long trigger = 0;
    RingActivity ring = null;
    for (long ahead : new long[] {400, 1500, 5000}) {
      trigger = System.currentTimeMillis() + ahead;
      Intent i = new Intent(app, RingActivity.class).putExtra("mode", "alarm").putExtra("trigger", trigger);
      ActivityController<RingActivity> c = Robolectric.buildActivity(RingActivity.class, i);
      c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
      rings.add(c);
      ring = c.setup().get();
      if (ring.state() == RingActivity.DAWN) break;
      c.pause().stop().destroy();
    }
    assertEquals(RingActivity.DAWN, ring.state());
    lampsDone();
    assertTrue("the light was asked how it is", home.asked > 0);
    Thread.sleep(Math.max(0, trigger - System.currentTimeMillis()) + 5);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(260));
    assertTrue("the alarm rings at its time", ring.ringing());
    lampsDone();
    home.advance(30_000); // the light's silence plays out after the ring
    assertTrue("and the ramp was still sent: " + commands(BED), commands(BED).contains(white(2700)));
    ring.stopRinging();
  }
}
