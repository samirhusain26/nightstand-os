package os.nightstand.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * The Echo has no battery: after a power cut, boot or update, an alarm that came due meanwhile is
 * reported as missed (never rung late) and the next alarm is armed again.
 */
public final class AlarmReceiver extends BroadcastReceiver {
  @Override
  public void onReceive(Context context, Intent intent) {
    String action = intent.getAction();
    if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action))
      AlarmScheduler.started(context);
    else AlarmScheduler.reschedule(context);
  }
}
