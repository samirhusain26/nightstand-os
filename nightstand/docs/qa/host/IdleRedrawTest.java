package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

/** At rest Home redraws nothing but the small eyes, and those only in their own small view. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IdleRedrawTest {
  /** Records every area invalidated below it, in its own coordinates. */
  static final class Probe extends FrameLayout {
    final List<Rect> dirty = new ArrayList<>();

    Probe(Context c) {
      super(c);
    }

    @Override public ViewParent invalidateChildInParent(int[] location, Rect r) {
      dirty.add(new Rect(r));
      return super.invalidateChildInParent(location, r);
    }

    @Override public void onDescendantInvalidated(View child, View target) {
      Rect r = new Rect();
      target.getDrawingRect(r);
      offsetDescendantRectToMyCoords(target, r);
      dirty.add(r);
      super.onDescendantInvalidated(child, target);
    }
  }

  private Activity activity;
  private Application app;

  @Before
  public void start() {
    Echo.useBundledFont();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    app = RuntimeEnvironment.getApplication();
  }

  private static Bitmap art() {
    Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
    b.eraseColor(0xFF336699);
    return b;
  }

  @Test
  public void homeAtRestRedrawsOnlyTheEyes() {
    HomeView home = new HomeView(activity, new PhotoBackdrop(new PhotoLibrary(app)), t -> {});
    ScreenHost host = new ScreenHost(activity, home, new View(activity), new View(activity), new View(activity));
    Probe probe = new Probe(activity);
    probe.addView(host, new FrameLayout.LayoutParams(-1, -1));
    activity.setContentView(probe);
    Echo.layout(probe);
    Bitmap frame = Bitmap.createBitmap(Echo.W, Echo.H, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(frame);
    // Music playing, so the eyes bop: the busiest rest. The media session hands over a new art bitmap each read.
    HomeView.HomeState s = EchoScreensTest.sample();
    s.nowArt = art();
    host.update(s);
    for (int i = 0; i < 60; i++) {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
      probe.draw(canvas);
    }
    probe.dirty.clear();
    for (int ms = 0; ms < 3000; ms += 16) {
      if (ms % 1000 < 16) {
        HomeView.HomeState again = EchoScreensTest.sample();
        again.nowArt = art();
        host.update(again);
      }
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
      probe.draw(canvas);
    }
    View eyes = home.bar().eyesView;
    Rect allowed = new Rect();
    eyes.getHitRect(allowed);
    assertTrue("the eyes view sits over Home's capsule, not the whole page", allowed.width() < 300 && allowed.height() < 120);
    assertFalse("the eyes moved", probe.dirty.isEmpty());
    for (Rect r : probe.dirty) assertTrue("redrew " + r + " outside the eyes " + allowed, allowed.contains(r));
  }

  @Test
  public void eyesViewDrawsTheEyesWhereThePageDid() {
    HomeView.HomeState s = EchoScreensTest.sample();
    HomeView alone = new HomeView(activity, PhotoBackdrop.get(activity), t -> {});
    alone.update(s);
    Bitmap inline = Echo.render(alone);
    HomeView home = new HomeView(activity, PhotoBackdrop.get(activity), t -> {});
    home.update(s);
    ScreenHost host = new ScreenHost(activity, home, new View(activity));
    Bitmap layered = Echo.render(host);
    Rect capsule = new Rect();
    home.bar().eyesView.getHitRect(capsule);
    assertTrue(capsule.width() > 100);
    int white = 0;
    for (int y = capsule.top; y < capsule.bottom; y++)
      for (int x = capsule.left; x < capsule.right; x++) {
        Echo.near(inline.getPixel(x, y), layered.getPixel(x, y), 2);
        if (Echo.luma(layered.getPixel(x, y)) > .9f) white++;
      }
    assertTrue("the eyes are drawn", white > 200);
  }

  /** The real pages in a ScreenHost, as MainActivity builds them: the top-right cluster still takes taps. */
  @Test
  public void topRightClusterTakesTapsInTheHost() {
    List<Integer> opened = new ArrayList<>();
    ScreenHost[] host = {null};
    HomeView home = new HomeView(activity, page -> host[0].go(page));
    BoardView board = new BoardView(activity, () -> opened.add(ScreenHost.SETTINGS));
    host[0] = new ScreenHost(activity, home, board, new MusicView(activity, a -> {}), new ClockView(activity));
    host[0].setOpener(opened::add);
    activity.setContentView(host[0]);
    host[0].update(EchoScreensTest.sample());
    Echo.render(host[0]);
    float s = Echo.H / 800f;
    Rect eyes = new Rect();
    home.bar().eyesView.getHitRect(eyes);
    EchoScreensTest.tap(host[0], eyes.right + 50 * s, eyes.centerY());     // Home's gear, 14 px right of the eyes
    EchoScreensTest.tap(host[0], eyes.centerX() + 30 * s, eyes.centerY()); // the eyes capsule, off its centre
    assertEquals(Arrays.asList(ScreenHost.SETTINGS), opened);
    assertNotNull("the eyes opened full screen", host[0].eyes());
    host[0].eyes().hide();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));
    host[0].show(ScreenHost.SUBWAY);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
    Echo.render(host[0]);
    board.bar().eyesView.getHitRect(eyes);
    EchoScreensTest.tap(host[0], eyes.right + (14 + IconButton.SIZE / 2) * s, eyes.centerY()); // Subway's gear
    assertEquals(Arrays.asList(ScreenHost.SETTINGS, ScreenHost.SETTINGS), opened);
  }
}
