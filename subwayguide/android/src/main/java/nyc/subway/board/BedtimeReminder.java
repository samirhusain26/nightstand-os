package nyc.subway.board;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import java.util.Calendar;
import java.util.function.Consumer;

/**
 * The bedtime reminder: once an evening at the time set in Settings → Night, a warm glow from the
 * bottom edge and a card inviting a wind-down, with one quiet bell. Nothing dims until Wind down is
 * tapped. MainActivity shows it only when no night, alarm, wind-down or other screen holds the board.
 */
@SuppressLint("ViewConstructor")
final class BedtimeReminder extends Sheet {
  /** Preferences key in "subway-board": the evening last shown, "yyyy-MM-dd". */
  static final String SHOWN = "bedtimeShown";
  /** The bell's level, of the notification volume. */
  static final float VOLUME = .25f;
  private static final int GLOW = 0x99FFAA50;

  /** The alarm's own bell, once, quietly; silent with the ringer off, notifications at zero, or music or a sleep sound playing. */
  static final Consumer<Context> BELL = c -> {
    AudioManager audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    if (audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
        || audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0 || audio.isMusicActive()
        || SleepSounds.playing()) return;
    try {
      short[] pcm = AlarmTone.bell();
      AudioTrack t = new AudioTrack.Builder()
          .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
          .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(AlarmTone.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
          .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length * 2).build();
      t.write(pcm, 0, pcm.length);
      t.setVolume(VOLUME);
      t.play();
      new Handler(Looper.getMainLooper()).postDelayed(t::release, pcm.length * 1000L / AlarmTone.RATE + 500);
    } catch (RuntimeException unavailable) {
      // no sound this evening; the card still shows
    }
  };
  /** Tests count the bell here instead. */
  static volatile Consumer<Context> chime = BELL;

  private final String body;
  private final RectF laterButton = new RectF(), windButton = new RectF();
  private final Paint glow = new Paint();
  private Runnable onWindDown;
  private int glowHeight;

  private BedtimeReminder(Context c, Runnable onWindDown, Runnable onClose) {
    super(c, Evening.WINDOW_MIN * 60_000L, onClose);
    this.onWindDown = onWindDown;
    body = "The light dims to dark over " + BoardSettings.integer(c, "windDownMin") + " minutes and the sound fades.";
    setContentDescription("Time to wind down. " + body + " Not now or Wind down.");
  }

  /** Switched on, inside its half hour, and not yet shown this evening. */
  static boolean due(Context c, Calendar now) {
    if (!BoardSettings.bool(c, "bedtime")) return false;
    int at = BoardSettings.integer(c, "bedtimeAt");
    return Evening.remind(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE), at)
        && !Evening.eveningOf(now, at).equals(prefs(c).getString(SHOWN, ""));
  }

  /** Shows it over from's window, marks this evening as shown and rings the bell. onWindDown runs after it has closed. */
  static BedtimeReminder show(View from, Calendar now, Runnable onWindDown, Runnable onClose) {
    Context c = from.getContext();
    prefs(c).edit().putString(SHOWN, Evening.eveningOf(now, BoardSettings.integer(c, "bedtimeAt"))).apply();
    BedtimeReminder sheet = Sheet.show(from, new BedtimeReminder(c, onWindDown, onClose));
    sheet.requestFocus();
    chime.accept(c.getApplicationContext());
    return sheet;
  }

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences(BoardSettings.PREFS, Context.MODE_PRIVATE);
  }

  /** The Wind down button. */
  void windDown() {
    Runnable run = onWindDown;
    onWindDown = null;
    close();
    if (run != null) run.run();
  }

  /** The Not now button. */
  void notNow() {
    close();
  }

  @Override
  protected void onDraw(Canvas c) {
    int h = getHeight();
    if (h != glowHeight) { // the soft glow rising from the bottom edge, under the dim and the card
      glowHeight = h;
      glow.setShader(new LinearGradient(0, h, 0, h * .4f, GLOW, GLOW & 0xFFFFFF, Shader.TileMode.CLAMP));
    }
    c.drawRect(0, h * .4f, getWidth(), h, glow);
    super.onDraw(c);
  }

  @Override
  void place(RectF panel, float w, float h, float s) {
    float pw = 640 * s, ph = 248 * s;
    panel.set((w - pw) / 2, h - 40 * s - ph, (w + pw) / 2, h - 40 * s);
    float bw = 200 * s, bh = Buttons.H * s, y = panel.bottom - 32 * s - bh;
    windButton.set(panel.right - 32 * s - bw, y, panel.right - 32 * s, y + bh);
    laterButton.set(windButton.left - 16 * s - bw, y, windButton.left - 16 * s, y + bh);
  }

  @Override
  void drawContent(Canvas c, float s) {
    float width = panel.width() - 64 * s;
    text(c, "Time to wind down", panel.left + 32 * s, panel.top + 64 * s, 28 * s, 600, Look.FG);
    text(c, Look.fit(Look.type(paint, getContext(), 20 * s, 500), body, width),
        panel.left + 32 * s, panel.top + 104 * s, 20 * s, 500, Look.MUTED);
    for (RectF b : new RectF[] {laterButton, windButton}) {
      int save = press.begin(c, b);
      Buttons.draw(c, b, b == windButton ? "Wind down" : "Not now", b == windButton, s);
      press.end(c, b, b.height() / 2, save);
    }
  }

  @Override
  RectF target(float x, float y) {
    float min = Press.MIN * getHeight() / 800f;
    return Press.hitRect(windButton, min).contains(x, y) ? windButton
        : Press.hitRect(laterButton, min).contains(x, y) ? laterButton : null;
  }

  @Override
  void tap(float x, float y) {
    RectF hit = target(x, y);
    if (hit == windButton) windDown();
    else if (hit == laterButton) notNow();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
    if (e.getAction() == KeyEvent.ACTION_UP) close();
    return true;
  }
}
