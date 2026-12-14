package os.nightstand.app;

import android.content.Context;
import android.view.KeyEvent;

/**
 * Holding a volume button as a shortcut: snooze on a ringing alarm, a sleep sound from the night
 * clock. A first press is always left to Android, so the volume changes exactly as before; while a
 * button is held where a shortcut applies, its repeats are eaten (the volume does not run away)
 * and the shortcut runs once, HOLD_MS after the press. Where the buttons never reach the app,
 * nothing changes at all.
 */
final class SideButtons {
  static final long HOLD_MS = 800; // owner: a natural one-second hold must count (the press reaches the board ~150 ms late)
  /** The press time of the hold that already acted: its later repeats are eaten wherever they land. */
  private long acted = -1;

  static boolean volume(int keyCode) {
    return keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN;
  }

  /** Call from onKeyDown with whether a shortcut applies now. True when the event was used and must not reach Android. */
  boolean onKeyDown(KeyEvent e, boolean applies, Runnable shortcut) {
    if (!volume(e.getKeyCode())) return false;
    if (e.getDownTime() == acted) return true;
    if (!applies || e.getRepeatCount() == 0) return false;
    if (e.getEventTime() - e.getDownTime() >= HOLD_MS) {
      acted = e.getDownTime();
      shortcut.run();
    }
    return true;
  }

  /** The night clock's shortcut: stops a sleep sound that plays, else starts the last one played. */
  static void sleepSound(Context c) {
    if (SleepSounds.playing()) SleepSounds.stop();
    else SleepSounds.start(c, BoardSettings.integer(c, "sleepSound"));
  }
}
