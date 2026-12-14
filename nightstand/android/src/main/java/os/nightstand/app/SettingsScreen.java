package os.nightstand.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Settings over the veiled backdrop: sections on the left, the chosen one on the right, Done at
 * the top right. Every change is saved at once through BoardSettings, except the trip, which needs
 * a valid station, line and direction and so has its own Save trip.
 */
public final class SettingsScreen extends LinearLayout {
  /** What a trip is; a saved trip holds a copy of these. getOff: a PATH trip's stop for "Arrives … about". */
  static final String[] TRIP_FIELDS = {"station", "route", "routes", "direction", "tripDirection",
      "directionsByRoute", "destination", "destinationId", "walk", "buffer", "getOff"};
  static final String[] SECTIONS = {"Trip", "Alarms", "Home screen", "Photos", "Eyes", "Schedule", "Sound",
      "Lights", "Device", "About & update"};
  static final int TRIP = 0, ALARMS = 1, HOME = 2, PHOTOS = 3, EYES = 4, NIGHT = 5, SOUND = 6, LIGHTS = 7, DEVICE = 8,
      ABOUT = 9;
  static final float RAIL = 292;

  public interface Listener {
    /** Save trip: the trip is valid and already written; settings stay open. */
    void save(JSONObject settings);

    /** Done or Back: leave Settings for the page he came from. */
    void cancel();

    void testChime();

    /** Reload the on-device station directory. */
    void loadStations();

    void downloadUpdate();

    void installUpdate();

    void addPhotos();

    void showWelcome();
  }

  private final Listener listener;
  private final JSONObject draft;
  private final TripChoices tripChoices;
  private final float s;
  private JSONArray catalog;
  private final LinearLayout nav, body;
  private final ScrollView scroll;
  private final TextView title;
  private final SettingsRow.Cell back;
  private int section;
  /** A page inside a section: station, destination, name, trips, apps, update; null for the section. */
  private String sub;
  private String query = "";
  private String updateStatus = "Check for and download the latest signed release.";
  private boolean updateReady, updateBusy;
  private int restoreScrollY;
  private AlarmTone testTone;
  private final LightSettings lamps = new LightSettings(this);

  public SettingsScreen(Context context, JSONArray stations, JSONObject current, Listener listener) {
    this(context, stations, current, listener, null);
  }

  public SettingsScreen(
      Context context, JSONArray stations, JSONObject current, Listener listener, JSONObject savedUiState) {
    super(context);
    this.listener = listener;
    this.catalog = stations;
    this.tripChoices = new TripChoices(context);
    s = SettingsRow.s(context);
    try {
      JSONObject source = savedUiState != null && savedUiState.optJSONObject("draft") != null
          ? savedUiState.optJSONObject("draft") : current;
      draft = new JSONObject(source.toString());
    } catch (JSONException e) {
      throw new IllegalArgumentException("Invalid preferences", e);
    }
    if (savedUiState != null) {
      section = Math.max(0, Math.min(SECTIONS.length - 1, savedUiState.optInt("section", 0)));
      sub = savedUiState.isNull("sub") ? null : savedUiState.optString("sub", null);
      query = savedUiState.optString("query", "");
      restoreScrollY = Math.max(0, savedUiState.optInt("scrollY", 0));
    }
    JSONObject currentStation = selected();
    if (currentStation != null && draft.optJSONObject("directionsByRoute") == null)
      tripChoices.migrate(draft, currentStation);
    setOrientation(HORIZONTAL);
    setWillNotDraw(false);
    setBackgroundColor(0xFF161D30);

    LinearLayout rail = column();
    rail.setPadding(px(20), px(28), px(12), px(12));
    addView(rail, new LayoutParams(px(RAIL), -1));
    TextView heading = text("Settings", 40, 700, Look.FG);
    heading.setPadding(px(28), 0, 0, px(8));
    rail.addView(heading, new LayoutParams(-1, px(56))); // with 64 px rows, ten sections fit the Echo as nine did
    ScrollView navScroll = new ScrollView(context);
    navScroll.setVerticalScrollBarEnabled(false);
    rail.addView(navScroll, new LayoutParams(-1, 0, 1));
    nav = column();
    navScroll.addView(nav);
    // Always in reach, not only at the end of Device.
    rail.addView(new SettingsRow.Cell(context, "Android settings", null, SettingsRow.Cell.SECONDARY,
        "Open Android settings", () -> launch(new Intent(Settings.ACTION_SETTINGS), null)), new LayoutParams(-1, -2));

    LinearLayout pane = column();
    addView(pane, new LayoutParams(0, -1, 1));
    LinearLayout bar = line();
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setPadding(px(20), px(16), px(28), px(8));
    pane.addView(bar, new LayoutParams(-1, px(104)));
    back = new SettingsRow.Cell(context, null, Icons.CHEVRON_RIGHT, SettingsRow.Cell.BARE, "Back", this::back);
    back.turn(180);
    bar.addView(back);
    title = text("", 36, 700, Look.FG);
    title.setPadding(px(8), 0, 0, 0);
    bar.addView(title, new LayoutParams(0, -2, 1));
    bar.addView(new SettingsRow.Cell(context, "Done", null, SettingsRow.Cell.PRIMARY, null, listener::cancel));
    scroll = new ScrollView(context);
    scroll.setFillViewport(true);
    pane.addView(scroll, new LayoutParams(-1, 0, 1));
    body = column();
    body.setFocusableInTouchMode(true);
    body.setClipChildren(false); // glass shadows fall below each card
    body.setPadding(px(28), px(4), px(40), px(48));
    scroll.addView(body);
    draw();
  }

  // ---- state kept across rotation and process death

  public JSONObject uiState() {
    JSONObject state = new JSONObject();
    try {
      state.put("draft", new JSONObject(draft.toString()));
      state.put("section", section);
      state.put("sub", sub == null ? JSONObject.NULL : sub);
      state.put("query", query);
      state.put("scrollY", scroll.getScrollY());
    } catch (JSONException ignored) { }
    return state;
  }

  public JSONObject draft() {
    try { return new JSONObject(draft.toString()); }
    catch (JSONException impossible) { return new JSONObject(); }
  }

  public void setStations(JSONArray stations) {
    restoreScrollY = scroll.getScrollY();
    catalog = stations;
    reconcileTripWithCatalog();
    draw();
  }

  boolean showsDirectory(JSONArray list) {
    return catalog == list || catalog.toString().equals(list.toString());
  }

  /** Back inside a section page; false when there is none (the caller leaves Settings). */
  public boolean back() {
    if (sub == null) return false;
    sub = null;
    restoreScrollY = 0;
    draw();
    return true;
  }

  void setUpdateState(String status, boolean ready) {
    setUpdateState(status, ready, false);
  }

  void setUpdateState(String status, boolean ready, boolean busy) {
    updateStatus = status;
    updateReady = ready;
    updateBusy = busy;
    if (section == ABOUT) draw();
  }

  // Photos arrive from the QR page while Settings stays open underneath; keep the count current.
  private final Runnable photosChanged = () -> {
    if (section == PHOTOS && sub == null) draw();
  };

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    PhotoBackdrop.get(getContext()).attach(this);
    PhotoLibrary.get(getContext()).addListener(photosChanged);
  }

  @Override
  protected void onDetachedFromWindow() {
    PhotoLibrary.get(getContext()).removeListener(photosChanged);
    PhotoBackdrop.get(getContext()).detach(this);
    if (testTone != null) testTone.stop();
    super.onDetachedFromWindow();
  }

  @Override
  protected void onDraw(Canvas c) {
    PhotoBackdrop.get(getContext()).drawVeiled(c, getWidth(), getHeight());
  }

  // ---- drawing

  private void select(int index) {
    section = index;
    sub = null;
    query = "";
    restoreScrollY = 0;
    draw();
  }

  private void draw() {
    body.removeAllViews();
    nav.removeAllViews();
    for (int i = 0; i < SECTIONS.length; i++) {
      final int index = i;
      SettingsRow item = new SettingsRow(getContext(), SettingsRow.NAV, SECTIONS[i], null);
      item.setSelected(i == section);
      item.setOnClickListener(v -> select(index));
      nav.addView(item, new LayoutParams(-1, px(SettingsRow.HEIGHT - 12)));
    }
    back.setVisibility(sub == null ? GONE : VISIBLE);
    title.setText(sub == null ? SECTIONS[section] : subTitle());
    switch (section) {
      case TRIP: trip(); break;
      case ALARMS: alarms(); break;
      case HOME: home(); break;
      case PHOTOS: photos(); break;
      case EYES: eyes(); break;
      case NIGHT: night(); break;
      case SOUND: sound(); break;
      case LIGHTS: lights(); break;
      case DEVICE: device(); break;
      default: about(); break;
    }
    final int y = restoreScrollY;
    restoreScrollY = 0;
    scroll.post(() -> scroll.scrollTo(0, y));
  }

  private String subTitle() {
    String lightPage = section == LIGHTS ? LightSettings.title(getContext(), sub) : null;
    if (lightPage != null) return lightPage;
    switch (sub) {
      case "station": return "Choose a station";
      case "destination": return "Destination";
      case "name": return "Name this trip";
      case "trips": return "Saved trips";
      case "apps": return "Apps";
      default: return "Update app";
    }
  }

  void open(String page) {
    sub = page;
    restoreScrollY = 0;
    draw();
  }

  // ---- Trip

  private void trip() {
    if ("station".equals(sub)) { stationSearch(); return; }
    if ("destination".equals(sub)) { destinationList(); return; }
    if ("getoff".equals(sub)) { getOffList(); return; }
    if ("name".equals(sub)) { tripName(); return; }
    if ("trips".equals(sub)) { manageTrips(); return; }
    JSONObject station = selected();
    JSONArray trips = draft.optJSONArray("namedTrips");
    if (trips != null && trips.length() > 0) {
      caption("Saved trips");
      LinearLayout strip = line();
      HorizontalScrollView row = new HorizontalScrollView(getContext());
      row.setHorizontalScrollBarEnabled(false);
      row.addView(strip);
      for (int i = 0; i < trips.length(); i++) {
        JSONObject trip = trips.optJSONObject(i);
        if (trip == null) continue;
        strip.addView(new SettingsRow.Cell(getContext(), trip.optString("name"), null, SettingsRow.Cell.SECONDARY,
            null, () -> applyNamedTrip(trip)));
      }
      strip.addView(new SettingsRow.Cell(getContext(), "Manage", null, SettingsRow.Cell.BARE, "Manage saved trips",
          () -> open("trips")));
      addToBody(row, 16);
    }
    SettingsRow.Group trip = group();
    String stationLabel = station == null ? "Choose one"
        : station.optString("name") + "  ·  " + station.optString("line", station.optString("area"));
    row(trip, "Station", stationLabel, () -> open("station"));
    if (station != null) {
      JSONArray named = tripChoices.namedDirections(station);
      String active = draft.optString("tripDirection", draft.optString("direction"));
      if (named.length() == 0) {
        plain(trip, "No boarding direction for this selection");
      } else {
        String[] labels = new String[named.length()], values = new String[named.length()];
        for (int i = 0; i < named.length(); i++) {
          values[i] = named.optString(i);
          labels[i] = tripChoices.label(station, values[i]);
        }
        int at = indexOf(values, active);
        Segmented choice = new Segmented(getContext(), labels, at, i -> chooseDirection(station, values[i]));
        if (at < 0) choice.choose(-1);
        field(trip, "Direction", choice, labels);
      }
      JSONArray offered = station.optJSONArray("routes");
      if (offered != null && offered.length() > 0) {
        LinearLayout bullets = line();
        for (int i = 0; i < offered.length(); i++) {
          String route = offered.optString(i);
          bullets.addView(routeChoice(station, route));
        }
        field(trip, offered.length() > 1 ? "Lines" : "Line", bullets, null);
      }
      if (tripChoices.requiresSemanticDirection(station) && !contains(named, draft.optString("tripDirection")))
        plain(trip, "Choose a direction to see the lines that go there.");
      if (selectedRoutes().length() > 1 || tripChoices.requiresSemanticDirection(station)) {
        String onward = tripChoices.onwardSummary(station, draft);
        if (!onward.isEmpty()) plain(trip, onward);
      }
      String destination = draft.optString("destination");
      row(trip, "Destination", destination.isEmpty() ? "Any" : destination, () -> open("destination"));
      if (TripChoices.isPath(draft)) row(trip, "Get off at", getOffName(station), () -> open("getoff"));
    }
    SettingsRow.Group times = group();
    field(times, "Walk to the platform", new Stepper(getContext(), "Walk to the platform", draft.optInt("walk"),
        0, 90, 1, "min", v -> put("walk", v)), null);
    field(times, "Extra boarding time", new Stepper(getContext(), "Extra boarding time", draft.optInt("buffer"),
        0, 30, 1, "min", v -> put("buffer", v)), null);
    SettingsRow.Group map = group();
    choice(map, "Map", new String[] {"Auto", "Light", "Dark"}, new Object[] {"auto", "light", "dark"}, "map", null);
    LinearLayout buttons = line();
    buttons.addView(new SettingsRow.Cell(getContext(), "Save trip", null, SettingsRow.Cell.PRIMARY, null, this::saveTrip));
    buttons.addView(new SettingsRow.Cell(getContext(), "Save as a named trip", null, SettingsRow.Cell.SECONDARY, null,
        () -> { if (requireTrip()) open("name"); }));
    addToBody(buttons, 0);
  }

  private void saveTrip() {
    if (!requireTrip()) return;
    JSONObject values = new JSONObject();
    try {
      for (String key : TRIP_FIELDS) values.put(key, draft.has(key) ? draft.get(key) : "");
    } catch (JSONException impossible) {
      return;
    }
    if (!BoardSettings.putAll(getContext(), values)) {
      Snackbar.show(this, "The trip couldn't be saved. Try again.");
      return;
    }
    listener.save(BoardSettings.read(getContext()));
    Snackbar.show(this, "Trip saved");
  }

  private void chooseDirection(JSONObject station, String value) {
    put("tripDirection", value);
    if (value.equals("N") || value.equals("S")) put("direction", value);
    JSONObject mapping = tripChoices.directionsFor(station, value, selectedRoutes());
    put("directionsByRoute", mapping);
    JSONArray compatible = new JSONArray();
    JSONArray selected = selectedRoutes();
    for (int r = 0; r < selected.length(); r++)
      if (mapping.has(selected.optString(r))) compatible.put(selected.optString(r));
    put("routes", compatible);
    put("route", compatible.optString(0, ""));
    clearUnavailableDestination(station);
    restoreScrollY = scroll.getScrollY();
    draw();
  }

  private View routeChoice(JSONObject station, String route) {
    boolean chosen = contains(selectedRoutes(), route);
    boolean available = tripChoices.directionsFor(station, draft.optString("tripDirection"),
        new JSONArray().put(route)).has(route);
    View bullet = new View(getContext()) {
      final Press p = new Press(this);
      final android.graphics.Paint ring = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
      final android.graphics.RectF area = new android.graphics.RectF();

      @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(px(64), px(64));
      }

      @Override protected void onDraw(Canvas c) {
        area.set(0, 0, getWidth(), getHeight());
        int save = p.begin(c, area);
        float r = 22 * s;
        if (isSelected()) {
          ring.setStyle(android.graphics.Paint.Style.STROKE);
          ring.setStrokeWidth(3 * s);
          ring.setColor(Look.ACCENT);
          c.drawCircle(getWidth() / 2f, getHeight() / 2f, r + 5 * s, ring);
        }
        int layer = isSelected() ? -1 : c.saveLayerAlpha(area, isEnabled() ? 140 : 60);
        BoardView.drawRouteBullet(c, route, getWidth() / 2f, getHeight() / 2f, r);
        if (layer >= 0) c.restoreToCount(layer);
        p.end(c, area, getHeight() / 2f, save);
      }

      @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        if (!isEnabled()) return false;
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) p.down(new android.graphics.RectF(area));
        else if (e.getActionMasked() != android.view.MotionEvent.ACTION_MOVE) p.up();
        return super.onTouchEvent(e);
      }
    };
    bullet.setSelected(chosen);
    bullet.setEnabled(available);
    bullet.setFocusable(true);
    bullet.setContentDescription(BoardView.routeName(route));
    if (!available) bullet.setStateDescription("Not in this direction");
    bullet.setOnClickListener(v -> choose(station, route));
    return bullet;
  }

  private void destinationList() {
    JSONObject station = selected();
    if (station == null) { sub = null; draw(); return; }
    JSONArray terminals = tripChoices.destinationsFor(station, draft);
    SettingsRow.Group list = group();
    String savedId = draft.optString("destinationId"), saved = draft.optString("destination");
    pick(list, "Any destination", saved.isEmpty() && savedId.isEmpty(), () -> chooseDestination("", ""));
    boolean listed = saved.isEmpty() && savedId.isEmpty();
    for (int i = 0; i < terminals.length(); i++) {
      JSONObject t = terminals.optJSONObject(i);
      if (t == null) continue;
      String id = t.optString("terminalId"), name = t.optString("terminalName");
      boolean on = savedId.isEmpty() ? name.equals(saved) && !saved.isEmpty() : id.equals(savedId);
      listed |= on;
      pick(list, name, on, () -> chooseDestination(id, name));
    }
    if (!listed) pick(list, saved + " (not on today's schedule)", true, () -> { sub = null; draw(); });
    if (terminals.length() == 0) note("No scheduled destinations for this selection.");
  }

  /** The saved get-off stop's name, or "None" when there is none or it is no longer ahead. */
  private String getOffName(JSONObject station) {
    String id = draft.optString("getOff");
    JSONArray stops = tripChoices.stopsAhead(station, draft);
    for (int i = 0; !id.isEmpty() && i < stops.length(); i++)
      if (id.equals(stops.optJSONObject(i).optString("id"))) return stops.optJSONObject(i).optString("name");
    return "None";
  }

  /** PATH: where the trip gets off, for the board's "Arrives … about" line. */
  private void getOffList() {
    JSONObject station = selected();
    if (station == null) { sub = null; draw(); return; }
    SettingsRow.Group list = group();
    String saved = draft.optString("getOff");
    pick(list, "None", saved.isEmpty(), () -> { put("getOff", ""); sub = null; draw(); });
    JSONArray stops = tripChoices.stopsAhead(station, draft);
    for (int i = 0; i < stops.length(); i++) {
      String id = stops.optJSONObject(i).optString("id");
      pick(list, stops.optJSONObject(i).optString("name"), id.equals(saved), () -> {
        put("getOff", id);
        sub = null;
        draw();
      });
    }
    note("The board adds when your train should reach this stop.");
  }

  private void chooseDestination(String id, String name) {
    put("destinationId", id);
    put("destination", name);
    sub = null;
    draw();
  }

  private void stationSearch() {
    EditText input = field("Search a station, borough or line", query);
    addToBody(input, 16);
    SettingsRow.Group results = group();
    Runnable filter = () -> {
      query = input.getText().toString();
      results.removeAllViews();
      int shown = 0, matched = 0;
      for (int i = 0; i < catalog.length(); i++) {
        JSONObject station = catalog.optJSONObject(i);
        if (station == null) continue;
        JSONArray routes = station.optJSONArray("routes");
        if (routes == null || routes.length() == 0) continue;
        StringBuilder lines = new StringBuilder();
        for (int j = 0; j < routes.length(); j++) lines.append(j > 0 ? " " : "").append(BoardView.routeName(routes.optString(j)));
        String where = lines + "  ·  " + station.optString("area")
            + (station.optString("line").isEmpty() ? "" : "  ·  " + station.optString("line"));
        if (!matchesStationQuery(query.trim(), station.optString("name") + " " + where, routes)) continue;
        if (++matched > 60) continue; // shortcut: first 60 matches only; typing narrows the rest
        shown++;
        row(results, station.optString("name"), where, () -> chooseStation(station));
      }
      if (shown == 0) plain(results, "No matching station");
      else if (matched > shown) plain(results, "Keep typing to narrow " + matched + " stations");
    };
    filter.run();
    input.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence t, int a, int b, int c) {}
      public void onTextChanged(CharSequence t, int a, int b, int c) { filter.run(); }
      public void afterTextChanged(Editable e) {}
    });
    input.requestFocus();
  }

  private void tripName() {
    EditText input = field("Trip name", "");
    addToBody(input, 16);
    LinearLayout buttons = line();
    buttons.addView(new SettingsRow.Cell(getContext(), "Save", null, SettingsRow.Cell.PRIMARY, "Save named trip", () -> {
      String name = input.getText().toString().trim();
      if (name.isEmpty()) {
        Snackbar.show(this, "Give the trip a name");
        return;
      }
      JSONObject snapshot = new JSONObject();
      JSONArray updated = new JSONArray();
      try {
        for (String key : TRIP_FIELDS) if (draft.has(key)) snapshot.put(key, draft.opt(key));
        snapshot.put("name", name);
        JSONArray trips = draft.optJSONArray("namedTrips");
        for (int i = 0; trips != null && i < trips.length(); i++) {
          JSONObject old = trips.optJSONObject(i);
          if (old != null && !name.equalsIgnoreCase(old.optString("name"))) updated.put(old);
        }
        updated.put(snapshot);
      } catch (JSONException ignored) { return; }
      setTrips(updated);
      sub = null;
      draw();
      Snackbar.show(this, "Saved “" + name + "”");
    }));
    addToBody(buttons, 0);
    input.requestFocus();
  }

  private void manageTrips() {
    JSONArray trips = draft.optJSONArray("namedTrips");
    SettingsRow.Group list = group();
    for (int i = 0; trips != null && i < trips.length(); i++) {
      JSONObject trip = trips.optJSONObject(i);
      if (trip == null) continue;
      String name = trip.optString("name");
      LinearLayout line = line();
      line.setGravity(Gravity.CENTER_VERTICAL);
      line.addView(new SettingsRow(getContext(), SettingsRow.PLAIN, name, null), new LayoutParams(0, -2, 1));
      line.addView(new SettingsRow.Cell(getContext(), null, Icons.DELETE, SettingsRow.Cell.BARE, "Delete " + name, () -> {
        JSONArray before = trips, kept = new JSONArray();
        for (int j = 0; j < before.length(); j++)
          if (before.optJSONObject(j) != null && !name.equals(before.optJSONObject(j).optString("name")))
            kept.put(before.optJSONObject(j));
        setTrips(kept);
        draw();
        Snackbar.show(this, "Deleted “" + name + "”", "Undo", () -> { setTrips(before); draw(); });
      }));
      list.addView(line);
    }
    if (trips == null || trips.length() == 0) plain(list, "No saved trips");
  }

  private void setTrips(JSONArray trips) {
    put("namedTrips", trips);
    if (!BoardSettings.put(getContext(), "namedTrips", trips)) Snackbar.show(this, "Couldn't save the trip list");
  }

  private void applyNamedTrip(JSONObject trip) {
    for (String key : TRIP_FIELDS) {
      if (trip.has(key)) put(key, trip.opt(key));
      else draft.remove(key);
    }
    JSONObject station = selected();
    if (station != null) tripChoices.migrate(draft, station);
    draw();
    saveTrip();
  }

  // ---- Alarms

  private void alarms() {
    SettingsRow.Group list = group();
    for (Alarms.Alarm a : AlarmStore.load(getContext())) {
      String time = clock(a.hour * 60 + a.minute);
      LinearLayout line = line();
      line.setGravity(Gravity.CENTER_VERTICAL);
      SettingsRow open = new SettingsRow(getContext(), SettingsRow.CHEVRON, time,
          DayChips.summary(a.days) + (a.enabled ? "" : " · Off"));
      open.setOnClickListener(v -> AlarmEditorView.open(this, a, this::redraw));
      line.addView(open, new LayoutParams(0, -2, 1));
      line.addView(new SettingsRow.Cell(getContext(), null, Icons.DELETE, SettingsRow.Cell.BARE,
          "Delete alarm " + time, () -> {
            Alarms.Alarm removed = AlarmStore.remove(getContext(), a.id);
            redraw();
            if (removed != null) Snackbar.show(this, "Alarm deleted", "Undo", () -> {
              AlarmStore.restore(getContext(), removed);
              redraw();
            });
          }));
      list.addView(line);
    }
    SettingsRow add = new SettingsRow(getContext(), SettingsRow.ACTION, "Add alarm", null);
    add.setIcon(Icons.ADD);
    add.setOnClickListener(v -> AlarmEditorView.open(this, null, this::redraw));
    list.addView(add);
    caption("For every alarm");
    SettingsRow.Group options = group();
    choice(options, "Sound", AlarmTone.NAMES, new Object[] {AlarmTone.CHIME, AlarmTone.MARIMBA, AlarmTone.BIRDSONG},
        "alarmTone", null);
    action(options, "Test sound", this::testAlarm);
    slider(options, "Volume", BoardSettings.integer(getContext(), "alarmVolume"), v -> set("alarmVolume", v));
    toggle(options, "Start quiet and build", "alarmRamp", null);
    toggle(options, "Birdsong before the alarm", "alarmWake", () -> AlarmScheduler.reschedule(getContext()));
    choice(options, "Snooze", new String[] {"5", "9", "10", "15 min"}, new Object[] {5, 9, 10, 15}, "alarmSnooze", null);
    choice(options, "Sunrise", new String[] {"Off", "5", "15", "30 min"}, new Object[] {0, 5, 15, 30}, "alarmSunrise",
        () -> AlarmScheduler.reschedule(getContext()));
    action(options, "Preview sunrise", this::previewSunrise);
    choice(options, "Stop ringing after", new String[] {"5", "10", "20 min", "Never"}, new Object[] {5, 10, 20, 0},
        "alarmStopAfter", null);
  }

  private void testAlarm() {
    if (testTone == null) testTone = new AlarmTone(getContext());
    testTone.start(BoardSettings.integer(getContext(), "alarmTone"),
        BoardSettings.integer(getContext(), "alarmVolume") / 100f, 0);
    removeCallbacks(stopTest);
    postDelayed(stopTest, 3000);
  }

  private final Runnable stopTest = () -> { if (testTone != null) testTone.stop(); };

  /** The whole sunrise in about a minute, on the alarm's own screen, with no sound. */
  private void previewSunrise() {
    stopTest.run();
    getContext().startActivity(new Intent(getContext(), RingActivity.class).putExtra("mode", "preview")
        .putExtra("trigger", System.currentTimeMillis() + RingActivity.PREVIEW_MS));
  }

  // ---- Home screen, Photos, Eyes

  private void home() {
    SettingsRow.Group look = group();
    choice(look, "Clock face", new String[] {"Bold", "Light", "Analog"}, new Object[] {"bold", "light", "analog"},
        "clockFace", null);
    choice(look, "Time", new String[] {"12-hour", "24-hour"}, new Object[] {false, true}, "hour24", null);
    choice(look, "Temperature", new String[] {"°F", "°C"}, new Object[] {false, true}, "celsius", null);
    caption("Tiles");
    SettingsRow.Group tiles = group();
    toggle(tiles, "Train", "tileTrain", null);
    toggle(tiles, "Weather", "tileWeather", null);
    toggle(tiles, "Music", "tileMusic", null);
    SettingsRow.Group motion = group();
    toggle(motion, "Reduce motion", "reduceMotion", null);
  }

  private void photos() {
    PhotoLibrary library = PhotoLibrary.get(getContext());
    SettingsRow.Group photos = group();
    int hidden = library.hiddenCount();
    plain(photos, "Photos", library.count() + (library.count() == 1 ? " photo" : " photos")
        + (hidden > 0 ? " · " + hidden + " hidden" : ""));
    SettingsRow add = new SettingsRow(getContext(), SettingsRow.ACTION, "Add photos", null);
    add.setIcon(Icons.ADD);
    add.setOnClickListener(v -> listener.addPhotos());
    photos.addView(add);
    row(photos, "Manage photos", null, this::managePhotos);
    SettingsRow.Group show = group();
    choice(show, "Change every", new String[] {"1", "5", "15", "60 min"}, new Object[] {1, 5, 15, 60},
        "photoEveryMin", null);
    toggle(show, "Show photos", "showPhotos", null);
    note("Photos stay on this Echo.");
  }

  private void managePhotos() {
    View content = getRootView().findViewById(android.R.id.content);
    if (!(content instanceof ViewGroup)) return;
    ViewGroup parent = (ViewGroup) content;
    View[] grid = {null};
    grid[0] = new ManagePhotosView(getContext(), () -> {
      parent.removeView(grid[0]);
      redraw();
    });
    parent.addView(grid[0], new ViewGroup.LayoutParams(-1, -1));
  }

  private void eyes() {
    SettingsRow.Group eyes = group();
    toggle(eyes, "Small eyes on every page", "smallEyes", null);
    toggle(eyes, "Full-screen eyes when tapped", "fullEyes", null);
    choice(eyes, "Eyes colour", new String[] {"Midnight", "Amber", "Sage", "Plum"},
        new Object[] {"midnight", "amber", "sage", "plum"}, "eyesColor", null);
    toggle(eyes, "Bop to music", "eyesBop", null);
    toggle(eyes, "Moods", "eyesMoods", null);
  }

  // ---- Night and Sound

  private void night() {
    SettingsRow.Group now = group();
    action(now, "Night now", () -> {
      Schedule.nightNow(getContext());
      redraw();
    });
    action(now, "Day off today", () -> {
      Schedule.dayOff(getContext());
      redraw();
    });
    String holds = Schedule.describe(getContext());
    if (holds != null) action(now, "Back to schedule", () -> {
      Schedule.backToSchedule(getContext());
      redraw();
    });
    note(holds != null ? holds + "."
        : "Night now shows the bedside clock until morning. Day off keeps Subway away this morning.");
    SettingsRow.Group morning = group();
    toggle(morning, "Subway on weekday mornings", "commute", this::redraw);
    if (BoardSettings.bool(getContext(), "commute")) {
      dayChips("commuteDays");
      SettingsRow.Group hours = group();
      time(hours, "From", "commuteStart", "Subway from");
      time(hours, "Until", "commuteEnd", "Subway until");
    }
    note("The board turns to its page after two minutes untouched, and goes back to it after five.");
    SettingsRow.Group bedside = group();
    toggle(bedside, "Bedside clock", "dim", this::redraw);
    if (BoardSettings.bool(getContext(), "dim")) {
      choice(bedside, "Starts", new String[] {"On schedule", "When the room is dark", "Either"},
          new Object[] {"schedule", "dark", "either"}, "nightTrigger", null);
      time(bedside, "From", "nightStart", "Bedside clock from");
      time(bedside, "Until", "nightEnd", "Bedside clock until");
      toggle(bedside, "Later on Friday and Saturday nights", "weekendNight", this::redraw);
      if (BoardSettings.bool(getContext(), "weekendNight")) {
        time(bedside, "Weekend from", "weekendStart", "Weekend bedside clock from");
        time(bedside, "Weekend until", "weekendEnd", "Weekend bedside clock until");
      }
      SettingsRow.Group look = group();
      choice(look, "Clock colour", new String[] {"Red", "Amber", "Dim white"}, new Object[] {"red", "amber", "white"},
          "nightColor", null);
      choice(look, "Brightness", new String[] {"Low", "Lower", "Lowest"}, new Object[] {0, 1, 2}, "nightLevel", null);
    }
    note("A black screen with a dim clock, so the room stays dark.");
    SettingsRow.Group wind = group();
    choice(wind, "Wind-down", new String[] {"15 min", "30 min", "45 min", "60 min"}, new Object[] {15, 30, 45, 60},
        "windDownMin", null);
    toggle(wind, "Start by itself before the bedside clock", "windDownAuto", null);
    note("Wind down on the light screen dims the light and fades the sound to silence, then shows the bedside clock until morning. Started by itself, it ends dark as the bedside clock starts.");
    SettingsRow.Group evening = group();
    toggle(evening, "Bedtime reminder", "bedtime", this::redraw);
    if (BoardSettings.bool(getContext(), "bedtime")) time(evening, "At", "bedtimeAt", "Bedtime reminder at");
    toggle(evening, "Warmer screen in the evening", "eveningWarm", this::redraw);
    if (BoardSettings.bool(getContext(), "eveningWarm")) time(evening, "From", "eveningWarmFrom", "Warmer screen from");
    choice(evening, "Breathing light", new String[] {"Off", "4", "5", "6 a min"}, new Object[] {0, 4, 5, 6}, "breathe", null);
    note("The reminder glows and rings a quiet bell once an evening, never at night. The warmer screen lasts until the "
        + "bedside clock's Until time. Breathe on the light screen swells and sinks the light to pace your breathing.");
  }

  /** Seven day chips under a caption, for a days bitmask (bit 0 = Monday). */
  private void dayChips(String key) {
    caption("Days");
    LinearLayout days = line();
    for (int i = 0; i < 7; i++) {
      final int mask = 1 << i;
      SettingsRow.Cell[] chip = {null};
      chip[0] = new SettingsRow.Cell(getContext(), DayChips.NAMES[i], null, SettingsRow.Cell.CHIP, null, () -> {
        int now = BoardSettings.integer(getContext(), key) ^ mask;
        set(key, now);
        chip[0].setSelected((now & mask) != 0);
      });
      chip[0].setSelected((BoardSettings.integer(getContext(), key) & mask) != 0);
      days.addView(chip[0]);
    }
    addToBody(days, 16);
  }

  private void sound() {
    SettingsRow.Group chime = group();
    toggle(chime, "Departure chime", "chime", this::redraw);
    if (!BoardSettings.bool(getContext(), "chime")) {
      note("The leave cue always shows on the board.");
      return;
    }
    action(chime, "Test chime", listener::testChime);
    toggle(chime, "Repeat for the next recommended train", "chimeRepeat", this::redraw);
    note(BoardSettings.bool(getContext(), "chimeRepeat")
        ? "Both reminders repeat for the next train the board recommends."
        : "A ping 2 minutes and 30 seconds before leaving, for one train per window.");
    caption("Days");
    LinearLayout days = line();
    String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    for (int i = 0; i < 7; i++) {
      final int mask = 1 << i;
      SettingsRow.Cell[] chip = {null};
      chip[0] = new SettingsRow.Cell(getContext(), names[i], null, SettingsRow.Cell.CHIP, null, () -> {
        int now = BoardSettings.integer(getContext(), "days") ^ mask;
        set("days", now);
        chip[0].setSelected((now & mask) != 0);
        checkChime();
      });
      chip[0].setSelected((BoardSettings.integer(getContext(), "days") & mask) != 0);
      days.addView(chip[0]);
    }
    addToBody(days, 16);
    caption("Commute hours · New York");
    SettingsRow.Group hours = group();
    time(hours, "From", "start", "Chime from");
    time(hours, "Until", "end", "Chime until");
  }

  private void checkChime() {
    if (BoardSettings.bool(getContext(), "chime") && (BoardSettings.integer(getContext(), "days") == 0
        || BoardSettings.integer(getContext(), "start") == BoardSettings.integer(getContext(), "end")))
      Snackbar.show(this, "Pick a day and two different times for the chime");
  }

  private void time(SettingsRow.Group g, String label, String key, String dialTitle) {
    int minutes = BoardSettings.integer(getContext(), key);
    row(g, label, clock(minutes), () -> AlarmEditorView.openTime(this, dialTitle, minutes / 60, minutes % 60,
        (h, m) -> {
          set(key, h * 60 + m);
          checkChime();
        }, this::redraw));
  }

  /** "7:05 AM" or "07:05" by the Home screen's Time setting. */
  String clock(int minutes) {
    int h = minutes / 60 % 24, m = minutes % 60;
    if (BoardSettings.bool(getContext(), "hour24")) return String.format(Locale.US, "%02d:%02d", h, m);
    return String.format(Locale.US, "%d:%02d %s", (h + 11) % 12 + 1, m, h < 12 ? "AM" : "PM");
  }

  // ---- Lights

  private void lights() {
    lamps.rows(sub);
  }

  /** Whether that section's page is the one on screen (sub null: the section itself). */
  boolean shows(int section, String sub) {
    return this.section == section && java.util.Objects.equals(this.sub, sub);
  }

  // ---- Device

  private void device() {
    if ("apps".equals(sub)) {
      addToBody(new AppsGrid(getContext()), 0);
      return;
    }
    SettingsRow.Group radio = group();
    row(radio, "Wi-Fi", wifiState(), () -> launch(new Intent(Settings.Panel.ACTION_WIFI),
        new Intent(Settings.ACTION_WIFI_SETTINGS)));
    row(radio, "Bluetooth", null, () -> launch(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS), null));
    SettingsRow.Group levels = group();
    AudioManager audio = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
    if (audio != null) {
      int max = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
      slider(levels, "Volume", Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max), v -> {
        try {
          audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * max / 100f), 0);
        } catch (SecurityException doNotDisturb) { /* Android refuses while Do Not Disturb holds it. */ }
      });
    }
    choice(levels, "Brightness", new String[] {"Auto", "Manual"}, new Object[] {true, false}, "brightnessAuto",
        this::redraw);
    if (!BoardSettings.bool(getContext(), "brightnessAuto"))
      slider(levels, "Daytime level", BoardSettings.integer(getContext(), "brightness"), v -> {
        set("brightness", v);
        windowBrightness(Math.max(.02f, v / 100f));
      });
    SettingsRow.Group more = group();
    row(more, "Google account", null, () -> launch(new Intent(Settings.ACTION_SYNC_SETTINGS), null));
    row(more, "Apps", null, () -> open("apps"));
    row(more, "Date & time", null, () -> launch(new Intent(Settings.ACTION_DATE_SETTINGS), null));
    row(more, "All Android settings", null, () -> launch(new Intent(Settings.ACTION_SETTINGS), null));
  }

  /** "Connected" or "Not connected"; never the network's name (that needs location access). */
  private String wifiState() {
    ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
    if (cm == null) return null;
    NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
    return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Connected" : "Not connected";
  }

  private void windowBrightness(float level) {
    if (!(getContext() instanceof android.app.Activity)) return;
    android.view.Window window = ((android.app.Activity) getContext()).getWindow();
    WindowManager.LayoutParams p = window.getAttributes();
    p.screenBrightness = level;
    window.setAttributes(p);
  }

  private void launch(Intent intent, Intent fallback) {
    try {
      getContext().startActivity(intent);
    } catch (RuntimeException missing) {
      try {
        if (fallback == null) throw missing;
        getContext().startActivity(fallback);
      } catch (RuntimeException alsoMissing) {
        Snackbar.show(this, "That isn't available on this Echo");
      }
    }
  }

  // ---- About & update

  private void about() {
    if ("update".equals(sub)) {
      update();
      return;
    }
    SettingsRow.Group app = group();
    String version = "";
    try {
      version = getContext().getPackageManager().getPackageInfo(getContext().getPackageName(), 0).versionName;
    } catch (Exception unknown) { /* Host renders have no package. */ }
    plain(app, "Version", version);
    row(app, "Update app", updateReady ? "Ready to install" : updateBusy ? "Working…" : null, () -> open("update"));
    SettingsRow.Group welcome = group();
    action(welcome, "Show the welcome list again", () -> {
      set("welcomeDone", false);
      listener.showWelcome();
    });
    caption("Licences and credits");
    note("Subway data: MTA. Maps: MTA, NYC Open Data and U.S. Census Bureau. Weather: National Weather Service. "
        + "Type: Inter (SIL Open Font License 1.1). Icons: Material Symbols (Apache 2.0, Google). "
        // The words of SleepSounds.CREDITS, spelled out so this file builds without the sleep sounds package.
        + "Sounds: U.S. National Park Service (public domain), XeonFolf (CC0) and Luftrum "
        + "(\"Oceanwavescrushing\", CC BY 3.0, edited). "
        + "Nightstand OS is free software under the GNU GPL v3.");
  }

  private void update() {
    note(updateStatus);
    if (!updateBusy) {
      LinearLayout buttons = line();
      if (updateReady) {
        buttons.addView(new SettingsRow.Cell(getContext(), "Install update", null, SettingsRow.Cell.PRIMARY, null,
            listener::installUpdate));
        buttons.addView(new SettingsRow.Cell(getContext(), "Check again", null, SettingsRow.Cell.SECONDARY,
            "Check and download latest update", listener::downloadUpdate));
      } else {
        buttons.addView(new SettingsRow.Cell(getContext(), "Download latest update", null, SettingsRow.Cell.PRIMARY,
            null, listener::downloadUpdate));
      }
      addToBody(buttons, 0);
    }
    if (updateReady) note("Android will ask you to confirm the update.");
  }

  // ---- building blocks

  void redraw() {
    restoreScrollY = scroll.getScrollY();
    draw();
  }

  /** Saves a setting now; says so if it couldn't. */
  private void set(String key, Object value) {
    if (!BoardSettings.put(getContext(), key, value)) Snackbar.show(this, "That setting couldn't be saved");
  }

  SettingsRow.Group group() {
    SettingsRow.Group g = new SettingsRow.Group(getContext());
    addToBody(g, 24);
    return g;
  }

  void addToBody(View v, float gapBelow) {
    LayoutParams p = new LayoutParams(-1, -2);
    p.bottomMargin = px(gapBelow);
    body.addView(v, p);
  }

  SettingsRow row(SettingsRow.Group g, String label, String value, Runnable action) {
    SettingsRow r = new SettingsRow(getContext(), SettingsRow.CHEVRON, label, value);
    r.setOnClickListener(v -> action.run());
    g.addView(r);
    return r;
  }

  void action(SettingsRow.Group g, String label, Runnable action) {
    SettingsRow r = new SettingsRow(getContext(), SettingsRow.ACTION, label, null);
    r.setOnClickListener(v -> action.run());
    g.addView(r);
  }

  private void pick(SettingsRow.Group g, String label, boolean chosen, Runnable action) {
    SettingsRow r = new SettingsRow(getContext(), SettingsRow.ACTION, label, chosen ? "Chosen" : null);
    r.setSelected(chosen);
    r.setOnClickListener(v -> action.run());
    g.addView(r);
  }

  private void plain(SettingsRow.Group g, String label) {
    plain(g, label, null);
  }

  void plain(SettingsRow.Group g, String label, String value) {
    g.addView(new SettingsRow(getContext(), SettingsRow.PLAIN, label, value));
  }

  private void toggle(SettingsRow.Group g, String label, String key, Runnable after) {
    SettingsRow r = new SettingsRow(getContext(), SettingsRow.SWITCH, label, null);
    r.setOn(BoardSettings.bool(getContext(), key));
    r.setOnClickListener(v -> {
      r.setOn(!r.isOn());
      set(key, r.isOn());
      // Detached views hold posts until attach, so only wait for the slide on screen.
      if (after != null && isAttachedToWindow()) postDelayed(after, Toggle.MS);
      else if (after != null) after.run();
    });
    g.addView(r);
  }

  private void choice(SettingsRow.Group g, String label, String[] labels, Object[] values, String key, Runnable after) {
    Object current = BoardSettings.get(getContext()).opt(key);
    Segmented control = new Segmented(getContext(), labels, Segmented.indexOf(values, current), i -> {
      set(key, values[i]);
      if (after != null) after.run();
    });
    field(g, label, control, labels);
  }

  private void slider(SettingsRow.Group g, String label, int value, IntConsumer onChange) {
    LinearLayout box = column();
    box.addView(new SettingsRow(getContext(), SettingsRow.PLAIN, label, null));
    Slider slider = new Slider(getContext(), label, value, onChange);
    LayoutParams p = new LayoutParams(-1, -2);
    p.leftMargin = p.rightMargin = px(SettingsRow.PAD);
    p.bottomMargin = px(8);
    box.addView(slider, p);
    g.addView(box);
  }

  /** A label with its control at the right, or below it when the choices are long. */
  private void field(SettingsRow.Group g, String label, View control, String[] labels) {
    int chars = 0;
    for (int i = 0; labels != null && i < labels.length; i++) chars += labels[i].length() + 3;
    boolean stacked = chars > 26;
    LinearLayout box = stacked ? column() : line();
    box.setGravity(stacked ? Gravity.START : Gravity.CENTER_VERTICAL);
    box.addView(new SettingsRow(getContext(), SettingsRow.PLAIN, label, null),
        stacked ? new LayoutParams(-1, -2) : new LayoutParams(0, -2, 1));
    LayoutParams p = new LayoutParams(-2, -2);
    p.leftMargin = stacked ? px(20) : 0;
    p.rightMargin = px(20);
    p.bottomMargin = stacked ? px(12) : 0;
    box.addView(control, p);
    g.addView(box);
  }

  void caption(String s) {
    TextView t = text(s.toUpperCase(Locale.US), 15, 600, Look.MUTED);
    t.setLetterSpacing(.14f);
    t.setPadding(px(SettingsRow.PAD), px(4), 0, px(10));
    addToBody(t, 0);
  }

  void note(String s) {
    TextView t = text(s, 19, 500, 0xB8FFFFFF);
    t.setLineSpacing(0, 1.2f);
    t.setPadding(px(SettingsRow.PAD), 0, px(SettingsRow.PAD), 0);
    addToBody(t, 24);
  }

  private TextView text(String s, float size, int weight, int color) {
    TextView v = new TextView(getContext());
    v.setText(s);
    v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * this.s);
    v.setTypeface(Look.inter(getContext(), weight, size * this.s));
    v.setLetterSpacing(Look.tracking(size));
    v.setTextColor(color);
    v.setIncludeFontPadding(false);
    v.setGravity(Gravity.CENTER_VERTICAL);
    return v;
  }

  EditText field(String hint, String value) {
    EditText field = new EditText(getContext());
    field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_DONE);
    field.setTextColor(Look.FG);
    field.setHintTextColor(Look.FAINT);
    field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 23 * s);
    field.setTypeface(Look.inter(getContext(), 500, 23 * s));
    field.setSingleLine();
    field.setHint(hint);
    field.setText(value);
    field.setSelection(field.length());
    field.setPadding(px(SettingsRow.PAD), 0, px(SettingsRow.PAD), 0);
    field.setMinHeight(px(SettingsRow.HEIGHT));
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(px(Glass.RADIUS));
    bg.setColor(0x26FFFFFF);
    bg.setStroke(Math.max(1, px(1.5f)), 0x33FFFFFF);
    field.setBackground(bg);
    return field;
  }

  private LinearLayout column() {
    LinearLayout l = new LinearLayout(getContext());
    l.setOrientation(VERTICAL);
    return l;
  }

  LinearLayout line() {
    LinearLayout l = new LinearLayout(getContext());
    l.setOrientation(HORIZONTAL);
    l.setBaselineAligned(false);
    return l;
  }

  private int px(float echoPixels) {
    return Math.round(echoPixels * s);
  }

  private static int indexOf(String[] values, String value) {
    for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
    return -1;
  }

  // ---- trip rules (unchanged from the previous screen)

  private void put(String key, Object value) {
    try {
      draft.put(key, value);
    } catch (JSONException e) {
      throw new IllegalArgumentException(key, e);
    }
  }

  private void reconcileTripWithCatalog() {
    JSONObject station = selected();
    if (station == null) return;
    JSONArray offered = station.optJSONArray("routes");
    JSONArray previous = selectedRoutes();
    JSONObject mapped = tripChoices.directionsFor(station,
        draft.optString("tripDirection", draft.optString("direction")), previous);
    JSONArray retained = new JSONArray();
    JSONObject keptDirections = new JSONObject();
    for (int i = 0; i < previous.length(); i++) {
      String route = previous.optString(i);
      String direction = mapped.optString(route);
      if (!contains(offered, route) || direction.isEmpty()) continue;
      retained.put(route);
      try { keptDirections.put(route, direction); } catch (JSONException ignored) { }
    }
    put("routes", retained);
    put("route", retained.optString(0, ""));
    put("directionsByRoute", keptDirections);
  }

  private JSONObject selected() {
    String id = draft.optString("station");
    for (int i = 0; i < catalog.length(); i++) {
      JSONObject s = catalog.optJSONObject(i);
      if (s != null && id.equals(s.optString("id"))) return s;
    }
    return null;
  }

  private JSONArray directions(JSONObject station, String route) {
    JSONObject byRoute = station.optJSONObject("routeDirections");
    JSONArray ds = byRoute == null ? null : byRoute.optJSONArray(route);
    JSONObject labels = station.optJSONObject("directions");
    JSONArray result = new JSONArray();
    for (String dir : new String[] {"N", "S"})
      if (labels != null && labels.has(dir) && contains(ds, dir)) result.put(dir);
    return result;
  }

  private static boolean contains(JSONArray values, String v) {
    for (int i = 0; values != null && i < values.length(); i++)
      if (v.equals(values.optString(i))) return true;
    return false;
  }

  private void choose(JSONObject station, String route) {
    put("station", station.optString("id"));
    JSONArray routes = selectedRoutes();
    if (contains(routes, route)) {
      JSONArray kept = new JSONArray();
      for (int i = 0; i < routes.length(); i++)
        if (!route.equals(routes.optString(i))) kept.put(routes.optString(i));
      routes = kept;
    } else {
      JSONObject allDirections = tripChoices.directionsFor(
          station, draft.optString("tripDirection", draft.optString("direction")), station.optJSONArray("routes"));
      String direction = allDirections.optString(route);
      if (direction.isEmpty() || !contains(directions(station, route), direction)) return;
      routes.put(route);
    }
    put("routes", routes);
    put("route", routes.optString(0, ""));
    put("directionsByRoute", tripChoices.directionsFor(
        station, draft.optString("tripDirection", draft.optString("direction")), routes));
    clearUnavailableDestination(station);
    redraw();
  }

  private void clearUnavailableDestination(JSONObject station) {
    String destinationId = draft.optString("destinationId");
    String destinationName = draft.optString("destination");
    if (destinationId.isEmpty() && destinationName.isEmpty()) return;
    JSONArray options = tripChoices.destinationsFor(station, draft);
    for (int i = 0; i < options.length(); i++) {
      JSONObject option = options.optJSONObject(i);
      if (option != null && (!destinationId.isEmpty()
          ? destinationId.equals(option.optString("terminalId"))
          : destinationName.equalsIgnoreCase(option.optString("terminalName")))) return;
    }
    put("destination", "");
    put("destinationId", "");
  }

  private void chooseStation(JSONObject station) {
    boolean changedStation = !station.optString("id").equals(draft.optString("station"));
    if (changedStation) { put("destination", ""); put("destinationId", ""); put("getOff", ""); }
    put("station", station.optString("id"));
    JSONArray offered = station.optJSONArray("routes");
    JSONArray selected = selectedRoutes();
    String named = draft.optString("tripDirection", draft.optString("direction"));
    JSONArray choices = tripChoices.namedDirections(station);
    if (!contains(choices, named)) {
      String legacy = draft.optString("direction");
      named = contains(choices, legacy) ? legacy : choices.length() == 1 ? choices.optString(0) : "";
    }
    put("tripDirection", named);
    JSONArray compatible;
    if (tripChoices.requiresSemanticDirection(station)) {
      JSONObject maps = tripChoices.directionsFor(station, named, selected);
      compatible = new JSONArray();
      for (int i = 0; i < selected.length(); i++)
        if (maps.has(selected.optString(i))) compatible.put(selected.optString(i));
    } else {
      compatible = compatibleRoutes(station, selected, named);
    }
    if (compatible.length() == 0 && offered != null && offered.length() == 1)
      compatible.put(offered.optString(0));
    put("routes", compatible);
    put("route", compatible.optString(0, ""));
    put("directionsByRoute", tripChoices.directionsFor(station, named, compatible));
    sub = null;
    query = "";
    restoreScrollY = 0;
    draw();
  }

  private JSONArray selectedRoutes() {
    JSONArray routes = draft.optJSONArray("routes");
    if (routes != null) {
      JSONArray copy = new JSONArray();
      for (int i = 0; i < routes.length(); i++) copy.put(routes.optString(i));
      return copy;
    }
    JSONArray legacy = new JSONArray();
    String route = draft.optString("route");
    if (!route.isEmpty()) legacy.put(route);
    return legacy;
  }

  private JSONArray compatibleRoutes(JSONObject station, JSONArray selected, String direction) {
    List<String> requested = new ArrayList<>();
    for (int i = 0; selected != null && i < selected.length(); i++)
      requested.add(selected.optString(i));
    Map<String, Set<String>> byRoute = new LinkedHashMap<>();
    JSONObject routeDirections = station.optJSONObject("routeDirections");
    if (routeDirections != null) {
      java.util.Iterator<String> routes = routeDirections.keys();
      while (routes.hasNext()) {
        String route = routes.next();
        JSONArray values = routeDirections.optJSONArray(route);
        Set<String> directions = new LinkedHashSet<>();
        for (int i = 0; values != null && i < values.length(); i++)
          directions.add(values.optString(i));
        byRoute.put(route, directions);
      }
    }
    JSONArray result = new JSONArray();
    for (String route : MultiRoutePolicy.compatibleRoutes(requested, byRoute, direction))
      result.put(route);
    return result;
  }

  static boolean matchesStationQuery(String query, String fields, JSONArray routes) {
    String normalized = normalizeSearch(query);
    if (normalized.isEmpty()) return true;
    String haystack = normalizeSearch(fields);
    String[] words = normalized.split(" ");
    for (String word : words) {
      if (word.isEmpty()) continue;
      boolean routeToken = false;
      for (int i = 0; routes != null && i < routes.length(); i++)
        if (normalizeSearch(BoardView.routeName(routes.optString(i))).equals(word)) routeToken = true;
      boolean fieldToken = false;
      for (String token : haystack.split(" ")) if (token.equals(word)) fieldToken = true;
      if (!fieldToken && !routeToken) return false;
    }
    return true;
  }

  private static String normalizeSearch(String value) {
    String text = value == null ? "" : value.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", " ").trim();
    text = text.replaceAll("\\bsq\\b", "square").replaceAll("\\bst\\b", "street");
    text = text.replaceAll("\\bave\\b", "avenue").replaceAll("\\bav\\b", "avenue");
    return text.replaceAll("\\s+", " ");
  }

  /** True with a valid station, lines and boarding direction; else says what's missing. */
  private boolean requireTrip() {
    JSONObject station = selected();
    JSONArray routes = selectedRoutes();
    JSONObject expected = tripChoices.directionsFor(station, draft.optString("tripDirection"), routes);
    boolean valid = station != null && routes.length() > 0;
    for (int i = 0; valid && i < routes.length(); i++) {
      String route = routes.optString(i);
      valid = contains(station.optJSONArray("routes"), route) && expected.has(route)
          && expected.optString(route).equals(TripChoices.platformDirection(draft, route));
    }
    if (!valid) {
      if (section != TRIP || sub != null) select(TRIP);
      Snackbar.show(this, "Choose a station, line and boarding direction");
    }
    return valid;
  }
}
