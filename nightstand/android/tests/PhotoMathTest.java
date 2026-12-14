package os.nightstand.app;

import java.util.Arrays;

public final class PhotoMathTest {
  private static final float BAND_TOP = .38f, BAND_BOTTOM = .88f;

  public static void main(String[] args) {
    noFacesCentresAt40Percent();
    faceInBandMovesCropOnPortrait();
    landscapeSameAspectHasNoFreedom();
    dimThreshold();
    orderIsPermutation();
    blurKeepsFlatImageFlat();
    blurSpreadsSinglePixel();
    System.out.println("PhotoMathTest passed");
  }

  static void noFacesCentresAt40Percent() {
    int[] portrait = PhotoMath.crop(3000, 4000, new int[0][], 1280, 800, BAND_TOP, BAND_BOTTOM);
    assert portrait[0] == 0 && portrait[2] == 3000 && portrait[3] == 1875 : Arrays.toString(portrait);
    assert portrait[1] == Math.round((4000 - 1875) * .4f) : Arrays.toString(portrait);
    int[] wide = PhotoMath.crop(4000, 1000, null, 1280, 800, BAND_TOP, BAND_BOTTOM);
    assert wide[2] == 1600 && wide[3] == 1000 && wide[0] == 1200 && wide[1] == 0 : Arrays.toString(wide);
  }

  // The plan expected the face above the band; on this source that crop is impossible, so the
  // face must instead end up wholly inside the frame and wholly outside the tile band.
  static void faceInBandMovesCropOnPortrait() {
    int cx = 1500, cy = 2800, r = 100;
    int[] c = PhotoMath.crop(3000, 4000, new int[][] {{cx, cy, r}}, 1280, 800, BAND_TOP, BAND_BOTTOM);
    float top = (cy - r - c[1]) / (float) c[3], bottom = (cy + r - c[1]) / (float) c[3];
    assert top >= 0 && bottom <= 1 : "face cropped out " + Arrays.toString(c);
    assert bottom <= BAND_TOP || top >= BAND_BOTTOM : "face under the tiles " + top + ".." + bottom;
    int[] none = PhotoMath.crop(3000, 4000, new int[0][], 1280, 800, BAND_TOP, BAND_BOTTOM);
    assert c[1] != none[1];
  }

  static void landscapeSameAspectHasNoFreedom() {
    assert Arrays.equals(new int[] {0, 0, 1280, 800},
        PhotoMath.crop(1280, 800, new int[][] {{640, 500, 80}}, 1280, 800, BAND_TOP, BAND_BOTTOM));
  }

  static void dimThreshold() {
    assert Math.abs(PhotoMath.luma(0xffffffff) - 1) < 1e-4;
    assert PhotoMath.luma(0xff000000) == 0;
    assert PhotoMath.luma(0xff00ff00) > PhotoMath.luma(0xffff0000);
  }

  static void orderIsPermutation() {
    int[] order = PhotoMath.order(50, 7);
    int[] sorted = order.clone();
    Arrays.sort(sorted);
    for (int i = 0; i < 50; i++) assert sorted[i] == i;
    assert !Arrays.equals(order, sorted) : "not shuffled";
    assert Arrays.equals(order, PhotoMath.order(50, 7)) : "seeded order must repeat";
    assert PhotoMath.order(0, 1).length == 0;
  }

  static void blurKeepsFlatImageFlat() {
    int[] flat = new int[16 * 10];
    Arrays.fill(flat, 0xff336699);
    for (int p : PhotoMath.blur(flat, 16, 10, 6, 3)) assert p == 0xff336699 : Integer.toHexString(p);
  }

  static void blurSpreadsSinglePixel() {
    int w = 21, h = 21;
    int[] px = new int[w * h];
    Arrays.fill(px, 0xff000000);
    px[10 * w + 10] = 0xffffffff;
    int[] out = PhotoMath.blur(px, w, h, 2, 1);
    int centre = out[10 * w + 10] & 0xff, near = out[10 * w + 12] & 0xff, far = out[10 * w + 13] & 0xff;
    assert centre > 0 && centre < 255 : centre;
    assert near == centre : "box blur spreads evenly inside the radius";
    assert far == 0 : "nothing past the radius";
    assert out[0] == 0xff000000 : "alpha kept";
    assert px[10 * w + 10] == 0xffffffff : "input untouched";
  }
}
