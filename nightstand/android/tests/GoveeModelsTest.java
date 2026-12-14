package os.nightstand.app;

public final class GoveeModelsTest {
  private static void full(String sku, int warmest, int coolest) {
    GoveeModels.Can can = GoveeModels.of(sku);
    assert can.dim && can.color && can.white : sku;
    assert can.warmest == warmest && can.coolest == coolest : sku + " " + can.warmest + "-" + can.coolest;
  }

  private static void onAndOffOnly(String sku) {
    GoveeModels.Can can = GoveeModels.of(sku);
    assert !can.dim && !can.color && !can.white && can.warmest == 0 && can.coolest == 0 : sku;
  }

  public static void main(String[] args) {
    // The two models the build is tested against: colour, white 2000-9000 K, brightness.
    full("H61A0", 2000, 9000);
    full("H6066", 2000, 9000);
    full(" h61a0 ", 2000, 9000);
    // The table's first and last entries.
    full("H1232", 2000, 9000);
    full("R707A", 2000, 9000);
    // Models whose white is narrower or wider than the usual range.
    full("H6010", 2700, 6500);
    full("H61B3", 2000, 7200);
    full("H6076", 2200, 6500);
    full("H612F", 2800, 9000);
    full("H1771", 1000, 10000);
    // A longer code is its own model, not the shorter one with a letter added.
    full("H6076A", 2000, 9000);

    GoveeModels.Can whiteOnly = GoveeModels.of("H6093");
    assert whiteOnly.dim && !whiteOnly.color && whiteOnly.white && whiteOnly.warmest == 2000;
    GoveeModels.Can colourOnly = GoveeModels.of("H6043");
    assert colourOnly.dim && colourOnly.color && !colourOnly.white;
    assert colourOnly.warmest == 0 && colourOnly.coolest == 0;
    GoveeModels.Can dimOnly = GoveeModels.of("H7012");
    assert dimOnly.dim && !dimOnly.color && !dimOnly.white;

    // A model the table does not know: on and off only.
    for (String unknown : new String[] {"H6099", "H607", "H9999", "H61A", "61A0", "H61A0 H6066", "", "   ", null})
      onAndOffOnly(unknown);
    System.out.println("GoveeModelsTest passed");
  }
}
