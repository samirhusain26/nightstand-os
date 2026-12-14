package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.OverScroller;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Manage photos: every stored photo as a scrolling grid of thumbnails, hidden ones dimmed. Tap a
 * photo to select it, then Hide / Show or Delete (with Undo) at the bottom. "Show all" unhides
 * every hidden photo. The close button runs onClose; the caller removes this view.
 */
@SuppressLint("ViewConstructor")
final class ManagePhotosView extends View {
  static final int COLUMNS = 5;
  /** Index of the selection actions for action(i). */
  static final int HIDE = 0, DELETE = 1;
  private final Runnable onClose;
  private final PhotoLibrary library;
  private final PhotoBackdrop backdrop;
  private final Handler main = new Handler(Looper.getMainLooper());
  private ExecutorService decoder;
  // 160 x 100 thumbnails at 64 KB each: about 4 MB for the screenful and a little scroll either way.
  private final LruCache<String, Bitmap> thumbs = new LruCache<>(64);
  private final Set<String> loading = new HashSet<>();
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final RectF closeButton = new RectF(), showAll = new RectF(), tile = new RectF();
  private final RectF[] actions = {new RectF(), new RectF()};
  private final Press press = new Press(this);
  private final OverScroller scroller;
  private final Runnable libraryChanged = this::reload;
  private VelocityTracker velocity;
  private List<File> photos = new ArrayList<>();
  private Set<String> hidden = new HashSet<>();
  private File selected;
  /** The photo the last frame drew selected, with its actions; the only one an action may touch. */
  private File shown;
  private float scroll, downX, downY, downScroll;
  private boolean dragging;

  ManagePhotosView(Context c, Runnable onClose) {
    super(c);
    this.onClose = onClose;
    library = PhotoLibrary.get(c);
    backdrop = PhotoBackdrop.get(c);
    scroller = new OverScroller(c);
    setFocusable(true);
    reload();
  }

  private void reload() {
    photos = library.all();
    hidden = new HashSet<>();
    for (File f : photos) if (library.isHidden(f)) hidden.add(f.getName());
    if (selected != null && !photos.contains(selected)) selected = null;
    int n = photos.size(), h = hidden.size();
    setContentDescription("Manage photos. " + n + (n == 1 ? " photo" : " photos")
        + (h > 0 ? ", " + h + " hidden" : "") + ".");
    scroll = Math.min(scroll, maxScroll());
    invalidate();
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    backdrop.attach(this);
    library.addListener(libraryChanged);
    reload();
  }

  @Override
  protected void onDetachedFromWindow() {
    super.onDetachedFromWindow();
    backdrop.detach(this);
    library.removeListener(libraryChanged);
    if (decoder != null) {
      decoder.shutdownNow();
      decoder = null;
    }
    main.removeCallbacksAndMessages(null);
    loading.clear();
    thumbs.evictAll();
  }

  private ExecutorService decoder() {
    if (decoder == null || decoder.isShutdown()) {
      decoder = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Thumb-decode");
        t.setDaemon(true);
        return t;
      });
    }
    return decoder;
  }

  boolean isDecoderShutdown() {
    return decoder == null || decoder.isShutdown();
  }

  private float s() {
    return Math.max(1, getHeight()) / 800f;
  }

  private float gridTop() {
    return 128 * s();
  }

  private float tileW() {
    float s = s();
    return (getWidth() - 2 * 48 * s - (COLUMNS - 1) * 16 * s) / COLUMNS;
  }

  private float rowH() {
    return tileW() / 1.6f + 16 * s();
  }

  private float maxScroll() {
    int rows = (photos.size() + COLUMNS - 1) / COLUMNS;
    float content = rows * rowH() + 120 * s(); // room for the action bar below the last row
    return Math.max(0, content - (getHeight() - gridTop()));
  }

  /** A photo's tile on screen (test hook too). */
  RectF tile(int i) {
    float s = s(), w = tileW();
    float x = 48 * s + (i % COLUMNS) * (w + 16 * s), y = gridTop() + (i / COLUMNS) * rowH() - scroll;
    return new RectF(x, y, x + w, y + w / 1.6f);
  }

  RectF action(int which) {
    return new RectF(actions[which]);
  }

  RectF closeButton() {
    return new RectF(closeButton);
  }

  RectF showAllButton() {
    return new RectF(showAll);
  }

  File selected() {
    return selected;
  }

  private Bitmap thumb(File f) {
    Bitmap b = thumbs.get(f.getName());
    if (b != null || !loading.add(f.getName())) return b;
    ExecutorService exec = decoder();
    try {
      exec.execute(() -> {
        if (Thread.currentThread().isInterrupted()) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 8; // 1280 x 800 -> 160 x 100
        Bitmap decoded = BitmapFactory.decodeFile(f.getPath(), o);
        main.post(() -> {
          if (decoder != exec) return;
          loading.remove(f.getName());
          if (decoded == null) return;
          thumbs.put(f.getName(), decoded);
          invalidate();
        });
      });
    } catch (RejectedExecutionException shutdown) {
      loading.remove(f.getName());
    }
    return null;
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = s();
    if (w <= 0 || h <= 0) return;
    if (scroller.computeScrollOffset()) {
      scroll = Math.max(0, Math.min(maxScroll(), scroller.getCurrY()));
      postInvalidateOnAnimation();
    }
    backdrop.drawVeiled(c, getWidth(), getHeight());

    shown = null;
    c.save();
    c.clipRect(0, gridTop() - 16 * s, w, h);
    for (int i = 0; i < photos.size(); i++) {
      RectF r = tile(i);
      if (r.bottom < gridTop() - 16 * s || r.top > h) continue;
      File f = photos.get(i);
      boolean isHidden = hidden.contains(f.getName());
      Bitmap b = thumb(f);
      paint.setAlpha(255);
      if (b == null) {
        paint.setColor(0x1FFFFFFF);
        c.drawRoundRect(r, 12 * s, 12 * s, paint);
      } else {
        paint.setAlpha(isHidden ? 90 : 255);
        c.drawBitmap(b, null, r, paint);
        paint.setAlpha(255);
      }
      if (isHidden) {
        Look.caps(paint, getContext(), 15 * s).setColor(Look.FG);
        c.drawText("HIDDEN", r.left + 12 * s, r.bottom - 12 * s, paint);
      }
      if (f.equals(selected)) {
        shown = f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4 * s);
        paint.setColor(Look.ACCENT);
        c.drawRoundRect(r, 12 * s, 12 * s, paint);
        paint.setStyle(Paint.Style.FILL);
      }
    }
    c.restore();

    // Top bar: close, title and count, Show all.
    float bar = 64 * s;
    closeButton.set(40 * s, 32 * s, 40 * s + bar, 32 * s + bar);
    Glass.draw(c, closeButton, Glass.PILL, backdrop, true, s);
    int save = press.begin(c, closeButton);
    float in = 18 * s;
    Icons.draw(c, Icons.CLOSE, new RectF(closeButton.left + in, closeButton.top + in, closeButton.right - in,
        closeButton.bottom - in), Look.FG);
    press.end(c, closeButton, bar / 2, save);
    Look.type(paint, getContext(), 38 * s, 700).setColor(Look.FG);
    c.drawText("Manage photos", closeButton.right + 24 * s, 76 * s, paint);
    int n = photos.size();
    String count = n == 0 ? "" : n + (n == 1 ? " photo" : " photos") + (hidden.isEmpty() ? "" : " · " + hidden.size() + " hidden");
    float titleEnd = closeButton.right + 24 * s + paint.measureText("Manage photos ");
    Look.type(paint, getContext(), 21 * s, 500).setColor(Look.MUTED);
    c.drawText(count, titleEnd + 12 * s, 76 * s, paint);
    showAll.setEmpty();
    if (!hidden.isEmpty()) {
      Look.type(paint, getContext(), 22 * s, 600);
      float pw = paint.measureText("Show all") + 56 * s;
      showAll.set(w - 48 * s - pw, 32 * s, w - 48 * s, 32 * s + bar);
      pill(c, showAll, "Show all", s);
    }

    if (n == 0) {
      Look.type(paint, getContext(), 26 * s, 500).setColor(Look.MUTED);
      paint.setTextAlign(Paint.Align.CENTER);
      c.drawText("No photos yet. Add some with Add photos.", w / 2, h / 2, paint);
      paint.setTextAlign(Paint.Align.LEFT);
    }

    // Actions for the selected photo.
    for (RectF a : actions) a.setEmpty();
    if (shown != null) {
      String hideLabel = hidden.contains(shown.getName()) ? "Show" : "Hide";
      Look.type(paint, getContext(), 22 * s, 600);
      float hw = paint.measureText(hideLabel) + 64 * s, dw = paint.measureText("Delete") + 64 * s + 32 * s;
      float gap = 16 * s, left = (w - hw - dw - gap) / 2, bottom = barTop() + bar;
      actions[HIDE].set(left, bottom - bar, left + hw, bottom);
      actions[DELETE].set(left + hw + gap, bottom - bar, left + hw + gap + dw, bottom);
      pill(c, actions[HIDE], hideLabel, s);
      pill(c, actions[DELETE], "Delete", s);
    }
  }

  private void pill(Canvas c, RectF r, String label, float s) {
    Glass.draw(c, r, Glass.PILL, backdrop, true, s);
    int save = press.begin(c, r);
    Look.type(paint, getContext(), 22 * s, 600).setColor(Look.FG);
    float textW = paint.measureText(label), x = r.centerX() - textW / 2;
    if (label.equals("Delete")) {
      float icon = 28 * s;
      x += icon / 2 + 2 * s;
      Icons.draw(c, Icons.DELETE, new RectF(x - icon - 4 * s, r.centerY() - icon / 2, x - 4 * s, r.centerY() + icon / 2), Look.FG);
    }
    c.drawText(label, x, r.centerY() + 8 * s, paint);
    press.end(c, r, r.height() / 2, save);
  }

  /** Top of the action strip; taps below it never pick a photo, so a repeat tap on Delete can't. */
  private float barTop() {
    return getHeight() - 104 * s();
  }

  private RectF target(float x, float y) {
    float min = Press.MIN * s();
    for (RectF r : new RectF[] {closeButton, showAll, actions[HIDE], actions[DELETE]})
      if (!r.isEmpty() && Press.hitRect(r, min).contains(x, y)) return r;
    return null;
  }

  @SuppressLint("ClickableViewAccessibility")
  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (velocity == null) velocity = VelocityTracker.obtain();
    velocity.addMovement(e);
    float slop = 16 * s();
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        scroller.forceFinished(true);
        downX = e.getX();
        downY = e.getY();
        downScroll = scroll;
        dragging = false;
        press.down(target(downX, downY));
        return true;
      case MotionEvent.ACTION_MOVE:
        if (!dragging && Math.abs(e.getY() - downY) > slop && downY > gridTop()) {
          dragging = true;
          press.down(null);
        }
        if (dragging) {
          scroll = Math.max(0, Math.min(maxScroll(), downScroll + downY - e.getY()));
          invalidate();
        }
        return true;
      case MotionEvent.ACTION_UP:
        press.up();
        velocity.computeCurrentVelocity(1000);
        float flingY = -velocity.getYVelocity();
        // Release first: a tap on close detaches this view, which also releases the tracker.
        velocity.recycle();
        velocity = null;
        if (dragging) {
          scroller.fling(0, Math.round(scroll), 0, Math.round(flingY), 0, 0, 0,
              Math.round(maxScroll()));
          postInvalidateOnAnimation();
        } else if (Math.abs(e.getX() - downX) < slop && Math.abs(e.getY() - downY) < slop) {
          tap(downX, downY);
        }
        return true;
      case MotionEvent.ACTION_CANCEL:
        press.up();
        if (velocity != null) velocity.recycle();
        velocity = null;
        return true;
      default:
        return true;
    }
  }

  private void tap(float x, float y) {
    RectF t = target(x, y);
    if (t == closeButton) {
      onClose.run();
    } else if (t == showAll) {
      library.unhideAll();
      Snackbar.show(this, "All photos are shown again");
    } else if (t == actions[HIDE] || t == actions[DELETE]) {
      // Only the photo on screen as selected; a selection not yet drawn is ignored.
      File photo = shown;
      if (photo == null || !photo.equals(selected)) return;
      if (t == actions[DELETE]) {
        Runnable undo = library.delete(photo);
        selected = null;
        invalidate();
        if (undo != null) Snackbar.show(this, "Photo deleted", "Undo", undo);
      } else if (hidden.contains(photo.getName())) {
        library.unhide(photo);
      } else {
        library.hide(photo);
        Snackbar.show(this, "Photo hidden", "Undo", () -> library.unhide(photo));
      }
    } else if (y >= gridTop() - 16 * s() && y < barTop()) {
      for (int i = 0; i < photos.size(); i++) {
        if (!tile(i).contains(x, y)) continue;
        selected = photos.get(i).equals(selected) ? null : photos.get(i);
        invalidate();
        return;
      }
    }
  }
}
