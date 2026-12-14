package os.nightstand.app;

import os.nightstand.app.VoiceCommand.Action;

public final class VoiceCommandTest {
  private static final int NIGHT = 23 * 60, MORNING = 6 * 60, NOON = 12 * 60;

  private static VoiceCommand p(String text) {
    return VoiceCommand.parse(text, NIGHT);
  }

  private static void is(String text, Action action) {
    assert p(text).action == action : text + " -> " + p(text).action;
  }

  private static void alarm(String text, int now, int hour, int minute) {
    VoiceCommand c = VoiceCommand.parse(text, now);
    assert c.action == Action.SET_ALARM && c.hour == hour && c.minute == minute
        : text + " -> " + c.action + " " + c.hour + ":" + c.minute;
  }

  private static void alarm(String text, int hour, int minute) {
    alarm(text, NIGHT, hour, minute);
  }

  private static void minutes(String text, Action action, int minutes) {
    VoiceCommand c = p(text);
    assert c.action == action && c.minutes == minutes : text + " -> " + c.action + " " + c.minutes;
  }

  public static void main(String[] args) {
    // theFirstCommandsInTheResearchList
    alarm("wake me up at 7", 7, 0);
    alarm("wake me up at seven thirty", 7, 30);
    is("skip tomorrow's alarm", Action.SKIP_ALARM);
    is("skip the next alarm", Action.SKIP_ALARM);
    minutes("set a timer for 10 minutes", Action.SET_TIMER, 10);
    is("cancel the timer", Action.CANCEL_TIMER);
    is("night light on", Action.NIGHT_LIGHT_ON);
    is("night light off", Action.NIGHT_LIGHT_OFF);
    assert "rain".equals(p("play rain").sound) && p("play rain").action == Action.PLAY_SOUND;
    assert "brown".equals(p("play brown noise").sound);
    is("stop the sound", Action.STOP_SOUND);
    minutes("sleep timer 45 minutes", Action.SET_SLEEP_TIMER, 45);
    is("pause", Action.PAUSE);
    is("next", Action.NEXT);
    is("snooze", Action.SNOOZE);
    is("stop the alarm", Action.STOP_ALARM);
    // theLaterOnesTheResearchNames
    is("start wind down", Action.START_WIND_DOWN);
    is("start wind-down", Action.START_WIND_DOWN);
    is("cancel wind down", Action.CANCEL_WIND_DOWN);
    is("reading light on", Action.READING_LIGHT_ON);
    is("turn the reading light off", Action.READING_LIGHT_OFF);
    is("brighter", Action.BRIGHTER);
    is("dimmer", Action.DIMMER);
    is("lights off", Action.LIGHTS_OFF);
    is("turn off the lights", Action.LIGHTS_OFF);
    is("play my podcast", Action.PLAY_PODCAST);

    // wordsAndPunctuationAroundACommand
    is("Hey Board, Night Light ON!", Action.NIGHT_LIGHT_ON);
    is("please turn the night light off", Action.NIGHT_LIGHT_OFF);
    is("  could you stop the alarm please ", Action.STOP_ALARM);
    is("turn off the alarm", Action.STOP_ALARM);
    is("play the rain", Action.PLAY_SOUND);
    assert "ocean".equals(p("play ocean waves").sound) && "forest".equals(p("play night forest").sound);
    assert "thunderstorm".equals(p("play thunderstorm").sound) && "pink".equals(p("play pink noise").sound);
    assert "stream".equals(p("play stream").sound) && "fan".equals(p("play the fan").sound);
    // the alarm is only an alarm when it is being set, and a podcast is not a sound
    assert p("stop the alarm").action != Action.SET_ALARM;
    assert p("play my podcast").sound == null;

    // clockTimesSpokenInWordsOrTyped
    alarm("set an alarm for 7:30", 7, 30);
    alarm("alarm for 730", 7, 30);
    alarm("wake me up at seven oh five", 7, 5);
    alarm("wake me up at seven o'clock", 7, 0);
    alarm("wake me up at seven fifteen", 7, 15);
    alarm("wake me up at six twenty five", 6, 25);
    alarm("wake me up at half past six", 6, 30);
    alarm("wake me up at quarter past six", 6, 15);
    alarm("wake me up at a quarter to seven", 6, 45);
    alarm("wake me up at ten past seven", 7, 10);
    alarm("wake me up at twenty to eight", 7, 40);
    alarm("wake me up at quarter to one", NOON, 12, 45);
    alarm("wake me up at quarter to one", NIGHT, 0, 45);
    alarm("wake me up at 7 05", 7, 5);
    // am and pm, said in any way
    alarm("wake me up at 7 am", 7, 0);
    alarm("wake me up at 7 a.m.", 7, 0);
    alarm("wake me up at seven a m", 7, 0);
    alarm("wake me up at 7:30 pm", 19, 30);
    alarm("wake me up at seven in the morning", 7, 0);
    alarm("wake me up at five in the afternoon", 17, 0);
    alarm("wake me up at nine tonight", 21, 0);
    alarm("wake me up at 12 am", 0, 0);
    alarm("wake me up at 12 pm", 12, 0);
    alarm("wake me up at 12:30 am", 0, 30);
    alarm("wake me up at noon", 12, 0);
    alarm("wake me up at midnight", 0, 0);
    // the 24-hour clock
    alarm("wake me up at 19:30", 19, 30);
    alarm("wake me up at 0 30", 0, 30);
    alarm("wake me up at twenty one thirty", 21, 30);
    alarm("wake me up at 1930", 19, 30);
    alarm("wake me up at 0645", 6, 45);
    // aBareHourIsTheNextTimeItComesRound
    alarm("wake me up at 7", NIGHT, 7, 0);
    alarm("wake me up at 7", MORNING, 7, 0);
    alarm("wake me up at 7", 7 * 60 + 1, 19, 0);
    alarm("wake me up at 7", 7 * 60 - 1, 7, 0);
    alarm("wake me up at 7", 7 * 60, 19, 0); // this very minute is not "next"
    alarm("wake me up at 7", NOON, 19, 0);
    alarm("wake me up at 11", NOON, 23, 0);
    alarm("wake me up at 12", 11 * 60, 12, 0);
    alarm("wake me up at 12", 13 * 60, 0, 0);
    alarm("wake me up at 7:30", 7 * 60 + 29, 7, 30);
    alarm("wake me up at 7:30", 7 * 60 + 31, 19, 30);

    // lengthsOfTime
    minutes("set a timer for ten minutes", Action.SET_TIMER, 10);
    minutes("set a ten minute timer", Action.SET_TIMER, 10);
    minutes("timer for one minute", Action.SET_TIMER, 1);
    minutes("timer for a minute", Action.SET_TIMER, 1);
    minutes("set a timer for twenty five minutes", Action.SET_TIMER, 25);
    minutes("set a timer for forty-five minutes", Action.SET_TIMER, 45);
    minutes("set a timer for ninety minutes", Action.SET_TIMER, 90);
    minutes("set a timer for an hour", Action.SET_TIMER, 60);
    minutes("set a timer for 2 hours", Action.SET_TIMER, 120);
    minutes("set a timer for half an hour", Action.SET_TIMER, 30);
    minutes("set a timer for an hour and a half", Action.SET_TIMER, 90);
    minutes("set a timer for one and a half hours", Action.SET_TIMER, 90);
    minutes("set a timer for 1 hour 30 minutes", Action.SET_TIMER, 90);
    minutes("set a timer for one hour and twenty minutes", Action.SET_TIMER, 80);
    minutes("set a timer for one hundred and twenty minutes", Action.SET_TIMER, 120);
    minutes("set a timer for 24 hours", Action.SET_TIMER, 1440);
    minutes("sleep timer one hour", Action.SET_SLEEP_TIMER, 60);
    minutes("set the sleep timer for thirty minutes", Action.SET_SLEEP_TIMER, 30);

    // notUnderstood: nothing, rubbish, a half-said command, or one the parser cannot carry out as said
    for (String bad : new String[] {
        null, "", "   ", "?!", "hello", "what is the weather", "banana", "the", "to", "now",
        "wake me up", "wake me up soon", "set an alarm", "wake me up at", "wake me up at 25", "wake me up at 7:75",
        "wake me up at 13 pm", "wake me up at 7 am pm", "wake me up at 0 am",
        "set a timer", "set a timer for ten", "set a timer for 0 minutes", "set a timer for thirty seconds",
        "set a timer for 25 hours", "set a timer for minutes", "sleep timer", "sleep timer ten",
        "night light", "night light on off", "reading light", "lights", "lights on", "bright", "play", "play bananas",
        "stop", "skip", "start", "cancel", "turn it up",
        "wake me up at 7 tomorrow", "wake me up at 7 every weekday", "wake me up on monday at 7",
        "wake me up at 7 on weekends", "wake me up in two hours", "wake me up in 10 minutes"}) {
      assert p(bad).action == Action.NOT_UNDERSTOOD : "should not be understood: " + bad + " -> " + p(bad).action;
    }
    // a command that is not understood carries no numbers
    VoiceCommand none = p("banana");
    assert none.hour == -1 && none.minute == -1 && none.minutes == -1 && none.sound == null;
    VoiceCommand timer = p("set a timer for 5 minutes");
    assert timer.hour == -1 && timer.minute == -1 && timer.sound == null;
    VoiceCommand alarm = p("wake me up at 6");
    assert alarm.minutes == -1 && alarm.sound == null;
    // theNowIsClampedNotTrusted
    assert VoiceCommand.parse("wake me up at 7", -5000).action == Action.SET_ALARM;
    assert VoiceCommand.parse("wake me up at 7", 99999).action == Action.SET_ALARM;
    System.out.println("VoiceCommandTest passed");
  }
}
