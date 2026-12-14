package os.nightstand.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The only code that writes alarms. Each change reads the saved list fresh, so a stale page can't
 * undo another change, and keeps the previous value in "alarms.bak". While neither copy reads,
 * nothing is written until {@link #reset}.
 */
final class AlarmStore {
  private static final String KEY = "alarms", BACKUP = "alarms.bak";

  private AlarmStore() {}

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences(AlarmScheduler.PREFS, Context.MODE_PRIVATE);
  }

  /** Never null; restores "alarms" from "alarms.bak" when only the backup reads. */
  static synchronized List<Alarms.Alarm> load(Context c) {
    List<Alarms.Alarm> list = read(prefs(c));
    return list == null ? new ArrayList<>() : list;
  }

  /** Neither copy reads; while true no method writes. */
  static synchronized boolean unreadable(Context c) {
    return read(prefs(c)) == null;
  }

  /** Enabled, with id = highest id + 1; null when unreadable. */
  static Alarms.Alarm add(Context c, int hour, int minute, int days) {
    Alarms.Alarm[] added = {null};
    change(c, list -> {
      int id = 0;
      for (Alarms.Alarm a : list) id = Math.max(id, a.id);
      list.add(added[0] = new Alarms.Alarm(id + 1, hour, minute, days, true));
      return true;
    });
    return added[0];
  }

  /** Replaces the alarm with that id; false if it is gone or the store is unreadable. */
  static boolean update(Context c, Alarms.Alarm changed) {
    return change(c, list -> {
      for (int i = 0; i < list.size(); i++)
        if (list.get(i).id == changed.id) {
          list.set(i, changed);
          return true;
        }
      return false;
    });
  }

  /** The removed alarm, or null. */
  static Alarms.Alarm remove(Context c, int id) {
    Alarms.Alarm[] removed = {null};
    change(c, list -> {
      for (int i = 0; i < list.size(); i++)
        if (list.get(i).id == id) {
          removed[0] = list.remove(i);
          return true;
        }
      return false;
    });
    return removed[0];
  }

  /** Puts a removed alarm back, keeping ids ascending; false if its id is taken or unreadable. */
  static boolean restore(Context c, Alarms.Alarm removed) {
    return change(c, list -> {
      int at = 0;
      for (Alarms.Alarm a : list) {
        if (a.id == removed.id) return false;
        if (a.id < removed.id) at++;
      }
      list.add(at, removed);
      return true;
    });
  }

  /** "7:00" for an alarm that came due while the board was off or restarting, or null. */
  static String missedLabel(Context c) {
    long at = prefs(c).getLong("missed", 0);
    if (at <= 0) return null;
    java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("h:mm", java.util.Locale.US);
    f.setTimeZone(java.util.TimeZone.getTimeZone(Alarms.ZONE.getId()));
    return f.format(new java.util.Date(at));
  }

  /** The status pill was tapped. */
  static void clearMissed(Context c) {
    prefs(c).edit().remove("missed").commit();
  }

  /** Clears both copies: the only way out of unreadable. */
  static void reset(Context c) {
    synchronized (AlarmStore.class) {
      prefs(c).edit().remove(KEY).remove(BACKUP).commit();
    }
    AlarmScheduler.reschedule(c);
  }

  /** Tests and seeding only. */
  static void replaceAll(Context c, List<Alarms.Alarm> alarms) {
    synchronized (AlarmStore.class) {
      SharedPreferences p = prefs(c);
      p.edit().putString(BACKUP, p.getString(KEY, "[]")).putString(KEY, Alarms.toJson(alarms)).commit();
    }
    AlarmScheduler.reschedule(c);
  }

  /** The saved list, or null when neither copy reads. A missing backup doesn't count as readable. */
  private static List<Alarms.Alarm> read(SharedPreferences p) {
    List<Alarms.Alarm> list = Alarms.parse(p.getString(KEY, null));
    if (list != null) return list;
    list = p.contains(BACKUP) ? Alarms.parse(p.getString(BACKUP, null)) : null;
    if (list != null) p.edit().putString(KEY, Alarms.toJson(list)).commit();
    return list;
  }

  private static boolean change(Context c, Predicate<List<Alarms.Alarm>> edit) {
    synchronized (AlarmStore.class) {
      SharedPreferences p = prefs(c);
      List<Alarms.Alarm> list = read(p);
      if (list == null || !edit.test(list)) return false;
      p.edit().putString(BACKUP, p.getString(KEY, "[]")).putString(KEY, Alarms.toJson(list)).commit();
    }
    AlarmScheduler.reschedule(c);
    return true;
  }
}
