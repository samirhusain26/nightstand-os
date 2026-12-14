package os.nightstand.app;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;

/**
 * The one way the app talks to things on the home network (the lights): one background
 * thread, one Wi-Fi multicast lock held only while a search runs, and a hard time limit on it.
 */
final class HomeNet {
  /** No search holds the thread longer than this, whatever window a caller asks for. */
  static final int LONGEST_MS = 10_000;

  /** Called on the io thread for every datagram a search hears. */
  interface Reply {
    void packet(InetAddress from, byte[] data, int length);

    /** True once the caller has what it came for: the search stops listening there and then. */
    default boolean done() {
      return false;
    }
  }

  /** What actually sends and listens. Tests replace it to feed canned packets. */
  interface Transport {
    /** {@link HomeNet#search} without the lock: the same arguments, the same blocking. A window of 0 only sends. */
    void search(String group, int port, byte[] packet, int sends, int listenPort, int windowMs, Reply reply)
        throws IOException;
  }

  /** Real datagrams. Tests put this back when they finish. */
  static final Transport REAL = HomeNet::datagrams;

  /** Tests replace this to feed canned packets; production sends real datagrams. */
  static volatile Transport transport = REAL;

  private static ScheduledThreadPoolExecutor io;

  private HomeNet() {}

  /** The one background thread for every home-network call (the lights). Never the UI thread, never the alarm path. */
  static synchronized ScheduledExecutorService io() {
    if (io == null) {
      // The thread itself starts with the first task, so a unit with nothing set up never has one.
      io = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "home-net");
        thread.setDaemon(true);
        return thread;
      });
    }
    return io;
  }

  /**
   * Sends packet to group:port `sends` times, holding the Wi-Fi multicast lock, and hands every datagram that arrives on
   * listenPort (0 = the sending socket's own port) to reply until windowMs has passed. Blocks: call it on io().
   */
  static void search(Context c, String group, int port, byte[] packet, int sends, int listenPort, int windowMs, Reply reply)
      throws IOException {
    WifiManager.MulticastLock lock = lock(c);
    try {
      transport.search(group, port, packet, sends, listenPort, windowMs, reply);
    } finally {
      if (lock != null) lock.release();
    }
  }

  static int window(int windowMs) {
    return Math.max(0, Math.min(windowMs, LONGEST_MS));
  }

  /** Held, or null where it cannot be had: replies come straight to this device, so the search still runs. */
  private static WifiManager.MulticastLock lock(Context c) {
    try {
      WifiManager wifi = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
      if (wifi == null) return null;
      WifiManager.MulticastLock lock = wifi.createMulticastLock("home-net");
      lock.acquire();
      return lock;
    } catch (RuntimeException refused) {
      return null;
    }
  }

  /** One socket on listenPort; send number i leaves i seconds in (sooner in a short window); then it listens. */
  private static void datagrams(String group, int port, byte[] packet, int sends, int listenPort, int windowMs, Reply reply)
      throws IOException {
    InetAddress to = InetAddress.getByName(group);
    // Host tests run on a home network with real lights and speakers on it: off a device, only this computer is reachable.
    if ("robolectric".equals(Build.FINGERPRINT) && !to.isLoopbackAddress())
      throw new IOException("Host tests reach this computer only, not " + group);
    int window = window(windowMs);
    long gap = sends > 1 ? Math.min(1000, window / sends) : 0;
    try (DatagramSocket socket = new DatagramSocket(null)) {
      socket.setReuseAddress(true);
      socket.bind(new InetSocketAddress(listenPort));
      DatagramPacket out = new DatagramPacket(packet, packet.length, to, port);
      byte[] buffer = new byte[4096];
      DatagramPacket in = new DatagramPacket(buffer, buffer.length);
      long start = System.nanoTime();
      for (int sent = 0; ; ) {
        long now = (System.nanoTime() - start) / 1_000_000L;
        if (sent < sends && now >= sent * gap) {
          socket.send(out);
          sent++;
          continue;
        }
        long until = sent < sends ? Math.min(window, sent * gap) : window; // the next send, or the end
        if (now >= until) return;
        socket.setSoTimeout((int) (until - now));
        in.setLength(buffer.length);
        try {
          socket.receive(in);
        } catch (SocketTimeoutException quiet) {
          continue;
        }
        if (reply == null) continue;
        reply.packet(in.getAddress(), in.getData(), in.getLength());
        if (reply.done()) return;
      }
    }
  }
}
