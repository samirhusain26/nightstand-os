package os.nightstand.app;

import java.util.Arrays;
import java.util.Collections;

/** A PATH train keeps its line colours and its time at the get-off stop through the decision. */
public final class TripTrainTest {
  public static void main(String[] args) {
    int[] viaHoboken = {0xff4d92fb, 0xffff9900};
    Decision.Train soon = new Decision.Train("P1", 1100, "33 St", "PATH", "26730N",
        Collections.singletonList("26730N"), "26724", new int[] {0xffff9900}, 0);
    Decision.Train chosen = new Decision.Train("P3", 1700, "33 St via Hoboken", "PATH", "26730N",
        Arrays.asList("26730N", "26723N"), "26724", viaHoboken, 2780);
    Decision.Train after = new Decision.Train("P4", 2200, "33 St", "PATH", "26726N",
        Collections.singletonList("26726N"), "26724", new int[] {0xffff9900}, 3230);
    Decision d = Decision.evaluate(1000, 1000, "ok", Arrays.asList(after, chosen, soon), 5, 0);
    assert d.primary == chosen : "the first train reachable on a 5-minute walk";
    assert d.primary.arrives == 2780;
    assert Arrays.equals(d.primary.colors, viaHoboken);
    assert d.following == after;
    assert d.following.colors[0] == 0xffff9900;

    Decision.Train subway = new Decision.Train("A", 1700, "South Ferry");
    assert subway.colors.length == 0 && subway.arrives == 0 : "a subway train has neither";
    assert new Decision.Train("B", 1, "x", "", "", null, "", null, -5).arrives == 0;
    Decision lone = Decision.evaluate(1000, 1000, "ok", Collections.singletonList(subway), 5, 0);
    assert lone.following == null;
    assert Decision.evaluate(1000, 0, "stale", Collections.singletonList(subway), 5, 0).following == null;
    System.out.println("TripTrainTest passed");
  }
}
