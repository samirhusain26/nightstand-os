package os.nightstand.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.media.FaceDetector;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * His photos, imported off the UI thread from the inbox (the phone upload page and adb both drop
 * files there), stored as 1280 x 800 JPEGs plus a 320 x 200 lossless pre-blurred copy for the
 * glass. Originals are never kept.
 */
final class PhotoLibrary {
  static final int W = 1280, H = 800, BLUR_W = 320, BLUR_H = 200;
  static final float BAND_TOP = .38f, BAND_BOTTOM = .88f;
  private static final int MAX_LONG_SIDE = 2560;
  private static PhotoLibrary instance;

  private final Context app;
  private final File dir;
  private final SharedPreferences prefs;
  private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "Photo-import");
    t.setDaemon(true);
    return t;
  });
  private final Handler main = new Handler(Looper.getMainLooper());
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
  private volatile int skipped;
  private int cap = 500;

  static synchronized PhotoLibrary get(Context c) {
    Context app = c.getApplicationContext();
    if (instance == null || instance.app != app) instance = new PhotoLibrary(app);
    return instance;
  }

  PhotoLibrary(Context c) {
    app = c.getApplicationContext() == null ? c : c.getApplicationContext();
    dir = new File(app.getFilesDir(), "photos");
    prefs = app.getSharedPreferences("photos", Context.MODE_PRIVATE);
  }

  void setCap(int cap) {
    this.cap = cap;
  }

  /** "<hash>.blur.png"; the legacy "<hash>.blur.jpg" only when that is all that exists. */
  static File blurOf(File photo) {
    File png = blurFile(photo, ".blur.png"), legacy = blurFile(photo, ".blur.jpg");
    return !png.exists() && legacy.exists() ? legacy : png;
  }

  private static File blurFile(File photo, String suffix) {
    String name = photo.getName();
    return new File(photo.getParentFile(), name.substring(0, name.length() - 4) + suffix);
  }

  /** Imports the inbox on the executor; listeners run on the main thread afterwards. */
  Future<?> rescan() {
    return executor.submit(this::scan);
  }

  private void scan() {
    dir.mkdirs();
    boolean changed = false;
    File inbox = app.getExternalFilesDir("inbox");
    File[] pushed = inbox == null ? null : inbox.listFiles();
    if (pushed != null) {
      Arrays.sort(pushed);
      for (File f : pushed) {
        if (!f.isFile()) continue;
        changed |= importOne(() -> new FileInputStream(f));
        f.delete();
      }
    }
    if (changed) trim();
    if (rebuildBlurs() || changed) changed();
  }

  /** Gives every stored photo a PNG blurred copy (old ones were small JPEGs, or a write was cut off). */
  private boolean rebuildBlurs() {
    List<String> hashes;
    synchronized (this) {
      hashes = order();
    }
    boolean rebuilt = false;
    for (String hash : hashes) {
      File photo = new File(dir, hash + ".jpg"), png = blurFile(photo, ".blur.png");
      if (png.exists()) continue;
      Bitmap b = BitmapFactory.decodeFile(photo.getPath());
      if (b == null) continue;
      try {
        writeBlur(b, png);
        blurFile(photo, ".blur.jpg").delete();
        rebuilt = true;
      } catch (IOException | RuntimeException | OutOfMemoryError failed) {
        // Drawn without the blurred copy; the next scan tries again.
      } finally {
        b.recycle();
      }
    }
    return rebuilt;
  }

  /** Three box passes of radius 7 at 320 wide match a 30 px Gaussian at 1280. */
  private static void writeBlur(Bitmap photo, File target) throws IOException {
    Bitmap blur = Bitmap.createScaledBitmap(photo, BLUR_W, BLUR_H, true);
    try {
      int[] px = new int[BLUR_W * BLUR_H];
      blur.getPixels(px, 0, BLUR_W, 0, 0, BLUR_W, BLUR_H);
      blur.setPixels(PhotoMath.blur(px, BLUR_W, BLUR_H, 7, 3), 0, BLUR_W, 0, 0, BLUR_W, BLUR_H);
      write(blur, target);
    } finally {
      blur.recycle();
    }
  }

  private interface Opener {
    InputStream open() throws IOException;
  }

  /** True when a new photo was stored. Anything unreadable counts as skipped, never thrown. */
  private boolean importOne(Opener opener) {
    Bitmap decoded = null, cropped = null;
    try {
      String hash = sha1(opener);
      if (hash == null) throw new IOException("empty file");
      File out = new File(dir, hash + ".jpg");
      if (out.exists()) {
        // A file left behind by a delete whose purge never ran (process died): list it again.
        synchronized (this) {
          List<String> order = order();
          if (order.contains(hash)) return false;
          order.add(hash);
          saveOrder(order);
          return true;
        }
      }
      decoded = decode(opener);
      int[] crop = PhotoMath.crop(decoded.getWidth(), decoded.getHeight(), faces(decoded), W, H, BAND_TOP, BAND_BOTTOM);
      cropped = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
      new Canvas(cropped).drawBitmap(decoded, new Rect(crop[0], crop[1], crop[0] + crop[2], crop[1] + crop[3]),
          new Rect(0, 0, W, H), new Paint(Paint.FILTER_BITMAP_FLAG));
      decoded.recycle();
      decoded = null;
      writeBlur(cropped, blurFile(out, ".blur.png"));
      write(cropped, out);
      synchronized (this) {
        List<String> order = order();
        if (!order.contains(hash)) order.add(hash);
        saveOrder(order);
      }
      return true;
    } catch (Exception | OutOfMemoryError unreadable) {
      skipped++;
      return false;
    } finally {
      for (Bitmap b : new Bitmap[] {decoded, cropped}) if (b != null) b.recycle();
    }
  }

  /**
   * BitmapFactory (JPEG, PNG, WebP and HEIF on API 28+), sampled so the long side is at most
   * 2560, then turned upright from EXIF. ImageDecoder would do both but cannot run in host tests.
   */
  private static Bitmap decode(Opener opener) throws IOException {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    try (InputStream in = opener.open()) {
      BitmapFactory.decodeStream(in, null, o);
    }
    if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("not an image");
    int longSide = Math.max(o.outWidth, o.outHeight), sample = 1;
    while (longSide / sample > MAX_LONG_SIDE) sample *= 2;
    o = new BitmapFactory.Options();
    o.inSampleSize = sample;
    Bitmap b;
    try (InputStream in = opener.open()) {
      b = BitmapFactory.decodeStream(in, null, o);
    }
    if (b == null) throw new IOException("not an image");
    int degrees = 0;
    try (InputStream in = opener.open()) {
      // shortcut: mirrored EXIF orientations are treated as their rotation only; phones rarely write them.
      switch (new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        case ExifInterface.ORIENTATION_ROTATE_90: case ExifInterface.ORIENTATION_TRANSPOSE: degrees = 90; break;
        case ExifInterface.ORIENTATION_ROTATE_180: case ExifInterface.ORIENTATION_FLIP_VERTICAL: degrees = 180; break;
        case ExifInterface.ORIENTATION_ROTATE_270: case ExifInterface.ORIENTATION_TRANSVERSE: degrees = 270; break;
        default: break;
      }
    } catch (IOException | RuntimeException noExif) { /* Upright as stored. */ }
    if (degrees == 0) return b;
    Matrix m = new Matrix();
    m.postRotate(degrees);
    Bitmap upright = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    if (upright != b) b.recycle();
    return upright;
  }

  private static String sha1(Opener opener) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-1");
    long total = 0;
    try (InputStream in = opener.open()) {
      byte[] buffer = new byte[64 * 1024];
      for (int n; (n = in.read(buffer)) > 0; total += n) digest.update(buffer, 0, n);
    }
    if (total == 0) return null;
    StringBuilder hex = new StringBuilder();
    for (byte b : digest.digest()) hex.append(String.format("%02x", b));
    return hex.toString();
  }

  /** Faces as {cx, cy, r} in source pixels; none when the detector is unavailable. */
  private static int[][] faces(Bitmap source) {
    try {
      int w = 640, h = Math.max(2, Math.round(source.getHeight() * 640f / source.getWidth()));
      Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
      new Canvas(small).drawBitmap(source, null, new Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
      FaceDetector.Face[] found = new FaceDetector.Face[5];
      int n = new FaceDetector(w, h, 5).findFaces(small, found);
      small.recycle();
      float scale = source.getWidth() / (float) w;
      int[][] out = new int[n][];
      PointF mid = new PointF();
      for (int i = 0; i < n; i++) {
        found[i].getMidPoint(mid);
        out[i] = new int[] {Math.round(mid.x * scale), Math.round(mid.y * scale),
            Math.round(found[i].eyesDistance() * 1.5f * scale)};
      }
      return out;
    } catch (RuntimeException | LinkageError unavailable) {
      return new int[0][];
    }
  }

  private static void write(Bitmap b, File f) throws IOException {
    File tmp = new File(f.getPath() + ".tmp");
    try (OutputStream out = new FileOutputStream(tmp)) {
      boolean png = f.getName().endsWith(".png");
      if (!b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, png ? 100 : 92, out))
        throw new IOException("encode failed");
    }
    if (!tmp.renameTo(f)) throw new IOException("rename failed");
  }

  private synchronized void trim() {
    List<String> order = order();
    Set<String> hidden = hidden();
    while (order.size() > cap) {
      String oldest = order.remove(0);
      File f = new File(dir, oldest + ".jpg");
      f.delete();
      blurFile(f, ".blur.png").delete();
      blurFile(f, ".blur.jpg").delete();
      hidden.remove(oldest);
    }
    saveOrder(order);
    prefs.edit().putStringSet("hidden", hidden).apply();
  }

  private List<String> order() {
    String saved = prefs.getString("order", "");
    List<String> order = new ArrayList<>();
    for (String hash : saved.split(","))
      if (!hash.isEmpty() && !order.contains(hash) && new File(dir, hash + ".jpg").exists()) order.add(hash);
    return order;
  }

  private void saveOrder(List<String> order) {
    prefs.edit().putString("order", String.join(",", order)).commit();
  }

  private Set<String> hidden() {
    return new HashSet<>(prefs.getStringSet("hidden", new HashSet<>()));
  }

  /** Visible photos, oldest first. */
  synchronized List<File> photos() {
    Set<String> hidden = hidden();
    List<File> out = new ArrayList<>();
    for (String hash : order()) if (!hidden.contains(hash)) out.add(new File(dir, hash + ".jpg"));
    return out;
  }

  /** Every stored photo, hidden ones too, oldest first: the Manage photos grid. */
  synchronized List<File> all() {
    List<File> out = new ArrayList<>();
    for (String hash : order()) out.add(new File(dir, hash + ".jpg"));
    return out;
  }

  synchronized boolean isHidden(File photo) {
    return hidden().contains(hash(photo));
  }

  private static String hash(File photo) {
    return photo.getName().replace(".jpg", "");
  }

  /**
   * Takes the photo out of the library at once; its files go after the Undo window unless the
   * returned undo runs first. shortcut: a process death inside the window leaves the files
   * orphaned on disk (never shown); sweep orphans in scan() if that ever matters.
   */
  synchronized Runnable delete(File photo) {
    String hash = hash(photo);
    List<String> order = order();
    int at = order.indexOf(hash);
    if (at < 0) return null;
    boolean wasHidden = isHidden(photo);
    order.remove(at);
    saveOrder(order);
    Set<String> hidden = hidden();
    hidden.remove(hash);
    prefs.edit().putStringSet("hidden", hidden).commit();
    Runnable purge = () -> {
      synchronized (this) {
        if (order().contains(hash)) return;
        photo.delete();
        blurFile(photo, ".blur.png").delete();
        blurFile(photo, ".blur.jpg").delete();
      }
    };
    main.postDelayed(purge, Snackbar.ACTION_MS + 1000);
    changed();
    return () -> {
      main.removeCallbacks(purge);
      synchronized (this) {
        List<String> now = order();
        if (now.contains(hash) || !photo.exists()) return;
        now.add(Math.min(at, now.size()), hash);
        saveOrder(now);
        if (wasHidden) {
          Set<String> h = hidden();
          h.add(hash);
          prefs.edit().putStringSet("hidden", h).commit();
        }
      }
      changed();
    };
  }

  synchronized void hide(File photo) {
    Set<String> hidden = hidden();
    hidden.add(photo.getName().replace(".jpg", ""));
    prefs.edit().putStringSet("hidden", hidden).commit();
    changed();
  }

  synchronized void unhide(File photo) {
    Set<String> hidden = hidden();
    hidden.remove(photo.getName().replace(".jpg", ""));
    prefs.edit().putStringSet("hidden", hidden).commit();
    changed();
  }

  synchronized void unhideAll() {
    prefs.edit().remove("hidden").commit();
    changed();
  }

  synchronized int count() {
    return order().size();
  }

  synchronized int hiddenCount() {
    Set<String> hidden = hidden();
    hidden.retainAll(order());
    return hidden.size();
  }

  int skipped() {
    return skipped;
  }

  void addListener(Runnable r) {
    listeners.add(r);
  }

  void removeListener(Runnable r) {
    listeners.remove(r);
  }

  private void changed() {
    main.post(() -> {
      for (Runnable r : listeners) r.run();
    });
  }
}
