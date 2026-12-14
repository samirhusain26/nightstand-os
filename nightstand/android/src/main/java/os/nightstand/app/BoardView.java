package os.nightstand.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Commute: one card under the top bar is the offline route map (cream by day, tinted navy when
 * the room is dim); its left side fades to navy under the trip, the leave time and the next two
 * trains. Pinch the map to zoom, tap it for the full route. The nearest Citi Bike docks sit in a
 * glass shelf along the bottom.
 */
public final class BoardView extends FrameLayout implements TopBar.Owner {
  private static final ThreadPoolExecutor MAP_COMPOSER = new ThreadPoolExecutor(1, 1,
      0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), runnable -> {
        Thread thread = new Thread(runnable, "Board-map-composer");
        thread.setDaemon(true);
        return thread;
      });
  static final long MAP_FADE_MS = 600;
  /** Lux below which the room counts as dim, and above which it is light again. */
  static final float DIM_LUX = 15, LIGHT_LUX = 30;
  /** Share of the map card's width the text column covers; the map centres in the rest. */
  static final float TEXT_SHARE = .42f;
  /** Map zoom: nearby stops start a little zoomed out; pinch stays within MIN..MAX. */
  static final float NEAR_ZOOM = 1.6f, MIN_ZOOM = .6f, MAX_ZOOM = 8f;
  private static final Paint BULLET_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.FILTER_BITMAP_FLAG);
  private String selection = "", station = "", route = "", direction = "";
  private String headline = "", detail = "", alert = "";
  private String routeStatus = "", platformArrivals = "", consideredLines = "";
  private int walkMinutes, bufferMinutes;
  private List<String> onwardStops = java.util.Collections.emptyList();
  private Decision guidance;
  private long now;
  private volatile Bitmap background;
  private volatile int backgroundRevision = -1;
  private volatile int mapRevision;
  private final Object bitmapLock = new Object();
  private FutureTask<Void> mapTask;
  private final boolean asyncMapComposition;
  private boolean mapDirty = true;
  private final RouteMap map;
  private final View mapTarget, settings, tripTarget;
  private Runnable openTrips;
  private boolean fullRoute, pinched;
  private float zoom = NEAR_ZOOM, pinch = 1, previousScale = 1;
  private LinearGradient scrim;
  private String mapPattern = "";
  private final View spokenBoard;
  private final BikeStrip bikes;
  private final Runnable openSettings;
  private final PhotoBackdrop backdrop;
  private final Press press = new Press(this);
  private final TopBar bar;
  private final TextFade leave = new TextFade(this);
  private final RectF left = new RectF(), card = new RectF(), shelf = new RectF(), mapRect = new RectF(),
      mapTap = new RectF(), notice = new RectF(), area = new RectF();
  private final Matrix shaderMatrix = new Matrix();
  // The day or night map that was showing, crossfading out over MAP_FADE_MS once the new one is ready.
  private Bitmap previousMap, shaderOf, previousShaderOf;
  private BitmapShader mapShader, previousShader;
  private long mapFadeStart;
  private boolean dark, roomDim, pendingDim, touching;
  private RectF barTarget;
  private SensorManager sensors;
  private final SensorEventListener light = new SensorEventListener() {
    @Override public void onSensorChanged(SensorEvent e) {
      float lux = e.values[0];
      boolean dim = lux < DIM_LUX || (roomDim && lux <= LIGHT_LUX);
      if (dim == roomDim) return;
      roomDim = dim;
      applyMapMode();
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
  };

  public BoardView(Context context, Runnable openSettings) {
    this(context, openSettings, name -> LocalBoard.openAsset(context, name), true);
  }

  BoardView(Context context, Runnable openSettings, RouteMap.Assets assets) {
    this(context, openSettings, assets, false);
  }

  private BoardView(Context context, Runnable openSettings, RouteMap.Assets assets,
      boolean asyncMapComposition) {
    super(context);
    this.openSettings = openSettings;
    this.asyncMapComposition = asyncMapComposition;
    backdrop = PhotoBackdrop.get(context);
    bar = new TopBar(this, press, this::go);
    map = new RouteMap(assets);
    map.setZoom(zoom);
    setWillNotDraw(false);
    spokenBoard = new View(context);
    spokenBoard.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    addView(spokenBoard, new LayoutParams(-1, -1));
    spokenBoard.setOnClickListener(v -> showExplanation(context));
    spokenBoard.setAccessibilityDelegate(new View.AccessibilityDelegate() {
      @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(host, info);
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
            AccessibilityNodeInfo.ACTION_CLICK, "Explain departure"));
      }
    });
    spokenBoard.setFocusable(true);
    spokenBoard.setContentDescription("Departure board");
    mapTarget = new View(context);
    mapTarget.setFocusable(true);
    mapTarget.setOnClickListener(v -> {
      if (pinched) return;
      fullRoute = !fullRoute;
      zoom = fullRoute ? 1 : NEAR_ZOOM;
      map.setZoom(zoom);
      remapNow();
    });
    ScaleGestureDetector pinchMap = new ScaleGestureDetector(context,
        new ScaleGestureDetector.SimpleOnScaleGestureListener() {
          @Override public boolean onScaleBegin(ScaleGestureDetector d) {
            pinched = true;
            return map.available();
          }

          @Override public boolean onScale(ScaleGestureDetector d) {
            pinch = Math.max(zoom / MAX_ZOOM, Math.min(zoom / MIN_ZOOM, pinch * d.getScaleFactor()));
            invalidate();
            return true;
          }

          @Override public void onScaleEnd(ScaleGestureDetector d) {
            settleZoom();
          }
        });
    pinchMap.setQuickScaleEnabled(false);
    mapTarget.setOnTouchListener((v, e) -> {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) pinched = false;
      // A second finger is a pinch, not the start of a page swipe.
      if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) v.getParent().requestDisallowInterceptTouchEvent(true);
      pinchMap.onTouchEvent(e);
      return false;
    });
    addView(mapTarget, new LayoutParams(1, 1));
    View noticeTarget = new View(context);
    noticeTarget.setFocusable(true);
    noticeTarget.setContentDescription("Service notice. Tap to read.");
    noticeTarget.setOnClickListener(v -> showNotice(context));
    addView(noticeTarget, new LayoutParams(1, 1));
    noticeTarget.setTag("service-notice-action");
    // The gear is drawn by the top bar; this target gives TalkBack a named button over it.
    settings = new View(context);
    settings.setContentDescription("Settings");
    settings.setFocusable(true);
    settings.setOnClickListener(v -> go(ScreenHost.SETTINGS));
    addView(settings, new LayoutParams(1, 1));
    // Over the trip's name: lists the saved trips. Shown only when there are some.
    tripTarget = new View(context);
    tripTarget.setContentDescription("Change trip");
    tripTarget.setFocusable(true);
    tripTarget.setVisibility(GONE);
    tripTarget.setOnClickListener(v -> { if (openTrips != null) openTrips.run(); });
    addView(tripTarget, new LayoutParams(1, 1));
    bikes = new BikeStrip(context);
    addView(bikes, new LayoutParams(1, 1));
  }

  /** What a tap on the trip's name opens (the saved trips); null when there are none, and the name stays plain. */
  void setTripSwitch(Runnable open) {
    if ((open == null) != (openTrips == null)) invalidate();
    openTrips = open;
    tripTarget.setVisibility(open == null ? GONE : VISIBLE);
  }

  BikeStrip bikes() {
    return bikes;
  }

  private void go(int target) {
    if (target == ScreenHost.SETTINGS) openSettings.run();
    else if (getParent() instanceof ScreenHost) ((ScreenHost) getParent()).go(target);
  }

  /** Supplies route-specific coverage and the evidence used to explain the chosen train. */
  void updateContext(String routeStatus, String platformArrivals, int walkMinutes,
      int bufferMinutes, List<String> onwardStops) {
    updateContext(routeStatus, platformArrivals, walkMinutes, bufferMinutes, onwardStops, "");
  }

  void updateContext(String routeStatus, String platformArrivals, int walkMinutes,
      int bufferMinutes, List<String> onwardStops, String consideredLines) {
    this.routeStatus = routeStatus == null ? "" : routeStatus.trim();
    this.platformArrivals = platformArrivals == null ? "" : platformArrivals.trim();
    this.walkMinutes = Math.max(0, walkMinutes);
    this.bufferMinutes = Math.max(0, bufferMinutes);
    this.onwardStops = onwardStops == null ? java.util.Collections.emptyList() : new java.util.ArrayList<>(onwardStops);
    this.consideredLines = consideredLines == null ? "" : consideredLines.trim();
  }

  /** weatherKind and weather are accepted for compatibility; weather lives on Home now. */
  public void update(
      String stationId, String station, String route, String side, String direction,
      String headline, String detail, String next, String weatherKind, String weather, String alert,
      boolean reduceMotion, Decision guidance, long now) {
    String selected = stationId + "/" + route + "/" + side + "/" + direction;
    boolean newSelection = !selection.equals(selected);
    boolean hasTarget = hasTarget(guidance);
    String destination = hasTarget ? guidance.targetDestination : "";
    String actualRoute = hasTarget && !guidance.primary.route.isEmpty() ? guidance.primary.route : route;
    String onward = hasTarget ? guidance.primary.onward : "";
    String terminalId = hasTarget ? guidance.primary.terminalId : "";
    String pattern = actualRoute + "/" + onward + "/" + destination + "/" + onwardStops.toString()
        + "/" + terminalId;
    if (newSelection || !mapPattern.equals(pattern)) {
      if (newSelection) {
        fullRoute = false;
        zoom = NEAR_ZOOM;
        pinch = 1;
        map.setZoom(zoom);
      }
      map.select(stationId, actualRoute, side, destination, onward, onwardStops, terminalId);
      mapPattern = pattern;
      remapNow();
    }
    this.selection = selected;
    this.station = station;
    this.route = actualRoute;
    this.direction = direction;
    this.headline = headline;
    this.detail = detail;
    this.alert = alert;
    this.guidance = guidance;
    this.now = now;
    press.setReducedMotion(reduceMotion);
    bar.setReducedMotion(reduceMotion);
    leave.setReducedMotion(reduceMotion);
    String description = station + ", " + displayRoute(actualRoute)
        + (isExpress(actualRoute) ? " express" : "") + " " + direction + ". " + headline + ". " + detail
        + (next.isEmpty() && platformArrivals.isEmpty() ? "" : ". Platform arrivals: "
            + (platformArrivals.isEmpty() ? next : platformArrivals).replace("\n", "; "))
        + (routeStatus.isEmpty() ? "" : ". " + routeStatus)
        + (alert.isEmpty() ? "" : ". Service notice: " + alert);
    if (hasTarget) description += ". Walk " + walkMinutes + " minutes"
        + (bufferMinutes > 0 ? ", with " + bufferMinutes + " minute boarding allowance" : "") + ".";
    description += ". " + map.description();
    if (hasTarget && guidance.followingTime > 0) {
      description += (sameLeaveCue()
          ? ". Both trains share the same leave time" : ". " + alternateCue())
          + ". Following train in " + eta(guidance.followingTime)
          + (guidance.followingRoute.isEmpty() ? "" : " on " + routeName(guidance.followingRoute))
          + (guidance.followingDestination.isEmpty() ? "" : ", " + guidance.followingDestination);
    }
    if (!description.contentEquals(spokenBoard.getContentDescription() == null
        ? "" : spokenBoard.getContentDescription())) spokenBoard.setContentDescription(description);
    spokenBoard.setClickable(true);
    View noticeAction = findViewWithTag("service-notice-action");
    if (noticeAction != null) {
      noticeAction.setVisibility(alert.isEmpty() ? GONE : VISIBLE);
      noticeAction.setContentDescription("Service notice. " + alert + ". Tap to read.");
    }
    applyMapMode();
    invalidate();
  }

  private static boolean hasTarget(Decision decision) {
    return decision != null && decision.targetTime > 0;
  }

  /** The map's look: forced by Settings → Trip → Map, or following the room. */
  private void applyMapMode() {
    String mode = BoardSettings.string(getContext(), "map");
    boolean wanted = "dark".equals(mode) || (!"light".equals(mode) && roomDim);
    if (wanted == dark) return;
    if (touching) { // never under a finger: wait for the touch to end
      pendingDim = true;
      return;
    }
    dark = wanted;
    map.setDark(dark);
    synchronized (bitmapLock) {
      Bitmap old = background;
      if (old != null && backgroundRevision == mapRevision && previousMap == null) {
        previousMap = old; // kept for the crossfade; the new map replaces the field
        background = null;
        backgroundRevision = -1;
      }
    }
    remapNow();
  }

  /** Tests and the device check: the room reads dim (true) or light. */
  void setRoomDim(boolean dim) {
    roomDim = dim;
    applyMapMode();
  }

  boolean mapIsDark() {
    return dark;
  }

  /** Re-renders at the pinched zoom; the stretched old map crossfades into the new one. */
  private void settleZoom() {
    if (pinch == 1) return;
    zoom /= pinch;
    map.setZoom(zoom);
    synchronized (bitmapLock) {
      Bitmap old = background;
      if (old != null && backgroundRevision == mapRevision && previousMap == null) {
        previousMap = old;
        previousScale = pinch;
        background = null;
        backgroundRevision = -1;
      }
    }
    pinch = 1;
    remapNow();
  }

  float mapZoom() {
    return zoom / pinch;
  }

  private void remapNow() {
    mapDirty = true;
    mapRevision++;
    discardBackground();
    describeMapControl();
    if (asyncMapComposition) queueMapComposition();
    invalidate();
  }

  private void showNotice(Context context) {
    if (!alert.isEmpty()) NoticeSheet.show(this, "Service notice", alert);
  }

  private void showExplanation(Context context) {
    String message;
    if (hasTarget(guidance)) {
      String targetRoute = guidance.targetRoute.isEmpty() ? route : guidance.targetRoute;
      message = "Target train · " + displayRoute(targetRoute)
          + (isExpress(targetRoute) ? " express" : "")
          + (guidance.targetDestination.isEmpty() ? "" : " to " + guidance.targetDestination)
          + ", in " + eta(guidance.targetTime)
          + "\nLines checked: " + (consideredLines.isEmpty()
              ? routeName(route) + (guidance.followingTime > 0 && !guidance.followingRoute.isEmpty()
                  && !guidance.followingRoute.equals(route) ? ", " + routeName(guidance.followingRoute) : "")
              : consideredLines)
          + "\nWalk: " + walkMinutes + " min"
          + (bufferMinutes > 0 ? "\nBoarding allowance: " + bufferMinutes + " min" : "")
          + (routeStatus.isEmpty() ? "" : "\n" + routeStatus);
    } else {
      message = detail + (platformArrivals.isEmpty() ? "" : "\nPlatform arrivals: " + platformArrivals)
          + (routeStatus.isEmpty() ? "" : "\n" + routeStatus);
    }
    if (map.representative()) message += "\nRepresentative scheduled route.";
    NoticeSheet.show(this, headline.isEmpty() ? "Departure" : headline, message);
  }

  @Override public TopBar bar() {
    return bar;
  }

  @Override
  protected void onDetachedFromWindow() {
    if (sensors != null) sensors.unregisterListener(light);
    bar.detach();
    cancelMapComposition();
    discardBackground();
    synchronized (bitmapLock) {
      if (previousMap != null && !asyncMapComposition) previousMap.recycle();
      previousMap = null;
    }
    super.onDetachedFromWindow();
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    bar.attach();
    sensors = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
    Sensor sensor = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
    if (sensor != null) sensors.registerListener(light, sensor, SensorManager.SENSOR_DELAY_NORMAL);
    if (asyncMapComposition) queueMapComposition();
  }

  @Override
  protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
    super.onSizeChanged(width, height, oldWidth, oldHeight);
    layoutCards(width, height);
    scrim = new LinearGradient(card.left, 0, card.right, 0, new int[] {0xF5161B2A, 0xE0161B2A, 0x00161B2A},
        new float[] {0, .34f, .58f}, Shader.TileMode.CLAMP);
    mapDirty = true;
    if (asyncMapComposition) {
      mapRevision++;
      discardBackground();
      queueMapComposition();
    }
  }

  /**
   * Screen px (s = height / 800), 56 in from each side: the map card from 116 to 214 above the
   * bottom, then the 130-tall Citi Bike shelf ending 60 above the bottom. The text column is the
   * card's left TEXT_SHARE; the notice pill sits along the map's foot, left of "Full route".
   */
  private void layoutCards(float w, float h) {
    float s = h / 800f;
    card.set(56 * s, 116 * s, w - 56 * s, h - 214 * s);
    shelf.set(56 * s, h - 190 * s, w - 56 * s, h - 60 * s);
    left.set(card.left, card.top, card.left + card.width() * TEXT_SHARE, card.bottom);
    mapRect.set(card);
    mapTap.set(left.right, card.top, card.right, card.bottom);
    notice.set(left.right + 20 * s, card.bottom - 76 * s, card.right - 180 * s, card.bottom - 20 * s);
  }

  /** Where the map's design area is centred: the middle of the part the text doesn't cover. */
  private float mapFocusX() {
    return mapRect.right - mapRect.width() * (1 - TEXT_SHARE) / 2;
  }

  private void describeMapControl() {
    mapTarget.setVisibility(map.available() ? VISIBLE : GONE);
    mapTarget.setContentDescription((fullRoute ? "Show nearby stops. " : "Show full scheduled route. ")
        + map.description());
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    super.onLayout(changed, l, t, r, b);
    float s = getHeight() / 800f;
    layoutCards(getWidth(), getHeight());
    place(mapTarget, mapTap);
    place(findViewWithTag("service-notice-action"), notice);
    float gearRight = getWidth() - TopBar.SIDE * s, gearTop = TopBar.TOP * s, gear = IconButton.SIZE * s;
    float pad = Math.max(16 * s, (Look.dp(getContext(), 48) - gear) / 2); // at least 48 dp for TalkBack
    place(settings, new RectF(gearRight - gear - pad, gearTop - pad, gearRight + pad, gearTop + gear + pad));
    place(tripTarget, new RectF(left.left, left.top + 10 * s, left.right, left.top + 100 * s));
    place(bikes, shelf);
  }

  private static void place(View v, RectF r) {
    if (v == null) return;
    int w = Math.round(r.width()), h = Math.round(r.height());
    if (v.getMeasuredWidth() != w || v.getMeasuredHeight() != h)
      v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    v.layout(Math.round(r.left), Math.round(r.top), Math.round(r.left) + w, Math.round(r.top) + h);
  }

  /** Top-bar targets take the touch before the board's own explain target underneath. */
  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      touching = true;
      barTarget = bar.target(e.getX(), e.getY(), Press.MIN * getHeight() / 800f);
      if (barTarget != null) {
        press.down(barTarget);
        return true;
      }
    }
    return false;
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    boolean handled = super.dispatchTouchEvent(e);
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      touching = false;
      if (pendingDim) {
        pendingDim = false;
        applyMapMode();
      }
    }
    return handled;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (barTarget == null) return super.onTouchEvent(e);
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      press.up();
      RectF t = barTarget;
      barTarget = null;
      if (action == MotionEvent.ACTION_UP && Press.hitRect(t, Press.MIN * getHeight() / 800f).contains(e.getX(), e.getY()))
        bar.tap(t);
    }
    return true;
  }

  private void composeMap() {
    discardBackground();
    background = renderMap(map, fullRoute, Math.round(mapRect.width()), Math.round(mapRect.height()));
    backgroundRevision = mapRevision;
    startMapFade();
  }

  /**
   * The map's design area (RouteMap.LEFT..RIGHT × 0..BOTTOM) scaled to fit and centred in the
   * part right of the text column; tiles fill the rest.
   */
  private Bitmap renderMap(RouteMap painter, boolean full, int width, int height) {
    if (width <= 0 || height <= 0) return null;
    Bitmap rendered = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Canvas cached = new Canvas(rendered);
    float room = width * (1 - TEXT_SHARE);
    float k = Math.min(room / (RouteMap.RIGHT - RouteMap.LEFT), height / RouteMap.BOTTOM);
    cached.translate(width - room / 2f, height / 2f);
    cached.scale(k, k);
    cached.translate(-(RouteMap.LEFT + RouteMap.RIGHT) / 2, -RouteMap.BOTTOM / 2);
    painter.draw(cached, full);
    return rendered;
  }

  private void startMapFade() {
    if (previousMap != null) mapFadeStart = SystemClock.uptimeMillis();
  }

  private void discardBackground() {
    synchronized (bitmapLock) {
      Bitmap old = background;
      background = null;
      backgroundRevision = -1;
      if (!asyncMapComposition && old != null && !old.isRecycled() && old != previousMap) old.recycle();
    }
  }

  boolean isMapCompositionReady() {
    Bitmap current = background;
    return current != null && !current.isRecycled() && backgroundRevision == mapRevision;
  }

  private void cancelMapComposition() {
    synchronized (MAP_COMPOSER) {
      if (mapTask != null) {
        mapTask.cancel(true);
        MAP_COMPOSER.remove(mapTask);
        mapTask = null;
      }
    }
  }

  private void queueMapComposition() {
    if (!asyncMapComposition || mapRect.width() <= 0 || mapRect.height() <= 0 || mapPattern.isEmpty()) return;
    final int revision = mapRevision;
    final int width = Math.round(mapRect.width()), height = Math.round(mapRect.height());
    final boolean full = fullRoute;
    final RouteMap painter = map.snapshot();
    FutureTask<Void> task = new FutureTask<>(() -> {
      Bitmap rendered = null;
      try {
        rendered = renderMap(painter, full, width, height);
        if (Thread.currentThread().isInterrupted() || rendered == null) return null;
        synchronized (bitmapLock) {
          if (revision != mapRevision || !isAttachedToWindow()) return recycleResult(rendered);
          background = rendered;
          backgroundRevision = revision;
          rendered = null;
        }
        mapDirty = false;
        post(this::startMapFade);
        postInvalidate();
      } catch (RuntimeException ignored) {
        // A missing/corrupt offline tile leaves the live text board usable.
      } finally {
        if (rendered != null && !rendered.isRecycled()) rendered.recycle();
      }
      return null;
    });
    synchronized (MAP_COMPOSER) {
      if (mapTask != null) {
        mapTask.cancel(true);
        MAP_COMPOSER.remove(mapTask);
      }
      mapTask = task;
      MAP_COMPOSER.execute(mapTask);
    }
  }

  private static Void recycleResult(Bitmap bitmap) {
    if (!bitmap.isRecycled()) bitmap.recycle();
    return null;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    float w = getWidth(), h = getHeight(), s = h / 800f;
    if (w <= 0 || h <= 0) return;
    layoutCards(w, h);
    if (!asyncMapComposition && mapDirty) {
      composeMap();
      mapDirty = false;
    }
    if (ScreenHost.drawsBackdrop(this)) backdrop.drawVeiled(canvas, getWidth(), getHeight());
    bar.draw(canvas, w, s, backdrop, false);
    float radius = Glass.RADIUS * s;
    Glass.draw(canvas, card, radius, backdrop, true, s);
    drawMap(canvas, s);
    if (scrim != null) {
      paint.setShader(scrim);
      canvas.drawRoundRect(card, radius, radius, paint);
      paint.setShader(null);
    }
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(1.5f * s);
    paint.setColor(0x29FFFFFF);
    canvas.drawRoundRect(card, radius, radius, paint);
    paint.setStyle(Paint.Style.FILL);
    Glass.draw(canvas, shelf, Glass.PILL, backdrop, true, s);
    if (headline.isEmpty()) return;
    drawTrip(canvas, s);
    if (hasTarget(guidance)) {
      drawLeave(canvas, s);
      drawTrains(canvas, s);
    } else {
      drawStatus(canvas, s);
    }
    if (!alert.isEmpty()) {
      paint.setColor(0xE6161B2A); // on the map, so solid enough to read over the cream
      canvas.drawRoundRect(notice, notice.height() / 2, notice.height() / 2, paint);
      float icon = 28 * s;
      fit(canvas, "Service notice  ·  " + alert, notice.left + 24 * s, notice.centerY() + 7 * s, 20 * s, 500,
          Look.FG, notice.width() - 48 * s - icon);
      Icons.draw(canvas, Icons.CHEVRON_RIGHT, notice.right - 16 * s - icon, notice.centerY() - icon / 2, icon, Look.FG);
    }
  }

  /** The composed map through a rounded rect; the old look fades out over MAP_FADE_MS. */
  private void drawMap(Canvas canvas, float s) {
    float radius = Glass.RADIUS * s;
    Bitmap current;
    synchronized (bitmapLock) {
      current = backgroundRevision == mapRevision ? background : null;
      if (current != null && current.isRecycled()) current = null;
      if (current != shaderOf) {
        shaderOf = current;
        mapShader = current == null ? null : new BitmapShader(current, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
      }
      if (previousMap != shaderOf && previousMap != previousShaderOf) {
        previousShaderOf = previousMap;
        previousShader = previousMap == null || previousMap.isRecycled() ? null
            : new BitmapShader(previousMap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
      }
    }
    float t = 1;
    if (previousMap != null && current != null) {
      t = (SystemClock.uptimeMillis() - mapFadeStart) / (float) MAP_FADE_MS;
      if (t >= 1) {
        synchronized (bitmapLock) {
          if (!asyncMapComposition) previousMap.recycle();
          previousMap = null;
          previousShader = null;
          previousShaderOf = null;
          previousScale = 1;
        }
      } else postInvalidateOnAnimation();
    }
    if (previousShader != null && previousMap != null)
      fillMap(canvas, previousShader, previousMap, radius, 255, previousScale * pinch);
    if (mapShader != null) fillMap(canvas, mapShader, current, radius, Math.round(Math.min(1, t) * 255), pinch);
    else if (previousShader == null) {
      paint.setColor(0x14FFFFFF);
      canvas.drawRoundRect(mapRect, radius, radius, paint);
      if (asyncMapComposition) center(canvas, "Updating offline map…", mapRect.centerX(), mapRect.centerY(), 19 * s, 500, Look.MUTED);
    }
  }

  /** scale > 1 magnifies about the map's focus while a pinch is under way. */
  private void fillMap(Canvas canvas, BitmapShader shader, Bitmap bitmap, float radius, int alpha, float scale) {
    float fx = mapFocusX(), fy = mapRect.centerY();
    shaderMatrix.setScale(mapRect.width() / bitmap.getWidth(), mapRect.height() / bitmap.getHeight());
    shaderMatrix.postTranslate(mapRect.left, mapRect.top);
    shaderMatrix.postScale(scale, scale, fx, fy);
    shader.setLocalMatrix(shaderMatrix);
    area.set(mapRect);
    if (scale < 1) { // zoomed out past the rendered edge: paper shows around it until the re-render
      area.set(fx + (mapRect.left - fx) * scale, fy + (mapRect.top - fy) * scale,
          fx + (mapRect.right - fx) * scale, fy + (mapRect.bottom - fy) * scale);
      paint.setColor(dark ? 0xff1e2a45 : 0xffeeede4);
      paint.setAlpha(alpha);
      canvas.drawRoundRect(mapRect, radius, radius, paint);
    }
    paint.setShader(shader);
    paint.setColor(0xFF000000);
    paint.setAlpha(alpha);
    canvas.drawRoundRect(area, radius, radius, paint);
    paint.setShader(null);
    paint.setAlpha(255);
  }

  private void drawTrip(Canvas canvas, float s) {
    float x = left.left + 36 * s, textX = x + 64 * s, width = left.right - 36 * s - textX;
    if (!route.isEmpty()) drawRouteBullet(canvas, route, x + 24 * s, left.top + 58 * s, 24 * s);
    if (openTrips == null) fit(canvas, station, textX, left.top + 54 * s, 36 * s, 700, Look.FG, width);
    else { // the name, then a small chevron that says "tap for your other trips"
      float icon = 30 * s;
      Look.type(paint, getContext(), 36 * s * Math.min(1.3f, getResources().getConfiguration().fontScale), 700);
      String shown = Look.fit(paint, station, width - icon - 6 * s);
      float end = textX + paint.measureText(shown) + 6 * s;
      fit(canvas, shown, textX, left.top + 54 * s, 36 * s, 700, Look.FG, width - icon - 6 * s);
      canvas.save();
      canvas.rotate(90, end + icon / 2, left.top + 42 * s);
      Icons.draw(canvas, Icons.CHEVRON_RIGHT, end, left.top + 42 * s - icon / 2, icon, Look.MUTED);
      canvas.restore();
    }
    String toward = sharedDestination();
    fit(canvas, toward.isEmpty() ? direction : direction + " · to " + toward, textX, left.top + 86 * s, 21 * s, 500,
        Look.MUTED, width);
    // The qualifier is its own line under the trip, so nothing butts against the bullet.
    if (!routeStatus.isEmpty()) fit(canvas, routeStatus, x, left.top + 124 * s, 19 * s, 500, Look.MUTED,
        left.right - 36 * s - x);
  }

  /** The destination both shown trains share, said once under the station; else "". */
  private String sharedDestination() {
    if (!hasTarget(guidance)) return "";
    if (guidance.followingTime > 0 && !guidance.targetDestination.equalsIgnoreCase(guidance.followingDestination))
      return "";
    return guidance.targetDestination;
  }

  private void drawLeave(Canvas canvas, float s) {
    float x = left.left + 36 * s, room = left.width() - 72 * s;
    boolean leaveNow = guidance.leaveNow;
    text(canvas, leaveNow ? "Leave" : "Leave in", x, left.top + 160 * s, 26 * s, 500, Look.MUTED);
    String value = leaveNow ? "Now" : leaveValue(guidance.leaveSeconds);
    leave.set(value);
    float size = 212 * s, min = leaveNow ? 0 : 74 * s;
    Look.type(paint, getContext(), size, 700);
    float width = paint.measureText(value);
    if (width > room - min) {
      size *= (room - min) / width;
      Look.type(paint, getContext(), size, 700);
      width = paint.measureText(value);
    }
    float base = left.top + 330 * s;
    paint.setColor(Look.FG);
    leave.draw(canvas, paint, x - 6 * s, base);
    if (!leaveNow) text(canvas, "min", x + width + 8 * s, base, 40 * s, 600, Look.FG);
    if (guidance.followingTime > 0 && !sameLeaveCue())
      fit(canvas, alternateCue(), x, base + 38 * s, 22 * s, 500, Look.MUTED, room);
  }

  private void drawStatus(Canvas canvas, float s) {
    float x = left.left + 36 * s, room = left.width() - 72 * s;
    String visualHeadline = headline.toLowerCase(Locale.US).contains("delayed") ? "Delayed" : headline;
    float base = left.top + 236 * s;
    fit(canvas, visualHeadline, x, base, (visualHeadline.equals("Delayed") ? 96 : 52) * s, 700, Look.FG, room);
    fit(canvas, detail, x, base + 44 * s, 22 * s, 500, Look.MUTED, room);
    if (!platformArrivals.isEmpty()) {
      fit(canvas, "Platform arrivals", x, base + 100 * s, 19 * s, 500, Look.MUTED, room);
      String[] rows = platformArrivals.split("\\n");
      for (int i = 0; i < Math.min(2, rows.length); i++)
        fit(canvas, rows[i], x, base + (136 + i * 36) * s, 26 * s, 600, Look.FG, room);
    }
  }

  static String leaveValue(long seconds) {
    return seconds < 60 ? "<1" : Long.toString(seconds / 60);
  }

  private String alternateCue() {
    return guidance.alternateLeaveSeconds == 0 ? "Or leave now"
        : "Or leave in " + leaveValue(guidance.alternateLeaveSeconds) + " min";
  }

  private boolean sameLeaveCue() {
    String primary = guidance.leaveNow ? "Now" : leaveValue(guidance.leaveSeconds);
    String following = guidance.alternateLeaveSeconds == 0 ? "Now" : leaveValue(guidance.alternateLeaveSeconds);
    return primary.equals(following);
  }

  private String eta(long time) {
    return ((time - now + 59) / 60) + " min";
  }

  /** Along the text column's foot: the target train, then the one after it, as two chips. */
  private void drawTrains(Canvas canvas, float s) {
    float x = left.left + 36 * s, room = left.width() - 72 * s, gap = 12 * s;
    float top = left.bottom - 30 * s - 50 * s;
    boolean shared = !sharedDestination().isEmpty() || guidance.targetDestination.isEmpty();
    x += chip(canvas, s, x, top, (room - gap) / 2, guidance.targetTime,
        shared ? "" : guidance.targetDestination, guidance.targetRoute, guidance.primary.colors, true) + gap;
    if (guidance.followingTime > 0)
      chip(canvas, s, x, top, left.left + 36 * s + room - x, guidance.followingTime,
          shared ? "" : guidance.followingDestination, guidance.followingRoute,
          guidance.following == null ? new int[0] : guidance.following.colors, false);
  }

  /**
   * One train: its line's dot (a ring for the following one) and the minutes; returns its width. A train with
   * its own colours (PATH) fills the dot with them, two as halves for a train via Hoboken.
   */
  private float chip(Canvas canvas, float s, float x, float top, float most, long time, String destination,
      String serviceRoute, int[] colors, boolean primary) {
    String shown = serviceRoute.isEmpty() ? route : serviceRoute;
    String label = eta(time) + (destination.isEmpty() ? "" : " · " + destination);
    float size = 22 * s * Math.min(1.3f, getResources().getConfiguration().fontScale);
    Look.type(paint, getContext(), size, primary ? 700 : 600);
    float pad = 20 * s, dot = 7 * s, textX = x + pad + 2 * dot + 12 * s;
    label = Look.fit(paint, label, most - (textX - x) - pad);
    float w = Math.min(most, textX - x + paint.measureText(label) + pad), h = 50 * s;
    paint.setColor(primary ? 0x33FFFFFF : 0x1FFFFFFF);
    canvas.drawRoundRect(x, top, x + w, top + h, h / 2, h / 2, paint);
    float cx = x + pad + dot, cy = top + h / 2;
    paint.setColor(colors.length > 0 ? colors[0] : routeColor(shown));
    canvas.drawCircle(cx, cy, dot, paint);
    if (colors.length > 1) {
      paint.setColor(colors[1]);
      canvas.drawArc(cx - dot, cy - dot, cx + dot, cy + dot, -90, 180, true, paint);
    }
    if (!primary) {
      paint.setColor(0xFF1A1F2B);
      canvas.drawCircle(cx, cy, dot - 3 * s, paint);
    }
    text(canvas, label, textX, cy + 8 * s, size, primary ? 700 : 600, primary ? Look.FG : Look.MUTED);
    return w;
  }

  static String routeName(String value) {
    if ("GS".equals(value)) return "42 St Shuttle";
    if ("FS".equals(value)) return "Franklin Shuttle";
    if ("H".equals(value)) return "Rockaway Shuttle";
    if ("SI".equals(value)) return "SIR";
    return value; // "PATH" too
  }

  private void text(Canvas c, String value, float x, float y, float size, int weight, int color) {
    Look.type(paint, getContext(), size, weight).setColor(color);
    c.drawText(value, x, y, paint);
  }

  private void center(Canvas c, String value, float x, float y, float size, int weight, int color) {
    paint.setTextAlign(Paint.Align.CENTER);
    text(c, value, x, y, size, weight, color);
    paint.setTextAlign(Paint.Align.LEFT);
  }

  /** At most 1.3× the system font scale, then shortened with "…" to the width. */
  private void fit(Canvas c, String value, float x, float y, float size, int weight, int color, float width) {
    if (width <= 0 || value == null || value.isEmpty()) return;
    size *= Math.min(1.3f, getResources().getConfiguration().fontScale);
    Look.type(paint, getContext(), size, weight);
    text(c, Look.fit(paint, value, width), x, y, size, weight, color);
  }

  static boolean isExpress(String route) {
    return "6X".equals(route) || "7X".equals(route) || "FX".equals(route);
  }

  static String displayRoute(String route) {
    if (route.equals("GS") || route.equals("FS") || route.equals("H")) return "S";
    if (isExpress(route)) return route.substring(0, 1);
    return route.equals("SI") ? "SIR" : route;
  }

  // Digital HEX values in the MTA Brand Colors / Subway, SIR & ADA sheet.
  static int routeColor(String route) {
    String mark = displayRoute(route.toUpperCase(Locale.US));
    if (mark.equals("SIR")) return 0xff08179c;
    if (mark.equals(TripChoices.PATH)) return PATH_BLUE;
    if (mark.length() != 1) return 0xff7c858c;
    switch (mark.charAt(0)) {
      case '1': case '2': case '3': return 0xffd82233;
      case '4': case '5': case '6': return 0xff009952;
      case '7': return 0xff9a38a1;
      case 'A': case 'C': case 'E': return 0xff0062cf;
      case 'B': case 'D': case 'F': case 'M': return 0xffeb6800;
      case 'G': return 0xff799534;
      case 'J': case 'Z': return 0xff8e5c33;
      case 'N': case 'Q': case 'R': case 'W': return 0xfff6bc26;
      default: return 0xff7c858c;
    }
  }

  /** PATH's mark: a deep blue apart from its four line colours; the line colours go on each train. */
  static final int PATH_BLUE = 0xff1f3f77;

  static void drawRouteBullet(Canvas canvas, String route, float x, float y, float radius) {
    String mark = displayRoute(route);
    Paint bullet = BULLET_PAINT;
    int color = routeColor(route);
    bullet.setColor(color);
    if (isExpress(route)) {
      float halfSide = radius * .70710678f;
      canvas.save();
      canvas.rotate(45, x, y);
      canvas.drawRect(x - halfSide, y - halfSide, x + halfSide, y + halfSide, bullet);
      canvas.restore();
    } else {
      canvas.drawCircle(x, y, radius, bullet);
    }
    bullet.setColor(color == 0xfff6bc26 ? 0xff111111 : 0xffffffff);
    bullet.setTextAlign(Paint.Align.CENTER);
    float size = radius * (mark.length() > 3 ? .6f : mark.length() > 2 ? .86f : isExpress(route) ? 1.05f : 1.47f);
    bullet.setTypeface(Look.inter(800, size));
    bullet.setTextSize(size);
    canvas.drawText(mark, x, y + size * .355f, bullet);
  }
}
