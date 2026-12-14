package os.nightstand.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Govee lights over the home Wi-Fi ("LAN control"): no account, no key, nothing leaves the house.
 * A light is remembered by its own id, so one whose address changed is found again. Every call
 * returns at once: the network work runs on {@link HomeNet#io} and answers arrive on the main
 * thread. On a unit where nothing is set up only {@link #find} and {@link #add} (a person tapping
 * in Settings) reach the network: every other call sends nothing, takes no lock, starts no thread.
 */
final class GoveeLights {
  static final String GROUP = "239.255.255.250";
  /** Scans go to 4001, lights answer to our 4002, commands and status go to 4003. */
  static final int SCAN_PORT = 4001, REPLY_PORT = 4002, COMMAND_PORT = 4003;
  /** How long Find listens, how long a lost light is looked for, how long a status answer may take. */
  static final int FIND_MS = 8000, SEEK_MS = 3000, STATUS_MS = 1500;
  /** One command a second per light at most. A lost light is looked for once a minute at most. */
  static final long GAP_MS = 1000, SEEK_EVERY_MS = 60_000;
  private static final String PREFS = "lights", KEY = "govee";
  private static final byte[] SCAN = bytes("{\"msg\":{\"cmd\":\"scan\",\"data\":{\"account_topic\":\"reserve\"}}}");
  private static final byte[] STATUS = bytes("{\"msg\":{\"cmd\":\"devStatus\",\"data\":{}}}");

  /** When the client's work runs: HomeNet's one thread on the real clock, or a clock a test winds by hand. */
  interface Clock {
    /** Milliseconds from any fixed start. */
    long now();

    void run(long delayMs, Runnable task);
  }

  /** One remembered light: its own id and model, where it last answered, and what the person called it. */
  static final class Light {
    final String id, sku, address, name, room;

    Light(String id, String sku, String address, String name, String room) {
      this.id = text(id);
      this.sku = text(sku);
      this.address = text(address);
      this.name = text(name);
      this.room = text(room);
    }

    Light named(String name, String room) {
      return new Light(id, sku, address, name, room);
    }

    private static String text(String value) {
      return value == null ? "" : value;
    }
  }

  /** What a light said about itself; -1 where it did not say. */
  static final class State {
    /** on: 1 or 0. brightness: 0 to 100. color: 0xRRGGBB. kelvin: 0 = showing its colour, above 0 = white that warm. */
    final int on, brightness, color, kelvin;

    State(int on, int brightness, int color, int kelvin) {
      this.on = on;
      this.brightness = brightness;
      this.color = color;
      this.kelvin = kelvin;
    }

    boolean isOn() {
      return on == 1;
    }

    /** White above 0 K means white, and the colour values are unused, not black. */
    boolean isWhite() {
      return kelvin > 0;
    }
  }

  /** A home address the app may send to: numbers only, so no name is ever looked up, and nothing beyond the home. */
  private static final class Place {
    private static final Pattern FORM =
        Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?::(\\d{1,5}))?");
    final String host;
    /** 0 = the protocol's own ports. A port typed after a colon takes scans, commands and status alike. */
    final int port;

    private Place(String host, int port) {
      this.host = host;
      this.port = port;
    }

    static Place of(String address) {
      Matcher form = FORM.matcher(address == null ? "" : address.trim());
      if (!form.matches()) return null;
      byte[] numbers = new byte[4];
      for (int i = 0; i < 4; i++) {
        int number = Integer.parseInt(form.group(i + 1));
        if (number > 255) return null;
        numbers[i] = (byte) number;
      }
      int port = form.group(5) == null ? 0 : Integer.parseInt(form.group(5));
      if (form.group(5) != null && (port < 1 || port > 65535)) return null;
      try {
        InetAddress home = InetAddress.getByAddress(numbers);
        if (!home.isSiteLocalAddress() && !home.isLinkLocalAddress() && !home.isLoopbackAddress()) return null;
        return new Place(home.getHostAddress(), port);
      } catch (UnknownHostException impossible) {
        return null;
      }
    }

    int port(int usual) {
      return port == 0 ? usual : port;
    }

    /** The form that is remembered. */
    String text() {
      return port == 0 ? host : host + ":" + port;
    }
  }

  private static final class Command {
    final String kind;
    final byte[] packet;
    boolean twice;

    Command(String kind, byte[] packet, boolean twice) {
      this.kind = kind;
      this.packet = packet;
      this.twice = twice;
    }
  }

  /** One light's waiting commands. Touched on the network thread only. */
  private static final class Line {
    final List<Command> waiting = new ArrayList<>();
    long freeAt = Long.MIN_VALUE;
    boolean timed;
  }

  private static final Clock REAL = new Clock() {
    @Override public long now() {
      return System.nanoTime() / 1_000_000L;
    }

    @Override public void run(long delayMs, Runnable task) {
      HomeNet.io().schedule(task, delayMs, TimeUnit.MILLISECONDS);
    }
  };

  /** Tests put their own client here; null means the real one is made on first use. */
  static volatile GoveeLights shared;

  private final Context app;
  private final Clock clock;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Map<String, Line> lines = new HashMap<>(); // network thread only
  private Map<String, Light> lights; // guarded by this; null until first read
  private boolean sought; // network thread only, with soughtAt
  private long soughtAt;

  GoveeLights(Context app, Clock clock) {
    this.app = app.getApplicationContext();
    this.clock = clock;
  }

  /** The one client. Making it starts nothing. */
  static GoveeLights of(Context c) {
    GoveeLights client = shared;
    if (client != null) return client;
    synchronized (GoveeLights.class) {
      if (shared == null) shared = new GoveeLights(c, REAL);
      return shared;
    }
  }

  // Remembered lights: the app's private storage, any thread, never the network.

  /** A copy, in the order the lights were first remembered. Empty on a unit where nothing is set up. */
  synchronized List<Light> saved() {
    load();
    return new ArrayList<>(lights.values());
  }

  /** The remembered light with that id, or null. */
  synchronized Light light(String id) {
    load();
    return lights.get(id);
  }

  /** Adds a light, or replaces the one with the same id (a new name, room or address). */
  synchronized void remember(Light light) {
    if (light.id.isEmpty()) return;
    load();
    lights.put(light.id, light);
    save();
  }

  synchronized void forget(String id) {
    load();
    if (lights.remove(id) != null) save();
  }

  // Setup. Both answer on the main thread.

  /** Find lights: three scans, 8 s. Gives every light that answered; a remembered one comes with its name and room. */
  void find(Consumer<List<Light>> found) {
    clock.run(0, () -> {
      List<Light> answered = new ArrayList<>();
      for (Light heard : scan(FIND_MS, null).values()) {
        Light known = light(heard.id);
        answered.add(known != null ? known : heard);
      }
      main.post(() -> found.accept(answered));
    });
  }

  /** Add by address, for a network where a search does not reach the light. Null: nothing answered, or not a home address. */
  void add(String address, Consumer<Light> found) {
    Place to = Place.of(address);
    if (to == null) {
      main.post(() -> found.accept(null));
      return;
    }
    clock.run(0, () -> {
      Light[] heard = {null};
      try {
        HomeNet.transport.search(to.host, to.port(SCAN_PORT), SCAN, 2, REPLY_PORT, STATUS_MS, new HomeNet.Reply() {
          @Override public void packet(InetAddress from, byte[] data, int length) {
            if (heard[0] == null && to.host.equals(from.getHostAddress())) heard[0] = scanReply(to.text(), data, length);
          }

          @Override public boolean done() {
            return heard[0] != null;
          }
        });
      } catch (IOException | RuntimeException failed) {
        // Wi-Fi off or the port busy: the same as nobody answering.
      }
      Light answer = heard[0];
      if (answer != null) {
        moved(Collections.singletonMap(answer.id, answer));
        Light known = light(answer.id);
        if (known != null) answer = known;
      }
      Light result = answer;
      main.post(() -> found.accept(result));
    });
  }

  // Control. Nothing is sent for an id that is not remembered, or for what the light's model cannot do.
  // twice: for the final command of a routine, which goes out again a second later.

  void power(String id, boolean on, boolean twice) {
    command(id, "turn", "{\"value\":" + (on ? 1 : 0) + "}", twice);
  }

  /** percent is held to 1..100; off is {@link #power}. */
  void brightness(String id, int percent, boolean twice) {
    if (can(id).dim) command(id, "brightness", "{\"value\":" + Math.max(1, Math.min(100, percent)) + "}", twice);
  }

  /** rgb is 0xRRGGBB. */
  void color(String id, int rgb, boolean twice) {
    if (can(id).color) command(id, "colorwc", colorwc(rgb, 0), twice);
  }

  /** kelvin is held inside the model's own range. */
  void white(String id, int kelvin, boolean twice) {
    GoveeModels.Can can = can(id);
    if (can.white) command(id, "colorwc", colorwc(0, Math.max(can.warmest, Math.min(can.coolest, kelvin))), twice);
  }

  /** Asks the light how it is. The answer comes on the main thread within 1.5 s of the question; null = no answer. */
  void status(String id, Consumer<State> reply) {
    if (light(id) == null) {
      main.post(() -> reply.accept(null));
      return;
    }
    clock.run(0, () -> {
      Light light = light(id);
      State state = light == null ? null : ask(light);
      main.post(() -> reply.accept(state));
      if (light != null && state == null) clock.run(0, () -> seek(id));
    });
  }

  /**
   * Puts a light back the way {@link #status} found it: white if it was white, else its colour;
   * then brightness; then on or off. What the light did not say is left alone.
   */
  void restore(String id, State was) {
    if (was == null) return;
    if (was.kelvin > 0) white(id, was.kelvin, true);
    else if (was.color >= 0) color(id, was.color, true);
    if (was.brightness > 0) brightness(id, was.brightness, true);
    if (was.on >= 0) power(id, was.on == 1, true);
  }

  private GoveeModels.Can can(String id) {
    Light light = light(id);
    return GoveeModels.of(light == null ? null : light.sku);
  }

  private static String colorwc(int rgb, int kelvin) {
    return "{\"color\":{\"r\":" + (rgb >> 16 & 255) + ",\"g\":" + (rgb >> 8 & 255) + ",\"b\":" + (rgb & 255)
        + "},\"colorTemInKelvin\":" + kelvin + "}";
  }

  private void command(String id, String kind, String data, boolean twice) {
    if (light(id) == null) return; // not set up: no thread, no packet
    byte[] packet = bytes("{\"msg\":{\"cmd\":\"" + kind + "\",\"data\":" + data + "}}");
    clock.run(0, () -> {
      Line line = lines.computeIfAbsent(id, unused -> new Line());
      line.waiting.removeIf(waiting -> waiting.kind.equals(kind)); // the newer one wins, and goes to the back
      line.waiting.add(new Command(kind, packet, twice));
      pump(id, line);
    });
  }

  /** Sends the light's next waiting command if its second is up; otherwise comes back when it is. */
  private void pump(String id, Line line) {
    if (line.timed || line.waiting.isEmpty()) return;
    long now = clock.now();
    if (now < line.freeAt) {
      line.timed = true;
      clock.run(line.freeAt - now, () -> {
        line.timed = false;
        pump(id, line);
      });
      return;
    }
    Light light = light(id);
    if (light == null) { // forgotten while it waited
      line.waiting.clear();
      return;
    }
    Command next = line.waiting.get(0);
    if (next.twice) next.twice = false; // stays first in line: its second copy goes out next
    else line.waiting.remove(0);
    send(light, next.packet);
    line.freeAt = clock.now() + GAP_MS;
    pump(id, line);
  }

  private void send(Light light, byte[] packet) {
    Place to = Place.of(light.address);
    if (to == null) return;
    try {
      HomeNet.transport.search(to.host, to.port(COMMAND_PORT), packet, 1, 0, 0, null);
    } catch (IOException | RuntimeException lost) {
      // Lights never acknowledge a command, so a failed send is one more lost packet.
    }
  }

  /** One question to the remembered address; the first answer from that address counts. */
  private State ask(Light light) {
    Place to = Place.of(light.address);
    if (to == null) return null;
    State[] state = {null};
    try {
      HomeNet.transport.search(to.host, to.port(COMMAND_PORT), STATUS, 1, REPLY_PORT, STATUS_MS, new HomeNet.Reply() {
        @Override public void packet(InetAddress from, byte[] data, int length) {
          if (state[0] == null && to.host.equals(from.getHostAddress())) state[0] = statusReply(data, length);
        }

        @Override public boolean done() {
          return state[0] != null;
        }
      });
    } catch (IOException | RuntimeException failed) {
      // Wi-Fi off or the port busy: the same as no answer.
    }
    return state[0];
  }

  /** A light did not answer: look for it by id, in case its address changed. */
  private void seek(String id) {
    if (sought && clock.now() - soughtAt < SEEK_EVERY_MS) return;
    scan(SEEK_MS, id);
  }

  /** Three scans to the whole home network. A remembered light that answers from a new address is moved there. */
  private Map<String, Light> scan(int windowMs, String until) {
    Map<String, Light> heard = new LinkedHashMap<>();
    sought = true;
    soughtAt = clock.now();
    try {
      HomeNet.search(app, GROUP, SCAN_PORT, SCAN, 3, REPLY_PORT, windowMs, new HomeNet.Reply() {
        @Override public void packet(InetAddress from, byte[] data, int length) {
          Light light = scanReply(from.getHostAddress(), data, length);
          if (light != null) heard.put(light.id, light);
        }

        @Override public boolean done() {
          return until != null && heard.containsKey(until);
        }
      });
    } catch (IOException | RuntimeException failed) {
      // Wi-Fi off or the port busy: the same as nobody answering.
    }
    moved(heard);
    return heard;
  }

  private synchronized void moved(Map<String, Light> heard) {
    load();
    boolean changed = false;
    for (Light now : heard.values()) {
      Light known = lights.get(now.id);
      if (known != null && !known.address.equals(now.address)) {
        lights.put(known.id, new Light(known.id, now.sku.isEmpty() ? known.sku : now.sku, now.address, known.name, known.room));
        changed = true;
      }
      // An address belongs to the light that answers there: one remembered there that did not answer has moved,
      // and is looked for by its id.
      for (Light other : new ArrayList<>(lights.values())) {
        if (heard.containsKey(other.id) || !other.address.equals(now.address)) continue;
        lights.put(other.id, new Light(other.id, other.sku, "", other.name, other.room));
        changed = true;
      }
    }
    if (changed) save();
  }

  /** The data of a Govee message of that kind; null for everything else the port hears. */
  private static JSONObject message(String kind, byte[] data, int length) {
    try {
      JSONObject msg = new JSONObject(new String(data, 0, length, StandardCharsets.UTF_8)).getJSONObject("msg");
      return kind.equals(msg.getString("cmd")) ? msg.getJSONObject("data") : null;
    } catch (JSONException | StackOverflowError junk) { // the second: brackets nested thousands deep
      return null;
    }
  }

  /** A light's answer to a scan, as a light at that address; null for anything else. */
  private static Light scanReply(String address, byte[] data, int length) {
    JSONObject said = message("scan", data, length);
    if (said == null || Place.of(address) == null) return null;
    String id = said.optString("device").trim(), sku = said.optString("sku").trim();
    if (id.isEmpty() || id.length() > 64 || sku.length() > 16) return null;
    return new Light(id, sku.toUpperCase(Locale.US), address, "", "");
  }

  private static State statusReply(byte[] data, int length) {
    JSONObject said = message("devStatus", data, length);
    if (said == null) return null;
    int on = said.optInt("onOff", -1), brightness = said.optInt("brightness", -1);
    int kelvin = said.optInt("colorTemInKelvin", -1);
    JSONObject rgb = said.optJSONObject("color");
    int r = channel(rgb, "r"), g = channel(rgb, "g"), b = channel(rgb, "b");
    return new State(on == 0 || on == 1 ? on : -1, brightness >= 0 && brightness <= 100 ? brightness : -1,
        r < 0 || g < 0 || b < 0 ? -1 : r << 16 | g << 8 | b, kelvin >= 0 ? kelvin : -1);
  }

  private static int channel(JSONObject rgb, String name) {
    int value = rgb == null ? -1 : rgb.optInt(name, -1);
    return value >= 0 && value <= 255 ? value : -1;
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private void load() {
    if (lights != null) return;
    lights = new LinkedHashMap<>();
    try {
      JSONArray saved = new JSONArray(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"));
      for (int i = 0; i < saved.length(); i++) {
        JSONObject entry = saved.optJSONObject(i);
        String id = entry == null ? "" : entry.optString("id");
        if (id.isEmpty()) continue;
        lights.put(id, new Light(id, entry.optString("sku"), entry.optString("address"), entry.optString("name"),
            entry.optString("room")));
      }
    } catch (JSONException unreadable) {
      // Reads as no lights; the next change writes a good list.
    }
  }

  private void save() {
    JSONArray all = new JSONArray();
    try {
      for (Light light : lights.values()) {
        all.put(new JSONObject().put("id", light.id).put("sku", light.sku).put("address", light.address)
            .put("name", light.name).put("room", light.room));
      }
    } catch (JSONException impossible) {
      throw new IllegalStateException(impossible);
    }
    app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, all.toString()).commit();
  }
}
