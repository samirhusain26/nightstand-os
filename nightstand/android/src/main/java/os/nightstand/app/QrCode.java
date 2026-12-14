package os.nightstand.app;

import java.nio.charset.StandardCharsets;

/**
 * A QR code for one short URL: byte mode, error correction M, versions 1 to 6 (up to 106 bytes).
 * Pure Java so host tests can check it. Follows ISO/IEC 18004 as laid out in Nayuki's reference.
 */
final class QrCode {
  // Per version 1..6 at level M: error correction bytes per block and number of blocks.
  private static final int[] ECC_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16};
  private static final int[] BLOCKS = {0, 1, 1, 1, 2, 2, 4};
  private static final int[] ALIGN = {0, 0, 18, 22, 26, 30, 34};

  final int size;
  private final boolean[][] dark, function;

  private QrCode(int version) {
    size = version * 4 + 17;
    dark = new boolean[size][size];
    function = new boolean[size][size];
  }

  boolean get(int x, int y) {
    return dark[y][x];
  }

  static QrCode encode(String text) {
    return encode(text, -1);
  }

  /** mask -1 picks the lowest-penalty mask, as scanners expect. */
  static QrCode encode(String text, int mask) {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
    int version = 1;
    while (dataCodewords(version) < bytes.length + 2) {
      if (++version > 6) throw new IllegalArgumentException("too long for a version 6 code: " + bytes.length);
    }
    int capacity = dataCodewords(version);
    byte[] data = new byte[capacity];
    int bit = 0;
    bit = put(data, bit, 0b0100, 4);
    bit = put(data, bit, bytes.length, 8);
    for (byte b : bytes) bit = put(data, bit, b & 0xFF, 8);
    bit = put(data, bit, 0, Math.min(4, capacity * 8 - bit));
    bit = (bit + 7) / 8 * 8;
    for (int pad = 0xEC; bit < capacity * 8; pad ^= 0xEC ^ 0x11) bit = put(data, bit, pad, 8);

    QrCode qr = new QrCode(version);
    qr.drawFunctionPatterns(version);
    qr.drawCodewords(withEcc(data, version));
    if (mask < 0) {
      long best = Long.MAX_VALUE;
      for (int m = 0; m < 8; m++) {
        qr.applyMask(m);
        qr.drawFormat(m);
        long p = qr.penalty();
        if (p < best) {
          best = p;
          mask = m;
        }
        qr.applyMask(m);
      }
    }
    qr.applyMask(mask);
    qr.drawFormat(mask);
    return qr;
  }

  private static int put(byte[] out, int bit, int value, int length) {
    for (int i = length - 1; i >= 0; i--, bit++) {
      if (((value >>> i) & 1) != 0) out[bit >>> 3] |= (byte) (0x80 >>> (bit & 7));
    }
    return bit;
  }

  private static int rawCodewords(int version) {
    int modules = (16 * version + 128) * version + 64;
    if (version >= 2) modules -= 25; // the one alignment pattern below version 7
    return modules / 8;
  }

  private static int dataCodewords(int version) {
    return rawCodewords(version) - ECC_PER_BLOCK[version] * BLOCKS[version];
  }

  /** Splits into equal blocks (true for M at versions 1 to 6), adds Reed-Solomon bytes, interleaves. */
  static byte[] withEcc(byte[] data, int version) {
    int blocks = BLOCKS[version], eccLen = ECC_PER_BLOCK[version], dataLen = data.length / blocks;
    byte[] divisor = rsDivisor(eccLen);
    byte[] out = new byte[rawCodewords(version)];
    for (int b = 0; b < blocks; b++) {
      byte[] block = new byte[dataLen];
      System.arraycopy(data, b * dataLen, block, 0, dataLen);
      byte[] ecc = rsRemainder(block, divisor);
      for (int i = 0; i < dataLen; i++) out[i * blocks + b] = block[i];
      for (int i = 0; i < eccLen; i++) out[data.length + i * blocks + b] = ecc[i];
    }
    return out;
  }

  private static byte[] rsDivisor(int degree) {
    byte[] result = new byte[degree];
    result[degree - 1] = 1;
    int root = 1;
    for (int i = 0; i < degree; i++) {
      for (int j = 0; j < degree; j++) {
        result[j] = (byte) multiply(result[j] & 0xFF, root);
        if (j + 1 < degree) result[j] ^= result[j + 1];
      }
      root = multiply(root, 0x02);
    }
    return result;
  }

  private static byte[] rsRemainder(byte[] data, byte[] divisor) {
    byte[] result = new byte[divisor.length];
    for (byte b : data) {
      int factor = (b ^ result[0]) & 0xFF;
      System.arraycopy(result, 1, result, 0, result.length - 1);
      result[result.length - 1] = 0;
      for (int i = 0; i < result.length; i++) result[i] ^= (byte) multiply(divisor[i] & 0xFF, factor);
    }
    return result;
  }

  private static int multiply(int x, int y) {
    int z = 0;
    for (int i = 7; i >= 0; i--) {
      z = (z << 1) ^ ((z >>> 7) * 0x11D);
      z ^= ((y >>> i) & 1) * x;
    }
    return z;
  }

  private void set(int x, int y, boolean isDark) {
    dark[y][x] = isDark;
    function[y][x] = true;
  }

  private void drawFunctionPatterns(int version) {
    for (int i = 0; i < size; i++) {
      set(6, i, i % 2 == 0);
      set(i, 6, i % 2 == 0);
    }
    finder(3, 3);
    finder(size - 4, 3);
    finder(3, size - 4);
    if (version >= 2) {
      int c = ALIGN[version];
      for (int dy = -2; dy <= 2; dy++)
        for (int dx = -2; dx <= 2; dx++) set(c + dx, c + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
    }
    drawFormat(0); // reserves the format areas so data skips them
  }

  private void finder(int cx, int cy) {
    for (int dy = -4; dy <= 4; dy++) {
      for (int dx = -4; dx <= 4; dx++) {
        int x = cx + dx, y = cy + dy, d = Math.max(Math.abs(dx), Math.abs(dy));
        if (x >= 0 && x < size && y >= 0 && y < size) set(x, y, d != 2 && d != 4);
      }
    }
  }

  private void drawFormat(int mask) {
    int data = mask; // level M's two format bits are 00
    int rem = data;
    for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
    int bits = (data << 10 | rem) ^ 0x5412;
    for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
    set(8, 7, bit(bits, 6));
    set(8, 8, bit(bits, 7));
    set(7, 8, bit(bits, 8));
    for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
    for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
    for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
    set(8, size - 8, true);
  }

  private static boolean bit(int value, int i) {
    return ((value >>> i) & 1) != 0;
  }

  private void drawCodewords(byte[] data) {
    int i = 0;
    for (int right = size - 1; right >= 1; right -= 2) {
      if (right == 6) right = 5;
      for (int vert = 0; vert < size; vert++) {
        for (int j = 0; j < 2; j++) {
          int x = right - j;
          int y = ((right + 1) & 2) == 0 ? size - 1 - vert : vert;
          if (!function[y][x] && i < data.length * 8) {
            dark[y][x] = bit(data[i >>> 3], 7 - (i & 7));
            i++;
          }
        }
      }
    }
  }

  private void applyMask(int mask) {
    for (int y = 0; y < size; y++) {
      for (int x = 0; x < size; x++) {
        boolean invert;
        switch (mask) {
          case 0: invert = (x + y) % 2 == 0; break;
          case 1: invert = y % 2 == 0; break;
          case 2: invert = x % 3 == 0; break;
          case 3: invert = (x + y) % 3 == 0; break;
          case 4: invert = (x / 3 + y / 2) % 2 == 0; break;
          case 5: invert = x * y % 2 + x * y % 3 == 0; break;
          case 6: invert = (x * y % 2 + x * y % 3) % 2 == 0; break;
          default: invert = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
        }
        if (invert && !function[y][x]) dark[y][x] = !dark[y][x];
      }
    }
  }

  /** The standard's four penalty rules: runs, 2x2 blocks, finder look-alikes, dark balance. */
  private long penalty() {
    long p = 0;
    int darkCount = 0;
    for (int pass = 0; pass < 2; pass++) {
      for (int a = 0; a < size; a++) {
        int run = 0;
        boolean last = false;
        int window = 0; // the last 11 modules of this line, newest in bit 0
        for (int b = 0; b < size; b++) {
          boolean d = pass == 0 ? dark[a][b] : dark[b][a];
          if (b > 0 && d == last) {
            run++;
            if (run == 5) p += 3;
            else if (run > 5) p++;
          } else {
            run = 1;
            last = d;
          }
          window = ((window << 1) | (d ? 1 : 0)) & 0x7FF;
          if (b >= 10 && (window == 0b10111010000 || window == 0b00001011101)) p += 40;
          if (pass == 0 && d) darkCount++;
        }
      }
    }
    for (int y = 0; y + 1 < size; y++) {
      for (int x = 0; x + 1 < size; x++) {
        boolean d = dark[y][x];
        if (d == dark[y][x + 1] && d == dark[y + 1][x] && d == dark[y + 1][x + 1]) p += 3;
      }
    }
    int total = size * size;
    int k = (Math.abs(darkCount * 20 - total * 10) + total - 1) / total - 1;
    return p + Math.max(0, k) * 10L;
  }
}
