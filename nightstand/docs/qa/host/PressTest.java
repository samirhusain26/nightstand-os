package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PressTest {
  private Application app;
  private Activity activity;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
  }

  @Test public void smallTargetsGrowToSixtyFour() {
    assertEquals(new RectF(92, 92, 156, 156), Press.hitRect(new RectF(100, 100, 148, 148), 64));
    assertEquals(new RectF(0, 93, 200, 157), Press.hitRect(new RectF(0, 100, 200, 150), 64));
    assertEquals(new RectF(0, 0, 80, 80), Press.hitRect(new RectF(0, 0, 80, 80), 64));
  }

  @Test public void nearestCentreWinsWhereTargetsOverlap() {
    List<RectF> chips = Arrays.asList(new RectF(0, 0, 60, 48), new RectF(62, 0, 122, 48));
    assertEquals(0, Press.pick(chips, 60.5f, 24, 64));
    assertEquals(1, Press.pick(chips, 61.5f, 24, 64));
    assertEquals(1, Press.pick(chips, 100, 55, 64));
    assertEquals(-1, Press.pick(chips, 300, 24, 64));
  }

  @Test public void pressedTileLightensAndACancelClearsIt() throws Exception {   // Review Focus 5
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> {});
    home.update(EchoScreensTest.sample());
    Bitmap before = Echo.render(home);   // lays the tiles out
    RectF tile = home.subwayTile();
    int x = (int) tile.left + 40, y = (int) tile.bottom - 12;
    long t = SystemClock.uptimeMillis();
    home.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, tile.centerX(), tile.centerY(), 0));
    assertTrue(Echo.luma(Echo.render(home).getPixel(x, y)) > Echo.luma(before.getPixel(x, y)) + 0.03f);
    home.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_CANCEL, tile.centerX(), tile.centerY(), 0));
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
    Echo.near(before.getPixel(x, y), Echo.render(home).getPixel(x, y), 2);
  }

  @Test public void tapJustOutsideASmallControlStillCounts() {
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), page -> {});
    int[] action = {-1};
    home.setMediaActions(a -> action[0] = a);
    home.update(EchoScreensTest.sample());
    Echo.render(home);
    RectF pause = home.mediaControl(HomeView.MEDIA_TOGGLE);          // the 64 px target round a 34 px glyph
    assertTrue(pause.height() >= 64);
    EchoScreensTest.tap(home, pause.centerX(), pause.top + 6);        // above the glyph, inside the target
    assertEquals(HomeView.MEDIA_TOGGLE, action[0]);
  }
}
