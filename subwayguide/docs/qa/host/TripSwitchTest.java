package nyc.subway.board;

import static org.junit.Assert.*;

import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** One tap on the trip's name on the Commute page lists the saved trips; one more tap switches. By hand only. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TripSwitchTest {
  private ActivityController<MainActivity> controller;
  private View root;

  @After public void stop() {
    if (controller != null) controller.pause().stop().destroy();
    LocalBoard.responder = null;
  }

  @Test public void noSavedTripsNoSwitch() throws Exception {
    open(new JSONArray());
    Echo.until(() -> LocalBoard.lastTrip != null);
    for (View v : HostUiTest.tree(root))
      assertFalse("nothing new on a board with one trip",
          "Change trip".contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())
              && v.getVisibility() == View.VISIBLE);
  }

  @Test public void oneTapListsTheTripsAndAnotherSwitches() throws Exception {
    JSONObject path = new JSONObject().put("name", "Newport PATH").put("station", "26732").put("route", "PATH")
        .put("routes", new JSONArray().put("PATH")).put("direction", "N").put("tripDirection", "N")
        .put("directionsByRoute", new JSONObject().put("PATH", "N"))
        .put("destination", "33 St").put("destinationId", "26724").put("walk", 6);
    JSONObject subway = new JSONObject().put("name", "125 St downtown").put("station", "116").put("route", "1")
        .put("routes", new JSONArray().put("1")).put("direction", "S").put("tripDirection", "S")
        .put("directionsByRoute", new JSONObject().put("1", "S")).put("walk", 10);
    open(new JSONArray().put(subway).put(path));
    Echo.until(() -> "116/1/S".equals(LocalBoard.lastTrip));

    BoardView board = HostUiTest.first(root, BoardView.class);
    Echo.layout(board);
    Echo.until(board::isMapCompositionReady);
    Echo.save(board, "trips-switch-board");
    View change = HostUiTest.named(root, "Change trip");
    assertEquals(View.VISIBLE, change.getVisibility());
    assertTrue("a full-size touch target", change.getHeight() >= 64 && change.getWidth() >= 64);
    change.performClick();
    TripSheet sheet = HostUiTest.first(root, TripSheet.class);
    assertTrue(sheet.getContentDescription().toString().contains("125 St downtown, chosen"));
    assertTrue(sheet.getContentDescription().toString().contains("Newport PATH"));
    Echo.save(sheet, "trips-switch-sheet");

    tap(sheet, sheet.row(1));
    assertFalse(sheet.isOpen());
    Echo.until(() -> "26732/PATH/N".equals(LocalBoard.lastTrip));
    JSONObject saved = BoardSettings.read(root.getContext());
    assertEquals("26732", saved.optString("station"));
    assertEquals("26724", saved.optString("destinationId"));
    assertEquals(6, saved.optInt("walk"));
    assertEquals("the trips themselves stay as they were", 2, saved.optJSONArray("namedTrips").length());

    HostUiTest.named(root, "Change trip").performClick();
    sheet = HostUiTest.first(root, TripSheet.class);
    assertTrue(sheet.getContentDescription().toString().contains("Newport PATH, chosen"));
    Echo.render(sheet).recycle(); // lays the rows out, as the first frame on screen does
    tap(sheet, sheet.row(0));
    Echo.until(() -> "116/1/S".equals(LocalBoard.lastTrip));
    saved = BoardSettings.read(root.getContext());
    assertEquals("a field the PATH trip had and this one lacks is cleared", "", saved.optString("destinationId"));
  }

  private void open(JSONArray trips) throws Exception {
    Echo.useBundledFont();
    LocalBoard.lastTrip = null;
    controller = Robolectric.buildActivity(MainActivity.class);
    MainActivity app = controller.get();
    app.getSharedPreferences("subway-board", 0).edit().clear().putString("settings", new JSONObject()
        .put("welcomeDone", true).put("dim", false).put("station", "116").put("route", "1")
        .put("routes", new JSONArray().put("1")).put("direction", "S").put("namedTrips", trips).toString()).commit();
    app.setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    root = app.findViewById(android.R.id.content);
    HostUiTest.first(root, ScreenHost.class).show(ScreenHost.SUBWAY);
    Echo.layout(root.getRootView());
  }

  private static void tap(View v, RectF at) {
    long t = SystemClock.uptimeMillis();
    v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, at.centerX(), at.centerY(), 0));
    v.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, at.centerX(), at.centerY(), 0));
  }
}
