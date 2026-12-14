package os.nightstand.app;

public final class BreathingTest {
  private static final float E = 1e-4f;

  public static void main(String[] args) {
    // theTopStaysBetweenNightAndAmber
    assert Breathing.top(0) == Breathing.LOW_TOP && Breathing.top(.2f) == Breathing.LOW_TOP;
    assert Breathing.top(.45f) == .45f;
    assert Breathing.top(1) == Breathing.HIGH_TOP && Breathing.top(Float.NaN) == Breathing.LOW_TOP;

    // outFirstThenIn: six a minute is 6 s out, 4 s in
    float top = .6f, low = top - Breathing.DEPTH;
    assert Math.abs(Breathing.level(0, 6, top) - top) < E;
    assert Math.abs(Breathing.level(3000, 6, top) - (top + low) / 2) < E;
    assert Math.abs(Breathing.level(6000, 6, top) - low) < E;
    assert Math.abs(Breathing.level(8000, 6, top) - (top + low) / 2) < E;
    assert Math.abs(Breathing.level(10_000, 6, top) - top) < E;
    assert !Breathing.breathingIn(0, 6) && !Breathing.breathingIn(5999, 6);
    assert Breathing.breathingIn(6000, 6) && Breathing.breathingIn(9999, 6) && !Breathing.breathingIn(10_000, 6);
    // four a minute: 15 s a breath, 9 s out
    assert Math.abs(Breathing.level(9000, 4, top) - low) < E && Breathing.breathingIn(9000, 4);
    assert Math.abs(Breathing.level(15_000, 4, top) - top) < E;

    // easedAndNeverOutsideItsBand: slow at each turn, never below the bottom of the curve
    for (long t = 0; t < 60_000; t += 100) {
      float l = Breathing.level(t, 5, .3f);
      assert l >= 0 - E && l <= .3f + E : t;
    }
    assert Breathing.level(100, 6, top) > top - .001f; // barely moved a tenth of a second in
    assert Math.abs(Breathing.level(3000, 6, top) - Breathing.level(2900, 6, top)) > .004f; // and quickest midway
    // a pace of 0 or less is not breathing: it holds the top
    assert Breathing.level(4000, 0, top) == top;
    System.out.println("BreathingTest passed");
  }
}
