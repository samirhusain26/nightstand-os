package os.nightstand.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Bundle;

/**
 * Foreground trampoline for PackageInstaller's pending user confirmation result. Outcomes go back
 * to the board, which shows them as a snackbar (extra {@link #MESSAGE}).
 */
public final class UpdateInstallActivity extends Activity {
  static final String MESSAGE = "snackbar";

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    Intent result = getIntent();
    int id = result.getIntExtra(UpdateInstaller.CALLBACK_SESSION, -1);
    int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
    String message = null;
    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
      Intent confirmation = result.getParcelableExtra(Intent.EXTRA_INTENT);
      if (confirmation != null) {
        try {
          startActivity(confirmation);
        } catch (RuntimeException failure) {
          UpdateInstaller.abandon(this, id);
          message = "Open Update app and tap Install update again.";
        }
      } else {
        UpdateInstaller.abandon(this, id);
        message = "Android couldn't open the installer. Try Install update again.";
      }
    } else if (status == PackageInstaller.STATUS_SUCCESS) {
      UpdateInstaller.finished(this, id);
      message = "Nightstand OS updated";
    } else {
      UpdateInstaller.finished(this, id);
      String detail = result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
      message = status == PackageInstaller.STATUS_FAILURE_BLOCKED
          ? "Android blocked this install. Allow installs from Nightstand OS in Android settings, then try again."
          : "Android couldn't install the update. " + (detail == null ? "Try again." : detail);
    }
    if (message != null) {
      try {
        startActivity(new Intent(this, MainActivity.class).putExtra(MESSAGE, message)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      } catch (RuntimeException unavailable) { /* The board isn't there to tell. */ }
    }
    finish();
  }
}
