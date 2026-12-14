package nyc.subway.board;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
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
import android.view.View;
import java.nio.ShortBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = Echo.QUALIFIERS)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MusicTest {
  private Application app;
  private Activity activity;
  private AudioManager audio;
  private boolean paused;

  @Before
  public void start() {
    Echo.useBundledFont();
    app = RuntimeEnvironment.getApplication();
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, 10, 0);
  }

  @After
  public void stop() {
    SleepTimer.cancel(app);
    SleepSounds.stop();
    SoundPlayer.opener = SoundFile::open;
    MediaWatcher.pause = c -> c.getTransportControls().pause();
  }

  /** The host build has no res/raw, so recordings play from a canned second of silence. */
  private static void canned() {
    SoundPlayer.opener = (context, file) -> new SleepSounds.Feed() {
      @Override public int rate() {
        return 32000;
      }

      @Override public int frames() {
        return 32000;
      }

      @Override public ShortBuffer more() {
        return ShortBuffer.allocate(3200);
      }

      @Override public void close() {}
    };
  }

  private static void tap(View v, float x, float y) {
    long t = android.os.SystemClock.uptimeMillis();
    v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0));
    v.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0));
  }

  /** A real session in this process, visible through the listener-gated session list. */
  private MediaController playing(int state) {
    shadowOf((NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE))
        .setNotificationListenerAccessGranted(new ComponentName(app, MediaWatcher.class), true);
    MediaSession session = new MediaSession(app, "test");
    session.setCallback(new MediaSession.Callback() {
      @Override public void onPause() {
        paused = true;
      }
    });
    session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Song title")
        .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist").build());
    session.setPlaybackState(new PlaybackState.Builder().setState(state, 0, 1).build());
    session.setActive(true);
    MediaController controller = new MediaController(app, session.getSessionToken());
    MediaWatcher.pause = c -> paused = c == controller;
    shadowOf(controller).setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Song title")
        .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist").build());
    shadowOf(controller).setPlaybackState(new PlaybackState.Builder().setState(state, 0, 1).build());
    shadowOf((MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE)).addController(controller);
    return controller;
  }

  private static Bitmap art() {
    Bitmap b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Paint p = new Paint();
    p.setShader(new android.graphics.LinearGradient(0, 0, 300, 300, 0xffff5f6d, 0xff2a3fb8,
        android.graphics.Shader.TileMode.CLAMP));
    c.drawRect(0, 0, 300, 300, p);
    return b;
  }

  @Test
  public void showsTitleAndBluetoothSource() throws Exception {
    MusicView view = new MusicView(activity, action -> {});
    MusicView.Now now = new MusicView.Now();
    now.title = "Song title";
    now.artist = "Artist";
    now.source = "com.android.bluetooth";
    now.playing = true;
    view.update(now, true);
    String said = view.getContentDescription().toString();
    assertTrue(said, said.contains("Song title") && said.contains("Playing from your phone"));
    now.source = MusicView.YOUTUBE_MUSIC;
    view.update(now, true);
    assertTrue(view.getContentDescription().toString().contains("YouTube Music"));
  }

  @Test
  public void activeSessionReadsThroughListenerAccess() {
    assertNull("no access, no sessions", MediaWatcher.active(app));
    playing(PlaybackState.STATE_PLAYING);
    assertTrue(MediaWatcher.hasAccess(app));
    MusicView.Now now = MusicView.Now.from(MediaWatcher.active(app));
    assertEquals("Song title", now.title);
    assertTrue(now.playing);
  }

  @Test
  public void sleepTimerPausesAndRestoresVolume() {
    playing(PlaybackState.STATE_PLAYING);
    SleepTimer.start(app, 15);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(14 * 60 + 30));
    assertEquals("fading", 5, audio.getStreamVolume(AudioManager.STREAM_MUSIC), 1);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31));
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue("paused at the end", paused);
    assertEquals("volume back for next time", 10, audio.getStreamVolume(AudioManager.STREAM_MUSIC));
    assertEquals(0, SleepTimer.endsAt());
  }

  @Test
  public void restoresVolumeAfterCancel() {
    SleepTimer.start(app, 15);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(14 * 60 + 40));
    assertTrue(audio.getStreamVolume(AudioManager.STREAM_MUSIC) < 10);
    SleepTimer.cancel(app);
    assertEquals(10, audio.getStreamVolume(AudioManager.STREAM_MUSIC));
    assertEquals(0, SleepTimer.endsAt());
  }

  @Test
  public void musicRendersOnTheSharedBackdrop() throws Exception {
    MusicView view = new MusicView(activity, action -> {});
    MusicView.Now now = new MusicView.Now();
    now.title = "Song title";
    now.artist = "Artist";
    now.source = MusicView.YOUTUBE_MUSIC;
    now.playing = true;
    now.art = art();
    now.position = 83_000;
    now.duration = 214_000;
    view.update(now, true);
    Bitmap b = Echo.save(view, "echo-music");
    // No photo: the veiled Midnight gradient, whatever the art's colours.
    int corner = b.getPixel(20, Echo.H - 20);
    assertTrue("not tinted from the art", Color.red(corner) < Color.blue(corner));
    view.update(null, true);
    Echo.save(view, "echo-music-idle");
    view.update(null, false);
    Echo.save(view, "echo-music-no-access");
    assertTrue(view.getContentDescription().toString().contains("Allow music access"));
  }

  @Test
  public void sixSoundChipsFillOneRowWithFullSizeTargets() throws Exception {
    canned();
    MusicView view = new MusicView(activity, action -> {});
    view.update(null, true);
    Echo.render(view);
    assertArrayEquals(new int[] {SleepSounds.THUNDERSTORM, SleepSounds.RAIN, SleepSounds.STREAM, SleepSounds.FOREST,
        SleepSounds.OCEAN, SleepSounds.FAN}, MusicView.SOUNDS);
    float end = 0;
    for (int i = 0; i < MusicView.SOUNDS.length; i++) {
      RectF chip = view.soundChip(i);
      String name = SleepSounds.name(MusicView.SOUNDS[i]);
      assertTrue(name + " is a full-size target: " + chip, chip.height() >= 64 && chip.width() >= 100);
      if (i == 0) assertEquals("the row starts at the art's left edge", 76f, chip.left, 1f);
      else assertTrue(name + " keeps clear of its neighbour: " + chip, chip.left - end >= 8);
      assertEquals("one row", view.soundChip(0).top, chip.top, 0f);
      end = chip.right;
    }
    assertEquals("the row ends at the right margin", Echo.W - 76f, end, 1f);
    assertTrue("above the page dots", view.soundChip(0).bottom <= 740);

    for (int i = 0; i < MusicView.SOUNDS.length; i++) {
      RectF chip = view.soundChip(i);
      tap(view, chip.centerX(), chip.centerY());
      assertEquals("a tap starts " + SleepSounds.name(MusicView.SOUNDS[i]), MusicView.SOUNDS[i], SleepSounds.sound());
    }
    tap(view, view.soundChip(5).centerX(), view.soundChip(5).centerY());
    assertFalse("a tap on the playing one stops it", SleepSounds.playing());
  }

  @Test
  public void soundChipsStartAndStopSleepSounds() throws Exception {
    canned();
    MusicView view = new MusicView(activity, action -> {});
    view.update(null, true);
    view.toggleSound(SleepSounds.RAIN);
    assertEquals(SleepSounds.RAIN, SleepSounds.sound());
    assertTrue(view.getContentDescription().toString().contains("Rain playing"));
    Echo.save(view, "echo-music-rain");
    view.toggleSound(SleepSounds.FAN);
    assertEquals("one sound at a time", SleepSounds.FAN, SleepSounds.sound());
    assertTrue(view.getContentDescription().toString().contains("Fan playing"));
    view.toggleSound(SleepSounds.FAN);
    assertFalse(SleepSounds.playing());
  }

  @Test
  public void aSoundThatCannotPlaySaysSo() throws Exception {
    MusicView view = new MusicView(activity, action -> {});
    view.update(null, true);
    Snackbar.show(view, "something earlier");
    view.toggleSound(SleepSounds.THUNDERSTORM); // the host build has no such file
    Echo.until(() -> "Sleep sounds can't play right now".equals(Snackbar.last()));
    assertFalse(SleepSounds.playing());
    assertFalse("the page no longer says it plays", view.getContentDescription().toString().contains("Thunderstorm"));
  }

  @Test
  public void theAppLinkKeepsWorkingAwayFromTheSoundRow() throws Exception {
    List<Integer> actions = new ArrayList<>();
    MusicView view = new MusicView(activity, actions::add);
    view.update(null, true);
    Echo.render(view);
    RectF open = view.openArea();
    assertTrue("shown with nothing playing, as a full-size target: " + open, open.height() >= 64 && open.width() >= 200);
    for (int i = 0; i < MusicView.SOUNDS.length; i++)
      assertFalse("clear of the sound row", RectF.intersects(open, view.soundChip(i)));
    tap(view, open.centerX(), open.centerY());
    assertEquals(java.util.Arrays.asList(MusicView.OPEN_APP), actions);

    MusicView.Now now = new MusicView.Now();
    now.title = "Song title";
    now.source = "com.android.bluetooth";
    now.playing = true;
    view.update(now, true);
    Echo.save(view, "echo-music-phone");
    open = view.openArea();
    assertTrue("still offered while the phone plays: " + open, open.height() >= 64 && open.right <= Echo.W - 75);
    assertTrue("to the right of the three 96 px controls", open.left >= 560 + 3 * 96 + 2 * 28 + 16);
    tap(view, open.centerX(), open.centerY());
    assertEquals(2, actions.size());

    now.source = MusicView.YOUTUBE_MUSIC;
    view.update(now, true);
    Echo.render(view);
    assertTrue("not needed while YouTube Music itself plays", view.openArea().isEmpty());
  }

  @Test
  public void sleepTimerEndStopsSleepSounds() {
    assertTrue(SleepSounds.start(app, SleepSounds.FAN));
    SleepTimer.start(app, 15);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(15 * 60 + 1));
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse("sleep sounds end with the timer", SleepSounds.playing());
  }

  // Speakers were taken out on 2026-12-13. A unit that had a room picked starts on this Echo's music, sends nothing to
  // the home network and forgets the room's name and address. The id, name and address are made up.
  @Test
  public void aUnitThatHadASpeakerRoomPickedStartsCleanly() throws Exception {
    List<String> sent = new CopyOnWriteArrayList<>();
    HomeNet.transport = (group, port, packet, sends, listenPort, windowMs, reply) -> sent.add(group + ":" + port);
    HomeView.HomeState topBar = TopBar.current; // the board changes every page's top bar; it is put back
    // What the older build kept: the picked room, and the Music page's choice of it.
    app.getSharedPreferences("sonos", Context.MODE_PRIVATE).edit().putString("rooms",
        "[{\"id\":\"RINCON_MADEUP0001400\",\"name\":\"Den\",\"address\":\"127.0.0.1:1400\",\"top\":40}]").commit();
    RingActivity.showing = false; // an earlier suite's ring screen may not have paused
    MainActivity.UPDATE_INSTALLING.set(false);
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    controller.get().getSharedPreferences("subway-board", 0).edit().putString("settings", new JSONObject()
        .put("welcomeDone", true).put("dim", false).put("musicRoom", "RINCON_MADEUP0001400").toString()).commit();
    controller.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    controller.setup();
    try {
      View root = controller.get().findViewById(android.R.id.content);
      ScreenHost host = HostUiTest.first(root, ScreenHost.class);
      MusicView music = HostUiTest.first(root, MusicView.class);
      host.show(ScreenHost.MUSIC);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
      assertEquals(ScreenHost.MUSIC, host.current());
      String said = music.getContentDescription().toString();
      assertTrue("this Echo's own page: " + said, said.startsWith("Music. Allow music access"));
      assertTrue("nothing went to the home network: " + sent, sent.isEmpty());
      assertTrue("the room's name and address are gone",
          app.getSharedPreferences("sonos", Context.MODE_PRIVATE).getAll().isEmpty());
    } finally {
      controller.pause().stop().destroy();
      HomeNet.transport = HomeNet.REAL;
      TopBar.current = topBar;
    }
  }
}
