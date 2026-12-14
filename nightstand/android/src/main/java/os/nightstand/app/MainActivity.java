package os.nightstand.app;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.content.SharedPreferences;
import android.content.Intent;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.net.Uri;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import java.io.InputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity {
  private final Handler handler = new Handler();
  private final ExecutorService network = Executors.newFixedThreadPool(2);
  // The Citi Bike feed never holds up a board poll.
  private final ExecutorService extras = Executors.newSingleThreadExecutor();
  private static final ExecutorService UPDATE_EXECUTOR = Executors.newSingleThreadExecutor();
  private static final Handler UPDATE_HANDLER = new Handler(Looper.getMainLooper());
  private static volatile MainActivity updateActivity;
  private static final AtomicBoolean UPDATE_DOWNLOADING = new AtomicBoolean();
  static final AtomicBoolean UPDATE_INSTALLING = new AtomicBoolean();
  private final Map<String, JSONObject> routeSnapshots = new LinkedHashMap<>();
  private final Set<String> rejectedRoutes = new HashSet<>();
  private Future<?> pollTask;
  private TripChoices tripChoices;
  private SharedPreferences prefs;
  private JSONObject config;
  private JSONArray stations;
  private JSONObject response;
  private BoardView board;
  private HomeView home;
  private ClockView clockPage;
  private MusicView musicPage;
  private long brightUntil, lastTouch, peekUntil;
  private int shownScene = -1; // the schedule's scene whose page the board last went to
  private BedsideView bedside;
  private Float lux;
  private android.hardware.SensorManager sensors;
  private final android.hardware.SensorEventListener light = new android.hardware.SensorEventListener() {
    @Override public void onSensorChanged(android.hardware.SensorEvent e) {
      lux = e.values[0];
      // Every reading: Auto brightness follows the room (DeviceBrightness ignores tiny changes).
      updateOverlay();
    }

    @Override public void onAccuracyChanged(android.hardware.Sensor s, int accuracy) {}
  };
  private ScreenHost host;
  private long extrasDue, photosDue;
  private DeviceBrightness glow;
  private WelcomeSheet welcome;
  private WeatherSheet weatherSheet;
  private NightLightView nightLight;
  private WarmTint warm;
  private BedtimeReminder bedtime;
  private final SideButtons sideButtons = new SideButtons();
  private AddPhotosView adding;
  private JSONObject weatherForecast;
  private String weatherPlace, weatherTemp, weatherLabelNow, weatherKindNow;
  private SettingsScreen editor;
  private ToneGenerator tone;
  private Decision previous;
  /** A wait for service notices says "Checking service" and asks again sooner; past the grace it is train times only. */
  private static final long NOTICES_GRACE_MS = 30_000, NOTICES_RETRY_MS = 3_000;
  private long noticesWaitFrom; // elapsedRealtime when the wait began; 0 while not waiting
  private long receivedAt, referenceTime, nextRequest;
  private volatile int generation;
  private int catalogRequest, failures;
  private boolean resumed, pending, disconnected, invalidSelection, invalidData;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("nightstand", MODE_PRIVATE);
    // Speakers were taken out (2026-12-13): rooms an older build saved, with their names and addresses, are deleted.
    deleteSharedPreferences("sonos");
    config = settings();
    try (InputStream input = LocalBoard.openAsset(this, "stations.json")) {
      stations = new JSONObject(ServiceClient.read(input)).getJSONArray("stations");
      // A directory cached from a removed home server ("catalogOrigin" set to its address) is ignored.
      String cached = "".equals(prefs.getString("catalogOrigin", null)) ? prefs.getString("catalog", null) : null;
      if (cached != null) {
        JSONArray newer = new JSONArray(cached);
        if (isDirectory(newer)) stations = newer;
      }
    } catch (Exception ex) {
      if (stations == null) stations = new JSONArray();
    }
    tripChoices = new TripChoices(this);
    if (station().length() > 0) tripChoices.migrate(config, station());
    else learnStation();
    board = new BoardView(this, this::showSettings);
    home = new HomeView(this, page -> host.go(page));
    clockPage = new ClockView(this);
    musicPage = new MusicView(this, this::musicAction);
    home.setMediaActions(this::musicAction);
    host = new ScreenHost(this, home, board, musicPage, clockPage);
    host.setOpener(this::open);
    host.setOnUserActivity(() -> {
      long now = SystemClock.elapsedRealtime();
      lastTouch = now;
      if ((now < peekUntil || overlaySheetOpen())
          && (isNight(Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))) || WindDown.running(this)))
        peekUntil = now + 15_000L;
      updateOverlay();
    });
    lastTouch = SystemClock.elapsedRealtime();
    setContentView(host);
    glow = new DeviceBrightness(getWindow());
    PhotoBackdrop.get(this).setIntervalMs(Math.max(1, config.optInt("photoEveryMin", 5)) * 60_000L);
    PhotoBackdrop.get(this).setEnabled(config.optBoolean("showPhotos", true));
    if (!config.optBoolean("welcomeDone")) showWelcome();
    openPage(getIntent());
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    setVolumeControlStream(AudioManager.STREAM_NOTIFICATION);
    if (state != null && state.containsKey("settingsUi")) {
      try {
        showSettings(new JSONObject(state.getString("settingsUi")));
      } catch (JSONException ignored) { /* A corrupt draft never overwrites a saved trip. */ }
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    openPage(intent);
  }

  /** An alarm stopped by hand lands on Subway, bright and with the night clock held back, for Alarms.AWAKE_MS. */
  private void openPage(Intent intent) {
    String note = intent == null ? null : intent.getStringExtra(UpdateInstallActivity.MESSAGE);
    if (note != null) {
      intent.removeExtra(UpdateInstallActivity.MESSAGE);
      host.post(() -> Snackbar.show(editor != null ? editor : host, note));
    }
    if (intent != null && intent.getBooleanExtra("peek", false)) { // a tap during the sunrise (RingActivity)
      intent.removeExtra("peek");
      peek();
    }
    if (intent == null || !intent.hasExtra("page")) return;
    if (editor != null) closeSettings();
    host.show(intent.getIntExtra("page", ScreenHost.HOME));
    if (intent.getBooleanExtra("wake", false)) {
      brightUntil = SystemClock.elapsedRealtime() + Alarms.AWAKE_MS;
      WindDown.awake(this); // an alarm stopped by hand ends a wind-down and the night after it
      Schedule.awake(this); // and Night now or Day off
    }
    intent.removeExtra("page");
  }

  /** Home and Music controls; codes from MusicView (sleep codes are minutes). */
  private void musicAction(int action) {
    android.media.session.MediaController active = MediaWatcher.active(this);
    switch (action) {
      case MusicView.PREVIOUS:
        if (active != null) active.getTransportControls().skipToPrevious();
        break;
      case MusicView.TOGGLE:
        if (active == null) break;
        if (MediaWatcher.isPlaying(active)) active.getTransportControls().pause();
        else active.getTransportControls().play();
        break;
      case MusicView.NEXT:
        if (active != null) active.getTransportControls().skipToNext();
        break;
      case MusicView.PODCASTS:
      case MusicView.OPEN_APP:
        Intent open = MusicView.app(this, action == MusicView.PODCASTS);
        if (open != null) startActivity(open);
        else Snackbar.show(host, "Install YouTube Music from Play");
        break;
      case MusicView.OPEN_ACCESS:
        try {
          startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (RuntimeException unavailable) { /* No settings screen on this build. */ }
        break;
      case MusicView.SLEEP_OFF:
        SleepTimer.cancel(this);
        break;
      default:
        long to = MusicView.seekTarget(action, MusicView.Now.from(active)); // back 15, forward 30 or a place on the line
        if (to >= 0) active.getTransportControls().seekTo(to);
        else if (!MusicView.seeks(action)) SleepTimer.start(this, action);
        break;
    }
    showMusic();
  }

  /** Cheap reads of the active session, once per board tick. */
  private MusicView.Now showMusic() {
    MusicView.Now now = MusicView.Now.from(MediaWatcher.active(this));
    musicPage.update(now, MediaWatcher.hasAccess(this));
    return now;
  }

  private static boolean isDirectory(JSONArray list) {
    if (list == null || list.length() == 0) return false;
    Set<String> seen = new HashSet<>();
    int boardable = 0;
    for (int i = 0; i < list.length(); i++) {
      JSONObject s = list.optJSONObject(i);
      if (s == null
          || s.optString("id").isEmpty()
          || s.optString("name").isEmpty()
          || !seen.add(s.optString("id"))) return false;
      JSONArray routes = s.optJSONArray("routes");
      JSONObject labels = s.optJSONObject("directions");
      JSONObject served = s.optJSONObject("routeDirections");
      if (routes == null || labels == null || served == null) return false;
      for (int j = 0; j < routes.length(); j++) {
        JSONArray dirs = served.optJSONArray(routes.optString(j));
        if (dirs == null || dirs.length() == 0) return false;
        for (int k = 0; k < dirs.length(); k++) {
          String dir = dirs.optString(k);
          if (!(dir.equals("N") || dir.equals("S")) || labels.optString(dir).isEmpty())
            return false;
          boardable++;
        }
      }
    }
    return boardable > 0;
  }

  /** Saved settings over the defaults; a trip saved before multiple lines gets its one route as the list. */
  private JSONObject settings() {
    JSONObject c = BoardSettings.read(this);
    try {
      JSONObject saved = new JSONObject(prefs.getString("settings", "{}"));
      if (!saved.has("routes")) c.put("routes", new JSONArray().put(c.optString("route", "1")));
    } catch (JSONException ignored) { /* Defaults recover invalid old data. */ }
    c.remove("server");
    c.remove("photoFolder");
    return c;
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    if (editor != null) state.putString("settingsUi", editor.uiState().toString());
  }

  @Override
  protected void onResume() {
    super.onResume();
    updateActivity = this;
    resumed = true;
    if (RingActivity.live) startActivity(new Intent(this, RingActivity.class).putExtra("front", true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    PhotoLibrary.get(this).rescan();
    AlarmScheduler.reschedule(this);
    WindDown.resume(this); // a wind-down saved before a restart goes on, or leaves its night
    clockPage.refresh();
    photosDue = SystemClock.elapsedRealtime() + 15 * 60_000L;
    extrasDue = 0;
    lastTouch = SystemClock.elapsedRealtime();
    sensors = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
    android.hardware.Sensor sensor = sensors == null ? null : sensors.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT);
    if (sensor != null) sensors.registerListener(light, sensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL);
    restart();
    if (editor != null) refreshUpdateState();
    if (welcome != null) welcome.refresh();
  }

  @Override
  protected void onPause() {
    resumed = false;
    if (nightLight != null) nightLight.close(); // an alarm's screen takes the front: the light and its lamps go
    if (sensors != null) sensors.unregisterListener(light);
    lux = null;
    cancelPoll();
    handler.removeCallbacks(tick);
    previous = null;
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    if (updateActivity == this) updateActivity = null;
    catalogRequest++;
    network.shutdownNow();
    extras.shutdownNow();
    if (tone != null) tone.release();
    super.onDestroy();
  }

  @Override
  public void onWindowFocusChanged(boolean focus) {
    super.onWindowFocusChanged(focus);
    if (focus) immersive();
  }

  private void immersive() {
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
  }

  private void cancelPoll() {
    generation++;
    if (pollTask != null) pollTask.cancel(true);
    pollTask = null;
    pending = false;
  }

  private void restart() {
    cancelPoll();
    pending = false;
    previous = null;
    response = null;
    disconnected = false;
    invalidSelection = false;
    invalidData = false;
    failures = 0;
    routeSnapshots.clear();
    rejectedRoutes.clear();
    nextRequest = 0;
    handler.removeCallbacks(tick);
    if (resumed && editor == null) tick.run();
  }

  private final Runnable tick =
      new Runnable() {
        @Override
        public void run() {
          if (!resumed || editor != null) return;
          if (!pending
              && !invalidSelection
              && SystemClock.elapsedRealtime() >= nextRequest) fetchBoard();
          pollExtras();
          render();
          handler.postDelayed(this, 1000);
        }
      };

  /** Citi Bike every 30 s, the photo inbox every 15 min; failures keep the last data. */
  private void pollExtras() {
    long now = SystemClock.elapsedRealtime();
    final JSONObject selection = config;
    final String station = selection.optString("station");
    final Context app = getApplicationContext();
    if (now >= photosDue) {
      photosDue = now + 15 * 60_000L;
      PhotoLibrary.get(this).rescan();
    }
    if (now >= extrasDue) {
      extrasDue = now + 30_000L;
      extras.execute(() -> {
        try {
          JSONObject extras = LocalBoard.extras(app, station);
          JSONArray bikes = extras.optJSONArray("bikes");
          handler.post(() -> {
            if (resumed && selection == config) board.bikes().update(bikes);
          });
        } catch (Exception | LinkageError ignored) { /* The strip keeps its last docks or "—". */ }
      });
    }
  }

  private void fetchBoard() {
    final int request = generation;
    final JSONObject selection = config;
    pending = true;
    pollTask = network.submit(
        () -> {
          Map<String, JSONObject> received = new LinkedHashMap<>();
          Set<String> rejected = new HashSet<>();
          boolean malformed = false;
          long lastResponseAt = 0;
          JSONObject latest = null;
          JSONArray routes = selectedRoutes(selection);
          for (int i = 0; i < routes.length(); i++) {
            if (request != generation || Thread.currentThread().isInterrupted()) return;
            String route = routes.optString(i);
            String platform = TripChoices.platformDirection(selection, route);
            if (platform.isEmpty()) {
              rejected.add(route);
              continue;
            }
            try {
              JSONObject payload = TripChoices.PATH.equals(route)
                  ? LocalBoard.path(getApplicationContext(), selection.getString("station"), platform,
                      selection.optString("destinationId"))
                  : LocalBoard.board(getApplicationContext(), selection.getString("station"), route, platform);
              long receipt = SystemClock.elapsedRealtime();
              validateBoard(payload);
              received.put(route, payload);
              lastResponseAt = receipt;
              latest = payload;
            } catch (JSONException e) {
              malformed = true;
            } catch (ServiceClient.UnknownSelection e) {
              rejected.add(route);
            } catch (Exception | LinkageError ignored) {
              // A temporary failure remains eligible for the next poll.
            }
          }
          final boolean invalid = routes.length() == 0 || rejected.size() == routes.length();
          final boolean invalidPayload = malformed && received.isEmpty();
          final long receipt = lastResponseAt;
          final JSONObject last = latest;
          handler.post(
              () -> {
                if (request != generation || !resumed) return;
                pending = false;
                invalidSelection = invalid;
                invalidData = invalidPayload;
                disconnected = received.isEmpty();
                rejectedRoutes.clear();
                rejectedRoutes.addAll(rejected);
                routeSnapshots.clear();
                routeSnapshots.putAll(received);
                if (disconnected) {
                  previous = null;
                  response = null;
                  failures = Math.min(failures + 1, 4);
                } else {
                  if (failures > 0) previous = null;
                  failures = 0;
                  response = last;
                  referenceTime = last.optLong("serverTime");
                  receivedAt = receipt;
                }
                render();
                long retryMs = failures > 0 ? Math.min(60000, 5000L << (failures - 1))
                    : checkingNotices(SystemClock.elapsedRealtime()) ? NOTICES_RETRY_MS : 15000;
                nextRequest = SystemClock.elapsedRealtime() + retryMs;
              });
        });
  }

  private boolean checkingNotices(long elapsed) {
    return noticesWaitFrom != 0 && elapsed - noticesWaitFrom < NOTICES_GRACE_MS;
  }

  static void validateBoard(JSONObject payload) throws JSONException {
    String status = payload.getString("status");
    if (payload.getLong("serverTime") <= 0 ||
        !(status.equals("ok") || status.equals("stale") || status.equals("unavailable") || status.equals("disrupted")))
      throw new JSONException("Unknown board snapshot");
    if ("ok".equals(status) && payload.getLong("feedTime") <= 0)
      throw new JSONException("Missing live timestamp");
    JSONArray arrivals = payload.getJSONArray("arrivals");
    for (int i = 0; i < arrivals.length(); i++) {
      JSONObject arrival = arrivals.getJSONObject(i);
      if (arrival.getLong("time") <= 0) throw new JSONException("Invalid arrival");
    }
  }

  private static JSONArray selectedRoutes(JSONObject settings) {
    JSONArray routes = settings.optJSONArray("routes");
    if (routes != null && routes.length() > 0) return routes;
    JSONArray legacy = new JSONArray();
    if (!settings.optString("route").isEmpty()) legacy.put(settings.optString("route"));
    return legacy;
  }

  private List<Decision.Train> trainsFor(long now, boolean adviceOnly) {
    List<Decision.Train> result = new ArrayList<>();
    Set<String> identities = new HashSet<>();
    List<String> selected = new ArrayList<>();
    JSONArray selectedArray = selectedRoutes(config);
    for (int i = 0; i < selectedArray.length(); i++) selected.add(selectedArray.optString(i));
    for (Map.Entry<String, JSONObject> snapshot : routeSnapshots.entrySet()) {
      JSONObject payload = snapshot.getValue();
      String status = payload.optString("status");
      if (!MultiRoutePolicy.fresh(now, payload.optLong("feedTime"), status)
          || "disrupted".equals(status)
          || (adviceOnly && !payload.optBoolean("noticesReady", false))) continue;
      JSONArray arrivals = payload.optJSONArray("arrivals");
      for (int i = 0; arrivals != null && i < arrivals.length(); i++) {
        JSONObject train = arrivals.optJSONObject(i);
        if (train == null || train.optLong("time") <= 0) continue;
        if (train.has("validUntil") && now > train.optLong("validUntil", 0)) continue;
        if (!TripChoices.acceptsDestination(config, train)) continue;
        String rawId = train.opt("id") instanceof String ? train.optString("id") : "";
        String actualRoute = train.isNull("route") ? "" : train.optString("route", "");
        if (actualRoute.isEmpty()) actualRoute = snapshot.getKey();
        if (!MultiRoutePolicy.snapshotMaySupplyTrain(selected, snapshot.getKey(), actualRoute)) continue;
        if (adviceOnly && !actualRoute.equals(snapshot.getKey())
            && !payload.optBoolean("actualRouteNoticesChecked")) continue;
        String key = MultiRoutePolicy.identityKey(actualRoute, rawId);
        if (!rawId.trim().isEmpty() && !identities.add(key)) continue;
        result.add(new Decision.Train(rawId, train.optLong("time"),
            train.isNull("destination") ? "" : train.optString("destination"),
            actualRoute, train.optString("onward"), downstream(train.optJSONArray("onwardStops")),
            train.isNull("terminalId") ? "" : train.optString("terminalId"), colors(train.optJSONArray("colors")),
            arrival(train, config.optString("getOff") + TripChoices.platformDirection(config, snapshot.getKey()))));
      }
    }
    return result;
  }

  /** A PATH row's line colours ("FF9900"); unreadable ones are left out. */
  private static int[] colors(JSONArray hex) {
    List<Integer> found = new ArrayList<>();
    for (int i = 0; hex != null && i < hex.length(); i++)
      if (hex.optString(i).matches("[0-9A-Fa-f]{6}")) found.add(0xff000000 | Integer.parseInt(hex.optString(i), 16));
    int[] result = new int[found.size()];
    for (int i = 0; i < result.length; i++) result[i] = found.get(i);
    return result;
  }

  /** When a row's train leaves the platform stop (a station id plus direction), from its onwardTimes; 0 if not listed. */
  private static long arrival(JSONObject train, String stop) {
    JSONArray stops = train.optJSONArray("onwardStops"), times = train.optJSONArray("onwardTimes");
    for (int i = 0; stops != null && times != null && i < Math.min(stops.length(), times.length()); i++)
      if (stop.equals(stops.optString(i))) return times.optLong(i);
    return 0;
  }

  private static List<String> downstream(JSONArray ids) {
    if (ids == null) return java.util.Collections.emptyList();
    List<String> stops = new ArrayList<>();
    for (int i = 0; i < ids.length(); i++)
      if (ids.opt(i) instanceof String) stops.add(ids.optString(i));
    return stops;
  }

  private String combinedAlert() {
    StringBuilder value = new StringBuilder();
    Set<String> seen = new HashSet<>();
    for (JSONObject payload : routeSnapshots.values()) {
      if (payload.isNull("alert")) continue;
      String alert = payload.optString("alert").trim();
      if (!alert.isEmpty() && seen.add(alert)) {
        if (value.length() > 0) value.append(" · ");
        value.append(alert);
      }
    }
    return value.toString();
  }

  private JSONObject station() {
    return stationById(config.optString("station"));
  }

  /** PATH's line under the trip: timetable times are marked; the chosen train's time at the get-off stop. */
  private String pathLine(Decision guidance, String qualifier) {
    List<String> parts = new ArrayList<>();
    if (response.optBoolean("scheduled")) parts.add("Timetable times");
    String stop = config.optString("getOff");
    if (guidance != null && guidance.primary != null && guidance.primary.arrives > 0 && !stop.isEmpty()) {
      java.text.DateFormat format = new java.text.SimpleDateFormat(
          BoardSettings.bool(this, "hour24") ? "H:mm" : "h:mm", java.util.Locale.US);
      format.setTimeZone(TimeZone.getTimeZone("America/New_York"));
      parts.add("Arrives " + stationById(stop).optString("name", stop) + " about "
          + format.format(new java.util.Date(guidance.primary.arrives * 1000L)));
    }
    if (!qualifier.isEmpty()) parts.add(qualifier);
    return android.text.TextUtils.join(" · ", parts);
  }

  private JSONArray trips() {
    JSONArray trips = config.optJSONArray("namedTrips");
    return trips == null ? new JSONArray() : trips;
  }

  /** Commute page: the saved trips on a sheet; a tap makes one the trip. Trips change by hand only. */
  private void showTrips() {
    JSONArray trips = trips();
    if (trips.length() == 0 || editor != null) return;
    TripSheet.show(host, trips, config, i -> switchTrip(trips.optJSONObject(i)));
  }

  /** As Settings → Trip → a saved trip does: every trip field from the saved one, "" where it has none. */
  private void switchTrip(JSONObject trip) {
    if (trip == null) return;
    JSONObject values = new JSONObject();
    try {
      for (String key : SettingsScreen.TRIP_FIELDS) values.put(key, trip.has(key) ? trip.get(key) : "");
    } catch (JSONException impossible) {
      return;
    }
    JSONObject at = stationById(values.optString("station"));
    if (at.length() > 0) tripChoices.migrate(values, at);
    if (!BoardSettings.putAll(this, values)) {
      Snackbar.show(host, "The trip couldn't be changed. Try again.");
      return;
    }
    config = settings();
    restart();
  }

  /** A trip at a station the cached directory lacks (PATH, before Settings first loaded it) learns it in the background. */
  private void learnStation() {
    network.execute(() -> {
      try {
        JSONArray list = LocalBoard.stations(getApplicationContext());
        if (!isDirectory(list)) return;
        handler.post(() -> {
          if (isDestroyed() || editor != null) return;
          stations = list;
          prefs.edit().putString("catalog", list.toString()).putString("catalogOrigin", "").apply();
          if (station().length() > 0) {
            tripChoices.migrate(config, station());
            restart();
          }
        });
      } catch (Exception | LinkageError ignored) { /* The trip shows its station id until Settings loads the list. */ }
    });
  }

  private JSONObject stationById(String id) {
    for (int i = 0; i < stations.length(); i++) {
      JSONObject s = stations.optJSONObject(i);
      if (s != null && id.equals(s.optString("id"))) return s;
    }
    return new JSONObject();
  }

  private void render() {
    JSONObject s = station();
    String route = config.optString("route"), side = config.optString("direction");
    String name = s.optString("name", config.optString("station"));
    String direction = tripChoices.label(s, config.optString("tripDirection", side));
    JSONArray lines = selectedRoutes(config);
    if (lines.length() > 1) {
      StringBuilder subtitle = new StringBuilder(direction).append(" · ");
      for (int i = 0; i < lines.length(); i++) {
        if (i > 0) subtitle.append(" / ");
        subtitle.append(BoardView.routeName(lines.optString(i)));
      }
      direction = subtitle.toString();
    }
    boolean reduced =
        config.optBoolean("reduceMotion")
            || Settings.Global.getFloat(
                    getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                == 0f;
    long now =
        response == null
            ? System.currentTimeMillis() / 1000
            : referenceTime + (SystemClock.elapsedRealtime() - receivedAt) / 1000;
    String headline, detail, next = "", weatherKind = "", weather = "", alert = "";
    String weatherLabel = "", temperatureText = null;
    Decision guidance = null;
    String qualifier = "", platformArrivals = "", consideredLines = "", homeTrains = "";
    JSONObject sheetForecast = null;
    if (response == null) noticesWaitFrom = 0; // a start, a new trip or a return from Settings checks afresh
    if (invalidSelection) {
      headline = "Choose a trip";
      detail = "Open Trip and choose a station and direction from the updated directory.";
    } else if (invalidData) {
      headline = "Invalid board data";
      detail = "The service returned an unreadable update. Retrying automatically.";
    } else if (disconnected || response == null) {
      headline = disconnected ? "Service offline" : "Finding trains";
      if (disconnected && lines.length() > 1)
        qualifier = new RouteCoverage(lines, routeSnapshots, rejectedRoutes, now).qualifier();
      detail = disconnected ? "Check the Echo’s Wi-Fi. Trying again automatically."
          : "Getting arrivals over Wi-Fi…";
    } else {
      RouteCoverage coverage = new RouteCoverage(lines, routeSnapshots, rejectedRoutes, now);
      boolean fresh = coverage.fresh;
      boolean noticesReady = coverage.ready;
      qualifier = coverage.qualifier();
      consideredLines = android.text.TextUtils.join(", ", coverage.considered);
      List<Decision.Train> candidates = trainsFor(now, noticesReady);
      Decision d =
          Decision.evaluate(
              now,
              fresh ? now : response.optLong("feedTime", 0),
              fresh ? "ok" : response.optString("status"),
              candidates,
              config.optInt("walk"),
              config.optInt("buffer"));
      headline = d.headline;
      detail = d.detail;
      next = d.next;
      boolean unconfirmedExpress = false;
      if (fresh && (!noticesReady || d.targetTime == 0)) {
        List<Decision.Train> platform = trainsFor(now, false);
        Decision display = Decision.evaluate(now, now, "ok", platform,
            config.optInt("walk"), config.optInt("buffer"));
        platformArrivals = display.next;
        next = platformArrivals;
        unconfirmedExpress = noticesReady && coverage.pending.isEmpty() && display.targetTime > 0;
      }
      if (!d.live && response.optLong("feedTime") > 0) {
        java.text.DateFormat format = new java.text.SimpleDateFormat(
            BoardSettings.bool(this, "hour24") ? "HH:mm" : "h:mm a", java.util.Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("America/New_York"));
        detail =
            "Last train update "
                + format.format(new java.util.Date(response.optLong("feedTime") * 1000L));
      }
      JSONObject forecast = response.optJSONObject("weather");
      if (forecast == null) {
        for (JSONObject payload : routeSnapshots.values()) {
          forecast = payload.optJSONObject("weather");
          if (forecast != null) break;
        }
      }
      if (forecast != null && now < forecast.optLong("expiresAt", referenceTime) + 60) {
        sheetForecast = forecast;
        weatherKind = forecast.optString("kind");
        switch (weatherKind) {
          case "sun": weather = "Sunny"; break;
          case "night": weather = "Clear night"; break;
          case "cloud": weather = "Cloudy"; break;
          case "rain": weather = "Rain possible"; break;
          case "storm": weather = "Storm possible"; break;
          case "snow": weather = "Snow possible"; break;
          case "fog": weather = "Fog"; break;
          default: break;
        }
        Object temperature = forecast.opt("temperature");
        String unit = forecast.optString("temperatureUnit");
        if (!weather.isEmpty() && temperature instanceof Number && ("F".equals(unit) || "C".equals(unit))) {
          double degrees = ((Number) temperature).doubleValue();
          double celsius = "F".equals(unit) ? (degrees - 32) * 5 / 9 : degrees;
          weatherLabel = weather;
          if (celsius >= -90 && celsius <= 60) {
            boolean wantC = BoardSettings.bool(this, "celsius");
            double shown = wantC ? celsius : ("C".equals(unit) ? degrees * 9 / 5 + 32 : degrees);
            String shownUnit = wantC ? "C" : "F";
            temperatureText = Math.round(shown) + "°";
            weather = Math.round(shown) + "°" + shownUnit + "  " + weather;
          }
        }
      }
      alert = combinedAlert();
      if (!noticesReady && coverage.allDisrupted) {
        headline = "Service change";
        detail = "Boarding is affected at this platform.";
        next = "";
      }
      boolean awaitingNotices = !noticesReady || unconfirmedExpress || (!coverage.pending.isEmpty() && d.targetTime == 0);
      if (!awaitingNotices) noticesWaitFrom = 0;
      else if (d.live) {
        long elapsed = SystemClock.elapsedRealtime();
        if (noticesWaitFrom == 0) noticesWaitFrom = elapsed;
        if (checkingNotices(elapsed)) {
          headline = "Checking service";
          detail = unconfirmedExpress ? "Waiting to confirm express service."
              : "Looking up service changes first.";
        } else if (!platformArrivals.isEmpty()) {
          headline = "Train times only";
          detail = "Service changes can't be checked.";
          homeTrains = "Next train in " + platformArrivals.split("\n")[0];
        }
      }
      if (d.live && d.targetTime == 0 && !qualifier.isEmpty() && headline.equals("No upcoming trains"))
        headline = "No confirmed trains";
      String destination = config.optString("destination").trim();
      if (!destination.isEmpty() && d.live && (headline.equals("No upcoming trains") || headline.equals("No confirmed trains"))) {
        headline = "No confirmed trains";
        detail = "Waiting for a train confirmed to " + destination + ".";
      }
      if (d.live && !awaitingNotices) {
        guidance = d;
        maybeChime(d, now);
      }
      previous = guidance;
    }
    List<String> onwardStops = java.util.Collections.emptyList();
    if (guidance != null && guidance.primary != null) {
      onwardStops = guidance.primary.onwardStops;
      String platform = boardingSide(guidance.primary.route);
      if (!platform.isEmpty()) side = platform;
    } else {
      String platform = TripChoices.platformDirection(config, route);
      if (!platform.isEmpty()) side = platform;
    }
    if (TripChoices.isPath(config) && response != null) qualifier = pathLine(guidance, qualifier);
    board.setTripSwitch(trips().length() > 0 ? this::showTrips : null);
    board.updateContext(qualifier, platformArrivals, config.optInt("walk"), config.optInt("buffer"), onwardStops, consideredLines);
    board.update(config.optString("station"), name, route, side, direction, headline, detail, next,
        weatherKind, weather, alert, reduced, guidance, now);
    host.setReducedMotion(reduced);
    PhotoBackdrop.get(this).setReducedMotion(reduced);
    home.setReducedMotion(reduced);
    clockPage.setReducedMotion(reduced);
    musicPage.setReducedMotion(reduced);
    HomeView.HomeState homeNow = homeState(name, direction, route, headline, guidance, now, weatherKind,
        weatherLabel.isEmpty() ? weather : weatherLabel, temperatureText);
    if (!homeTrains.isEmpty()) homeNow.nextTrains = homeTrains;
    homeNow.sleepy = sleepy();
    homeNow.umbrella = umbrella(sheetForecast, weatherKind, now, guidance);
    host.update(homeNow);
    weatherForecast = sheetForecast;
    weatherPlace = name;
    weatherTemp = temperatureText;
    weatherLabelNow = weatherLabel.isEmpty() ? weather : weatherLabel;
    weatherKindNow = weatherKind;
    if (bedside != null) bedside.setReducedMotion(reduced);
    updateOverlay();
  }

  private boolean isNight(Calendar time) {
    return Schedule.scene(this, config, lux) == ScenePolicy.NIGHT; // the schedule reads its own clock
  }

  private boolean overlaySheetOpen() {
    return weatherSheet != null || welcome != null || adding != null;
  }

  /**
   * NightPolicy alone decides what covers the pages: bedside at night (a tap shows Home dimly
   * for 15 s), nothing by day, while an alarm rings, or in the minutes after one is stopped by hand.
   */
  private void updateOverlay() {
    if (editor != null) return;
    long elapsed = SystemClock.elapsedRealtime();
    Calendar time = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
    int scene = Schedule.scene(this, config, lux);
    boolean night = scene == ScenePolicy.NIGHT;
    boolean winding = WindDown.running(this);
    boolean peeking = (night || winding) && (elapsed < peekUntil || overlaySheetOpen());
    int overlay = NightPolicy.overlayFor(night && !peeking, RingActivity.showing, elapsed < brightUntil);
    View cover = null;
    if (overlay == NightPolicy.BEDSIDE) {
      if (bedside == null) bedside = new BedsideView(this, host::go);
      java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat(
          BoardSettings.bool(this, "hour24") ? "HH:mm" : "h:mm", java.util.Locale.US);
      clock.setTimeZone(time.getTimeZone());
      String alarm = AlarmScheduler.nextLabel(this);
      String weather = RingActivity.weather;
      bedside.update(clock.format(time.getTime()), (alarm == null ? "" : "Alarm " + alarm)
          + (alarm != null && weather != null ? " · " : "") + (weather == null ? "" : weather));
      cover = bedside;
    }
    host.setOverlay(cover);
    PhotoBackdrop.get(this).setPaused(cover != null);
    followSchedule(scene, elapsed);
    winding = WindDown.running(this);
    if (winding && !peeking && !RingActivity.showing) openNightLight(); // back after a peek, an alarm or a restart
    evening(time, night || winding);
    if (nightLight != null) return; // the night light sets its own level
    brightness(elapsed < brightUntil ? 1f : overlay == NightPolicy.BEDSIDE ? BoardSettings.nightBrightness(this)
        : peeking ? .08f : DeviceBrightness.daytime(this, lux));
  }

  /** The evening extras: the warm wash over the board (never over the light) and the bedtime reminder, once an evening. */
  private void evening(Calendar time, boolean night) {
    float warmth = nightLight != null || !config.optBoolean("eveningWarm") ? 0 : Evening.warmth(
        time.get(Calendar.HOUR_OF_DAY) * 60 + time.get(Calendar.MINUTE), config.optInt("eveningWarmFrom", 21 * 60),
        config.optInt("nightEnd", 6 * 60), night);
    if (warm == null && warmth > 0) content().addView(warm = new WarmTint(this), new ViewGroup.LayoutParams(-1, -1));
    if (warm != null) {
      warm.set(warmth);
      if (warmth > 0 && content().getChildAt(content().getChildCount() - 1) != warm) warm.bringToFront();
    }
    if (bedtime != null && (night || RingActivity.showing)) bedtime.close();
    if (bedtime == null && resumed && !night && !RingActivity.showing && nightLight == null && !overlaySheetOpen()
        && BedtimeReminder.due(this, time))
      bedtime = BedtimeReminder.show(host, time, () -> {
        WindDown.start(this, Sunset.TOP);
        updateOverlay();
      }, () -> {
        bedtime = null;
        updateOverlay();
      });
  }

  /** The schedule's page once the board is left alone (ScenePolicy.move), and its wind-down block once. */
  private void followSchedule(int scene, long elapsed) {
    if (!resumed || RingActivity.showing) return;
    if (Schedule.windDownDue(this, scene)) {
      if (nightLight != null) nightLight.windDown(); // follows from the light's own level
      else WindDown.start(this, Sunset.TOP);
    }
    if (nightLight != null || overlaySheetOpen()) return;
    int current = host.current();
    int page = ScenePolicy.move(current, scene, scene != shownScene, elapsed - lastTouch, elapsed < brightUntil,
        current == ScreenHost.MUSIC && MediaWatcher.isPlaying(MediaWatcher.active(this)));
    if (page >= 0) host.show(page);
    if (page >= 0 || current == ScenePolicy.page(scene)) shownScene = scene;
  }

  private HomeView.HomeState homeState(String name, String direction, String route, String headline,
      Decision guidance, long now, String weatherKind, String weatherLabel, String temperature) {
    HomeView.HomeState s = new HomeView.HomeState();
    java.util.Locale us = java.util.Locale.US;
    TimeZone zone = TimeZone.getTimeZone("America/New_York");
    boolean hour24 = BoardSettings.bool(this, "hour24");
    java.text.SimpleDateFormat time = new java.text.SimpleDateFormat(hour24 ? "HH:mm" : "h:mm", us), date =
        new java.text.SimpleDateFormat("EEEE, MMMM d", us);
    time.setTimeZone(zone);
    date.setTimeZone(zone);
    java.util.Date clock = new java.util.Date(System.currentTimeMillis());
    s.time = time.format(clock);
    s.date = date.format(clock);
    s.trip = direction + " · " + name;
    s.status = headline;
    s.route = route;
    if (guidance != null && guidance.targetTime > 0) {
      if (!guidance.targetRoute.isEmpty()) s.route = guidance.targetRoute;
      s.leaveIn = guidance.leaveNow ? "Now" : BoardView.leaveValue(guidance.leaveSeconds);
      s.nextTrains = "Train in " + (guidance.targetTime - now + 59) / 60
          + (guidance.followingTime > 0 ? " · then " + (guidance.followingTime - now + 59) / 60 : "") + " min";
    }
    if (!weatherLabel.isEmpty()) {
      s.weatherPlace = name;
      s.weatherKind = weatherKind;
      s.weatherLabel = weatherLabel;
      s.weatherTemp = temperature == null ? "" : temperature;
    }
    MusicView.Now playing = showMusic();
    if (playing != null) {
      s.nowTitle = playing.title;
      s.nowArtist = playing.artist;
      s.nowArt = playing.art;
      s.playing = playing.playing;
    }
    s.nextAlarm = AlarmScheduler.nextLabel(this);
    s.timerLeft = ClockView.timerLeft(this);
    RingActivity.weather = temperature == null || weatherLabel.isEmpty() ? null
        : temperature + ", " + weatherLabel.toLowerCase(java.util.Locale.US);
    if (s.leaveIn != null) {
      java.text.SimpleDateFormat leave = new java.text.SimpleDateFormat(hour24 ? "HH:mm" : "h:mm", us);
      leave.setTimeZone(zone);
      RingActivity.leaveBy = BoardView.displayRoute(s.route) + " train · leave by "
          + leave.format(new java.util.Date((now + guidance.leaveSeconds) * 1000L));
    }
    return s;
  }

  /** Evening and night for the small eyes: the night hours in Settings, the hour before them, and the night peek. */
  private boolean sleepy() {
    Calendar time = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
    return EyeMood.sleepy(time.get(Calendar.HOUR_OF_DAY) * 60 + time.get(Calendar.MINUTE),
        config.optInt("nightStart", 22 * 60), config.optInt("nightEnd", 6 * 60), isNight(time));
  }

  /** Home's umbrella line: the forecast the weather tile shows, over the commute hours in Settings; null on most days. */
  private String umbrella(JSONObject forecast, String kindNow, long now, Decision guidance) {
    List<ServiceClient.Hour> hours = ServiceClient.hourly(forecast);
    long[] starts = new long[hours.size()];
    String[] kinds = new String[hours.size()];
    for (int i = 0; i < starts.length; i++) {
      starts[i] = hours.get(i).start;
      kinds[i] = hours.get(i).kind;
    }
    return UmbrellaLine.text(now, config.optInt("days"), config.optInt("start"), config.optInt("end"),
        guidance == null ? now : now + guidance.leaveSeconds, kindNow, starts, kinds, BoardSettings.bool(this, "hour24"));
  }

  private String boardingSide(String actualRoute) {
    String platform = TripChoices.platformDirection(config, actualRoute);
    if (platform.isEmpty() && actualRoute.endsWith("X"))
      platform = TripChoices.platformDirection(config, actualRoute.substring(0, actualRoute.length() - 1));
    return platform;
  }

  private void maybeChime(Decision current, long now) {
    if (!config.optBoolean("chime")) return;
    int stage = ChimePolicy.crossing(previous, current);
    if (stage == 0) return;
    String window = Decision.chimeWindow(now, config.optInt("days"), config.optInt("start"),
        config.optInt("end"));
    if (window == null) return;
    String target = config.optString("station") + "/" + current.targetRoute + "/"
        + boardingSide(current.targetRoute) + "/" + current.targetId;
    boolean sameWindow = window.equals(prefs.getString("lastWindow", ""));
    if (!config.optBoolean("chimeRepeat") && sameWindow
        && !target.equals(prefs.getString("soundOwner", ""))) return;
    Set<String> sent = new HashSet<>();
    if (sameWindow) sent.addAll(prefs.getStringSet("soundTargets", java.util.Collections.emptySet()));
    String reminder = stage + "/" + target;
    // If a late reminder played, an ETA correction must not play an earlier one.
    if (sent.contains(reminder) || sent.contains("30/" + target) || sent.contains(target)) return;
    if (!playChime()) return;
    sent.add(reminder);
    SharedPreferences.Editor played = prefs.edit()
        .putString("lastWindow", window).putStringSet("soundTargets", sent);
    if (!sameWindow) played.putString("soundOwner", target);
    played.apply();
  }

  private boolean playChime() {
    AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
    if (audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
        || audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0) return false;
    try {
      if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85);
      return tone.startTone(ToneGenerator.TONE_PROP_PROMPT, 200);
    } catch (RuntimeException unavailable) {
      return false;
    }
  }

  private void brightness(float level) {
    glow.set(level);
  }

  private void showSettings() {
    showSettings(null);
  }

  private void showSettings(JSONObject savedUi) {
    cancelPoll();
    handler.removeCallbacks(tick);
    previous = null;
    editor =
        new SettingsScreen(
            this,
            stations,
            config,
            new SettingsScreen.Listener() {
              @Override
              public void testChime() {
                if (!playChime()) message("Check that sound is on and notification volume is above zero.");
              }

              /** Save trip: SettingsScreen has already validated and written it; Settings stays open. */
              @Override
              public void save(JSONObject settings) {
                config = settings();
                tickWelcome(WelcomeSheet.STATION);
              }

              /** Done or Back: every other setting was written as it changed. */
              @Override
              public void cancel() {
                config = settings();
                closeSettings();
              }

              @Override
              public void loadStations() {
                refreshCatalog(false);
              }

              @Override
              public void addPhotos() {
                MainActivity.this.addPhotos();
              }

              @Override
              public void showWelcome() {
                closeSettings();
                MainActivity.this.showWelcome();
              }

              @Override
              public void downloadUpdate() {
                startUpdateDownload();
              }

              @Override
              public void installUpdate() {
                beginUpdateInstall();
              }
            }, savedUi);
    host.setOverlay(null);
    if (nightLight != null) nightLight.close();
    dropOverlays();
    brightness(DeviceBrightness.daytime(this, lux));
    setContentView(editor);
    refreshUpdateState();
    refreshCatalog(true);
  }

  private File updateApk() {
    return new File(new File(getFilesDir(), "update"), "NightstandOS.apk");
  }

  private void refreshUpdateState() {
    if (editor == null) return;
    if (UPDATE_DOWNLOADING.get()) {
      editor.setUpdateState("Downloading the latest update…", false, true);
      return;
    }
    if (UpdateInstaller.active(this)) {
      editor.setUpdateState("Android is processing the update. Finish or cancel the installer before trying again.", false, true);
      return;
    }
    File apk = updateApk();
    if (!apk.isFile() || apk.length() == 0) {
      editor.setUpdateState("Check for and download the latest signed release.", false);
      return;
    }
    UPDATE_EXECUTOR.execute(() -> {
      String message;
      boolean ready;
      try {
        android.content.pm.PackageInfo candidate = UpdateInstaller.validate(getApplicationContext(), apk);
        ready = true;
        message = "Version " + UpdateInstaller.label(candidate) + " is ready to install.";
      } catch (Exception invalid) {
        ready = false;
        if (invalid instanceof IllegalArgumentException || invalid instanceof SecurityException) apk.delete();
        message = invalid.getMessage() == null ? "Download the latest signed release." : invalid.getMessage();
      }
      final String status = message;
      final boolean installable = ready;
      UPDATE_HANDLER.post(() -> {
        MainActivity current = updateActivity;
        if (current != null && current.editor != null && !current.isDestroyed()
            && !UPDATE_DOWNLOADING.get() && !UpdateInstaller.active(current))
          current.editor.setUpdateState(status, installable);
      });
    });
  }

  private void startUpdateDownload() {
    if (UpdateInstaller.active(this)) {
      if (editor != null) editor.setUpdateState("Android is processing the update. Finish or cancel the installer before trying again.", false, true);
      return;
    }
    if (!UPDATE_DOWNLOADING.compareAndSet(false, true)) {
      if (editor != null) editor.setUpdateState("The update download is already in progress.", false, true);
      return;
    }
    if (editor != null) editor.setUpdateState("Downloading the latest update…", false, true);
    final Context app = getApplicationContext();
    final File destination = updateApk();
    UPDATE_EXECUTOR.execute(() -> {
      String status;
      boolean ready = false;
      File incoming = new File(destination.getParentFile(), "candidate.apk");
      try {
        LocalBoard.downloadUpdate(app, incoming);
        android.content.pm.PackageInfo candidate = UpdateInstaller.promote(app, incoming, destination);
        ready = true;
        status = "Version " + UpdateInstaller.label(candidate) + " is ready to install.";
      } catch (Exception failure) {
        status = failure.getMessage() == null ? "The update could not be downloaded. Try again." : failure.getMessage();
        try {
          android.content.pm.PackageInfo cached = UpdateInstaller.validate(app, destination);
          status += " Saved version " + UpdateInstaller.label(cached) + " is still available.";
          ready = true;
        } catch (Exception noValidCache) { /* Leave the download action available. */ }
      } finally {
        incoming.delete();
        UPDATE_DOWNLOADING.set(false);
      }
      final String message = status;
      final boolean installable = ready;
      UPDATE_HANDLER.post(() -> {
        MainActivity current = updateActivity;
        if (current != null && current.editor != null && !current.isDestroyed())
          current.editor.setUpdateState(message, installable);
      });
    });
  }

  private void beginUpdateInstall() {
    if (UPDATE_DOWNLOADING.get()) {
      if (editor != null) editor.setUpdateState("Wait for the download to finish before installing.", false, true);
      return;
    }
    final File apk = updateApk();
    if (!getPackageManager().canRequestPackageInstalls()) {
      try {
        Intent permission = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:" + getPackageName()));
        startActivity(permission);
        if (editor != null) editor.setUpdateState("Allow Nightstand OS to install updates, return here, then tap Install update.", true);
      } catch (Exception unavailable) {
        if (editor != null) editor.setUpdateState("Open Android Settings and allow installs from Nightstand OS, then return and tap Install update.", true);
      }
      return;
    }
    if (UpdateInstaller.active(this) || !UPDATE_INSTALLING.compareAndSet(false, true)) {
      if (editor != null) editor.setUpdateState("Android is already processing this update.", false, true);
      return;
    }
    final SettingsScreen target = editor;
    if (target != null) target.setUpdateState("Preparing Android's installer…", false, true);
    final Context app = getApplicationContext();
    UPDATE_EXECUTOR.execute(() -> {
      String error = null;
      try {
        UpdateInstaller.install(app, apk, apk.length());
      } catch (Exception failure) {
        error = failure.getMessage() == null ? "The update could not be prepared. Try again." : failure.getMessage();
      } finally {
        UPDATE_INSTALLING.set(false);
      }
      final String message = error;
      UPDATE_HANDLER.post(() -> {
        MainActivity current = updateActivity;
        if (current == null || current.editor == null || current.isDestroyed()) return;
        if (message == null) current.editor.setUpdateState("Android's installer is ready. Follow its prompts to finish.", false, true);
        else current.editor.setUpdateState(message, true, false);
      });
    });
  }

  /** Reloads the on-device station directory; a valid one replaces the bundled list and is cached. */
  private void refreshCatalog(boolean automatic) {
    int request = ++catalogRequest;
    network.execute(
        () -> {
          JSONArray data = null;
          try {
            JSONArray list = LocalBoard.stations(getApplicationContext());
            if (isDirectory(list)) data = list;
          } catch (Exception | LinkageError ignored) {
            /* Retain the bundled directory. */
          }
          final JSONArray list = data;
          handler.post(
              () -> {
                if (editor == null || request != catalogRequest || isDestroyed()) return;
                if (list == null) {
                  if (!automatic) message("Could not load the station directory. Check the connection and try again.");
                  return;
                }
                stations = list;
                prefs.edit().putString("catalog", list.toString()).putString("catalogOrigin", "").apply();
                if (!editor.showsDirectory(list)) editor.setStations(list);
                if (!automatic) Snackbar.show(editor, "Updated · " + list.length() + " stations");
              });
        });
  }

  private void message(String text) {
    Snackbar.show(editor != null ? editor : host, text);
  }

  private void closeSettings() {
    catalogRequest++;
    editor = null;
    config = settings(); // Settings writes each change as it is made
    dropOverlays();
    setContentView(host);
    immersive();
    PhotoBackdrop.get(this).setIntervalMs(Math.max(1, config.optInt("photoEveryMin", 5)) * 60_000L);
    PhotoBackdrop.get(this).setEnabled(config.optBoolean("showPhotos", true));
    if (isNight(Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))))
      peekUntil = SystemClock.elapsedRealtime() + 15_000L;
    restart();
    if (!BoardSettings.bool(this, "welcomeDone")) showWelcome();
  }

  /** setContentView drops whatever was stacked over the content; forget it. */
  private void dropOverlays() {
    welcome = null;
    weatherSheet = null;
    adding = null;
  }

  @Override
  public void onBackPressed() {
    if (nightLight != null) nightLight.close();
    else if (adding != null) closeAddPhotos();
    else if (weatherSheet != null) weatherSheet.close();
    else if (editor != null) {
      if (!editor.back()) closeSettings();
    } else if (welcome == null) super.onBackPressed();
  }

  /** ScreenHost targets that aren't pages. */
  private void open(int target) {
    switch (target) {
      case ScreenHost.SETTINGS: showSettings(); break;
      case ScreenHost.WEATHER: showWeather(); break;
      case ScreenHost.NIGHT_LIGHT: openNightLight(); break;
      case ScreenHost.ADD_PHOTOS: addPhotos(); break;
      case ScreenHost.PEEK: peek(); break;
      default: break;
    }
  }

  /** Holding a volume button on the night clock starts the last sleep sound, or stops it (SideButtons). */
  @Override
  public boolean onKeyDown(int keyCode, KeyEvent e) {
    boolean nightClock = bedside != null && host.overlay() == bedside && nightLight == null;
    return sideButtons.onKeyDown(e, nightClock, () -> SideButtons.sleepSound(this)) || super.onKeyDown(keyCode, e);
  }

  /** A tap on the bedside clock shows Home dimly for 15 s. */
  private void peek() {
    peekUntil = SystemClock.elapsedRealtime() + 15_000;
    updateOverlay();
  }

  private ViewGroup content() {
    return (ViewGroup) findViewById(android.R.id.content);
  }

  /** The QR page over whatever shows (Home, Settings, the welcome list); the first new photo goes on the backdrop. */
  void addPhotos() {
    if (adding != null) return;
    adding = new AddPhotosView(this, this::closeAddPhotos, photo -> {
      PhotoBackdrop.get(this).showNow(photo);
      tickWelcome(WelcomeSheet.PHOTOS);
    });
    content().addView(adding, new ViewGroup.LayoutParams(-1, -1));
    updateOverlay();
  }

  private void closeAddPhotos() {
    if (adding != null) content().removeView(adding);
    adding = null;
    if (welcome != null) welcome.refresh();
    if (isNight(Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))))
      peekUntil = SystemClock.elapsedRealtime() + 15_000L;
    updateOverlay();
  }

  /** The weather tile: now and the next 12 hours from the last board snapshot. */
  void showWeather() {
    if (weatherSheet != null || editor != null) return;
    weatherSheet = Sheet.show(host, new WeatherSheet(this, weatherPlace, weatherTemp, weatherLabelNow,
        weatherKindNow, ServiceClient.hourly(weatherForecast, BoardSettings.bool(this, "celsius")), () -> {
          weatherSheet = null;
          updateOverlay();
        }));
    updateOverlay();
  }

  /** From Home's Night light pill, the Clock page and a press-and-hold on the bedside clock. */
  void openNightLight() {
    if (nightLight != null || editor != null || !resumed) return;
    glow.set(-1f); // stops any glide; the light sets the window level itself
    nightLight = NightLightView.show(host, () -> {
      nightLight = null;
      glow.set(-1f);
      if (WindDown.running(this)) peekUntil = SystemClock.elapsedRealtime() + 15_000L; // Home dimly, then the wind-down again
      updateOverlay();
    });
    nightLight.addWord(WindDown.WORD, nightLight::windDown);
    if (BoardSettings.integer(this, "breathe") > 0) nightLight.addWord(Breathing.WORD, nightLight::breathe);
    nightLight.setOnRooms(() -> RoomsPanel.show(nightLight));
  }

  /** The welcome list over Home until finished or skipped; Settings → About reopens it. */
  void showWelcome() {
    if (welcome != null || editor != null) return;
    welcome = Sheet.show(host, new WelcomeSheet(this, welcomeSteps, () -> {
      welcome = null;
      if (isNight(Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))))
        peekUntil = SystemClock.elapsedRealtime() + 15_000L;
      updateOverlay();
    }));
    updateOverlay();
  }

  static final String WELCOME_TICKS = "welcomeTicks", FIND_HUB = "com.google.android.apps.adm";

  private void tickWelcome(int step) {
    prefs.edit().putInt(WELCOME_TICKS, prefs.getInt(WELCOME_TICKS, 0) | 1 << step).apply();
    if (welcome != null) welcome.refresh();
  }

  private boolean installed(String pkg) {
    return getPackageManager().getLaunchIntentForPackage(pkg) != null;
  }

  private void openStore(String pkg) {
    try {
      startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)));
    } catch (android.content.ActivityNotFoundException noStore) {
      try {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
      } catch (android.content.ActivityNotFoundException nothing) {
        Snackbar.show(host, "Play Store isn't available");
      }
    }
  }

  private final WelcomeSheet.Steps welcomeSteps = new WelcomeSheet.Steps() {
    @Override public boolean done(int step) {
      if ((prefs.getInt(WELCOME_TICKS, 0) & 1 << step) != 0) return true;
      switch (step) {
        case WelcomeSheet.WIFI:
          android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
          android.net.Network network = cm == null ? null : cm.getActiveNetwork();
          android.net.NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
          return caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        case WelcomeSheet.ALARM:
          return !AlarmStore.load(MainActivity.this).isEmpty();
        case WelcomeSheet.APPS:
          return installed(MusicView.YOUTUBE_MUSIC) && installed(FIND_HUB);
        default:
          return false;
      }
    }

    @Override public void open(int step) {
      switch (step) {
        case WelcomeSheet.WIFI:
          try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
          } catch (android.content.ActivityNotFoundException unavailable) {
            Snackbar.show(host, "Wi-Fi settings aren't available");
          }
          break;
        case WelcomeSheet.STATION:
          showSettings();
          break;
        case WelcomeSheet.PHOTOS:
          addPhotos();
          break;
        case WelcomeSheet.ALARM:
          AlarmEditorView.open(host, null, () -> {
            if (welcome != null) welcome.refresh();
          });
          break;
        case WelcomeSheet.APPS:
          // Play asks him to sign in to Google first if he hasn't.
          if (!installed(MusicView.YOUTUBE_MUSIC)) openStore(MusicView.YOUTUBE_MUSIC);
          else if (!installed(FIND_HUB)) openStore(FIND_HUB);
          else tickWelcome(step);
          break;
        default:
          break;
      }
    }

    @Override public void tick(int step) {
      tickWelcome(step);
    }

    @Override public void finish() {
      BoardSettings.put(MainActivity.this, "welcomeDone", true);
      config = settings();
    }
  };
}
