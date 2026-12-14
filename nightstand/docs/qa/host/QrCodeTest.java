package os.nightstand.app;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * The QR encoder against reference codewords. The vectors are segno 1.6's level-M byte-mode
 * codewords (data then Reed-Solomon, interleaved); the encoder itself was also checked once by
 * decoding its output with ZXing.
 */
public class QrCodeTest {
  private static final byte[] HI = {64, 38, -122, -112, 0, -20, 17, -20, 17, -20, 17, -20, 17, -20, 17, -20,
      3, -80, -75, 118, -92, 81, 28, -85, 55, 100};
  /** "http://255.255.255.255:65535/p/" + 48 hex digits: version 5, two interleaved blocks. */
  private static final byte[] LONG = {68, 22, -10, 38, -121, 54, 71, 70, 71, 86, 3, 99, -94, 3, -14, 19, -13, 35,
      35, 51, 83, 67, 82, 83, -29, 99, 35, 115, 83, -125, 82, -106, -29, 22, 35, 38, 83, 54, 82, 70, -29, 86, 35,
      99, 83, 3, 83, 19, -93, 35, 99, 51, 83, 67, 83, 83, 51, 99, 82, 115, -9, -125, 2, -106, -13, 22, 3, 38, 19,
      54, 35, 70, 51, 86, 67, 96, 83, 0, 99, -20, 115, 17, -125, -20, -106, 17, -67, -127, -34, -34, 26, -55, 90,
      -107, -28, 103, 82, -77, -4, -96, -8, -74, 43, 114, 56, -107, 69, 127, 85, 110, -51, 22, 77, 58, -28, 28, 107,
      2, -100, -101, -74, -79, -101, -94, -16, 36, -54, -14, -83, 101, 68, 124, 58, 52};

  @Test
  public void reedSolomonMatchesTheReference() {
    assertArrayEquals(HI, QrCode.withEcc(java.util.Arrays.copyOf(HI, 16), 1));
    // Undo the interleave of the 86 data bytes: two blocks of 43.
    byte[] data = new byte[86];
    for (int i = 0; i < 43; i++) {
      data[i] = LONG[i * 2];
      data[43 + i] = LONG[i * 2 + 1];
    }
    assertArrayEquals(LONG, QrCode.withEcc(data, 5));
  }

  @Test
  public void picksTheSmallestVersionThatFits() {
    assertEquals(21, QrCode.encode("hi").size);
    // The Echo's longest possible link: 15-character address, 5-digit port, 32-character token.
    assertEquals(37, QrCode.encode("http://255.255.255.255:65535/p/0123456789abcdef0123456789abcdef").size);
    assertEquals(33, QrCode.encode("http://192.168.1.23:41234/p/0123456789abcdef0123456789abcdef").size);
    assertThrows(IllegalArgumentException.class, () -> QrCode.encode("x".repeat(107)));
  }

  @Test
  public void hasFinderAndTimingPatterns() {
    QrCode q = QrCode.encode("http://10.0.0.5:5/p/x");
    for (int[] corner : new int[][] {{0, 0}, {q.size - 7, 0}, {0, q.size - 7}}) {
      for (int i = 0; i < 7; i++) {
        assertTrue(q.get(corner[0] + i, corner[1]));
        assertTrue(q.get(corner[0], corner[1] + i));
      }
      assertFalse(q.get(corner[0] + 1, corner[1] + 1));
      assertTrue(q.get(corner[0] + 3, corner[1] + 3));
    }
    for (int i = 8; i < q.size - 8; i++) assertEquals(i % 2 == 0, q.get(i, 6));
    assertTrue("dark module", q.get(8, q.size - 8));
  }
}
