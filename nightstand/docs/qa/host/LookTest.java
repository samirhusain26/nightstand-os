package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LookTest {
  private Application app;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
  }

  @Test public void displaySizesUseTheDisplayCut() {
    assertNotSame(Look.inter(app, 700, 184), Look.inter(app, 700, 22));
    assertSame(Look.inter(app, 700, 184), Look.inter(app, 700, 40));
    assertSame(Look.inter(app, 400), Look.inter(app, 400, 22));
  }

  @Test public void digitsKeepOneWidth() {
    Paint p = Look.type(new Paint(Paint.ANTI_ALIAS_FLAG), app, 100, 700);
    assertEquals("tnum", p.getFontFeatureSettings());
    assertEquals(p.measureText("11:11"), p.measureText("08:08"), 0.5f);
  }

  @Test public void trackingTightensWithSize() {
    assertEquals(-0.05f, Look.tracking(212), 0);
    assertEquals(-0.045f, Look.tracking(184), 0);
    assertEquals(-0.04f, Look.tracking(104), 0);
    assertEquals(-0.025f, Look.tracking(42), 0);
    assertEquals(0f, Look.tracking(24), 0);
    assertEquals(-0.045f, Look.type(new Paint(), app, 184, 700).getLetterSpacing(), 0);
    assertEquals(0.14f, Look.caps(new Paint(), app, 15).getLetterSpacing(), 0);
  }

  @Test public void routeBulletsCanUseInterWithoutAContext() {
    Look.inter(app, 400);
    assertSame(Look.inter(app, 800, 21), Look.inter(800, 21));
  }

  // Review Focus 4
  @Test public void longNamesEndInAnEllipsisInsideTheirWidth() {
    Paint p = Look.type(new Paint(), app, 22, 600);
    String name = "Sutphin Blvd-Archer Av-JFK Airport and a very long headsign 1234567890";
    String shown = Look.fit(p, name, 300);
    assertTrue(shown.endsWith("…"));
    assertTrue(p.measureText(shown) <= 300);
    assertEquals("125 St", Look.fit(p, "125 St", 300));
  }

  @Test public void grainIsOneSharedSubtleTile() {
    assertSame(Look.grain(), Look.grain());
    assertEquals(128, Look.grain().getWidth());
    BlendMode bm = Look.grainPaint().getBlendMode();
    assertNotEquals("avoid GPU OVERLAY readback", BlendMode.OVERLAY, bm);
    assertTrue("uses fast SRC_OVER", bm == null || bm == BlendMode.SRC_OVER);
    Bitmap flat = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
    flat.eraseColor(Look.MIDNIGHT);
    Look.grain(new Canvas(flat), new RectF(0, 0, 256, 256));
    int changed = 0, most = 0;
    for (int y = 0; y < 256; y++)
      for (int x = 0; x < 256; x++) {
        int d = Math.abs(Color.blue(flat.getPixel(x, y)) - Color.blue(Look.MIDNIGHT));
        if (d > 0) changed++;
        most = Math.max(most, d);
      }
    assertTrue("reads as texture", changed > 256 * 256 / 4);
    assertTrue("never as speckle", most <= 12);
  }

  @Test public void mascotCachesAndRecyclesBackdrop() {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    MascotView eyes = new MascotView(activity, new java.util.Random(1));
    eyes.setReducedMotion(true);
    Echo.layout(eyes);
    Bitmap out = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    eyes.frame(c, 0);
    Bitmap first = eyes.backdrop();
    assertNotNull(first);
    assertFalse(first.isRecycled());
    eyes.frame(c, 33);
    assertSame("backdrop reused across animation frames", first, eyes.backdrop());

    eyes.setColor(0xFF7A4F8F);
    assertTrue("old backdrop recycled on color change", first.isRecycled());
    assertNull(eyes.backdrop());
    eyes.frame(c, 66);
    Bitmap second = eyes.backdrop();
    assertNotNull(second);
    assertNotSame(first, second);

    eyes.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
    eyes.layout(0, 0, 640, 400);
    assertTrue("old backdrop recycled on size change", second.isRecycled());
    assertNull(eyes.backdrop());
    eyes.frame(new Canvas(Bitmap.createBitmap(640, 400, Bitmap.Config.ARGB_8888)), 99);
    Bitmap third = eyes.backdrop();
    assertNotNull(third);
    assertEquals(640, third.getWidth());
    assertEquals(400, third.getHeight());

    eyes.onDetachedFromWindow();
    assertTrue("backdrop recycled on detach", third.isRecycled());
    assertNull(eyes.backdrop());
  }
}
