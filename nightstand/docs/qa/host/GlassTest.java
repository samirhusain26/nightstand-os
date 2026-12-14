package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlassTest {
  private Application app;
  private PhotoLibrary library;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    library = new PhotoLibrary(app);
  }

  @Test public void borderFollowsTheCornerAndTheFillIsDark() throws Exception {
    Echo.scene(app.getExternalFilesDir("inbox"), "bright.jpg", true, 1);
    PhotoLibraryTest.scan(library);
    PhotoBackdrop b = new PhotoBackdrop(library);
    Bitmap out = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    b.drawSharp(c, Echo.W, Echo.H);
    Echo.until(b::hasPhoto);
    b.drawSharp(c, Echo.W, Echo.H);
    int behind = out.getPixel(400, 120);
    Glass.draw(c, new RectF(200, 60, 600, 260), Glass.RADIUS, b, false, 1f);
    float inside = Echo.luma(out.getPixel(400, 160));
    int arc = (int) Math.round(28 * (1 - Math.sqrt(0.5)));
    assertTrue("darker than the photo behind it", inside < Echo.luma(behind) - 0.15f);
    assertTrue("top border is lighter than the fill", Echo.luma(out.getPixel(400, 60)) > inside + 0.08f);
    assertTrue("the border continues round the corner", Echo.luma(out.getPixel(200 + arc, 60 + arc)) > inside + 0.04f);
    assertTrue("the corner is cut away", Echo.luma(out.getPixel(201, 61)) > inside + 0.08f);
  }

  // A page swipe draws every box at a new fraction of a pixel each frame. A live blur made a fresh shadow for each
  // position and the Echo kept them all (about 70 MB after a few swipes); one shadow per box size is drawn instead.
  @Test public void aBoxMovingByFractionsOfAPixelKeepsOneShadow() {
    PhotoBackdrop b = new PhotoBackdrop(library);
    Canvas c = new Canvas(Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888));
    int before = Glass.shadowsMade;
    for (int i = 0; i < 20; i++) Glass.draw(c, new RectF(200 + i * .37f, 300, 437 + i * .37f, 364), Glass.PILL, b, true, 1f);
    assertEquals("one shadow for the one box", before + 1, Glass.shadowsMade);
    Glass.draw(c, new RectF(200, 400, 620, 630), Glass.RADIUS, b, true, 1f);
    assertEquals("a box of another size gets its own", before + 2, Glass.shadowsMade);
  }

  // The shadow keeps its look: outside the box it matches the soft shadow the board drew before, a few levels at most.
  @Test public void theShadowLooksAsItDid() {
    PhotoBackdrop b = new PhotoBackdrop(library);
    for (RectF r : new RectF[] {new RectF(200, 300, 437, 364), new RectF(300, 260, 720, 490)}) {
      float rad = r.height() < 100 ? r.height() / 2 : Glass.RADIUS;
      Bitmap was = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888), now = was.copy(was.getConfig(), true);
      was.eraseColor(0xFF808080);
      now.eraseColor(0xFF808080);
      android.graphics.Paint old = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
      old.setColor(0xFF000000);
      old.setShadowLayer(37, 0, 14, Glass.SHADOW);
      new Canvas(was).drawRoundRect(r, rad, rad, old);
      Glass.draw(new Canvas(now), r, rad == Glass.RADIUS ? Glass.RADIUS : Glass.PILL, b, true, 1f);
      for (int y = (int) r.top - 70; y < r.bottom + 90; y += 3)
        for (int x = (int) r.left - 80; x < r.right + 80; x += 3) {
          if (x > r.left - 3 && x < r.right + 3 && y > r.top - 3 && y < r.bottom + 3) continue; // the box itself
          Echo.near(was.getPixel(x, y), now.getPixel(x, y), 3);
        }
    }
  }

  @Test public void pillUsesHalfTheHeight() {
    PhotoBackdrop b = new PhotoBackdrop(library);
    Bitmap plain = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    b.drawSharp(new Canvas(plain), Echo.W, Echo.H);
    Bitmap out = plain.copy(Bitmap.Config.ARGB_8888, true);
    Glass.draw(new Canvas(out), new RectF(200, 600, 500, 654), Glass.PILL, b, false, 1f);
    assertNotEquals(plain.getPixel(350, 627), out.getPixel(350, 627));
    Echo.near(plain.getPixel(203, 603), out.getPixel(203, 603), 40);   // outside the rounded end: only the soft shadow reaches it
  }
}
