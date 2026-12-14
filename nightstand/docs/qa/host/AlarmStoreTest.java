package os.nightstand.app;

import static org.junit.Assert.*;

import android.app.AlarmManager;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AlarmStoreTest {
  private Application app;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
  }

  private static Alarms.Alarm a(int id, int h, int m, boolean on) { return new Alarms.Alarm(id, h, m, 0b0011111, on); }
  private SharedPreferences prefs() { return app.getSharedPreferences(AlarmScheduler.PREFS, 0); }

  @Test public void staleEditorCannotUndoAnotherChange() {
    AlarmStore.replaceAll(app, Arrays.asList(a(1, 7, 0, true), a(2, 9, 30, true)));
    assertTrue(AlarmStore.update(app, a(2, 9, 30, false)));
    assertTrue(AlarmStore.update(app, a(1, 6, 45, true)));
    List<Alarms.Alarm> now = AlarmStore.load(app);
    assertEquals(2, now.size());
    assertEquals(6, now.get(0).hour);
    assertFalse("the other change survives", now.get(1).enabled);
  }

  @Test public void corruptValueComesBackFromTheLastGoodCopy() {
    AlarmStore.replaceAll(app, Arrays.asList(a(1, 7, 0, true)));
    AlarmStore.add(app, 8, 15, 0b0011111);
    prefs().edit().putString("alarms", "{broken").commit();
    List<Alarms.Alarm> back = AlarmStore.load(app);
    assertEquals(1, back.size());
    assertEquals(7, back.get(0).hour);
    assertFalse(AlarmStore.unreadable(app));
    assertEquals(Alarms.toJson(back), prefs().getString("alarms", null));
  }

  @Test public void twoCorruptCopiesAreNeverOverwritten() {
    prefs().edit().putString("alarms", "{broken").putString("alarms.bak", "also broken").commit();
    assertTrue(AlarmStore.load(app).isEmpty());
    assertTrue(AlarmStore.unreadable(app));
    assertNull(AlarmStore.add(app, 7, 0, 0));
    assertFalse(AlarmStore.update(app, a(1, 7, 0, true)));
    assertEquals("{broken", prefs().getString("alarms", null));
    AlarmStore.reset(app);
    assertFalse(AlarmStore.unreadable(app));
    assertNotNull(AlarmStore.add(app, 7, 0, 0));
  }

  @Test public void removeThenRestorePutsItBackInPlace() {
    AlarmStore.replaceAll(app, Arrays.asList(a(1, 7, 0, true), a(2, 8, 0, true), a(3, 9, 0, true)));
    Alarms.Alarm gone = AlarmStore.remove(app, 2);
    assertEquals(2, AlarmStore.load(app).size());
    assertTrue(AlarmStore.restore(app, gone));
    List<Alarms.Alarm> back = AlarmStore.load(app);
    assertEquals(Arrays.asList(1, 2, 3), Arrays.asList(back.get(0).id, back.get(1).id, back.get(2).id));
    assertNull(AlarmStore.remove(app, 99));
  }

  @Test public void addGivesTheNextIdAndArmsTheClock() {
    AlarmStore.replaceAll(app, Arrays.asList(a(4, 7, 0, true)));
    Alarms.Alarm added = AlarmStore.add(app, 6, 30, 0);
    assertEquals(5, added.id);
    assertTrue(added.enabled);
    assertNotNull(((AlarmManager) app.getSystemService(Context.ALARM_SERVICE)).getNextAlarmClock());
  }

  // Review Focus 2
  @Test public void dismissedOneTimeAlarmStaysOffWhenAnotherIsToggled() {
    Alarms.Alarm once = new Alarms.Alarm(1, 6, 0, 0, true);
    AlarmStore.replaceAll(app, Arrays.asList(once, a(2, 7, 0, true)));
    AlarmScheduler.dismissed(app, Alarms.nextTrigger(Arrays.asList(once), System.currentTimeMillis()));
    assertTrue(AlarmStore.update(app, a(2, 7, 0, false)));
    assertFalse(AlarmStore.load(app).get(0).enabled);
  }
}
