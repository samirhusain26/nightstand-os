package os.nightstand.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one shared backdrop: his current photo (crossfading on a timer) drawn sharp on Home or
 * blurred under a veil on other pages, and the blurred copy for glass shapes. Photos are decoded
 * off the main thread; at most the current and next photo and their copies are held. All state
 * lives on the main thread.
 */
final class PhotoBackdrop {
  static final long FADE_MS = 1200;
  static final int VEIL = 0x800A0C14, EMPTY_TOP = 0xFF2F3E60, EMPTY_BOTTOM = 0xFF161D30;
  private static PhotoBackdrop instance;

  /** A decoded photo and its blurred copy; the copy is null when missing. */
  private static final class Frame {
    final File file;
    final Bitmap photo, blur;
    final BitmapShader shader;
    int shaderW, shaderH;

    Frame(File file, Bitmap photo, Bitmap blur) {
      this.file = file;
      this.photo = photo;
      this.blur = blur;
      shader = blur == null ? null : new BitmapShader(blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    void recycle() {
      photo.recycle();
      if (blur != null) blur.recycle();
    }
  }

  private final PhotoLibrary library;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService decoder = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "Photo-decode");
    t.setDaemon(true);
    return t;
  });
  private final List<View> pages = new ArrayList<>();
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final RectF full = new RectF();
  private final Matrix matrix = new Matrix();
  private Shader empty, radial, bottom;
  private int shadersW, shadersH;
  private List<File> photos = new ArrayList<>();
  private int[] order = new int[0];
  private int position, generation;
  private Frame current, next;
  private long fadeStart, intervalMs = 5 * 60_000L;
  private boolean loaded, paused, reducedMotion, running, enabled = true;
  private final Runnable timer = this::advanceAndSchedule;

  /** One per process; a new one if the application context changed (as PhotoLibrary.get). */
  static synchronized PhotoBackdrop get(Context c) {
    PhotoLibrary library = PhotoLibrary.get(c);
    if (instance == null || instance.library != library) instance = new PhotoBackdrop(library);
    return instance;
  }

  PhotoBackdrop(PhotoLibrary library) {
    this.library = library;
    paint.setDither(true);
    library.addListener(() -> {
      if (loaded) reload();
    });
  }

  /** A page to invalidate; the photo timer runs while one is attached and not paused. */
  void attach(View page) {
    if (!pages.contains(page)) pages.add(page);
    updateTimer();
  }

  void detach(View page) {
    pages.remove(page);
    updateTimer();
  }

  /** While the mascot or bedside covers the pages, the photos stop changing underneath. */
  void setPaused(boolean paused) {
    this.paused = paused;
    updateTimer();
  }

  /** When disabled (Settings → Photos → Show photos off), the midnight gradient shows instead. */
  void setEnabled(boolean enabled) {
    if (this.enabled == enabled) return;
    this.enabled = enabled;
    updateTimer();
    invalidate();
  }

  /** No crossfade. */
  void setReducedMotion(boolean reduced) {
    reducedMotion = reduced;
  }

  void setIntervalMs(long ms) {
    intervalMs = ms;
    if (running) {
      main.removeCallbacks(timer);
      main.postDelayed(timer, intervalMs);
    }
  }

  private void updateTimer() {
    boolean run = !pages.isEmpty() && !paused && enabled;
    if (run == running) return;
    running = run;
    main.removeCallbacks(timer);
    if (!run) return;
    if (!loaded) reload();
    main.postDelayed(timer, intervalMs);
  }

  private void advanceAndSchedule() {
    advance();
    main.postDelayed(timer, intervalMs);
  }

  /** Re-reads the list, keeping the shown photo when it is still visible. */
  private void reload() {
    loaded = true;
    photos = library.photos();
    order = PhotoMath.order(photos.size(), SystemClock.uptimeMillis());
    position = 0;
    int index = photos.indexOf(current());
    if (index < 0) {
      show(photos.isEmpty() ? null : photos.get(order[0]), false);
      return;
    }
    for (int i = 0; i < order.length; i++) if (order[i] == index) position = i;
  }

  /** The next photo now; a new shuffle once every photo has shown. */
  void advance() {
    if (!loaded) reload();
    if (photos.isEmpty()) {
      show(null, false);
      return;
    }
    if (++position >= order.length) {
      order = PhotoMath.order(photos.size(), SystemClock.uptimeMillis());
      position = 0;
    }
    show(photos.get(order[position]), !reducedMotion);
  }

  /** That photo now, with the usual crossfade (a batch just arrived); ignored if it isn't visible. */
  void showNow(File photo) {
    reload();
    int index = photos.indexOf(photo);
    if (index < 0) return;
    for (int i = 0; i < order.length; i++) if (order[i] == index) position = i;
    show(photo, !reducedMotion);
  }

  /** Decodes off the main thread; a newer request makes an older result stale. */
  private void show(File file, boolean fade) {
    int request = ++generation;
    if (file == null) {
      drop();
      invalidate();
      return;
    }
    decoder.execute(() -> {
      Bitmap photo = null, blur = null;
      try {
        photo = BitmapFactory.decodeFile(file.getPath());
        if (photo != null) blur = BitmapFactory.decodeFile(PhotoLibrary.blurOf(file).getPath());
      } catch (OutOfMemoryError tooBig) {
        if (photo != null) photo.recycle();
        photo = null;
      }
      Frame frame = photo == null ? null : new Frame(file, photo, blur);
      main.post(() -> arrived(request, frame, fade));
    });
  }

  private void arrived(int request, Frame frame, boolean fade) {
    if (frame == null) return;
    if (request != generation) {
      frame.recycle();
      return;
    }
    if (fade && current != null) {
      finishFade();
      next = frame;
      fadeStart = SystemClock.uptimeMillis();
    } else {
      drop();
      current = frame;
    }
    invalidate();
  }

  private void drop() {
    if (current != null) current.recycle();
    if (next != null) next.recycle();
    current = next = null;
  }

  private void finishFade() {
    if (next == null) return;
    current.recycle();
    current = next;
    next = null;
  }

  private void invalidate() {
    for (View page : pages) page.invalidate();
  }

  /** Eased 0..1 of the crossfade, or 0 with none running. */
  private float fade() {
    if (next == null) return 0;
    float t = (SystemClock.uptimeMillis() - fadeStart) / (float) FADE_MS;
    if (t >= 1) {
      finishFade();
      return 0;
    }
    for (View page : pages) page.postInvalidateOnAnimation();
    return t * t * (3 - 2 * t);
  }

  boolean hasPhoto() {
    return enabled && current != null;
  }

  /** The photo on screen, or fading in; null with none. */
  File current() {
    return next != null ? next.file : current != null ? current.file : null;
  }

  /** Hides the current photo; returns its undo, or null with no photo or photos disabled. */
  Runnable hideCurrent() {
    if (!enabled) return null;
    File shown = current();
    if (shown == null) return null;
    library.hide(shown);
    reload();
    return () -> {
      library.unhide(shown);
      reload();
    };
  }

  private void shaders(int w, int h) {
    if (w == shadersW && h == shadersH) return;
    shadersW = w;
    shadersH = h;
    empty = new LinearGradient(0, 0, 0, h, EMPTY_TOP, EMPTY_BOTTOM, Shader.TileMode.CLAMP);
    radial = new RadialGradient(0, 0, 1, new int[] {0x70000000, 0}, new float[] {0, .62f}, Shader.TileMode.CLAMP);
    Matrix m = new Matrix();
    m.setScale(.9f * w, .8f * h);
    radial.setLocalMatrix(m);
    bottom = new LinearGradient(0, h, 0, .54f * h, 0x66000000, 0, Shader.TileMode.CLAMP);
  }

  private void drawEmpty(Canvas c, int w, int h) {
    shaders(w, h);
    full.set(0, 0, w, h);
    fill(c, full, 0, empty, 255);
    Look.grain(c, full);
  }

  /** Home: the photo and its three scrims; the midnight gradient with no photo. */
  void drawSharp(Canvas c, int w, int h) {
    if (!enabled) {
      drawEmpty(c, w, h);
      return;
    }
    if (!loaded) reload();
    shaders(w, h);
    full.set(0, 0, w, h);
    float t = fade();
    if (current == null) {
      fill(c, full, 0, empty, 255);
      Look.grain(c, full);
      return;
    }
    paint.setAlpha(255);
    c.drawBitmap(current.photo, null, full, paint);
    if (t > 0) {
      paint.setAlpha(Math.round(t * 255));
      c.drawBitmap(next.photo, null, full, paint);
      paint.setAlpha(255);
    }
    scrims(c, full, 0);
  }

  /** Radial from the top-left corner, linear from the bottom edge, and a flat dark wash. */
  private void scrims(Canvas c, RectF r, float radius) {
    fill(c, r, radius, radial, 255);
    fill(c, r, radius, bottom, 255);
    paint.setColor(0x1A080A10);
    if (radius > 0) c.drawRoundRect(r, radius, radius, paint);
    else c.drawRect(r, paint);
  }

  /** Other pages: the blurred copy under VEIL; the gradient alone where the copy is missing. */
  void drawVeiled(Canvas c, int w, int h) {
    if (!enabled) {
      drawEmpty(c, w, h);
      return;
    }
    if (!loaded) reload();
    shaders(w, h);
    full.set(0, 0, w, h);
    fillBlurred(c, full, 0, true);
    if (current == null) Look.grain(c, full);
  }

  /**
   * The blurred copy as a rounded rect, for Glass: under VEIL when veiled, else under Home's
   * scrims, so the glass shows what lies behind it.
   */
  void fillBlurred(Canvas c, RectF r, float radius, boolean veiled) {
    int w = shadersW > 0 ? shadersW : c.getWidth(), h = shadersH > 0 ? shadersH : c.getHeight();
    shaders(w, h);
    if (!enabled || current == null) {
      fill(c, r, radius, empty, 255);
      return;
    }
    float t = fade();
    float veil = layer(c, r, radius, current, w, h, 255) ? 1 - t : 0;
    if (t > 0 && layer(c, r, radius, next, w, h, Math.round(t * 255))) veil += t;
    if (!veiled) scrims(c, r, radius);
    else if (veil > 0) {
      paint.setColor(VEIL);
      paint.setAlpha(Math.round(veil * Color.alpha(VEIL)));
      if (radius > 0) c.drawRoundRect(r, radius, radius, paint);
      else c.drawRect(r, paint);
      paint.setAlpha(255);
    }
  }

  /** Draws a frame's blurred copy mapped to the full screen; true when it had one. */
  private boolean layer(Canvas c, RectF r, float radius, Frame f, int w, int h, int alpha) {
    if (f.shader == null) {
      fill(c, r, radius, empty, alpha);
      return false;
    }
    if (f.shaderW != w || f.shaderH != h) {
      matrix.setScale(w / (float) f.blur.getWidth(), h / (float) f.blur.getHeight());
      f.shader.setLocalMatrix(matrix);
      f.shaderW = w;
      f.shaderH = h;
    }
    fill(c, r, radius, f.shader, alpha);
    return true;
  }

  private void fill(Canvas c, RectF r, float radius, Shader shader, int alpha) {
    paint.setShader(shader);
    paint.setAlpha(alpha);
    if (radius > 0) c.drawRoundRect(r, radius, radius, paint);
    else c.drawRect(r, paint);
    paint.setShader(null);
    paint.setAlpha(255);
  }
}
