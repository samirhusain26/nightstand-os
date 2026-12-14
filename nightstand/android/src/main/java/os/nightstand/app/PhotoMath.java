package os.nightstand.app;

import java.util.Random;

/** Pure photo geometry and pixel math: crop around faces, luma, order, blur. */
final class PhotoMath {
  private PhotoMath() {}

  /**
   * The largest dstW:dstH window {x, y, w, h} in the source. Faces ({cx, cy, r}) are kept inside
   * the window and out of the tile band [bandTop, bandBottom] (fractions of the output height)
   * when the free axis allows; ties go to the default (centred, 40 % down).
   */
  static int[] crop(int srcW, int srcH, int[][] faces, int dstW, int dstH, float bandTop, float bandBottom) {
    int w = srcW, h = srcH;
    if ((long) srcW * dstH > (long) srcH * dstW) w = Math.round(srcH * (float) dstW / dstH);
    else h = Math.round(srcW * (float) dstH / dstW);
    w = Math.min(w, srcW);
    h = Math.min(h, srcH);
    int freeX = srcW - w, freeY = srcH - h;
    int x = Math.round(freeX / 2f), y = Math.round(freeY * .4f);
    if (faces == null || faces.length == 0 || (freeX == 0 && freeY == 0)) return new int[] {x, y, w, h};
    boolean vertical = freeY > 0;
    int free = vertical ? freeY : freeX, preferred = vertical ? y : x;
    int step = Math.max(1, free / 400);
    int best = preferred;
    double bestCost = Double.MAX_VALUE;
    for (int offset = 0; offset <= free + step - 1; offset += step) {
      int o = Math.min(offset, free);
      double cost = vertical ? cost(faces, x, o, w, h, bandTop, bandBottom) : cost(faces, o, y, w, h, bandTop, bandBottom);
      if (cost < bestCost || (cost == bestCost && Math.abs(o - preferred) < Math.abs(best - preferred))) {
        bestCost = cost;
        best = o;
      }
    }
    double defaultCost = cost(faces, x, y, w, h, bandTop, bandBottom);
    if (defaultCost <= bestCost) best = preferred;
    return vertical ? new int[] {x, best, w, h} : new int[] {best, y, w, h};
  }

  /** Face area under the tile band plus face area cut out of the window (faces as squares). */
  private static double cost(int[][] faces, int x, int y, int w, int h, float bandTop, float bandBottom) {
    double total = 0;
    float bandY0 = y + bandTop * h, bandY1 = y + bandBottom * h;
    for (int[] f : faces) {
      float left = f[0] - f[2], right = f[0] + f[2], top = f[1] - f[2], bottom = f[1] + f[2];
      double area = (right - left) * (double) (bottom - top);
      double insideW = overlap(left, right, x, x + w), insideH = overlap(top, bottom, y, y + h);
      total += area - insideW * insideH;
      total += insideW * overlap(top, bottom, bandY0, bandY1);
    }
    return total;
  }

  private static double overlap(float a0, float a1, float b0, float b1) {
    return Math.max(0, Math.min(a1, b1) - Math.max(a0, b0));
  }

  /** Rec. 709 luma of the sRGB components, 0..1. */
  static float luma(int argb) {
    return (0.2126f * ((argb >> 16) & 0xff) + 0.7152f * ((argb >> 8) & 0xff) + 0.0722f * (argb & 0xff)) / 255f;
  }

  static int[] order(int n, long seed) {
    int[] out = new int[n];
    for (int i = 0; i < n; i++) out[i] = i;
    Random random = new Random(seed);
    for (int i = n - 1; i > 0; i--) {
      int j = random.nextInt(i + 1), t = out[i];
      out[i] = out[j];
      out[j] = t;
    }
    return out;
  }

  /** Separable box blur on ARGB pixels, edges clamped; alpha is kept from the source. */
  static int[] blur(int[] px, int w, int h, int radius, int passes) {
    int[] a = px.clone(), b = new int[px.length];
    for (int p = 0; p < passes; p++) {
      pass(a, b, w, h, radius, 1, w);
      pass(b, a, h, w, radius, w, 1);
    }
    return a;
  }

  /** Blurs every line of {@code length} pixels; {@code stride} steps along a line, {@code jump} between lines. */
  private static void pass(int[] in, int[] out, int length, int lines, int radius, int stride, int jump) {
    int span = 2 * radius + 1;
    for (int line = 0; line < lines; line++) {
      int base = line * jump;
      int r = 0, g = 0, bl = 0;
      for (int k = -radius; k <= radius; k++) {
        int c = in[base + clamp(k, length) * stride];
        r += (c >> 16) & 0xff;
        g += (c >> 8) & 0xff;
        bl += c & 0xff;
      }
      for (int i = 0; i < length; i++) {
        int at = base + i * stride;
        out[at] = (in[at] & 0xff000000) | (r / span) << 16 | (g / span) << 8 | (bl / span);
        int add = in[base + clamp(i + radius + 1, length) * stride];
        int drop = in[base + clamp(i - radius, length) * stride];
        r += ((add >> 16) & 0xff) - ((drop >> 16) & 0xff);
        g += ((add >> 8) & 0xff) - ((drop >> 8) & 0xff);
        bl += (add & 0xff) - (drop & 0xff);
      }
    }
  }

  private static int clamp(int i, int length) {
    return i < 0 ? 0 : i >= length ? length - 1 : i;
  }
}
