package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

/** The shared home-network helper. Real sockets here only ever talk to 127.0.0.1. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeNetTest {
  private static final byte[] PING = "ping".getBytes(StandardCharsets.UTF_8);
  private Application app;

  @Before public void start() {
    app = RuntimeEnvironment.getApplication();
  }

  @After public void stop() {
    HomeNet.transport = HomeNet.REAL;
  }

  private int locksHeld() {
    return Shadows.shadowOf((WifiManager) app.getSystemService(Context.WIFI_SERVICE)).getActiveLockCount();
  }

  /** A pretend device on this computer: counts what it hears and sends each packet straight back. */
  private static final class Peer implements AutoCloseable {
    final DatagramSocket socket;
    final AtomicInteger heard = new AtomicInteger();
    volatile boolean answers = true;

    Peer() throws IOException {
      socket = new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
      Thread thread = new Thread(() -> {
        byte[] buffer = new byte[512];
        while (true) {
          DatagramPacket in = new DatagramPacket(buffer, buffer.length);
          try {
            socket.receive(in);
            heard.incrementAndGet();
            if (answers) socket.send(new DatagramPacket(in.getData(), in.getLength(), in.getSocketAddress()));
          } catch (IOException closed) {
            return;
          }
        }
      }, "pretend-peer");
      thread.setDaemon(true);
      thread.start();
    }

    int port() {
      return socket.getLocalPort();
    }

    void waitFor(int count) throws InterruptedException {
      for (int tries = 0; heard.get() < count && tries < 200; tries++) Thread.sleep(10);
      assertEquals(count, heard.get());
    }

    @Override public void close() {
      socket.close();
    }
  }

  private static long msSince(long startNanos) {
    return (System.nanoTime() - startNanos) / 1_000_000L;
  }

  @Test public void aSearchHoldsTheMulticastLockOnlyWhileItRuns() throws Exception {
    int[] held = {-1};
    Object[] passed = new Object[7];
    HomeNet.Reply reply = (from, data, length) -> {};
    HomeNet.transport = (group, port, packet, sends, listenPort, windowMs, r) -> {
      held[0] = locksHeld();
      Object[] now = {group, port, packet, sends, listenPort, windowMs, r};
      System.arraycopy(now, 0, passed, 0, 7);
    };
    assertEquals(0, locksHeld());
    HomeNet.search(app, "239.255.255.250", 4001, PING, 3, 4002, 8000, reply);
    assertEquals("held while the transport runs", 1, held[0]);
    assertEquals("released afterwards", 0, locksHeld());
    assertArrayEquals(new Object[] {"239.255.255.250", 4001, PING, 3, 4002, 8000, reply}, passed);
  }

  @Test public void theLockIsReleasedWhenTheSearchFails() {
    HomeNet.transport = (group, port, packet, sends, listenPort, windowMs, reply) -> {
      throw new IOException("Wi-Fi is off");
    };
    assertThrows(IOException.class,
        () -> HomeNet.search(app, "239.255.255.250", 4001, PING, 3, 4002, 8000, (from, data, length) -> {}));
    assertEquals(0, locksHeld());
    HomeNet.transport = (group, port, packet, sends, listenPort, windowMs, reply) -> {
      throw new IllegalStateException("a bug in a caller's reply");
    };
    assertThrows(IllegalStateException.class,
        () -> HomeNet.search(app, "239.255.255.250", 1900, PING, 2, 0, 3000, (from, data, length) -> {}));
    assertEquals(0, locksHeld());
  }

  @Test public void repliesComeBackOnTheSendingSocket() throws Exception {
    try (Peer peer = new Peer()) {
      byte[][] got = {null};
      InetAddress[] from = {null};
      long start = System.nanoTime();
      HomeNet.REAL.search("127.0.0.1", peer.port(), PING, 2, 0, 5000, new HomeNet.Reply() {
        @Override public void packet(InetAddress sender, byte[] data, int length) {
          got[0] = Arrays.copyOf(data, length);
          from[0] = sender;
        }

        @Override public boolean done() {
          return got[0] != null;
        }
      });
      long took = msSince(start);
      assertArrayEquals(PING, got[0]);
      assertTrue(from[0].isLoopbackAddress());
      assertTrue("stops as soon as the reply says it is done, took " + took + " ms", took < 4000);
      assertEquals("the second send, a second later, never went out", 1, peer.heard.get());
    }
  }

  @Test public void aSilentNetworkStopsAtTheTimeLimit() throws Exception {
    try (Peer peer = new Peer()) {
      peer.answers = false;
      AtomicInteger replies = new AtomicInteger();
      long start = System.nanoTime();
      HomeNet.REAL.search("127.0.0.1", peer.port(), PING, 1, 0, 300, (from, data, length) -> replies.incrementAndGet());
      long took = msSince(start);
      assertEquals(0, replies.get());
      assertTrue("waits out its window, took " + took + " ms", took >= 250);
      assertTrue("and no longer, took " + took + " ms", took < 5000);
    }
  }

  @Test public void aSearchNeverRunsLongerThanTheHardLimit() {
    assertEquals(10_000, HomeNet.LONGEST_MS);
    assertEquals(10_000, HomeNet.window(Integer.MAX_VALUE));
    assertEquals(8000, HomeNet.window(8000));
    assertEquals(0, HomeNet.window(-5));
  }

  @Test public void everySendGoesOutAndAZeroWindowOnlySends() throws Exception {
    try (Peer peer = new Peer()) {
      peer.answers = false;
      HomeNet.REAL.search("127.0.0.1", peer.port(), PING, 3, 0, 300, (from, data, length) -> {});
      peer.waitFor(3);
      long start = System.nanoTime();
      HomeNet.REAL.search("127.0.0.1", peer.port(), PING, 1, 0, 0, null);
      assertTrue("a command with nothing to wait for returns at once", msSince(start) < 2000);
      peer.waitFor(4);
    }
  }

  @Test public void hostTestsCanOnlyReachThisComputer() {
    // Checked first: if this ever stops being true the lines below would send real packets.
    assertEquals("robolectric", Build.FINGERPRINT);
    for (String host : new String[] {"239.255.255.250", "255.255.255.255", "10.20.30.41", "192.0.2.1"})
      assertThrows(host, IOException.class, () -> HomeNet.REAL.search(host, 4001, PING, 1, 0, 0, null));
  }

  @Test public void oneNamedThreadDoesTheWork() throws Exception {
    assertSame(HomeNet.io(), HomeNet.io());
    Thread first = HomeNet.io().submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
    assertEquals("home-net", first.getName());
    assertTrue(first.isDaemon());
    HomeNet.io().execute(() -> {
      throw new IllegalStateException("one task failing");
    });
    assertSame("the thread outlives a failed task", first,
        HomeNet.io().schedule(Thread::currentThread, 20, TimeUnit.MILLISECONDS).get(5, TimeUnit.SECONDS));
  }
}
