package os.nightstand.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Looper;
import android.view.MotionEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

/** The Music page for an hour-long episode on this Echo (P16). Every title and show here is made up. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PodcastTest {
  private static final long MIN = 60_000, HOUR = 60 * MIN;
  private static final String LONG_TITLE = "Ep. 412: The night bakery, the last train home and other stories from the late shift";
  private Application app;
  private Activity activity;
  private final List<Integer> actions = new ArrayList<>();
  private boolean paused;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_MUSIC, 10, 0);
  }

  @After
  public void stop() {
    SleepTimer.cancel(app);
    MediaWatcher.pause = c -> c.getTransportControls().pause();
  }

  private static void tap(MusicView v, float x, float y) {
    long t = android.os.SystemClock.uptimeMillis();
    v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0));
    v.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0));
  }

  private static void tap(MusicView v, RectF r) {
    assertFalse("nothing drawn there", r.isEmpty());
    tap(v, r.centerX(), r.centerY());
  }

  private static Bitmap art() {
    Bitmap b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
    Paint p = new Paint();
    p.setShader(new android.graphics.LinearGradient(0, 0, 300, 300, 0xff3a7bd5, 0xff1c2541,
        android.graphics.Shader.TileMode.CLAMP));
    new Canvas(b).drawRect(0, 0, 300, 300, p);
    return b;
  }

  private static MusicView.Now episode(long position, long duration, boolean canSeek) {
    MusicView.Now n = new MusicView.Now();
    n.title = "Ep. 12: Night trains";
    n.artist = "A made-up show";
    n.source = MusicView.YOUTUBE_MUSIC;
    n.playing = true;
    n.art = art();
    n.position = position;
    n.duration = duration;
    n.canSeek = canSeek;
    return n;
  }

  private MusicView page(MusicView.Now n) {
    MusicView v = new MusicView(activity, actions::add);
    v.update(n, true);
    Echo.render(v);
    return v;
  }

  /** A real session in this process with the given length and actions, visible through listener access. */
  private MediaController session(long duration, long playbackActions) {
    shadowOf((NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE))
        .setNotificationListenerAccessGranted(new ComponentName(app, MediaWatcher.class), true);
    MediaSession session = new MediaSession(app, "podcast");
    MediaMetadata meta = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Ep. 12: Night trains")
        .putLong(MediaMetadata.METADATA_KEY_DURATION, duration).build();
    PlaybackState state = new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 5 * MIN, 1)
        .setActions(playbackActions).build();
    session.setMetadata(meta);
    session.setPlaybackState(state);
    session.setActive(true);
    MediaController controller = new MediaController(app, session.getSessionToken());
    shadowOf(controller).setMetadata(meta);
    shadowOf(controller).setPlaybackState(state);
    MediaWatcher.pause = c -> paused = c == controller;
    shadowOf((MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE)).addController(controller);
    return controller;
  }

  @Test
  public void theSessionSaysWhetherItTakesAPosition() {
    MusicView.Now seekable = MusicView.Now.from(session(HOUR, PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SEEK_TO));
    assertTrue(seekable.canSeek);
    assertEquals(HOUR, seekable.duration);
    MusicView.Now fixed = MusicView.Now.from(session(HOUR, PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT));
    assertFalse(fixed.canSeek);
  }

  @Test
  public void aLongSeekableEpisodeJumpsInsteadOfSkipping() throws Exception {
    MusicView v = page(episode(10 * MIN, 75 * MIN, true));
    Echo.save(v, "podcast-playing");
    tap(v, v.control(MusicView.PREVIOUS));
    tap(v, v.control(MusicView.TOGGLE));
    tap(v, v.control(MusicView.NEXT));
    assertEquals(Arrays.asList(MusicView.BACK, MusicView.TOGGLE, MusicView.FORWARD), actions);
    for (int i = 0; i < 3; i++) assertTrue("96 px buttons", v.control(i).height() >= 96 - 1);
  }

  @Test
  public void songsAndUnseekableEpisodesKeepSkip() throws Exception {
    for (MusicView.Now n : Arrays.asList(episode(MIN, 4 * MIN, true), episode(10 * MIN, 75 * MIN, false))) {
      actions.clear();
      MusicView v = page(n);
      tap(v, v.control(MusicView.PREVIOUS));
      tap(v, v.control(MusicView.NEXT));
      assertEquals(Arrays.asList(MusicView.PREVIOUS, MusicView.NEXT), actions);
      assertTrue("the line is not a target", v.seekArea().isEmpty());
    }
  }

  @Test
  public void aTapOnTheLineGoesToThatPlace() throws Exception {
    MusicView v = page(episode(10 * MIN, 80 * MIN, true));
    RectF line = v.seekArea();
    assertTrue("a full-size target the width of the line: " + line, line.height() >= 64 && line.width() > 500);
    for (int i = 0; i < 3; i++) assertFalse("clear of the buttons", RectF.intersects(line, v.control(i)));
    tap(v, line.left + line.width() / 2, line.centerY());
    assertEquals(1, actions.size());
    int code = actions.get(0);
    assertTrue(MusicView.seeks(code));
    assertEquals("the middle of 80 minutes", 40 * MIN, MusicView.seekTarget(code, episode(10 * MIN, 80 * MIN, true)), 1000);
    actions.clear();
    tap(v, line.right - 2, line.centerY());
    assertEquals("the end", 80 * MIN, MusicView.seekTarget(actions.get(0), episode(0, 80 * MIN, true)), 30_000);
  }

  @Test
  public void seekTargetsStayInsideTheEpisodeAndNeverStartTheTimer() {
    MusicView.Now n = episode(10_000, HOUR, true);
    assertEquals(0, MusicView.seekTarget(MusicView.BACK, n));
    assertEquals(40_000, MusicView.seekTarget(MusicView.FORWARD, n));
    n.position = HOUR - 5_000;
    assertEquals(HOUR, MusicView.seekTarget(MusicView.FORWARD, n));
    assertEquals(HOUR / 4, MusicView.seekTarget(MusicView.SEEK_AT + LongListen.STEPS / 4, n));
    assertEquals("nothing playing", -1, MusicView.seekTarget(MusicView.BACK, null));
    assertEquals("a player that takes no position", -1, MusicView.seekTarget(MusicView.FORWARD, episode(0, HOUR, false)));
    for (int code : new int[] {MusicView.BACK, MusicView.FORWARD, MusicView.SEEK_AT, MusicView.SEEK_AT + LongListen.STEPS})
      assertTrue(MusicView.seeks(code));
    for (int minutes : MusicView.SLEEP) assertFalse("sleep codes are minutes", MusicView.seeks(minutes));
    for (int code : new int[] {MusicView.PREVIOUS, MusicView.TOGGLE, MusicView.NEXT, MusicView.OPEN_APP,
        MusicView.OPEN_ACCESS, MusicView.SLEEP_OFF, MusicView.PODCASTS})
      assertFalse(MusicView.seeks(code));
    for (int minutes : MusicView.SLEEP)
      for (int code : new int[] {MusicView.PREVIOUS, MusicView.TOGGLE, MusicView.NEXT, MusicView.OPEN_APP,
          MusicView.OPEN_ACCESS, MusicView.SLEEP_OFF, MusicView.BACK, MusicView.FORWARD, MusicView.PODCASTS})
        assertNotEquals("codes never clash with minutes", minutes, code);
  }

  @Test
  public void timesReadInHoursAndTimeLeft() throws Exception {
    MusicView v = page(episode(HOUR + 15 * MIN + 30_000, 2 * HOUR, true));
    assertArrayEquals(new String[] {"1:15:30", "44:30 left"}, v.times());
    v = page(episode(83_000, 214_000, true));
    assertArrayEquals("a song keeps its length", new String[] {"1:23", "3:34"}, v.times());
    v = page(episode(5 * MIN, 75 * MIN + 30_000, false));
    assertArrayEquals("an hour-long item that cannot seek still reads in hours", new String[] {"5:00", "1:15:30"}, v.times());
  }

  @Test
  public void aLongTitleTakesTwoLines() throws Exception {
    MusicView.Now n = episode(10 * MIN, HOUR, true);
    MusicView v = page(n);
    assertArrayEquals("a short title stays one line", new String[] {"Ep. 12: Night trains"}, v.titleLines());
    n.title = LONG_TITLE;
    v.update(n, true);
    Bitmap b = Echo.save(v, "podcast-long-title");
    String[] lines = v.titleLines();
    assertEquals(2, lines.length);
    assertTrue("breaks between words: " + lines[0], LONG_TITLE.startsWith(lines[0]) && !lines[0].endsWith(" "));
    assertTrue(lines[0].length() > 20);
    assertTrue("the rest, cut with an ellipsis: " + lines[1], lines[1].endsWith("…"));
    assertTrue(b != null);
    n.title = "Ep. 412: The night bakery and the last train";
    v.update(n, true);
    Echo.save(v, "podcast-two-lines");
    assertEquals(2, v.titleLines().length);
    assertFalse("the whole title shows", v.titleLines()[1].endsWith("…"));
    assertEquals(n.title, v.titleLines()[0] + " " + v.titleLines()[1]);
  }

  @Test
  public void thePodcastsButtonSitsWhereThereIsRoom() throws Exception {
    MusicView v = page(null);
    Echo.save(v, "podcast-nothing-playing");
    RectF podcasts = v.podcastsArea(), open = v.openArea();
    assertTrue("beside Open YouTube Music: " + podcasts + " " + open,
        podcasts.height() >= 64 && podcasts.left >= open.right + 8 && podcasts.centerY() == open.centerY());
    assertTrue(podcasts.right <= Echo.W - 76);
    tap(v, podcasts);
    tap(v, open);
    assertEquals(Arrays.asList(MusicView.PODCASTS, MusicView.OPEN_APP), actions);

    v = page(episode(MIN, HOUR, true));
    assertTrue("YouTube Music plays: no app link", v.openArea().isEmpty());
    podcasts = v.podcastsArea();
    assertTrue("Podcasts at the end of the controls row: " + podcasts,
        podcasts.height() >= 64 && podcasts.left > v.control(MusicView.NEXT).right + 16 && podcasts.right <= Echo.W - 75);
    actions.clear();
    tap(v, podcasts);
    assertEquals(Arrays.asList(MusicView.PODCASTS), actions);

    MusicView.Now phone = episode(MIN, HOUR, false);
    phone.source = "com.android.bluetooth";
    v = page(phone);
    assertTrue("another source: only the app link fits", v.podcastsArea().isEmpty());
    assertFalse(v.openArea().isEmpty());
  }

  @Test
  public void podcastsOpensTheLibraryElseThePlainApp() {
    assertNull("not installed", MusicView.app(app, true));
    ResolveInfo launcher = new ResolveInfo();
    launcher.activityInfo = new ActivityInfo();
    launcher.activityInfo.packageName = MusicView.YOUTUBE_MUSIC;
    launcher.activityInfo.name = "Launcher";
    shadowOf(app.getPackageManager()).addResolveInfoForIntent(
        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(MusicView.YOUTUBE_MUSIC), launcher);
    Intent plain = MusicView.app(app, true);
    assertNotNull("falls back to opening the app", plain);
    assertEquals(Intent.ACTION_MAIN, plain.getAction());
    assertEquals(Intent.ACTION_MAIN, MusicView.app(app, false).getAction());

    ResolveInfo library = new ResolveInfo();
    library.activityInfo = new ActivityInfo();
    library.activityInfo.packageName = MusicView.YOUTUBE_MUSIC;
    library.activityInfo.name = "UrlActivity";
    shadowOf(app.getPackageManager()).addResolveInfoForIntent(new Intent(Intent.ACTION_VIEW,
        android.net.Uri.parse(MusicView.PODCAST_LIBRARY)).setPackage(MusicView.YOUTUBE_MUSIC), library);
    Intent shows = MusicView.app(app, true);
    assertEquals(Intent.ACTION_VIEW, shows.getAction());
    assertEquals(MusicView.PODCAST_LIBRARY, shows.getDataString());
    assertEquals("only YouTube Music, never a browser", MusicView.YOUTUBE_MUSIC, shows.getPackage());
    assertEquals("Open YouTube Music stays the plain launch", Intent.ACTION_MAIN, MusicView.app(app, false).getAction());
  }

  @Test
  public void sixSleepPillsFitWithTheStopTime() throws Exception {
    assertArrayEquals(new int[] {15, 30, 45, 60, 90}, MusicView.SLEEP);
    SleepTimer.start(app, 90);
    MusicView v = page(episode(10 * MIN, 75 * MIN, true));
    Echo.save(v, "podcast-sleep-90");
    float end = 0;
    for (int i = 0; i <= MusicView.SLEEP.length; i++) {
      RectF pill = v.sleepPill(i);
      assertTrue("a full-size target: " + pill, pill.height() >= 64 && pill.width() >= 64);
      assertTrue("clear of its neighbour", pill.left - end >= 6);
      end = pill.right;
    }
    assertTrue("room for the whole stop time after them: " + end, Echo.W - 76 - end >= 130);
    assertTrue(v.getContentDescription().toString().contains("Sleep timer until"));
    tap(v, v.sleepPill(4));
    assertEquals(Arrays.asList(90), actions);
  }

  @Test
  public void theNinetyMinuteTimerPausesAtNinetyMinutes() {
    session(2 * HOUR, PlaybackState.ACTION_SEEK_TO);
    SleepTimer.start(app, 90);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(88));
    assertFalse("still playing at 88 minutes", paused);
    assertEquals(10, ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).getStreamVolume(AudioManager.STREAM_MUSIC));
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2 * 60 + 1));
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue("paused at 90", paused);
    assertEquals(0, SleepTimer.endsAt());
  }
}
