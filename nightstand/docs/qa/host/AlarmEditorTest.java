package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import java.util.Arrays;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AlarmEditorTest {
  // The dial sits at x 64, y 80, 640 square at 1280 × 800: centre (384, 400), radius 320.
  private static final float CX = 384, CY = 400, R = 320;
  private Application app;
  private Activity activity;
  private View root;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    root = activity.findViewById(android.R.id.content);
  }

  /** A point on the dial at a clock angle (degrees from 12) and a fraction of the radius. */
  private static float[] at(float deg, float fraction) {
    double t = Math.toRadians(deg);
    return new float[] {CX + R * fraction * (float) Math.sin(t), CY - R * fraction * (float) Math.cos(t)};
  }

  private static void tap(View v, float[] p) {
    EchoScreensTest.tap(v, p[0], p[1]);
  }

  private static void drag(View v, float[] from, float[] to) {
    long t = android.os.SystemClock.uptimeMillis();
    v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, from[0], from[1], 0));
    v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_MOVE, to[0], to[1], 0));
    v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, to[0], to[1], 0));
  }

  private AlarmEditorView editor(Alarms.Alarm a, Runnable closed) {
    AlarmEditorView e = AlarmEditorView.open(root, a, closed);
    Echo.layout(e);
    return e;
  }

  @Test public void dialMath() {
    assertEquals(0, TimeDial.angle(0, -1), .01);
    assertEquals(90, TimeDial.angle(1, 0), .01);
    assertEquals(180, TimeDial.angle(0, 1), .01);
    assertEquals(270, TimeDial.angle(-1, 0), .01);
    // 5-minute snap, and 58 minutes' worth of angle rounds to 0 without carrying.
    assertEquals(15, TimeDial.minuteAt(88));
    assertEquals(0, TimeDial.minuteAt(352));
    assertEquals(55, TimeDial.minuteAt(331));
    // At 7:30 the hour hand sits at 225°; grabbing it there keeps hour 7 (no jump).
    assertEquals(225, TimeDial.hourAngle(7, 30), .01);
    assertEquals(7, TimeDial.hourAt(225, 30));
    assertEquals(7, TimeDial.hourAt(235, 30));
    assertEquals(8, TimeDial.hourAt(250, 30));
    assertEquals(0, TimeDial.hourAt(358, 0));
    // Nearest hand in angle; both within 15°: the inner touch takes the hour hand.
    assertEquals(TimeDial.MINUTE, TimeDial.grab(10, .5f, 7, 0));
    assertEquals(TimeDial.HOUR, TimeDial.grab(212, .9f, 7, 0));
    assertEquals(TimeDial.HOUR, TimeDial.grab(1, .3f, 0, 0));
    assertEquals(TimeDial.MINUTE, TimeDial.grab(1, .7f, 0, 0));
    assertEquals(10, TimeDial.apart(355, 5), .01);
    assertEquals("12:05 AM", TimeDial.label(0, 5));
    assertEquals("7:30 PM", TimeDial.label(19, 30));
  }

  @Test public void dragsMoveTheNearestHandAndKeepAmPm() {
    AlarmEditorView e = editor(null, () -> {});
    TimeDial dial = e.dial();
    assertEquals(7, dial.hour24());
    assertEquals(0, dial.minute());
    tap(e, at(92, .6f)); // minute hand to 15
    assertEquals(15, dial.minute());
    assertEquals(7, dial.hour24());
    tap(e, at(300, .35f)); // hour hand to 10, still AM
    assertEquals(10, dial.hour24());
    assertEquals(15, dial.minute());
    e.toggleMeridiem();
    assertEquals(22, dial.hour24());
    tap(e, at(330, .35f)); // hour hand to 11, stays PM
    assertEquals(23, dial.hour24());
  }

  @Test public void newAlarmDefaultsToWeekdaysAndSaves() throws Exception {
    AlarmStore.replaceAll(app, Arrays.asList());
    int[] closed = {0};
    AlarmEditorView e = editor(null, () -> closed[0]++);
    assertEquals(AlarmEditorView.WEEKDAYS, e.days());
    Echo.save(e, "echo-alarm-editor");
    e.toggleDay(5);
    e.save();
    assertFalse(e.isOpen());
    assertEquals(1, closed[0]);
    List<Alarms.Alarm> saved = AlarmStore.load(app);
    assertEquals(1, saved.size());
    assertEquals(7, saved.get(0).hour);
    assertEquals(0b0111111, saved.get(0).days);
    assertTrue(saved.get(0).enabled);
  }

  @Test public void noDaysReadsOnce() throws Exception {
    AlarmEditorView e = editor(new Alarms.Alarm(3, 21, 45, 0, false), () -> {});
    assertTrue(e.getContentDescription().toString().contains("Once"));
    Echo.save(e, "echo-alarm-editor-night");
    e.save();
    Alarms.Alarm a = AlarmStore.load(app).isEmpty() ? null : AlarmStore.load(app).get(0);
    assertNull("an id not in the store isn't added by an edit", a);
  }

  @Test public void deleteOffersUndo() {
    AlarmStore.replaceAll(app, Arrays.asList(new Alarms.Alarm(1, 7, 0, 31, true)));
    int[] closed = {0};
    AlarmEditorView e = editor(AlarmStore.load(app).get(0), () -> closed[0]++);
    e.delete();
    assertTrue(AlarmStore.load(app).isEmpty());
    assertEquals("Alarm deleted", Snackbar.last());
    Snackbar.runLastAction();
    assertEquals(1, AlarmStore.load(app).size());
    assertEquals(2, closed[0]);
  }

  @Test public void cancelLeavesTheStoreAlone() {
    AlarmStore.replaceAll(app, Arrays.asList(new Alarms.Alarm(1, 7, 0, 31, true)));
    AlarmEditorView e = editor(AlarmStore.load(app).get(0), () -> {});
    tap(e, at(92, .6f));
    e.cancel();
    assertEquals(0, AlarmStore.load(app).get(0).minute);
    assertFalse(e.isOpen());
  }

  @Test public void openTimePicksATimeWithoutDays() {
    int[] picked = {-1, -1};
    AlarmEditorView e = AlarmEditorView.openTime(root, "Night from", 22, 0, (h, m) -> {
      picked[0] = h;
      picked[1] = m;
    }, null);
    Echo.layout(e);
    drag(e, at(2, .6f), at(180, .6f)); // grabs the minute hand at 12 and takes it to 6
    e.save();
    assertEquals(22, picked[0]);
    assertEquals(30, picked[1]);
  }

  @Test public void confirmSheetRunsOnlyOnConfirm() {
    int[] ran = {0};
    ConfirmSheet sheet = ConfirmSheet.show(root, "Unhide all photos?", "Unhide", () -> ran[0]++);
    Echo.layout(sheet);
    Echo.render(sheet);
    sheet.confirm();
    sheet.confirm();
    assertEquals(1, ran[0]);
  }
}
