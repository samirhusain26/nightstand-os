package os.nightstand.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Arms one AlarmManager alarm clock for whichever comes first: the next alarm's sunrise (the
 * Sunrise setting early), a snooze, or the timer. A second one is armed for the next alarm's own
 * time, so its sound never depends on the sunrise screen still being there. Re-armed on every
 * change, on resume and after boot. "handled" records occurrences that were dismissed, skipped or
 * stopped, so none arms twice; "armed" is the occurrence waiting to be handled, which a fresh
 * start reports as missed.
 */
final class AlarmScheduler {
  static final String PREFS = "alarm-clock";

  private AlarmScheduler() {}

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
  }

  static List<Alarms.Alarm> load(Context c) {
    return AlarmStore.load(c);
  }

  static long timerEnd(Context c) {
    return prefs(c).getLong("timerEnd", 0);
  }

  static long snoozeUntil(Context c) {
    return prefs(c).getLong("snoozeUntil", 0);
  }

  static void setTimer(Context c, long endMillis) {
    prefs(c).edit().putLong("timerEnd", endMillis).commit();
    reschedule(c);
  }

  static void snooze(Context c, long untilMillis) {
    prefs(c).edit().putLong("snoozeUntil", untilMillis).commit();
    reschedule(c);
  }

  /** Options for every alarm from the board's settings, defaults for anything missing or odd. */
  static Alarms.Options options(Context c) {
    try {
      return new Alarms.Options(BoardSettings.integer(c, "alarmTone"), BoardSettings.integer(c, "alarmVolume"),
          BoardSettings.bool(c, "alarmRamp"), BoardSettings.integer(c, "alarmSnooze"),
          BoardSettings.integer(c, "alarmSunrise"), BoardSettings.integer(c, "alarmStopAfter"));
    } catch (RuntimeException unreadable) {
      return Alarms.Options.defaults();
    }
  }

  static boolean handled(Context c, long occurrence) {
    return Alarms.isHandled(prefs(c).getString("handled", ""), occurrence);
  }

  /**
   * An occurrence was dismissed, skipped before its sound, or stopped by "Stop ringing after":
   * it can't arm again, no snooze is left, and a one-time alarm turns itself off.
   */
  static void dismissed(Context c, long occurrence) {
    synchronized (AlarmStore.class) {
      SharedPreferences p = prefs(c);
      p.edit().remove("snoozeUntil").putString("handled", Alarms.withHandled(p.getString("handled", ""), occurrence))
          .commit();
    }
    Alarms.Alarm due = Alarms.dueAt(load(c), occurrence);
    if (due == null || due.days != 0 || !AlarmStore.update(c, new Alarms.Alarm(due.id, due.hour, due.minute, 0, false)))
      reschedule(c);
  }

  /** An alarm stopped by hand after its sound: the person is up, so no sunrise opens for Alarms.AWAKE_MS. */
  static void stopped(Context c, long occurrence) {
    prefs(c).edit().putLong("stoppedAt", System.currentTimeMillis()).commit();
    dismissed(c, occurrence);
  }

  /**
   * Records occurrence as missed for the status pill (AlarmStore.missedLabel) and handles it. Room
   * lamps a sunrise may have left on go back to how they were.
   */
  static void missed(Context c, long occurrence) {
    prefs(c).edit().putLong("missed", occurrence).commit();
    dismissed(c, occurrence);
    RingActivity.restoreLamps(c);
  }

  /**
   * After a boot or an update: an occurrence that came due while the board was down never rings
   * late; it is reported as missed instead. Then the next alarm is armed.
   */
  static void started(Context c) {
    SharedPreferences p = prefs(c);
    long missed = Alarms.missedAtStart(p.getLong("armed", 0), System.currentTimeMillis(), p.getString("handled", ""));
    if (missed > 0) missed(c, missed);
    else reschedule(c);
  }

  static void reschedule(Context c) {
    long now = System.currentTimeMillis();
    SharedPreferences p = prefs(c);
    String handled = p.getString("handled", "");
    String mode = null;
    long arm = Long.MAX_VALUE, trigger = 0;
    Long alarm = Alarms.nextTrigger(load(c), now, handled);
    // An armed occurrence that came due stays armed until it is handled.
    long armed = p.getLong("armed", 0);
    if (Alarms.missedAtStart(armed, now, handled) == 0) {
      armed = alarm == null ? 0 : alarm;
      p.edit().putLong("armed", armed).commit();
    }
    long occurrence = 0;
    if (alarm != null) {
      mode = "alarm";
      occurrence = trigger = alarm;
      long stopped = p.getLong("stoppedAt", 0); // ignored if the clock has since been set back
      long lead = GentleWake.lead(options(c).sunriseMs(), BoardSettings.bool(c, "alarmWake")); // the birdsong's five minutes, at least
      arm = Math.max(now, Alarms.sunriseStart(alarm, lead, stopped > now ? 0 : stopped + Alarms.AWAKE_MS));
      arm = Math.max(arm, RingActivity.peekEnds); // a sunrise under way waits out a peek at the board
    }
    long snooze = snoozeUntil(c);
    // A snooze rings again before the next alarm's sunrise may take the screen.
    if (snooze > now && snooze < (alarm == null ? Long.MAX_VALUE : alarm)) {
      mode = "alarm";
      trigger = arm = snooze;
      occurrence = armed > 0 && armed <= now ? armed : snooze;
    }
    long timer = timerEnd(c);
    if (timer > now && timer < arm) {
      mode = "timer";
      trigger = arm = timer;
    }
    AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
    PendingIntent ring = ring(c, 1, mode == null ? "alarm" : mode, trigger, occurrence);
    PendingIntent sound = ring(c, 3, "alarm", alarm == null ? 0 : alarm, alarm == null ? 0 : alarm);
    if (alarm == null) am.cancel(sound);
    if (mode == null) {
      am.cancel(ring);
      return;
    }
    PendingIntent show = PendingIntent.getActivity(c, 2,
        new Intent(c, MainActivity.class).putExtra("page", ScreenHost.CLOCK),
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    am.setAlarmClock(new AlarmManager.AlarmClockInfo(arm, show), ring);
    // While a sunrise shows, the ring screen starts the sound itself. This rings at the alarm's
    // time even if that screen has gone (a restart, a crash); a screen already ringing ignores it.
    if (alarm != null) am.setAlarmClock(new AlarmManager.AlarmClockInfo(alarm, show), sound);
  }

  private static PendingIntent ring(Context c, int request, String mode, long trigger, long occurrence) {
    return PendingIntent.getActivity(c, request,
        new Intent(c, RingActivity.class).putExtra("mode", mode).putExtra("trigger", trigger)
            .putExtra("occurrence", occurrence).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
  }

  /** "7:00 Mon" (or "07:00 Mon" in 24-hour time) for the next enabled alarm, or null. */
  static String nextLabel(Context c) {
    Long next = Alarms.nextTrigger(load(c), System.currentTimeMillis(), prefs(c).getString("handled", ""));
    if (next == null) return null;
    SimpleDateFormat f = new SimpleDateFormat(
        BoardSettings.bool(c, "hour24") ? "HH:mm EEE" : "h:mm EEE", Locale.US);
    f.setTimeZone(TimeZone.getTimeZone(Alarms.ZONE.getId()));
    return f.format(new Date(next));
  }
}
