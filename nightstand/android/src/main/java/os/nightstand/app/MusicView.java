package os.nightstand.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.IntConsumer;

/**
 * Music page on the shared backdrop: the album art as a 420 px tile, title, artist and progress,
 * 96 px controls, the sleep timer's 64 px pills, and a row of six 64 px chips for sleep sounds.
 */
final class MusicView extends View implements TopBar.Owner {
  static final String YOUTUBE_MUSIC = "com.google.android.apps.youtube.music";
  static final int PREVIOUS = 0, TOGGLE = 1, NEXT = 2, OPEN_APP = 3, OPEN_ACCESS = 4, SLEEP_OFF = 5;
  /** Long listening: back 15 s, forward 30 s, YouTube Music's podcast shows; a place on the line is SEEK_AT + a step. */
  static final int BACK = 6, FORWARD = 7, PODCASTS = 8, SEEK_AT = 100_000;
  static final int[] SLEEP = {15, 30, 45, 60, 90};
  /** Unproven on the Echo: if YouTube Music does not take it, the button opens the app plainly. */
  static final String PODCAST_LIBRARY = "https://music.youtube.com/library/podcasts";
  /** The sleep sound chips, left to right. */
  static final int[] SOUNDS = {SleepSounds.THUNDERSTORM, SleepSounds.RAIN, SleepSounds.STREAM, SleepSounds.FOREST,
      SleepSounds.OCEAN, SleepSounds.FAN};
  private static final int ON_WHITE = 0xFF1A1F2B;
  /** Material Symbols Rounded "replay" (FILL 1, wght 300; Apache-2.0, Google). */
  static final String REPLAY =
      "M480-100q-70.77 0-132.61-26.77-61.85-26.77-107.85-72.77-46-46-72.77-107.85Q140-369.23 140-440q0-12.77 8.62-21.38Q157.23-470 170-470t21.38 8.62Q200-452.77 200-440q0 117 81.5 198.5T480-160q117 0 198.5-81.5T760-440q0-117-81.5-198.5T480-720h-10.62l42.47 42.46q8.92 8.93 8.8 20.89-.11 11.96-8.8 21.26-9.31 9.31-21.39 9.62-12.07.31-21.38-9l-89.92-90.31q-10.85-10.84-10.85-25.3 0-14.47 10.85-25.31L469.85-866q8.92-8.92 21.19-8.81 12.27.12 21.58 9.43 8.69 9.3 9 21.07.3 11.77-9 21.08L469.38-780H480q70.77 0 132.61 26.77 61.85 26.77 107.85 72.77 46 46 72.77 107.85Q820-510.77 820-440q0 70.77-26.77 132.61-26.77 61.85-72.77 107.85-46 46-107.85 72.77Q550.77-100 480-100Z";

  /** A snapshot of the active session; the view never holds the controller. */
  static final class Now {
    String title, artist, source;
    Bitmap art;
    boolean playing, canSeek;
    long position, duration;

    static Now from(MediaController c) {
      if (c == null) return null;
      Now n = new Now();
      MediaMetadata m = c.getMetadata();
      if (m != null) {
        n.title = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        n.artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        n.art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (n.art == null) n.art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (n.art == null) n.art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        n.duration = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
      }
      n.source = c.getPackageName();
      PlaybackState state = c.getPlaybackState();
      n.playing = MediaWatcher.isPlaying(c);
      if (state != null && state.getPosition() >= 0) {
        long since = n.playing ? SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime() : 0;
        n.position = state.getPosition() + (long) (since * state.getPlaybackSpeed());
      }
      n.canSeek = state != null && (state.getActions() & PlaybackState.ACTION_SEEK_TO) != 0;
      return n.title == null ? null : n;
    }
  }

  private final IntConsumer actions;
  private final PhotoBackdrop backdrop;
  private final Paint paint =
      new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
  private final GestureDetector gestures;
  private final Press press = new Press(this);
  private final TopBar bar;
  private final RectF[] controls = {new RectF(), new RectF(), new RectF()};
  private final RectF[] sleepPills = new RectF[SLEEP.length + 1];
  private final RectF[] soundChips = new RectF[SOUNDS.length];
  private final float[] soundWidths = new float[SOUNDS.length];
  private final RectF open = new RectF(), access = new RectF(), card = new RectF(), artBox = new RectF();
  /** Long listening: the progress line's touch area and the Podcasts pill; empty when not drawn. */
  private final RectF seekLine = new RectF(), podcasts = new RectF();
  private String[] titleLines = {}, times = {};
  private final Path clip = new Path();
  private Now now;
  private boolean allowed = true;

  MusicView(Context context, IntConsumer actions) {
    super(context);
    this.actions = actions;
    backdrop = PhotoBackdrop.get(context);
    bar = new TopBar(this, press, this::go);
    for (int i = 0; i < sleepPills.length; i++) sleepPills[i] = new RectF();
    for (int i = 0; i < soundChips.length; i++) soundChips[i] = new RectF();
    setFocusable(true);
    gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
      @Override public boolean onDown(MotionEvent e) {
        return true;
      }

      @Override public boolean onSingleTapUp(MotionEvent e) {
        return tap(e.getX(), e.getY());
      }
    });
    update(null, true);
  }

  private void go(int target) {
    if (getParent() instanceof ScreenHost) ((ScreenHost) getParent()).go(target);
  }

  static String sourceLabel(String pkg) {
    if (pkg == null) return "";
    if (YOUTUBE_MUSIC.equals(pkg)) return "YouTube Music";
    if (pkg.contains("bluetooth")) return "Playing from your phone";
    return "Playing";
  }

  /** Codes that move the episode rather than start a sleep timer. */
  static boolean seeks(int action) {
    return action == BACK || action == FORWARD || action >= SEEK_AT;
  }

  /** Where a jump or a tap on the line sends the session, or -1 when there is nothing it can move. */
  static long seekTarget(int action, Now n) {
    if (n == null || !n.canSeek || n.duration <= 0 || !seeks(action)) return -1;
    if (action >= SEEK_AT) return LongListen.at(action - SEEK_AT, n.duration);
    return LongListen.jump(n.position, n.duration, action == BACK ? -LongListen.BACK_MS : LongListen.FORWARD_MS);
  }

  /** YouTube Music at its podcast shows when it takes that link, else wherever it was left; null when it is missing. */
  static Intent app(Context c, boolean podcasts) {
    if (podcasts) {
      Intent shows = new Intent(Intent.ACTION_VIEW, Uri.parse(PODCAST_LIBRARY)).setPackage(YOUTUBE_MUSIC);
      if (shows.resolveActivity(c.getPackageManager()) != null) return shows;
    }
    return c.getPackageManager().getLaunchIntentForPackage(YOUTUBE_MUSIC);
  }

  /** Back 15 and forward 30 in place of skip, and a line that takes a tap: this Echo's long item from a player that seeks. */
  private boolean jumps() {
    return now != null && LongListen.on(now.duration, now.canSeek);
  }

  /** {@code allowed} is false until he grants notification-listener access. */
  void update(Now n, boolean allowed) {
    now = n;
    this.allowed = allowed;
    StringBuilder d = new StringBuilder("Music. ");
    if (!allowed) d.append("Allow music access so the Echo can show and control what's playing.");
    else if (n == null) d.append("Nothing playing. Open YouTube Music.");
    else d.append(sourceLabel(n.source)).append(". ").append(n.title).append(n.artist == null ? "" : " by " + n.artist)
        .append(n.playing ? ". Playing." : ". Paused.");
    long end = SleepTimer.endsAt();
    if (end > 0) d.append(" Sleep timer until ").append(clock(getContext(), end)).append('.');
    if (SleepSounds.playing()) d.append(' ').append(SleepSounds.name(SleepSounds.sound())).append(" playing.");
    setContentDescription(d);
    invalidate();
  }

  private static String clock(Context c, long millis) {
    SimpleDateFormat f = new SimpleDateFormat(BoardSettings.bool(c, "hour24") ? "HH:mm" : "h:mm", Locale.US);
    f.setTimeZone(TimeZone.getTimeZone(Alarms.ZONE.getId()));
    return f.format(new Date(millis));
  }

  void setReducedMotion(boolean reduced) {
    press.setReducedMotion(reduced);
    bar.setReducedMotion(reduced);
  }

  @Override public TopBar bar() {
    return bar;
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    bar.attach();
  }

  @Override
  protected void onDetachedFromWindow() {
    bar.detach();
    super.onDetachedFromWindow();
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) press.down(target(e.getX(), e.getY()));
    else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) press.up();
    return gestures.onTouchEvent(e) || super.onTouchEvent(e);
  }

  /** Each hit area at least 64 px. */
  private RectF target(float x, float y) {
    float min = Press.MIN * getHeight() / 800f;
    RectF top = bar.target(x, y, min);
    if (top != null) return top;
    List<List<RectF>> groups = !allowed ? Arrays.asList(Arrays.asList(access))
        : Arrays.asList(now != null ? Arrays.asList(controls) : Arrays.<RectF>asList(), Arrays.asList(seekLine),
            Arrays.asList(sleepPills), Arrays.asList(soundChips), Arrays.asList(open, podcasts));
    for (List<RectF> group : groups) {
      int i = Press.pick(group, x, y, min);
      if (i >= 0) return group.get(i);
    }
    return null;
  }

  private boolean tap(float x, float y) {
    RectF t = target(x, y);
    if (bar.tap(t)) return true;
    if (!allowed) {
      if (t == access) actions.accept(OPEN_ACCESS);
      return true;
    }
    for (int i = 0; i < controls.length; i++)
      if (t == controls[i]) {
        actions.accept(!jumps() || i == TOGGLE ? i : i == PREVIOUS ? BACK : FORWARD);
        return true;
      }
    if (t == seekLine) {
      actions.accept(SEEK_AT + LongListen.step((x - seekLine.left) / seekLine.width()));
      return true;
    }
    if (t == podcasts) {
      actions.accept(PODCASTS);
      return true;
    }
    for (int i = 0; i < sleepPills.length; i++)
      if (t == sleepPills[i]) {
        actions.accept(i < SLEEP.length ? SLEEP[i] : SLEEP_OFF);
        return true;
      }
    for (int i = 0; i < soundChips.length; i++)
      if (t == soundChips[i]) {
        toggleSound(SOUNDS[i]);
        return true;
      }
    if (t == open) {
      actions.accept(OPEN_APP);
      return true;
    }
    return false;
  }

  /** Starts the sound, or stops it when it is already playing. */
  void toggleSound(int sound) {
    if (SleepSounds.sound() == sound) SleepSounds.stop();
    else if (!SleepSounds.start(getContext(), sound, this::cannotPlay)) cannotPlay();
    update(now, allowed);
  }

  /** Audio focus was refused, or the sound's file is missing or unreadable. */
  private void cannotPlay() {
    Snackbar.show(this, "Sleep sounds can't play right now");
    update(now, allowed);
  }

  /** Tests: where sound chip i is drawn. */
  RectF soundChip(int i) {
    return new RectF(soundChips[i]);
  }

  /** Tests: where the app link is drawn; empty when it is not shown. */
  RectF openArea() {
    return new RectF(open);
  }

  /** Tests: where button i is drawn; empty when it is not offered. */
  RectF control(int i) {
    return new RectF(controls[i]);
  }

  /** Tests: the progress line's touch area; empty unless a long item from a player that seeks is shown. */
  RectF seekArea() {
    return new RectF(seekLine);
  }

  /** Tests: where the Podcasts pill is drawn; empty when it is not shown. */
  RectF podcastsArea() {
    return new RectF(podcasts);
  }

  /** Tests: where sleep pill i is drawn (the last is Off). */
  RectF sleepPill(int i) {
    return new RectF(sleepPills[i]);
  }

  /** Tests: the title as last drawn, one or two lines. */
  String[] titleLines() {
    return titleLines.clone();
  }

  /** Tests: the two times under the progress line as last drawn; empty without a line. */
  String[] times() {
    return times.clone();
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), s = h / 800f;
    if (w <= 0) return;
    if (ScreenHost.drawsBackdrop(this)) backdrop.drawVeiled(c, getWidth(), getHeight());
    bar.draw(c, w, s, backdrop, true);
    for (RectF r : controls) r.setEmpty();
    for (RectF r : sleepPills) r.setEmpty();
    for (RectF r : soundChips) r.setEmpty();
    open.setEmpty();
    access.setEmpty();
    seekLine.setEmpty();
    podcasts.setEmpty();
    titleLines = new String[0];
    times = new String[0];
    if (!allowed) {
      card.set(w / 2 - 360 * s, 220 * s, w / 2 + 360 * s, 560 * s);
      Glass.draw(c, card, Glass.RADIUS * s, backdrop, true, s);
      center(c, "Show what's playing", w / 2, 320 * s, 46 * s, 700, Look.FG);
      text(c, "Allow music access once so the Echo can read and control the music session.", card.left + 48 * s,
          380 * s, 22 * s, 500, Look.MUTED, card.width() - 96 * s);
      pill(c, "Allow music access", w / 2, 470 * s, s, access, true);
      return;
    }
    float size = 420 * s, top = 150 * s;
    artBox.set(76 * s, top, 76 * s + size, top + size);
    float radius = Glass.RADIUS * s;
    Glass.draw(c, artBox, radius, backdrop, true, s);
    if (now != null && now.art != null) {
      clip.reset();
      clip.addRoundRect(artBox, radius, radius, Path.Direction.CW);
      c.save();
      c.clipPath(clip);
      c.drawBitmap(now.art, null, artBox, paint);
      c.restore();
    } else {
      Icons.draw(c, Icons.MUSIC_NOTE, artBox.centerX() - 70 * s, artBox.centerY() - 70 * s, 140 * s, Look.FAINT);
    }
    float x = artBox.right + 64 * s, right = w - 76 * s, width = right - x;
    if (now == null) {
      text(c, "Nothing playing", x, 250 * s, 52 * s, 700, Look.FG, width);
      text(c, "Start something in YouTube Music, or play from your phone over Bluetooth.", x, 296 * s, 22 * s, 500,
          Look.MUTED, width);
    } else {
      boolean phone = now.source != null && now.source.contains("bluetooth");
      Icons.draw(c, phone ? Icons.BLUETOOTH : Icons.MUSIC_NOTE, x, 176 * s, 26 * s, Look.MUTED);
      text(c, sourceLabel(now.source), x + 34 * s, 198 * s, 22 * s, 600, Look.MUTED, width - 34 * s);
      titleLines = lines(now.title, width, s);
      boolean two = titleLines.length > 1; // an episode's long name: two lines at 40 px, the show name smaller under them
      for (int i = 0; i < titleLines.length; i++)
        text(c, titleLines[i], x, (two ? 240 + 42 * i : 258) * s, (two ? 40 : 52) * s, 700, Look.FG, width);
      if (now.artist != null) text(c, now.artist, x, (two ? 316 : 300) * s, (two ? 26 : 30) * s, 500, Look.MUTED, width);
      float barY = 330 * s;
      paint.setColor(0x4dffffff);
      c.drawRoundRect(x, barY, right, barY + 6 * s, 3 * s, 3 * s, paint);
      boolean jumps = jumps();
      if (now.duration > 0) progress(c, x, right, s, now.position, now.duration, jumps);
      if (jumps) seekLine.set(x, barY + 3 * s - 32 * s, right, barY + 3 * s + 32 * s);
      buttons(c, x, s, now.playing, jumps);
    }
    // Sleep timer: 64 px pills.
    float py = 578 * s, ph = 64 * s;
    long end = SleepTimer.endsAt();
    Icons.draw(c, Icons.BEDTIME, x, py - 15 * s, 30 * s, Look.FG);
    float pillX = x + 44 * s;
    for (int i = 0; i <= SLEEP.length; i++) {
      String label = i < SLEEP.length ? Integer.toString(SLEEP[i]) : "Off";
      Look.type(paint, getContext(), 22 * s, 600);
      float pw = Math.max(68 * s, paint.measureText(label) + 36 * s); // six pills and "Stops 10:30" share the row
      sleepPills[i].set(pillX, py - ph / 2, pillX + pw, py + ph / 2);
      chip(c, sleepPills[i], label, null, i == SLEEP.length && end == 0, s);
      pillX += pw + 8 * s;
    }
    if (end > 0) text(c, "Stops " + clock(getContext(), end), pillX + 10 * s, py + 8 * s, 20 * s, 500, Look.MUTED,
        right - pillX - 10 * s);
    // Sleep sounds: one row across the page, from the art's edge to the margin, the spare width shared out.
    float sy = py + ph + 22 * s + ph / 2, sx = artBox.left, spare = right - sx;
    Look.type(paint, getContext(), 22 * s, 600);
    for (int i = 0; i < SOUNDS.length; i++)
      spare -= soundWidths[i] = paint.measureText(SleepSounds.name(SOUNDS[i])) + 40 * s + 38 * s;
    for (int i = 0; i < SOUNDS.length; i++) {
      soundChips[i].set(sx, sy - ph / 2, sx + soundWidths[i], sy + ph / 2);
      chip(c, soundChips[i], SleepSounds.name(SOUNDS[i]), SleepSounds.ICONS[SOUNDS[i]],
          SleepSounds.sound() == SOUNDS[i], s);
      sx += soundWidths[i] + spare / (SOUNDS.length - 1);
    }
    // The app link: under the hint when nothing plays, at the end of the controls row beside another source.
    // Podcasts beside it when nothing plays, in its place while YouTube Music plays; beside another source only one fits.
    Look.type(paint, getContext(), 22 * s, 600);
    float ow = paint.measureText("Open YouTube Music") + 48 * s, pw = paint.measureText("Podcasts") + 48 * s;
    if (now == null || !YOUTUBE_MUSIC.equals(now.source)) {
      pill(c, "Open YouTube Music", now == null ? x + ow / 2 : right - ow / 2, (now == null ? 372 : 440) * s, s, open,
          false);
    }
    if (now == null) pill(c, "Podcasts", x + ow + 12 * s + pw / 2, 372 * s, s, podcasts, false);
    else if (YOUTUBE_MUSIC.equals(now.source)) pill(c, "Podcasts", right - pw / 2, 440 * s, s, podcasts, false);
  }

  /** The title on one line at 52 px, or broken between words into two at 40 px, the second cut to fit. */
  private String[] lines(String title, float width, float s) {
    Look.type(paint, getContext(), 52 * s, 700);
    if (paint.measureText(title) <= width) return new String[] {title};
    Look.type(paint, getContext(), 40 * s, 700);
    if (paint.measureText(title) <= width) return new String[] {title};
    int n = paint.breakText(title, true, width, null), space = title.lastIndexOf(' ', n);
    if (space > 0) n = space; // a single word wider than the line is broken where it must
    return new String[] {title.substring(0, n).trim(), Look.fit(paint, title.substring(n).trim(), width)};
  }

  /**
   * The filled part of the progress line and the two times under it. A line that takes a tap has a knob at the place
   * and ends with the time left.
   */
  private void progress(Canvas c, float x, float right, float s, long position, long length, boolean tappable) {
    float barY = 330 * s, width = right - x;
    paint.setColor(Look.FG);
    float fill = x + width * Math.max(0, Math.min(1, position / (float) length));
    c.drawRoundRect(x, barY, fill, barY + 6 * s, 3 * s, 3 * s, paint);
    if (tappable) {
      paint.setShadowLayer(6 * s, 0, 2 * s, 0x4D000000);
      c.drawCircle(fill, barY + 3 * s, 12 * s, paint);
      paint.clearShadowLayer();
    }
    times = new String[] {LongListen.time(position), tappable ? LongListen.left(position, length) : LongListen.time(length)};
    text(c, times[0], x, barY + 32 * s, 18 * s, 500, Look.MUTED, width / 2);
    paint.setTextAlign(Paint.Align.RIGHT);
    text(c, times[1], right, barY + 32 * s, 18 * s, 500, Look.MUTED, width / 2);
    paint.setTextAlign(Paint.Align.LEFT);
  }

  /**
   * 96 px targets; previous and next as glass buttons, play as a solid white disc. With {@code jumps} the outer two are
   * back 15 and forward 30.
   */
  private void buttons(Canvas c, float x, float s, boolean playing, boolean jumps) {
    float cy = 440 * s, button = 96 * s, icon = 48 * s;
    String[] icons = {Icons.SKIP_PREVIOUS, playing ? Icons.PAUSE : Icons.PLAY_ARROW, Icons.SKIP_NEXT};
    for (int i = 0; i < 3; i++) {
      float cx = x + button / 2 + i * (button + 28 * s);
      RectF r = controls[i];
      r.set(cx - button / 2, cy - button / 2, cx + button / 2, cy + button / 2);
      int save = press.begin(c, r);
      if (i == TOGGLE) {
        paint.setColor(Look.FG);
        c.drawCircle(cx, cy, button / 2, paint);
      } else Glass.draw(c, r, Glass.PILL, backdrop, true, s);
      if (jumps && i != TOGGLE) jump(c, i == PREVIOUS ? "15" : "30", i == NEXT, cx, cy, 52 * s);
      else Icons.draw(c, icons[i], cx - icon / 2, cy - icon / 2, icon, i == TOGGLE ? ON_WHITE : Look.FG);
      press.end(c, r, button / 2, save);
    }
  }

  /** Material Symbols has no "replay 15": both jumps are its circular arrow, mirrored for forward, with the seconds in it. */
  private void jump(Canvas c, String seconds, boolean forward, float cx, float cy, float icon) {
    c.save();
    if (forward) c.scale(-1, 1, cx, cy);
    Icons.draw(c, REPLAY, cx - icon / 2, cy - icon / 2, icon, Look.FG);
    c.restore();
    center(c, seconds, cx, cy + icon * (.042f + .11f), icon * .3f, 700, Look.FG); // the arc's centre sits 4 % low
  }

  /** A glass chip; selected shows the accent ring. */
  private void chip(Canvas c, RectF r, String label, String icon, boolean selected, float s) {
    int save = press.begin(c, r);
    Glass.draw(c, r, Glass.PILL, backdrop, true, s);
    if (selected) {
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(2.5f * s);
      paint.setColor(Look.ACCENT);
      float in = 1.25f * s;
      c.drawRoundRect(r.left + in, r.top + in, r.right - in, r.bottom - in, r.height() / 2, r.height() / 2, paint);
      paint.setStyle(Paint.Style.FILL);
    }
    if (icon == null) center(c, label, r.centerX(), r.centerY() + 8 * s, 22 * s, 600, Look.FG);
    else {
      Icons.draw(c, icon, r.left + 20 * s, r.centerY() - 14 * s, 28 * s, selected ? Look.ACCENT : Look.FG);
      text(c, label, r.left + 58 * s, r.centerY() + 8 * s, 22 * s, 600, Look.FG, r.width());
    }
    press.end(c, r, r.height() / 2, save);
  }

  private void pill(Canvas c, String label, float cx, float cy, float s, RectF out, boolean strong) {
    Look.type(paint, getContext(), (strong ? 24 : 22) * s, 600);
    float pw = paint.measureText(label) + 48 * s, ph = 64 * s;
    out.set(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2);
    int save = press.begin(c, out);
    if (strong) {
      paint.setColor(Look.FG);
      c.drawRoundRect(out, ph / 2, ph / 2, paint);
    } else Glass.draw(c, out, Glass.PILL, backdrop, true, s);
    center(c, label, cx, cy + 8 * s, (strong ? 24 : 22) * s, 600, strong ? ON_WHITE : Look.FG);
    press.end(c, out, ph / 2, save);
  }

  private void text(Canvas c, String value, float x, float y, float size, int weight, int color, float width) {
    if (value == null) return;
    Look.type(paint, getContext(), size, weight).setColor(color);
    c.drawText(Look.fit(paint, value, width), x, y, paint);
  }

  private void center(Canvas c, String value, float x, float y, float size, int weight, int color) {
    paint.setTextAlign(Paint.Align.CENTER);
    text(c, value, x, y, size, weight, color, Float.MAX_VALUE);
    paint.setTextAlign(Paint.Align.LEFT);
  }
}
