package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Looper;
import java.io.File;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

/** The shared backdrop with generated scenes only; his photos never enter tests. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PhotoBackdropTest {
  private Application app;
  private PhotoLibrary library;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    library = new PhotoLibrary(app);
  }

  private static Bitmap draw(PhotoBackdrop b, boolean veiled) {
    Bitmap out = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    if (veiled) b.drawVeiled(new Canvas(out), Echo.W, Echo.H); else b.drawSharp(new Canvas(out), Echo.W, Echo.H);
    return out;
  }

  private PhotoBackdrop loaded(PhotoLibrary library) throws Exception {
    PhotoBackdrop b = new PhotoBackdrop(library);
    draw(b, false);
    Echo.until(b::hasPhoto);
    return b;
  }

  @Test public void oneBackdropPerProcess() { assertSame(PhotoBackdrop.get(app), PhotoBackdrop.get(app)); }

  @Test public void emptyLibraryDrawsTheMidnightGradient() {
    Bitmap out = draw(new PhotoBackdrop(library), true);
    Echo.near(PhotoBackdrop.EMPTY_TOP, out.getPixel(640, 1), 6);
    Echo.near(PhotoBackdrop.EMPTY_BOTTOM, out.getPixel(640, 798), 6);
  }

  @Test public void veiledIsTheBlurredPhotoUnderTheVeil() throws Exception {
    Echo.scene(app.getExternalFilesDir("inbox"), "bright.jpg", true, 1);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop b = loaded(library);
    RectF sky = new RectF(400, 40, 900, 240);
    assertTrue(Echo.meanLuma(draw(b, true), sky) < Echo.meanLuma(draw(b, false), sky) * 0.75f);
  }

  @Test public void fadeEndsOnTheNextPhoto() throws Exception {
    Echo.scene(app.getExternalFilesDir("inbox"), "one.jpg", true, 1);
    Echo.scene(app.getExternalFilesDir("inbox"), "two.jpg", false, 2);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop b = loaded(library);
    File first = b.current();
    b.advance();
    Echo.until(() -> !first.equals(b.current()));
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PhotoBackdrop.FADE_MS + 100));
    Bitmap settled = draw(b, false);
    assertEquals(settled.getPixel(640, 100), draw(b, false).getPixel(640, 100));
  }

  // Review Focus 3
  @Test public void hidingThePhotoMidFadeStillDraws() throws Exception {
    Echo.scene(app.getExternalFilesDir("inbox"), "one.jpg", true, 1);
    Echo.scene(app.getExternalFilesDir("inbox"), "two.jpg", false, 2);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop b = loaded(library);
    b.advance();
    assertNotNull(b.hideCurrent());
    shadowOf(Looper.getMainLooper()).idle();
    draw(b, false);
    draw(b, true);
    b.fillBlurred(new Canvas(Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888)), new RectF(100, 100, 500, 300), 28, true);
  }

  // Review Focus 1
  @Test public void missingBlurredCopyStillDraws() throws Exception {
    Echo.scene(app.getExternalFilesDir("inbox"), "one.jpg", true, 1);
    PhotoLibraryTest.scan(library);
    assertTrue(PhotoLibrary.blurOf(library.photos().get(0)).delete());
    PhotoBackdrop b = loaded(library);
    Echo.near(PhotoBackdrop.EMPTY_TOP, draw(b, true).getPixel(640, 1), 6);
    assertNotEquals(draw(b, true).getPixel(640, 100), draw(b, false).getPixel(640, 100));
  }

  @Test public void undoBringsAHiddenPhotoBack() throws Exception {
    Echo.scene(app.getExternalFilesDir("inbox"), "one.jpg", true, 1);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop b = loaded(library);
    Runnable undo = b.hideCurrent();
    assertEquals(0, library.photos().size());
    undo.run();
    assertEquals(1, library.photos().size());
  }

  @Test public void disabledBackdropDrawsGradientPausesTimerAndBlocksHide() throws Exception {
    Echo.scene(app.getExternalFilesDir("inbox"), "one.jpg", true, 1);
    Echo.scene(app.getExternalFilesDir("inbox"), "two.jpg", false, 2);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop b = loaded(library);
    b.setIntervalMs(1_000L);
    int[] invalidations = {0};
    android.view.View page = new android.view.View(app) {
      @Override public void invalidate() {
        invalidations[0]++;
        super.invalidate();
      }
    };
    b.attach(page);
    File before = b.current();
    invalidations[0] = 0;

    b.setEnabled(false);
    assertEquals("invalidates attached pages when disabled", 1, invalidations[0]);
    assertFalse(b.hasPhoto());
    assertNull("long-press on gradient must not hide a photo", b.hideCurrent());
    assertEquals(2, library.photos().size());

    Bitmap sharp = draw(b, false);
    Bitmap veiled = draw(b, true);
    Echo.near(PhotoBackdrop.EMPTY_TOP, sharp.getPixel(640, 1), 6);
    Echo.near(PhotoBackdrop.EMPTY_BOTTOM, sharp.getPixel(640, 798), 6);
    Echo.near(PhotoBackdrop.EMPTY_TOP, veiled.getPixel(640, 1), 6);
    Echo.near(PhotoBackdrop.EMPTY_BOTTOM, veiled.getPixel(640, 798), 6);

    Bitmap glass = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    b.fillBlurred(new Canvas(glass), new RectF(0, 0, Echo.W, Echo.H), 0, true);
    Echo.near(PhotoBackdrop.EMPTY_TOP, glass.getPixel(640, 1), 6);

    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
    assertEquals("timer paused while disabled", before, b.current());

    b.setEnabled(true);
    assertEquals("invalidates attached pages when re-enabled", 2, invalidations[0]);
    assertTrue(b.hasPhoto());
    assertNotEquals(PhotoBackdrop.EMPTY_TOP, draw(b, false).getPixel(640, 100));
    b.detach(page);
  }
}
