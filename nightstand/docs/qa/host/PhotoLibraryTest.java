package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Random;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

/** Photo import with generated bitmaps only; his photos never enter tests. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PhotoLibraryTest {
  private Application app;
  private PhotoLibrary library;

  @Before
  public void start() {
    app = RuntimeEnvironment.getApplication();
    library = new PhotoLibrary(app);
  }

  static File inbox(Application app) {
    File dir = app.getExternalFilesDir("inbox");
    dir.mkdirs();
    return dir;
  }

  /** A generated photo: a gradient between two colours, so each seed hashes differently. */
  static File photo(File dir, String name, int w, int h, int from, int to) throws Exception {
    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Paint p = new Paint();
    p.setShader(new LinearGradient(0, 0, w, h, from, to, Shader.TileMode.CLAMP));
    new Canvas(b).drawRect(0, 0, w, h, p);
    File f = new File(dir, name);
    try (OutputStream out = new FileOutputStream(f)) {
      assertTrue(b.compress(Bitmap.CompressFormat.JPEG, 90, out));
    }
    b.recycle();
    return f;
  }

  static void scan(PhotoLibrary library) throws Exception {
    library.rescan().get();
    shadowOf(Looper.getMainLooper()).idle();
  }

  static int[] size(File f) {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(f.getPath(), o);
    return new int[] {o.outWidth, o.outHeight};
  }

  @Test
  public void importsFromInboxAndDeletesSource() throws Exception {
    int[] changes = {0};
    library.addListener(() -> changes[0]++);
    photo(inbox(app), "a.jpg", 4000, 3000, 0xff204080, 0xffe0c080);
    scan(library);
    assertEquals(1, library.photos().size());
    File stored = library.photos().get(0);
    assertArrayEquals(new int[] {1280, 800}, size(stored));
    assertArrayEquals(new int[] {320, 200}, size(PhotoLibrary.blurOf(stored)));
    assertTrue(PhotoLibrary.blurOf(stored).getName().endsWith(".blur.png"));
    assertEquals(0, inbox(app).list().length);
    assertEquals(0, library.skipped());
    assertTrue("listener runs after a change", changes[0] > 0);
  }

  @Test
  public void duplicateSkipped() throws Exception {
    File a = photo(inbox(app), "a.jpg", 1600, 1200, Color.RED, Color.BLUE);
    File copy = new File(app.getCacheDir(), "copy.jpg");
    java.nio.file.Files.copy(a.toPath(), copy.toPath());
    scan(library);
    java.nio.file.Files.copy(copy.toPath(), new File(inbox(app), "again.jpg").toPath());
    scan(library);
    assertEquals(1, library.count());
    assertEquals(0, inbox(app).list().length);
  }

  @Test
  public void photoDeletedBeforeItsPurgeCanBeSentAgain() throws Exception {
    File a = photo(inbox(app), "a.jpg", 1600, 1200, Color.RED, Color.BLUE);
    File copy = new File(app.getCacheDir(), "copy.jpg");
    java.nio.file.Files.copy(a.toPath(), copy.toPath());
    scan(library);
    // Delete, then the process dies before the purge runs: the files stay on disk, unlisted.
    library.delete(library.all().get(0));
    assertEquals(0, library.count());
    java.nio.file.Files.copy(copy.toPath(), new File(inbox(app), "again.jpg").toPath());
    scan(library);
    assertEquals(1, library.count());
    assertEquals(1, library.all().size());
  }

  @Test
  public void corruptFileSkipped() throws Exception {
    byte[] noise = new byte[4096];
    new Random(3).nextBytes(noise);
    try (OutputStream out = new FileOutputStream(new File(inbox(app), "x.jpg"))) {
      out.write(noise);
    }
    new File(inbox(app), "empty.jpg").createNewFile();
    scan(library);
    assertEquals(2, library.skipped());
    assertEquals(0, library.count());
    assertEquals(0, inbox(app).list().length);
  }

  @Test
  public void portraitPhotoImportsAsLandscape() throws Exception {
    photo(inbox(app), "tall.jpg", 900, 1600, Color.GREEN, Color.BLACK);
    scan(library);
    assertArrayEquals(new int[] {1280, 800}, size(library.photos().get(0)));
  }

  @Test
  public void hidePersistsAcrossInstances() throws Exception {
    photo(inbox(app), "a.jpg", 1600, 1000, Color.RED, Color.YELLOW);
    photo(inbox(app), "b.jpg", 1600, 1000, Color.BLUE, Color.CYAN);
    scan(library);
    File first = library.photos().get(0);
    library.hide(first);
    PhotoLibrary again = new PhotoLibrary(app);
    assertEquals(1, again.photos().size());
    assertFalse(again.photos().contains(first));
    assertEquals(1, again.hiddenCount());
    again.unhideAll();
    assertEquals(2, new PhotoLibrary(app).photos().size());
  }

  @Test
  public void capDeletesOldest() throws Exception {
    library.setCap(2);
    photo(inbox(app), "a.jpg", 1600, 1000, Color.RED, Color.YELLOW);
    scan(library);
    File oldest = library.photos().get(0);
    photo(inbox(app), "b.jpg", 1600, 1000, Color.BLUE, Color.CYAN);
    photo(inbox(app), "c.jpg", 1600, 1000, Color.GREEN, Color.MAGENTA);
    scan(library);
    assertEquals(2, library.count());
    assertFalse(oldest.exists());
    assertFalse(PhotoLibrary.blurOf(oldest).exists());
  }

  @Test public void legacyBlursAreRebuiltOnce() throws Exception {
    photo(inbox(app), "a.jpg", 1600, 1000, Color.RED, Color.YELLOW);
    scan(library);
    File stored = library.photos().get(0);
    File png = PhotoLibrary.blurOf(stored);
    File legacy = new File(png.getPath().replace(".blur.png", ".blur.jpg"));
    try (OutputStream out = new FileOutputStream(legacy)) {
      Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 85, out);
    }
    assertTrue(png.delete());
    assertEquals(legacy, PhotoLibrary.blurOf(stored));
    int[] changes = {0};
    library.addListener(() -> changes[0]++);
    scan(library);
    assertArrayEquals(new int[] {320, 200}, size(PhotoLibrary.blurOf(stored)));
    assertFalse(legacy.exists());
    assertTrue(changes[0] > 0);
  }

  // Review Focus 1
  @Test public void photoWithNoBlurredCopyGetsOne() throws Exception {
    photo(inbox(app), "a.jpg", 1600, 1000, Color.BLUE, Color.CYAN);
    scan(library);
    File stored = library.photos().get(0);
    assertTrue(PhotoLibrary.blurOf(stored).delete());
    new FileOutputStream(new File(stored.getPath().replace(".jpg", ".blur.png.tmp"))).close();   // a half-written copy
    scan(library);
    assertArrayEquals(new int[] {320, 200}, size(PhotoLibrary.blurOf(stored)));
  }

}
