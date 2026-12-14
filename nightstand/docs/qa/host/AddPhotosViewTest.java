package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Looper;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowNetworkCapabilities;

/** The Add photos page with generated photos sent over loopback; no real photo enters tests. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AddPhotosViewTest {
  private Application app;
  private final List<File> firstNew = new ArrayList<>();
  private int done;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    AddPhotosView.pageFile = new File(System.getProperty("assetDir"), AddPhotosView.PAGE);
  }

  /** Wi-Fi whose address is loopback, so the real server is reachable from the test. */
  private void wifi() throws Exception {
    ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
    Network n = cm.getActiveNetwork();
    NetworkCapabilities caps = ShadowNetworkCapabilities.newInstance();
    shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
    shadowOf(cm).setNetworkCapabilities(n, caps);
    LinkProperties link = LinkProperties.class.getConstructor().newInstance();
    LinkAddress address = LinkAddress.class.getConstructor(InetAddress.class, int.class)
        .newInstance(InetAddress.getByName("127.0.0.1"), 8);
    LinkProperties.class.getMethod("addLinkAddress", LinkAddress.class).invoke(link, address);
    shadowOf(cm).setLinkProperties(n, link);
  }

  private AddPhotosView view() {
    AddPhotosView v = new AddPhotosView(app, () -> done++, firstNew::add);
    v.onAttachedToWindow();
    return v;
  }

  private static int post(String url, byte[] body) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(url + "/photo").openConnection();
    c.setDoOutput(true);
    c.setRequestMethod("POST");
    c.setFixedLengthStreamingMode(body.length);
    try (OutputStream out = c.getOutputStream()) {
      out.write(body);
    }
    return c.getResponseCode();
  }

  @Test
  public void showsACodeThatServesTheUploadPage() throws Exception {
    wifi();
    AddPhotosView v = view();
    assertNotNull("server running", v.server);
    String url = v.server.url();
    assertTrue(url, url.startsWith("http://127.0.0.1:"));
    Bitmap code = Echo.save(v, "add-photos");
    assertEquals("white card behind the code", 0xFFFFFFFF, code.getPixel(80, 176));

    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    assertEquals(200, c.getResponseCode());
    String html;
    try (InputStream in = c.getInputStream()) {
      html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    assertTrue(html.contains("accept=\"image/*\" multiple"));
    assertFalse("no outside requests", html.contains("http://") || html.contains("https://") || html.contains("src="));
    assertTrue(v.server.phoneSeen());

    File dir = Files.createTempDirectory("scenes").toFile();
    for (int i = 0; i < 3; i++) {
      assertEquals(200, post(url, Files.readAllBytes(Echo.scene(dir, i + ".jpg", i % 2 == 0, i).toPath())));
    }
    assertEquals(415, post(url, "not a photo".getBytes(StandardCharsets.UTF_8)));
    PhotoLibrary.get(app).rescan().get();
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(3, v.server.received());
    assertEquals(1, v.server.rejected());
    assertEquals(3, PhotoLibrary.get(app).photos().size());
    assertEquals("backdrop gets the first new photo once", 1, firstNew.size());
    Echo.save(v, "add-photos-received");

    EchoScreensTest.tap(v, 1280 - 64 - 110, 800 - 64 - 40);
    assertEquals(1, done);
    UploadServer s = v.server;
    v.onDetachedFromWindow();
    assertFalse("uploads in flight still get their grace", s.closed());
    s.stop();
  }

  @Test
  public void withoutWifiSaysSoAndRetriesOnTap() throws Exception {
    AddPhotosView v = view();
    assertNull(v.server);
    Bitmap b = Echo.save(v, "add-photos-no-wifi");
    assertNotEquals(0xFFFFFFFF, b.getPixel(80, 176));
    wifi();
    EchoScreensTest.tap(v, 280, 380);
    assertNotNull("a tap on the card tries again", v.server);
    v.server.stop();
  }
}
