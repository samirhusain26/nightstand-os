package os.nightstand.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Plain Java assertions; run with -ea. */
public final class RoboEyesTest {
  private static final int BG = 0xFF000000;
  private static final int FG = 0xFFFFFFFF;

  /** One recorded Surface call: kind is "clear", "rect" or "tri"; v holds the coordinates. */
  private static final class Call {
    final String kind;
    final float[] v;
    final int color;

    Call(String kind, int color, float... v) {
      this.kind = kind;
      this.color = color;
      this.v = v;
    }
  }

  private static final class Recorder implements RoboEyes.Surface {
    final List<Call> calls = new ArrayList<>();

    @Override public void clear(int color) {
      calls.add(new Call("clear", color));
    }

    @Override public void fillRoundRect(float x, float y, float w, float h, float r, int color) {
      calls.add(new Call("rect", color, x, y, w, h, r));
    }

    @Override public void fillTriangle(float x0, float y0, float x1, float y1, float x2, float y2, int color) {
      calls.add(new Call("tri", color, x0, y0, x1, y1, x2, y2));
    }

    List<Call> rects(int color) {
      List<Call> out = new ArrayList<>();
      for (Call c : calls) if (c.kind.equals("rect") && c.color == color) out.add(c);
      return out;
    }
  }

  private static Recorder surface;
  private static long now;

  private static RoboEyes eyes() {
    surface = new Recorder();
    now = 0;
    RoboEyes eyes = new RoboEyes(surface, new Random(1));
    eyes.begin(1280, 800, 30);
    eyes.setWidth(220, 220);
    eyes.setHeight(340, 340);
    eyes.setBorderradius(70, 70);
    eyes.setSpacebetween(150);
    // As in the original, setPosition() reads the current (tweening) sizes, so let them settle first.
    frames(eyes, 30);
    eyes.setPosition(RoboEyes.DEFAULT);
    return eyes;
  }

  /** Draws n frames and leaves only the last frame's calls in the recorder. */
  private static void frames(RoboEyes eyes, int n) {
    for (int i = 0; i < n; i++) {
      surface.calls.clear();
      now += 34;
      eyes.drawEyes(now);
    }
  }

  private static Call leftEye() {
    return surface.rects(FG).get(0);
  }

  private static void defaultFrameDrawsTwoRoundRects() {
    RoboEyes eyes = eyes();
    frames(eyes, 30);
    assert surface.calls.get(0).kind.equals("clear");
    List<Call> eyeRects = surface.rects(FG);
    assert eyeRects.size() == 2 : eyeRects.size();
    Call l = eyeRects.get(0), r = eyeRects.get(1);
    // The original's integer tween settles one pixel short.
    assert l.v[2] >= 219 && r.v[2] >= 219;
    assert l.v[3] >= 330 && l.v[3] <= 340 : l.v[3];
    assert r.v[0] >= l.v[0] + l.v[2] + 140;
    // Centred on the 1280×800 screen.
    float mid = (l.v[0] + r.v[0] + r.v[2]) / 2;
    assert Math.abs(mid - 640) <= 4 : mid;
    assert Math.abs(l.v[1] + l.v[3] / 2 - 400) <= 8 : l.v[1];
    // Without HAPPY the background lids sit below the eyes.
    for (Call lid : surface.rects(BG)) assert lid.v[1] >= l.v[1] + l.v[3];
  }

  private static void happyMoodAddsLowerLidShapes() {
    RoboEyes eyes = eyes();
    eyes.setMood(RoboEyes.HAPPY);
    frames(eyes, 30);
    Call l = leftEye();
    List<Call> lids = surface.rects(BG);
    assert lids.size() == 2 : lids.size();
    for (Call lid : lids) {
      assert lid.v[1] < l.v[1] + l.v[3] - 100 : lid.v[1];
    }
  }

  private static void closeThenOpenAnimatesHeight() {
    RoboEyes eyes = eyes();
    frames(eyes, 30);
    float open = leftEye().v[3];
    eyes.close();
    frames(eyes, 1);
    float closing = leftEye().v[3];
    assert closing < open : closing;
    frames(eyes, 15);
    float closed = leftEye().v[3];
    assert closed <= 2 : closed;
    eyes.open();
    frames(eyes, 2); // the original sets the reopen target after the first frame's tween
    assert leftEye().v[3] > closed;
    frames(eyes, 30);
    assert leftEye().v[3] >= 330 : leftEye().v[3];
  }

  private static void positionNEShiftsRightAndUp() {
    RoboEyes eyes = eyes();
    frames(eyes, 30);
    Call before = leftEye();
    eyes.setPosition(RoboEyes.NE);
    frames(eyes, 30);
    Call after = leftEye();
    assert after.v[0] > before.v[0] + 100 : after.v[0];
    assert after.v[1] < before.v[1] - 100 : after.v[1];
    Call right = surface.rects(FG).get(1);
    assert right.v[0] + right.v[2] <= 1280 + 2;
  }

  private static void openAmountZeroDrawsSlit() {
    RoboEyes eyes = eyes();
    frames(eyes, 30);
    Call full = leftEye();
    eyes.setOpenAmount(0f);
    frames(eyes, 1);
    Call slit = leftEye();
    assert slit.v[3] > 0 && slit.v[3] <= 8 : slit.v[3];
    assert Math.abs((slit.v[1] + slit.v[3] / 2) - (full.v[1] + full.v[3] / 2)) <= 4;
    eyes.setOpenAmount(0.5f);
    frames(eyes, 1);
    assert Math.abs(leftEye().v[3] - full.v[3] / 2) <= 2 : leftEye().v[3];
    eyes.setOpenAmount(1f);
    frames(eyes, 1);
    assert leftEye().v[3] == full.v[3];
  }

  private static void setColorsUsedForClearAndEyes() {
    RoboEyes eyes = eyes();
    int bg = 0xFFF6BC26, ink = 0xFF1C2B29;
    eyes.setColors(bg, ink);
    frames(eyes, 30);
    assert surface.calls.get(0).kind.equals("clear") && surface.calls.get(0).color == bg;
    int eyeRects = 0;
    for (Call c : surface.calls) {
      assert c.color == bg || c.color == ink;
      if (c.kind.equals("rect") && c.color == ink) eyeRects++;
    }
    assert eyeRects == 2;
    assert surface.rects(FG).isEmpty();
  }

  public static void main(String[] args) {
    defaultFrameDrawsTwoRoundRects();
    happyMoodAddsLowerLidShapes();
    closeThenOpenAnimatesHeight();
    positionNEShiftsRightAndUp();
    openAmountZeroDrawsSlit();
    setColorsUsedForClearAndEyes();
    System.out.println("RoboEyesTest passed");
  }
}
