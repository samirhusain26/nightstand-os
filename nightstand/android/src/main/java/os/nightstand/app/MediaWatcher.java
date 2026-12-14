package os.nightstand.app;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;
import java.util.List;

/**
 * Listener access lets the app read every media session: YouTube Music and the Bluetooth
 * sink alike. The service itself does nothing; the system binding is what grants access.
 */
public final class MediaWatcher extends NotificationListenerService {
  /** How a session is paused; host tests swap it because Robolectric drops transport calls. */
  static java.util.function.Consumer<MediaController> pause = c -> c.getTransportControls().pause();

  static boolean hasAccess(Context c) {
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    return nm != null && nm.isNotificationListenerAccessGranted(new ComponentName(c, MediaWatcher.class));
  }

  /** The first playing session, else the most recent one; null without access or sessions. */
  static MediaController active(Context c) {
    if (!hasAccess(c)) return null;
    try {
      MediaSessionManager m = c.getSystemService(MediaSessionManager.class);
      List<MediaController> sessions = m.getActiveSessions(new ComponentName(c, MediaWatcher.class));
      for (MediaController s : sessions) if (isPlaying(s)) return s;
      return sessions.isEmpty() ? null : sessions.get(0);
    } catch (SecurityException revoked) {
      return null;
    }
  }

  static boolean isPlaying(MediaController c) {
    PlaybackState state = c == null ? null : c.getPlaybackState();
    return state != null && state.getState() == PlaybackState.STATE_PLAYING;
  }
}
