package os.nightstand.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Add photos: a full-screen page with a QR code for the phone, three lines of instructions, the
 * live count and thumbnails of what arrived, and Done. The upload server runs while this view is
 * attached, plus UploadServer's grace for uploads in flight.
 */
final class AddPhotosView extends View {
  static final String PAGE = "upload.html";
  private static final int THUMBS = 5;
  private static final long HINT_AFTER_MS = 30_000;
  /** Host tests have no packaged assets, so they point this at the checkout's page instead. */
  static File pageFile;

  private final Runnable onDone;
  private final Consumer<File> onFirstNew;
  private final PhotoLibrary library;
  private final PhotoBackdrop backdrop;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF done = new RectF(), code = new RectF(), thumb = new RectF();
  private final List<Bitmap> thumbs = new ArrayList<>();
  private final Runnable libraryChanged = this::libraryChanged;
  private final Runnable showHint = this::invalidate;
  private Set<String> before = new HashSet<>();
  UploadServer server;
  private QrCode qr;
  private int skippedAtOpen;
  private boolean noWifi, firstShown;
  private long openedAt;

  /**
   * @param onDone runs when Done is tapped; the caller removes this view
   * @param onFirstNew gets the first photo imported this session, for the backdrop to switch to
   */
  AddPhotosView(Context c, Runnable onDone, Consumer<File> onFirstNew) {
    super(c);
    this.onDone = onDone;
    this.onFirstNew = onFirstNew;
    library = PhotoLibrary.get(c);
    backdrop = PhotoBackdrop.get(c);
    setContentDescription("Add photos");
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    backdrop.attach(this);
    library.addListener(libraryChanged);
    before = new HashSet<>();
    for (File f : library.photos()) before.add(f.getName());
    skippedAtOpen = library.skipped();
    open();
  }

  @Override
  protected void onDetachedFromWindow() {
    super.onDetachedFromWindow();
    backdrop.detach(this);
    library.removeListener(libraryChanged);
    main.removeCallbacks(showHint);
    if (server != null) server.finish();
    server = null;
    for (Bitmap b : thumbs) b.recycle();
    thumbs.clear();
  }

  /** A fresh token and server; also how an expired code is renewed with a tap. */
  private void open() {
    if (server != null) server.stop();
    server = null;
    qr = null;
    InetAddress address = wifiAddress(getContext());
    noWifi = address == null;
    if (!noWifi) {
      try {
        UploadServer s = new UploadServer(getContext().getExternalFilesDir("inbox"), page(), this::serverChanged);
        s.start(address);
        qr = QrCode.encode(s.url());
        server = s;
      } catch (IOException | RuntimeException failed) {
        noWifi = true;
      }
    }
    openedAt = System.currentTimeMillis();
    main.removeCallbacks(showHint);
    main.postDelayed(showHint, HINT_AFTER_MS);
    invalidate();
  }

  private byte[] page() throws IOException {
    if (pageFile != null) return java.nio.file.Files.readAllBytes(pageFile.toPath());
    try (InputStream in = getContext().getAssets().open(PAGE)) {
      // InputStream.readAllBytes needs API 33; the Echo runs API 30.
      java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
      return out.toByteArray();
    }
  }

  /** The Echo's IPv4 address on Wi-Fi (or Ethernet), or null when it has none. */
  static InetAddress wifiAddress(Context c) {
    ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
    Network n = cm == null ? null : cm.getActiveNetwork();
    NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
    LinkProperties link = n == null ? null : cm.getLinkProperties(n);
    if (caps == null || link == null) return null;
    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null;
    for (LinkAddress a : link.getLinkAddresses()) if (a.getAddress() instanceof Inet4Address) return a.getAddress();
    return null;
  }

  /** Server thread: import whatever landed (also during the grace after this view has gone), then redraw. */
  private void serverChanged(boolean photoArrived) {
    if (photoArrived) library.rescan();
    main.post(this::invalidate);
  }

  private void libraryChanged() {
    List<File> fresh = new ArrayList<>();
    for (File f : library.photos()) if (!before.contains(f.getName())) fresh.add(f);
    if (!fresh.isEmpty() && !firstShown) {
      firstShown = true;
      onFirstNew.accept(fresh.get(0));
    }
    for (Bitmap b : thumbs) b.recycle();
    thumbs.clear();
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inSampleSize = 8; // 1280 x 800 -> 160 x 100
    // shortcut: decodes up to five small thumbnails on the main thread; move off it if Done ever stutters.
    for (int i = Math.max(0, fresh.size() - THUMBS); i < fresh.size(); i++) {
      Bitmap b = BitmapFactory.decodeFile(fresh.get(i).getPath(), o);
      if (b != null) thumbs.add(b);
    }
    invalidate();
  }

  @Override
  protected void onDraw(Canvas c) {
    float s = getHeight() / 800f, w = getWidth(), left = 568 * s;
    backdrop.drawVeiled(c, getWidth(), getHeight());
    text(c, "Add photos", 64 * s, 104 * s, 48 * s, 600, Look.FG);

    float side = 440 * s;
    code.set(64 * s, 160 * s, 64 * s + side, 160 * s + side);
    UploadServer srv = server;
    boolean expired = srv != null && srv.closed();
    if (qr != null && !expired) {
      // The code stays black on white: phone cameras read that best in a dim room.
      paint.setColor(0xFFFFFFFF);
      c.drawRoundRect(code, 24 * s, 24 * s, paint);
      float module = (side - 32 * s) / (qr.size + 8), x0 = code.left + (side - module * qr.size) / 2,
          y0 = code.top + (side - module * qr.size) / 2;
      paint.setColor(0xFF000000);
      for (int y = 0; y < qr.size; y++) {
        for (int x = 0; x < qr.size; x++) {
          // Overlapping by a hair avoids hairline seams between modules after scaling.
          if (qr.get(x, y)) c.drawRect(x0 + x * module, y0 + y * module, x0 + (x + 1) * module + .5f,
              y0 + (y + 1) * module + .5f, paint);
        }
      }
    } else {
      Glass.draw(c, code, Glass.RADIUS * s, backdrop, true, s);
      String[] lines = noWifi ? new String[] {"Connect the Echo", "to Wi-Fi first.", "Tap to try again."}
          : new String[] {"This code has expired.", "Tap for a new one.", ""};
      centered(c, lines[0], code.centerY() - 20 * s, 30 * s, Look.FG);
      centered(c, lines[1], code.centerY() + 24 * s, 30 * s, noWifi ? Look.FG : Look.MUTED);
      centered(c, lines[2], code.centerY() + 72 * s, 24 * s, Look.MUTED);
    }

    String[] steps = {"Point your phone's camera at the code.", "Open the link and choose photos.",
        "Keep this screen open while they send."};
    for (int i = 0; i < steps.length; i++) {
      float y = (196 + 52 * i) * s;
      text(c, Integer.toString(i + 1), left, y, 28 * s, 600, Look.ACCENT);
      text(c, steps[i], left + 40 * s, y, 28 * s, 400, Look.FG);
    }

    int got = srv == null ? 0 : srv.received();
    int unreadable = (srv == null ? 0 : srv.rejected()) + Math.max(0, library.skipped() - skippedAtOpen);
    text(c, got + (got == 1 ? " photo received" : " photos received"), left, 396 * s, 36 * s, 600, Look.FG);
    float line = 436 * s;
    if (unreadable > 0) {
      text(c, unreadable + " couldn't be read", left, line, 24 * s, 400, Look.MUTED);
      line += 34 * s;
    }
    if (srv != null && srv.full()) {
      text(c, "That's 200 for now. Open Add photos again for more.", left, line, 24 * s, 400, Look.MUTED);
    } else if (srv != null && !srv.phoneSeen() && System.currentTimeMillis() - openedAt >= HINT_AFTER_MS) {
      text(c, "Can't connect? Put your phone on the", left, line, 24 * s, 400, Look.MUTED);
      text(c, "same Wi-Fi as the Echo.", left, line + 32 * s, 24 * s, 400, Look.MUTED);
    }

    float tw = 120 * s, th = 75 * s, gap = 12 * s, ty = 520 * s;
    for (int i = 0; i < thumbs.size(); i++) {
      thumb.set(left + i * (tw + gap), ty, left + i * (tw + gap) + tw, ty + th);
      c.drawBitmap(thumbs.get(i), null, thumb, paint);
    }

    done.set(w - 64 * s - 220 * s, 800 * s - 64 * s - 80 * s, w - 64 * s, 800 * s - 64 * s);
    Glass.draw(c, done, Glass.PILL, backdrop, true, s);
    Look.type(paint, getContext(), 30 * s, 600).setColor(Look.FG);
    paint.setTextAlign(Paint.Align.CENTER);
    c.drawText("Done", done.centerX(), done.centerY() + 11 * s, paint);
    paint.setTextAlign(Paint.Align.LEFT);
  }

  private void text(Canvas c, String t, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    c.drawText(Look.fit(paint, t, getWidth() - x - 64 * getHeight() / 800f), x, y, paint);
  }

  private void centered(Canvas c, String t, float y, float size, int color) {
    Look.type(paint, getContext(), size, 500).setColor(color);
    paint.setTextAlign(Paint.Align.CENTER);
    c.drawText(t, code.centerX(), y, paint);
    paint.setTextAlign(Paint.Align.LEFT);
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
    if (e.getAction() != MotionEvent.ACTION_UP) return super.onTouchEvent(e);
    if (done.contains(e.getX(), e.getY())) {
      onDone.run();
    } else if (code.contains(e.getX(), e.getY()) && (noWifi || (server != null && server.closed()))) {
      open();
    }
    return true;
  }
}
