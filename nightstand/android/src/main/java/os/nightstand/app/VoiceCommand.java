package os.nightstand.app;

import java.util.Arrays;
import java.util.List;

/**
 * Turns a written command ("wake me up at seven thirty", "set a timer for 10 minutes") into one action and its
 * numbers, or NOT_UNDERSTOOD. Pure, so the policy suite runs it. It listens to nothing and calls nothing:
 * a later voice screen feeds it the words a speech engine returns and maps each action to the existing call.
 */
final class VoiceCommand {
  enum Action {
    NOT_UNDERSTOOD, SET_ALARM, SKIP_ALARM, SET_TIMER, CANCEL_TIMER, SET_SLEEP_TIMER,
    NIGHT_LIGHT_ON, NIGHT_LIGHT_OFF, READING_LIGHT_ON, READING_LIGHT_OFF, LIGHTS_OFF, BRIGHTER, DIMMER,
    PLAY_SOUND, STOP_SOUND, PLAY_PODCAST, PAUSE, NEXT, SNOOZE, STOP_ALARM, START_WIND_DOWN, CANCEL_WIND_DOWN
  }

  /** The longest timer: 24 hours. */
  static final int MAX_MINUTES = 24 * 60;
  /** An alarm here is a time and nothing else: these words ask for more, so the command is refused, not guessed. */
  private static final List<String> UNSUPPORTED_FOR_ALARM = Arrays.asList("tomorrow", "tomorrows", "every", "each",
      "daily", "repeat", "weekday", "weekdays", "weekend", "weekends", "monday", "tuesday", "wednesday", "thursday",
      "friday", "saturday", "sunday", "mondays", "tuesdays", "wednesdays", "thursdays", "fridays", "saturdays",
      "sundays", "second", "seconds", "minute", "minutes", "min", "mins", "hour", "hours", "hr", "hrs");
  /** Sound key by the word that names it. The caller maps a key to its sound ("brown" has no sound of its own yet). */
  private static final String[][] SOUNDS = {{"thunderstorm", "thunderstorm"}, {"stream", "stream"},
      {"forest", "forest"}, {"ocean", "ocean"}, {"rain", "rain"}, {"fan", "fan"}, {"pink noise", "pink"},
      {"brown noise", "brown"}};
  private static final String[] WORDS = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
      "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen",
      "nineteen"};
  private static final String[] TENS = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};

  final Action action;
  /** SET_ALARM, on the 24-hour clock; -1 otherwise. */
  final int hour, minute;
  /** SET_TIMER and SET_SLEEP_TIMER; -1 otherwise. */
  final int minutes;
  /** PLAY_SOUND: thunderstorm, rain, stream, forest, ocean, fan, pink or brown; null otherwise. */
  final String sound;

  private VoiceCommand(Action action, int hour, int minute, int minutes, String sound) {
    this.action = action;
    this.hour = hour;
    this.minute = minute;
    this.minutes = minutes;
    this.sound = sound;
  }

  private static VoiceCommand of(Action action) {
    return new VoiceCommand(action, -1, -1, -1, null);
  }

  private static VoiceCommand lasting(Action action, int minutes) {
    return minutes < 0 ? of(Action.NOT_UNDERSTOOD) : new VoiceCommand(action, -1, -1, minutes, null);
  }

  private static VoiceCommand onOff(boolean on, boolean off, Action onAction, Action offAction) {
    return on == off ? of(Action.NOT_UNDERSTOOD) : of(on ? onAction : offAction);
  }

  /** nowMinuteOfDay (local time, 0 to 1439) only decides which of two times a bare "7" means. */
  static VoiceCommand parse(String text, int nowMinuteOfDay) {
    if (text == null) return of(Action.NOT_UNDERSTOOD);
    // Apostrophes and dots vanish ("o'clock", "a.m."), other marks and colons separate: "7:30" is "7 30".
    String s = " " + text.toLowerCase(java.util.Locale.ROOT).replaceAll("['.]", "").replaceAll("[^a-z0-9]+", " ")
        .trim() + " ";
    s = s.replace(" a m ", " am ").replace(" p m ", " pm ").replace(" and a half", " half");
    List<String> t = Arrays.asList(s.trim().split(" "));
    boolean on = t.contains("on"), off = t.contains("off");
    boolean alarm = t.contains("alarm") || t.contains("alarms");

    if (t.contains("skip") && alarm) return of(Action.SKIP_ALARM);
    if (t.contains("wake") || alarm && (t.contains("set") || t.contains("for"))) {
      for (String w : t) if (UNSUPPORTED_FOR_ALARM.contains(w)) return of(Action.NOT_UNDERSTOOD);
      int time = time(t, ((nowMinuteOfDay % 1440) + 1440) % 1440);
      return time < 0 ? of(Action.NOT_UNDERSTOOD) : new VoiceCommand(Action.SET_ALARM, time / 60, time % 60, -1, null);
    }
    if (s.contains(" sleep timer ")) return lasting(Action.SET_SLEEP_TIMER, minutes(t));
    if (t.contains("timer")) {
      if (t.contains("cancel") || t.contains("stop") || t.contains("clear") || off) return of(Action.CANCEL_TIMER);
      return lasting(Action.SET_TIMER, minutes(t));
    }
    if (s.contains(" wind down ")) {
      return of(t.contains("cancel") || t.contains("stop") || t.contains("end")
          ? Action.CANCEL_WIND_DOWN : Action.START_WIND_DOWN);
    }
    if (s.contains(" night light ")) return onOff(on, off, Action.NIGHT_LIGHT_ON, Action.NIGHT_LIGHT_OFF);
    if (s.contains(" reading light ")) return onOff(on, off, Action.READING_LIGHT_ON, Action.READING_LIGHT_OFF);
    if (t.contains("lights") && off && !on) return of(Action.LIGHTS_OFF);
    if (t.contains("brighter")) return of(Action.BRIGHTER);
    if (t.contains("dimmer")) return of(Action.DIMMER);
    if (t.contains("podcast") && t.contains("play")) return of(Action.PLAY_PODCAST);
    boolean sound = t.contains("sound") || t.contains("sounds") || t.contains("noise");
    if (sound && (t.contains("stop") || off) && !t.contains("play")) return of(Action.STOP_SOUND);
    if (t.contains("play") || t.contains("start")) {
      for (String[] known : SOUNDS) {
        if (s.contains(" " + known[0] + " ")) return new VoiceCommand(Action.PLAY_SOUND, -1, -1, -1, known[1]);
      }
    }
    if (t.contains("pause")) return of(Action.PAUSE);
    if (t.contains("next")) return of(Action.NEXT);
    if (t.contains("snooze")) return of(Action.SNOOZE);
    if (alarm && (t.contains("stop") || off || t.contains("dismiss"))) return of(Action.STOP_ALARM);
    return of(Action.NOT_UNDERSTOOD);
  }

  /** {value, words used} for the number starting at i: digits, or words like "twenty five" and "one hundred and five". */
  private static int[] number(List<String> t, int i) {
    String w = t.get(i);
    if (w.matches("[0-9]{1,4}")) return new int[] {Integer.parseInt(w), 1};
    int v = word(w), used = 1;
    if (v < 0) return null;
    if (v >= 20 && i + 1 < t.size() && word(t.get(i + 1)) >= 1 && word(t.get(i + 1)) <= 9) {
      v += word(t.get(i + 1));
      used = 2;
    }
    if (v < 10 && i + used < t.size() && t.get(i + used).equals("hundred")) {
      int j = i + used + 1;
      if (j < t.size() && t.get(j).equals("and")) j++;
      int[] rest = j < t.size() ? number(t, j) : null;
      v *= 100;
      used++;
      if (rest != null && rest[0] < 100) {
        v += rest[0];
        used = j - i + rest[1];
      }
    }
    return new int[] {v, used};
  }

  /** 0 to 19, or 20, 30, ... for the tens; -1 for any other word. */
  private static int word(String w) {
    for (int i = 0; i < WORDS.length; i++) if (WORDS[i].equals(w)) return i;
    for (int i = 0; i < TENS.length; i++) if (TENS[i].equals(w)) return (i + 2) * 10;
    return -1;
  }

  /** Total minutes of "10 minutes", "an hour", "half an hour", "an hour and a half", "1 hour 30 minutes"; -1 if none. */
  private static int minutes(List<String> t) {
    int total = 0, n = t.size();
    for (int i = 0; i < n; i++) {
      String w = t.get(i);
      if (w.equals("half") && i + 2 < n && t.get(i + 1).equals("an") && hours(t.get(i + 2))) {
        total += 30;
        i += 2;
        continue;
      }
      int[] r = number(t, i);
      if (r == null && (w.equals("a") || w.equals("an"))) r = new int[] {1, 1};
      if (r == null) continue;
      int j = i + r[1];
      boolean half = j < n && t.get(j).equals("half"); // "one and a half hours"
      if (half) j++;
      if (j >= n) continue;
      String unit = t.get(j);
      if (unit.startsWith("second")) return -1; // shortcut: whole minutes only, upgrade when a seconds timer exists
      if (hours(unit)) {
        total += r[0] * 60 + (half || j + 1 < n && t.get(j + 1).equals("half") ? 30 : 0);
        if (!half && j + 1 < n && t.get(j + 1).equals("half")) j++; // "an hour and a half"
      } else if (!half && (unit.startsWith("minute") || unit.equals("min") || unit.equals("mins"))) {
        total += r[0];
      } else {
        continue;
      }
      i = j;
    }
    return total >= 1 && total <= MAX_MINUTES ? total : -1;
  }

  private static boolean hours(String w) {
    return w.equals("hour") || w.equals("hours") || w.equals("hr") || w.equals("hrs");
  }

  /**
   * Minute of the day of the first clock time in t, or -1. The first number starts the time: any trouble after
   * it refuses the whole thing. Forms: 7, 730, 7 30, seven thirty, seven oh five, seven oclock, half past seven,
   * quarter to eight, ten past six, noon, midnight; with am, pm, morning, afternoon, evening or tonight.
   */
  private static int time(List<String> t, int now) {
    boolean am = t.contains("am") || t.contains("morning");
    boolean pm = t.contains("pm") || t.contains("afternoon") || t.contains("evening") || t.contains("tonight");
    if (am && pm) return -1;
    for (int i = 0; i < t.size(); i++) {
      String w = t.get(i);
      if (w.equals("noon")) return 12 * 60;
      if (w.equals("midnight")) return 0;
      int hour, minute, off = w.equals("half") ? 30 : w.equals("quarter") ? 15 : -1, used = 1;
      if (off < 0) {
        int[] a = number(t, i);
        if (a == null) continue;
        off = a[0];
        used = a[1];
        boolean pastOrTo = i + used + 1 < t.size() && (t.get(i + used).equals("past") || t.get(i + used).equals("to"));
        if (!pastOrTo) {
          hour = off;
          minute = 0;
          if (w.length() >= 3 && w.matches("[0-9]+")) { // 730, 1930
            hour = off / 100;
            minute = off % 100;
          } else if (i + used < t.size()) {
            String next = t.get(i + used);
            int[] b = number(t, i + used);
            if (next.equals("oclock")) {
              minute = 0;
            } else if (next.equals("oh")) {
              int[] c = i + used + 1 < t.size() ? number(t, i + used + 1) : null;
              if (c == null || c[0] < 1 || c[0] > 9) return -1;
              minute = c[0];
            } else if (b != null) {
              boolean twoDigits = next.length() == 2 && next.matches("[0-9]+");
              if (b[0] > 59 || b[0] < 10 && !twoDigits) return -1;
              minute = b[0];
            }
          }
          return resolve(hour, minute, am, pm, now);
        }
      }
      // half past 7, quarter to 8, ten past 6: the hour after "past" or "to" is a 12-hour number
      if (off < 1 || off > 59 || i + used + 1 >= t.size()) return -1;
      boolean to = t.get(i + used).equals("to");
      if (!to && !t.get(i + used).equals("past")) return -1;
      int[] h = number(t, i + used + 1);
      if (h == null || h[0] < 1 || h[0] > 12) return -1;
      return to ? resolve(h[0] == 1 ? 12 : h[0] - 1, 60 - off, am, pm, now) : resolve(h[0], off, am, pm, now);
    }
    return -1;
  }

  /** 24-hour numbers stay as said; 1 to 12 with am or pm are that; a bare 1 to 12 is the next time it comes round. */
  private static int resolve(int hour, int minute, boolean am, boolean pm, int now) {
    if (hour > 23 || minute > 59) return -1;
    if (am || pm) return hour < 1 || hour > 12 ? -1 : (hour % 12 + (pm ? 12 : 0)) * 60 + minute;
    if (hour == 0 || hour > 12) return hour * 60 + minute;
    int morning = hour % 12 * 60 + minute, evening = morning + 720;
    return wait(morning, now) < wait(evening, now) ? morning : evening;
  }

  /** Minutes from now until a time of day; this very minute counts as a day away. */
  private static int wait(int time, int now) {
    int w = ((time - now) % 1440 + 1440) % 1440;
    return w == 0 ? 1440 : w;
  }
}
