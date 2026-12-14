package os.nightstand.app;

import android.content.Context;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;

/** Host-only stand-in at the Android native-runtime boundary. Never included in the APK. */
final class LocalBoard {
  static java.io.InputStream openAsset(Context context, String name) throws java.io.IOException {
    Path catalog = Path.of(System.getProperty("catalogFile"));
    Path file = name.equals("stations.json") ? catalog
        : name.equals("trip_direction_overrides.json") ? catalog.resolveSibling("trip_data").resolve(name)
        : Path.of(System.getProperty("assetDir")).resolve(name);
    return Files.newInputStream(file);
  }

  static volatile String lastTrip, lastTerminal;

  /** A test's stand-in for the embedded service; null serves one sample train. Reset it after the test. */
  interface Responder {
    JSONObject board(String station, String route, String direction) throws Exception;
  }

  static volatile Responder responder;

  /** The service calls the app has made, by name, so a test can see the whole conversation. */
  static final java.util.Set<String> asked = java.util.concurrent.ConcurrentHashMap.newKeySet();

  static JSONObject board(Context context, String station, String route, String direction)
      throws Exception {
    asked.add("board");
    lastTrip = station + "/" + route + "/" + direction;
    Responder r = responder;
    if (r != null) return r.board(station, route, direction);
    long now = System.currentTimeMillis() / 1000;
    JSONObject train = new JSONObject().put("id", "local-sample").put("time", now + 805)
        .put("destination", "South Ferry");
    return new JSONObject().put("status", "ok").put("serverTime", now).put("feedTime", now)
        .put("noticesReady", true).put("arrivals", new JSONArray().put(train));
  }

  /** As on the device: the subway directory, then PATH's (path-stations.json, kept equal to the service's). */
  static JSONArray stations(Context context) throws Exception {
    asked.add("stations");
    Path catalog = Path.of(System.getProperty("catalogFile"));
    JSONArray stations = new JSONObject(Files.readString(catalog)).getJSONArray("stations");
    JSONArray path = new JSONObject(Files.readString(catalog.getParent().resolveSibling("docs/qa/host/path-stations.json")))
        .getJSONArray("stations");
    for (int i = 0; i < path.length(); i++) stations.put(path.get(i));
    return stations;
  }

  /** PATH through the same responder, asked for the line "PATH"; the terminal asked for is kept for the test. */
  static JSONObject path(Context context, String station, String direction, String terminal) throws Exception {
    asked.add("path");
    lastTerminal = terminal;
    lastTrip = station + "/PATH/" + direction;
    Responder r = responder;
    if (r != null) return r.board(station, "PATH", direction);
    long now = System.currentTimeMillis() / 1000;
    JSONObject train = new JSONObject().put("id", "P1").put("time", now + 805).put("destination", "33 St")
        .put("terminalId", "26724").put("terminalName", "33 St").put("colors", new JSONArray().put("FF9900"));
    return new JSONObject().put("status", "ok").put("serverTime", now).put("feedTime", now).put("scheduled", false)
        .put("noticesReady", true).put("arrivals", new JSONArray().put(train));
  }

  static JSONObject extras(Context context, String station) throws Exception {
    asked.add("extras");
    return new JSONObject().put("bikes", new JSONArray());
  }

  static long downloadUpdate(Context context, File destination) throws Exception {
    throw new UnsupportedOperationException("Update download is exercised only on Android runtime.");
  }
}
