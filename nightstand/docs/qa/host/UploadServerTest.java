package os.nightstand.app;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;

/** The photo drop over real loopback sockets, with synthetic bytes only; no photo enters tests. */
public class UploadServerTest {
  private static final byte[] PAGE = "<!DOCTYPE html><title>drop</title>".getBytes(StandardCharsets.UTF_8);
  private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1, 2, 3};
  private File inbox;
  private UploadServer server;
  private final AtomicInteger changes = new AtomicInteger();
  private String host;
  private int port;

  @Before
  public void start() throws Exception {
    File root = Files.createTempDirectory("drop").toFile();
    inbox = new File(root, "inbox");
    server = new UploadServer(inbox, PAGE, added -> changes.incrementAndGet());
    server.start(InetAddress.getLoopbackAddress());
    URI url = URI.create(server.url());
    host = url.getHost();
    port = url.getPort();
  }

  @After
  public void stop() {
    server.stop();
  }

  /** Raw HTTP so odd requests (no length, a huge claimed length) can be sent as they are. */
  private String[] request(String method, String path, byte[] body, String extraHeaders) throws Exception {
    try (Socket s = new Socket(host, port)) {
      OutputStream out = s.getOutputStream();
      String head = method + " " + path + " HTTP/1.1\r\nHost: echo\r\n" + extraHeaders
          + (body == null ? "" : "Content-Length: " + body.length + "\r\n") + "\r\n";
      out.write(head.getBytes(StandardCharsets.US_ASCII));
      if (body != null) out.write(body);
      out.flush();
      InputStream in = s.getInputStream();
      ByteArrayOutputStream all = new ByteArrayOutputStream();
      in.transferTo(all);
      String response = all.toString(StandardCharsets.UTF_8.name());
      int split = response.indexOf("\r\n\r\n");
      return new String[] {response.substring(9, 12), response.substring(0, split), response.substring(split + 4)};
    }
  }

  private String status(String method, String path, byte[] body) throws Exception {
    return request(method, path, body, "")[0];
  }

  @Test
  public void urlCarriesA128BitTokenOnTheBoundAddress() {
    assertTrue(server.token.matches("[0-9a-f]{32}"));
    assertTrue(server.url().matches("http://127\\.0\\.0\\.1:\\d+/p/[0-9a-f]{32}"));
    assertNotEquals(server.token, new UploadServer(inbox, PAGE, added -> {}).token);
  }

  @Test
  public void onlyTheTokenPathAnswers() throws Exception {
    String t = server.token, wrong = t.substring(0, 31) + (t.charAt(31) == 'a' ? 'b' : 'a');
    String[] page = request("GET", "/p/" + t, null, "");
    assertEquals("200", page[0]);
    assertTrue(page[1].contains("Content-Security-Policy: default-src 'none'"));
    assertTrue(page[1].contains("Cache-Control: no-store"));
    assertEquals(new String(PAGE, StandardCharsets.UTF_8), page[2]);
    assertTrue(server.phoneSeen());
    assertEquals("200", status("GET", "/p/" + t + "?from=qr", null));
    for (String path : new String[] {"/", "/p/", "/p/" + wrong, "/p/" + t + "/", "/p/" + t.toUpperCase(),
        "/p/" + t + "/../" + t, "/p/" + t + "/photo/../../etc/hosts", "/favicon.ico", "/inbox"}) {
      assertEquals(path, "404", status("GET", path, null));
    }
    assertEquals("404", status("POST", "/p/" + wrong + "/photo", JPEG));
    assertEquals("404", status("GET", "/p/" + t + "/photo", null));
    assertEquals("404", status("PUT", "/p/" + t + "/photo", JPEG));
    assertEquals("404", status("POST", "/p/" + t, JPEG));
    assertEquals(0, server.received());
    assertTrue("nothing written by a wrong path", inbox.list() == null || inbox.list().length == 0);
  }

  @Test
  public void photoTypesAreKnownByTheirFirstBytes() {
    assertEquals("jpg", type(JPEG));
    assertEquals("png", type(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13}));
    assertEquals("webp", type(new byte[] {'R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'E', 'B', 'P'}));
    for (String brand : new String[] {"heic", "heix", "mif1", "msf1", "hevc"}) {
      assertEquals(brand, "heic", type(("\0\0\0\030ftyp" + brand).getBytes(StandardCharsets.ISO_8859_1)));
    }
    assertNull("AVIF cannot be decoded on Android 11", type("\0\0\0\030ftypavif".getBytes(StandardCharsets.ISO_8859_1)));
    assertNull(type("\0\0\0\030ftypisom".getBytes(StandardCharsets.ISO_8859_1)));
    assertNull(type("GIF89a......".getBytes(StandardCharsets.ISO_8859_1)));
    assertNull(type("<html><body>".getBytes(StandardCharsets.ISO_8859_1)));
    assertNull(type(new byte[] {'R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'A', 'V', 'E'}));
    assertNull("too short to be sure", UploadServer.photoType(new byte[] {(byte) 0xFF, (byte) 0xD8}, 2));
  }

  private static String type(byte[] b) {
    return UploadServer.photoType(b, b.length);
  }

  @Test
  public void acceptsPhotosIntoTheInboxAndRefusesTheRest() throws Exception {
    String photo = "/p/" + server.token + "/photo";
    String[] ok = request("POST", photo, JPEG, "Content-Type: image/jpeg\r\n");
    assertEquals("200", ok[0]);
    assertTrue(ok[2].contains("\"received\":1"));
    String[] png = request("POST", photo, new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 9}, "");
    assertEquals("200", png[0]);
    String[] text = request("POST", photo, "this is not a photo at all".getBytes(StandardCharsets.UTF_8), "");
    assertEquals("415", text[0]);
    assertEquals("415", status("POST", photo, new byte[0]));
    assertEquals(2, server.received());
    assertEquals(2, server.rejected());
    String[] names = inbox.list();
    java.util.Arrays.sort(names);
    assertEquals(2, names.length);
    assertTrue(names[0], names[0].matches("upload-\\d+-001\\.jpg"));
    assertTrue(names[1], names[1].matches("upload-\\d+-002\\.png"));
    assertArrayEquals(JPEG, Files.readAllBytes(new File(inbox, names[0]).toPath()));
    assertEquals("nothing half-written is left behind", 0, new File(inbox.getParentFile(), "incoming").list().length);
    assertTrue(changes.get() >= 4);
  }

  @Test
  public void refusesOversizeAndUnmeasuredBodies() throws Exception {
    String photo = "/p/" + server.token + "/photo";
    assertEquals("413", request("POST", photo, null, "Content-Length: " + (UploadServer.MAX_BYTES + 1) + "\r\n")[0]);
    assertEquals("411", status("POST", photo, null));
    assertEquals(0, server.received());
    assertEquals(0, inbox.list().length);
  }

  @Test
  public void stopsAtTwoHundredPhotosASession() throws Exception {
    String photo = "/p/" + server.token + "/photo";
    for (int i = 0; i < UploadServer.MAX_FILES; i++) assertEquals("200", status("POST", photo, JPEG));
    assertTrue(server.full());
    String[] over = request("POST", photo, JPEG, "");
    assertEquals("429", over[0]);
    assertTrue(over[2].contains("\"left\":0"));
    assertEquals(UploadServer.MAX_FILES, inbox.list().length);
  }

  @Test
  public void closesWhenIdleAndAfterTheGrace() throws Exception {
    server.idleMs = 1200;
    long start = System.currentTimeMillis();
    while (!server.closed() && System.currentTimeMillis() - start < 6000) Thread.sleep(50);
    assertTrue("idle server closes", server.closed());
    assertRefused();

    UploadServer grace = new UploadServer(inbox, PAGE, added -> {});
    grace.graceMs = 1200;
    grace.start(InetAddress.getLoopbackAddress());
    URI url = URI.create(grace.url());
    host = url.getHost();
    port = url.getPort();
    grace.finish();
    assertEquals("still answers inside the grace", "200", status("GET", "/p/" + grace.token, null));
    start = System.currentTimeMillis();
    while (!grace.closed() && System.currentTimeMillis() - start < 6000) Thread.sleep(50);
    assertTrue(grace.closed());
    assertRefused();
  }

  private void assertRefused() throws Exception {
    try (Socket s = new Socket(host, port)) {
      fail("still listening");
    } catch (ConnectException expected) {
      // Closed.
    }
  }
}
