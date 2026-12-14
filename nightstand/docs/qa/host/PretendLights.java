package os.nightstand.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Looper;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import org.json.JSONException;
import org.json.JSONObject;
import org.robolectric.Shadows;

/**
 * Pretend Govee lights on a clock the test winds by hand (docs/research/home-control.md, section
 * 9.4), so a 30-minute routine runs in a blink. Host tests only: nothing here opens a socket.
 * {@code new PretendLights(app)} takes the place of the real network and builds {@link #client}
 * on its clock; {@link #close} puts everything back. Ids and addresses are made up.
 *
 * <p>The cases of section 9.4: no answer or off at the wall = {@code silent}; a late answer =
 * {@code replyAfterMs}; a changed address = set {@code address}; status that lags a command =
 * {@code lagMs}; changed by hand = set the lamp's fields; lost commands = {@code dropNext}; a
 * missing field = {@code leaveOut}; junk on the port = {@link #junk}; a duplicate answer =
 * {@code repeats}; a scene running needs nothing: status keeps saying the last plain colour.
 * {@link #sent} is the log of every packet with its time.
 */
final class PretendLights implements HomeNet.Transport, GoveeLights.Clock, AutoCloseable {
  static final String GROUP = "239.255.255.250";

  /** One pretend light. Change its fields by hand to play "someone used the Govee app". */
  static final class Lamp {
    final String id, sku;
    /** Where it answers: "10.20.30.41", or "10.20.30.41:4013" for one that takes everything on one port. Change it to move the light. */
    String address;
    boolean on = true;
    int brightness = 100, r = 139, g = 0, b = 255, kelvin = 0;
    /** Unplugged at the wall: hears nothing, says nothing, keeps its state. */
    boolean silent;
    /** Loses this many control commands on the way. */
    int dropNext;
    /** How long an answer takes. Above 1500 it is a late answer. */
    long replyAfterMs = 50;
    /** Status keeps the old values this long after a command, as real lights do. */
    long lagMs;
    /** A status field the answer leaves out: onOff, brightness, color or colorTemInKelvin. */
    String leaveOut;
    /** 2 = every answer arrives twice. */
    int repeats = 1;
    private int[] shown;
    private long laggingUntil;

    Lamp(String id, String sku, String address) {
      this.id = id;
      this.sku = sku;
      this.address = address;
    }

    String host() {
      int colon = address.indexOf(':');
      return colon < 0 ? address : address.substring(0, colon);
    }

    private int ownPort() {
      int colon = address.indexOf(':');
      return colon < 0 ? 0 : Integer.parseInt(address.substring(colon + 1));
    }

    private boolean hears(String host, int port) {
      if (silent) return false;
      if (GROUP.equals(host)) return port == GoveeLights.SCAN_PORT;
      if (!host().equals(host)) return false;
      return ownPort() != 0 ? port == ownPort() : port == GoveeLights.SCAN_PORT || port == GoveeLights.COMMAND_PORT;
    }

    private int[] live() {
      return new int[] {on ? 1 : 0, brightness, r, g, b, kelvin};
    }

    /** What a real light does with one packet: change, answer, or ignore. Returns the answer or null. */
    private String hear(String text, int port, long now) {
      JSONObject msg, data;
      try {
        msg = new JSONObject(text).getJSONObject("msg");
        data = msg.getJSONObject("data");
      } catch (JSONException junk) {
        return null;
      }
      String cmd = msg.optString("cmd");
      boolean scanPort = ownPort() != 0 || port == GoveeLights.SCAN_PORT;
      boolean commandPort = ownPort() != 0 || port == GoveeLights.COMMAND_PORT;
      if (cmd.equals("scan")) {
        return !scanPort ? null : "{\"msg\":{\"cmd\":\"scan\",\"data\":{\"ip\":\"" + host() + "\",\"device\":\"" + id
            + "\",\"sku\":\"" + sku + "\",\"bleVersionHard\":\"1.00.00\",\"bleVersionSoft\":\"1.00.00\","
            + "\"wifiVersionHard\":\"1.00.00\",\"wifiVersionSoft\":\"1.00.00\"}}}";
      }
      if (!commandPort) return null;
      if (cmd.equals("devStatus")) return status(now < laggingUntil ? shown : live());
      Integer value = whole(data, "value", 0, 100);
      JSONObject rgb = data.optJSONObject("color");
      Integer red = whole(rgb, "r", 0, 255), green = whole(rgb, "g", 0, 255), blue = whole(rgb, "b", 0, 255);
      Integer warmth = whole(data, "colorTemInKelvin", 0, 20000);
      boolean valid = cmd.equals("turn") ? value != null && value <= 1
          : cmd.equals("brightness") ? value != null && value >= 1
          : cmd.equals("colorwc") && red != null && green != null && blue != null && warmth != null;
      if (!valid) return null;
      if (dropNext > 0) {
        dropNext--;
        return null;
      }
      if (lagMs > 0) {
        if (now >= laggingUntil) shown = live();
        laggingUntil = now + lagMs;
      }
      if (cmd.equals("turn")) on = value == 1;
      else if (cmd.equals("brightness")) brightness = value;
      else if (warmth > 0) {
        kelvin = warmth;
        r = g = b = 0;
      } else {
        kelvin = 0;
        r = red;
        g = green;
        b = blue;
      }
      return null;
    }

    private static Integer whole(JSONObject from, String key, int least, int most) {
      Object value = from == null ? null : from.opt(key);
      return value instanceof Integer && (int) value >= least && (int) value <= most ? (Integer) value : null;
    }

    private String status(int[] s) {
      StringBuilder data = new StringBuilder();
      if (!"onOff".equals(leaveOut)) data.append("\"onOff\":").append(s[0]).append(',');
      if (!"brightness".equals(leaveOut)) data.append("\"brightness\":").append(s[1]).append(',');
      if (!"color".equals(leaveOut))
        data.append("\"color\":{\"r\":").append(s[2]).append(",\"g\":").append(s[3]).append(",\"b\":").append(s[4]).append("},");
      if (!"colorTemInKelvin".equals(leaveOut)) data.append("\"colorTemInKelvin\":").append(s[5]).append(',');
      if (data.length() > 0) data.setLength(data.length() - 1);
      return "{\"msg\":{\"cmd\":\"devStatus\",\"data\":{" + data + "}}}";
    }
  }

  /** One packet the app put on the network, with the time it left. */
  static final class Sent {
    final long at;
    final String host, text;
    final int port, listenPort, windowMs;
    /** The Wi-Fi multicast lock was held. */
    final boolean locked;

    Sent(long at, String host, int port, String text, int listenPort, int windowMs, boolean locked) {
      this.at = at;
      this.host = host;
      this.port = port;
      this.text = text;
      this.listenPort = listenPort;
      this.windowMs = windowMs;
      this.locked = locked;
    }

    /** turn, brightness, colorwc, devStatus or scan. */
    String cmd() {
      try {
        return new JSONObject(text).getJSONObject("msg").getString("cmd");
      } catch (JSONException impossible) {
        throw new AssertionError(text, impossible);
      }
    }

    boolean control() {
      return Arrays.asList("turn", "brightness", "colorwc").contains(cmd());
    }

    @Override public String toString() {
      return at + " " + host + ":" + port + " " + text;
    }
  }

  private static final class Task {
    final long at, order;
    final Runnable work;

    Task(long at, long order, Runnable work) {
      this.at = at;
      this.order = order;
      this.work = work;
    }
  }

  private static final class Arrival {
    final long at;
    final String from;
    final byte[] data;

    Arrival(long at, String from, byte[] data) {
      this.at = at;
      this.from = from;
      this.data = data;
    }
  }

  final List<Lamp> lamps = new ArrayList<>();
  /** Every packet the app sent, in order. */
  final List<Sent> sent = new ArrayList<>();
  /** A client that works on this clock against these lights. */
  final GoveeLights client;
  /** The time, in ms. Only {@link #advance} and a wait on the pretend network move it. */
  long now;
  /** How many pieces of work the client has queued for the network thread. */
  int asked;
  /** Wi-Fi down: every send fails at once. */
  boolean offline;
  private final Context app;
  private final PriorityQueue<Task> tasks =
      new PriorityQueue<>(Comparator.<Task>comparingLong(t -> t.at).thenComparingLong(t -> t.order));
  private final List<Arrival> air = new ArrayList<>();
  private long order;

  PretendLights(Context app) {
    this.app = app;
    HomeNet.transport = this;
    client = new GoveeLights(app, this);
    GoveeLights.shared = client;
  }

  @Override public void close() {
    HomeNet.transport = HomeNet.REAL;
    GoveeLights.shared = null;
  }

  Lamp add(String id, String sku, String address) {
    Lamp lamp = new Lamp(id, sku, address);
    lamps.add(lamp);
    return lamp;
  }

  /** Adds a lamp and has the client remember it under that name, as Settings would. */
  Lamp remembered(String id, String sku, String address, String name, String room) {
    client.remember(new GoveeLights.Light(id, sku, address, name, room));
    return add(id, sku, address);
  }

  /** Something that is not an answer turns up on port 4002 this long from now. */
  void junk(long afterMs, String from, byte[] data) {
    air.add(new Arrival(now + afterMs, from, data));
  }

  void junk(long afterMs, String from, String text) {
    junk(afterMs, from, text.getBytes(StandardCharsets.UTF_8));
  }

  /** Lets this much time pass: the client's queued work runs in order and answers reach the main thread. */
  void advance(long ms) {
    long target = now + ms;
    while (true) {
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      Task next = tasks.peek();
      if (next == null || next.at > Math.max(target, now)) break;
      tasks.poll();
      now = Math.max(now, next.at);
      next.work.run();
    }
    now = Math.max(now, target);
  }

  /** The packets sent to one address (or to the search group), in order. */
  List<Sent> to(String host) {
    List<Sent> packets = new ArrayList<>();
    for (Sent packet : sent) if (packet.host.equals(host)) packets.add(packet);
    return packets;
  }

  /** "at text" for each packet to that address: easy to compare in one assertion. */
  List<String> log(String host) {
    List<String> lines = new ArrayList<>();
    for (Sent packet : to(host)) lines.add(packet.at + " " + packet.text);
    return lines;
  }

  /** The rule every routine must keep: no light is sent two control commands inside one second. */
  void assertOneCommandASecond() {
    Map<String, Long> last = new HashMap<>();
    for (Sent packet : sent) {
      if (!packet.control()) continue;
      String light = packet.host + ":" + packet.port;
      Long before = last.put(light, packet.at);
      assertTrue("two commands inside a second: " + packet, before == null || packet.at - before >= GoveeLights.GAP_MS);
    }
  }

  @Override public long now() {
    return now;
  }

  @Override public void run(long delayMs, Runnable task) {
    asked++;
    tasks.add(new Task(now + delayMs, order++, task));
  }

  /** The pretend network: sends reach the lamps, answers come back on port 4002, and waiting moves the clock. */
  @Override public void search(String host, int port, byte[] packet, int sends, int listenPort, int windowMs, HomeNet.Reply reply)
      throws IOException {
    if (offline) throw new IOException("Network is unreachable");
    long start = now, end = start + windowMs, gap = sends > 1 ? Math.min(1000, windowMs / sends) : 0;
    boolean locked =
        Shadows.shadowOf((WifiManager) app.getSystemService(Context.WIFI_SERVICE)).getActiveLockCount() > 0;
    String text = new String(packet, StandardCharsets.UTF_8);
    air.removeIf(arrival -> arrival.at < start); // nobody was listening when these arrived
    for (int out = 0; ; ) {
      long sendAt = out < sends ? start + out * gap : Long.MAX_VALUE;
      Arrival next = null;
      for (Arrival arrival : air) if (next == null || arrival.at < next.at) next = arrival;
      long arriveAt = next != null && listenPort == GoveeLights.REPLY_PORT ? next.at : Long.MAX_VALUE;
      if (Math.min(sendAt, arriveAt) > end) break;
      if (sendAt <= arriveAt) {
        now = Math.max(now, sendAt);
        sent.add(new Sent(now, host, port, text, listenPort, windowMs, locked));
        for (Lamp lamp : lamps) {
          String answer = lamp.hears(host, port) ? lamp.hear(text, port, now) : null;
          for (int copy = 0; answer != null && copy < lamp.repeats; copy++)
            air.add(new Arrival(now + lamp.replyAfterMs, lamp.host(), answer.getBytes(StandardCharsets.UTF_8)));
        }
        out++;
      } else {
        air.remove(next);
        now = Math.max(now, next.at);
        if (reply == null) continue;
        byte[] buffer = new byte[4096]; // like the real socket: the packet is only the first `length` bytes
        Arrays.fill(buffer, (byte) '}');
        int length = Math.min(next.data.length, buffer.length); // a longer datagram is cut off
        System.arraycopy(next.data, 0, buffer, 0, length);
        reply.packet(InetAddress.getByName(next.from), buffer, length);
        if (reply.done()) return;
      }
    }
    now = Math.max(now, end);
  }
}
