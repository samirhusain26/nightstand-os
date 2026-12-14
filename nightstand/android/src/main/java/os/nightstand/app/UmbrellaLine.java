package os.nightstand.app;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The morning umbrella line: one short sentence for Home when rain, a storm or snow is forecast
 * for the commute, and nothing on any other day. The forecast is hourly, so the line names an
 * hour ("around 8"), never a minute. Pure, so the policy suite runs it.
 */
final class UmbrellaLine {
  /** An open umbrella: Material Symbols Rounded "beach_access" (FILL 1, wght 300; Apache-2.0, Google), for Icons.draw. */
  static final String ICON =
      "M759.54-159.15 553.46-364.46q-8.69-8.31-8.69-20.89 0-12.57 8.69-21.27 8.69-8.69 21.08-8.69 12.38 0 21.07 8.69l205.7 205.7q8.3 8.3 8.3 21.07t-8.69 21.08q-8.31 8.31-20.69 8.12-12.38-.2-20.69-8.5ZM290.38-228q-21.84 21.84-50.69 20.15-28.84-1.69-44.23-26.15-57.3-92.23-57.34-199.77-.04-107.54 57.19-199.31-2.77 36.31 7.96 79.19Q214-511 235.23-465.73q21.23 45.27 51.19 90.73 29.96 45.46 64.43 86.54L290.38-228ZM392-329.62q-44.92-46.84-76.12-100.84-31.19-54-47.26-104.31-16.08-50.31-15.31-91.31.77-41 21-61.23 20.23-20.84 61.23-21.54 41-.69 91.42 15.58t104.23 47.96q53.81 31.69 100.27 76.23L392-329.62Zm334.23-435.15q24.46 15.39 26.46 43.92 2 28.54-19.85 50.39l-60.23 60.23q-40.07-34.08-85.15-63.42-45.08-29.35-89.65-51.08-44.58-21.73-87.27-33.35-42.69-11.61-78.62-9.23 91.16-53.23 197.23-52.69 106.08.54 197.08 55.23Z";

  private UmbrellaLine() {}

  /** Weather to take an umbrella for: the board's kinds "rain", "storm" and "snow". */
  static boolean wet(String kind) {
    return "rain".equals(kind) || "storm".equals(kind) || "snow".equals(kind);
  }

  /**
   * The line, or null when it does not matter. now and leaveAt (when the board says to leave; now
   * when it has no leave time) are epoch seconds. days, start and end are the commute days and
   * hours in Settings, read as {@link Decision#chimeWindow} reads them. kindNow is the forecast
   * for the hour in progress; starts and kinds are the hours after it, in order. An hour counts
   * when it starts before the commute hours end, or by the time the board says to leave.
   */
  static String text(long now, int days, int start, int end, long leaveAt, String kindNow, long[] starts,
      String[] kinds, boolean hour24) {
    if (Decision.chimeWindow(now, days, start, end) == null) return null;
    if (wet(kindNow)) return head(kindNow) + " this hour, take the umbrella";
    Calendar time = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
    time.setTimeInMillis(now * 1000L);
    int minute = time.get(Calendar.HOUR_OF_DAY) * 60 + time.get(Calendar.MINUTE);
    long hoursEnd = now - now % 60 + ((end - minute) % 1440 + 1440) % 1440 * 60L;
    for (int i = 0; i < starts.length && (starts[i] < hoursEnd || starts[i] <= leaveAt); i++) {
      if (!wet(kinds[i])) continue;
      time.setTimeInMillis(starts[i] * 1000L);
      int hour = time.get(Calendar.HOUR_OF_DAY);
      return head(kinds[i]) + " around "
          + (hour24 ? String.format(Locale.US, "%02d:00", hour) : String.valueOf((hour + 11) % 12 + 1))
          + ", take the umbrella";
    }
    return null;
  }

  /** "rain" as "Rain". */
  private static String head(String kind) {
    return Character.toUpperCase(kind.charAt(0)) + kind.substring(1);
  }
}
