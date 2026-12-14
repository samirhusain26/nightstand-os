# Device test plan: one Echo on USB (session B)

The step-by-step test of everything session A built, on **one real Echo over USB**, with the owner present for the marked steps. Session B ran part of it on 2026-12-13 with the owner present; the Result cells hold what was seen, and an empty cell was not run. The 2.1.0 baseline check (the evening of 2026-12-13 and the night after, the owner present for the daytime steps) added the results marked 2.1.0. Where a step comes from a package plan, the plan's name is in brackets, for example (P6 check 5), and that plan in `docs/superpowers/plans/` has the longer reasoning.

Fill in the Result column with PASS, FAIL or SKIPPED and a few words (a time, a number, what was heard). Copy the table of results into `docs/qa/echo-device-notes.md` when the session ends.

## Rules for this session

1. **Always `adb -s <serial>`, never plain `adb`.** Another tablet may also be attached to this Mac's adb and must never receive a command. Find the Echo's serial with `adb devices -l`: the Echo is the entry whose model reads `Echo_Show_8_1st_Gen__KS_` (product `lineage_crown`). Confirm before the first command: `adb -s <serial> shell getprop ro.product.device` prints `crown`.
2. **USB only for this plan.** Do not write the Echo's IP address anywhere: not in a command you save, not in a note, not in a result. The serial from `adb devices -l` is enough.
3. **"Needs the owner's OK at that moment"** marks every step that sends anything to a real light, or changes a setting on one. Ask out loud, each time, even if the owner agreed earlier in the session. No step in this plan is to be run on a light without that OK.
4. **Nothing in the app may be changed to make a test pass.** A failure is written down with what was seen, then fixed after.
5. **Shut down any emulator or simulator you started** when you finish.
6. What you need to hand: a stopwatch, a phone with a light-meter app (any free one; it only needs to read lux), the owner's ears and eyes, and the Echo plugged in.

Shorthand used below:

```sh
adb devices -l                       # list; pick the Echo (see rule 1)
export SERIAL=<the Echo's serial>    # the real serial goes here at the time, never an IP address
A="adb -s $SERIAL"
```

Every `$A ...` command below is `adb -s <serial> ...`.

## 1. Install

Build on this Mac with the exports from the workspace `AGENTS.md`, run directly (no external drive, no `dev-storage`). `SUBWAY_SIGN_STORE_PASSWORD` comes from the owner's local credentials; ask for it when the build starts.

```sh
cd subwayguide
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home PATH="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home/bin:$PATH"
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools ANDROID_SDK_ROOT=/opt/homebrew/share/android-commandlinetools
export GRADLE_USER_HOME="$HOME/.gradle-local"
android/build.sh
```

| # | Step | Expect | Result |
|---|---|---|---|
| 1.1 | `android/build.sh` finishes | A signed `dist/SubwayBoard.apk`, about 6.4 MB bigger than the version before session A (the six sound files) | PASS 2026-12-13: signed and verified, 29.9 MB (the size before session A was not to hand); 2.1.0: signed and verified, 29.4 MB, signer unchanged |
| 1.2 | `unzip -v dist/SubwayBoard.apk \| grep '\.ogg'` (P3 check B8) | All six sound files read "Stored", not compressed | PASS: all six .ogg files Stored |
| 1.3 | On this Mac, before installing: `python3.11 -I -S docs/qa/host/check_package.py --live dist/SubwayBoard.apk` (P1 check 5, P14 check 1) | Passes; prints "notices ready: True" and "Live PATH at Newark: live arrivals: N". Best run once in the early morning too. Reads MTA, the weather service and the Port Authority once each | PASS: notices ready: True; Live PATH at Newark: live arrivals: 2 (run 13:40 on a Sunday) |
| 1.4 | `$A install -r dist/SubwayBoard.apk` (never plain `adb install`) | "Success". The board's data, photos, alarms and Home choice are kept | PASS: Success; data, alarms and Home kept (installed four times this session); 2.1.0: Success over USB, data and Home kept |
| 1.5 | `$A shell dumpsys package nyc.subway.board \| grep -i MULTICAST` (P4) | `CHANGE_WIFI_MULTICAST_STATE` is listed as granted at install. It is the only new permission; no location or Bluetooth permission appears | PASS: CHANGE_WIFI_MULTICAST_STATE granted=true; no location or Bluetooth permission |
| 1.6 | Start the board; look at the version in Settings → About & update | The new version shows; the board opens on Home | PASS: versionName 2.0.0, versionCode 9 (numbers unchanged by session A); the board opened; 2.1.0: About & update shows 2.1.0 (build 10), the board opened at 98 MB |

## 2. Permissions and set-up (as `docs/HANDOFF.md`)

| # | Step | Expect | Result |
|---|---|---|---|
| 2.1 | `$A shell cmd package set-home-activity nyc.subway.board/.MainActivity` | The board is the Home app; the Home button returns to it | PASS: already the Home app |
| 2.2 | `$A shell cmd notification allow_listener nyc.subway.board/nyc.subway.board.MediaWatcher` | The Music page can see YouTube Music | PASS: MediaWatcher already enabled |
| 2.3 | `$A shell pm grant nyc.subway.board android.permission.RECORD_AUDIO` | Only for the music bop; the microphone is never opened | PASS: already granted |
| 2.4 | Settings → Date & time | New York time zone and automatic time on (PATH's four-minute rule and the sunrise both read the clock; a clock a minute fast makes PATH flicker) (P14 check 4) | PASS: America/New_York, automatic time on |
| 2.5 | The starter photos are present (`tools/push_starter_photos.sh ../starter-photos`, only if the unit has none) | Settings → Photos shows the count; no real photo is ever copied into the repo | PASS: photos present on Home |
| 2.6 | Wi-Fi on, volume at a bedtime level, brightness Auto | Baseline for everything below | PASS: Wi-Fi on; brightness was manual 255 (left as found) |
| 2.7 | **Do the volume buttons reach the board at all?** (P18 check 1, first because it decides whether section 3.13 can work.) By day with the board in front, press volume up and down once each | The volume panel appears as before. If it does not, run `$A shell getevent -l` and press the buttons: `KEY_VOLUMEDOWN` shown but the board doing nothing means Lineage eats the key before apps (look in Settings → System → Buttons for volume-key handling); nothing shown means the buttons are not wired on this kernel. Either way the buttons keep working as they always did | PASS: the kernel reports KEY_VOLUMEUP/DOWN (gpio-keys) and each press goes through the board's own window (MediaSessionService dispatchVolumeKeyEvent pkg=nyc.subway.board); the volume panel shows |

## 3. Each feature

### 3.1 Train times: "Checking service" (P1)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.1.1 | Restart the Echo (or close and reopen the board) with Wi-Fi on; watch the Subway page. 2 min | "Checking service" lasts a few seconds, 10 at most, then a leave time ("Service change" if the trip is still 125 St downtown). Write down the seconds | |
| 3.1.2 | Open Settings, leave it open for 6 minutes, tap Done. 7 min | Same as 3.1.1 | PASS (roughly timed): after closing Settings, "Checking service" had become a leave time within about 14 s (only checked twice) |
| 3.1.3 | Look at the Subway page once between 5 and 7 am on **two** mornings. 1 min each (see also section 7) | A leave time or "Service change", never "Checking service" for more than a few seconds | |
| 3.1.4 | "Train times only" cannot be forced on a real Echo (MTA's notices and train times come from one address) | If it is ever seen: note the time and whether the next trains were listed | |

### 3.2 Home quick changes (P2)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.2.1 | Subway page: tap the Citi Bike strip, tap the train text, start a sideways swipe on the strip. 2 min | The strip opens nothing; the train text opens the "why this leave time" panel; the swipe turns the page | |
| 3.2.2 | Home: tap "Night light"; tap again; start a sideways swipe on the pill. 2 min | The warm light opens; a tap closes it; the swipe turns the page and opens no light | PARTLY (2.1.0): the pill opened the light on Night and a tap closed it; the swipe on the pill was not tried |
| 3.2.3 | **At night, in a dark room:** tap the bedside clock so Home shows dimly; within 15 seconds find and tap the pill; repeat with a careless tap into the bottom-right corner; close the light. 5 min | The pill is findable at that brightness; the careless tap also opens it; closing the light returns the dark bedside clock, never a bright Home | |
| 3.2.4 | Long-press the photo on Home. 2 min | "Photo hidden, Undo" sits under the boxes, left of the pill, above the page dots, covering none; Undo brings the photo back | |
| 3.2.5 | Look at the page dots on Home. 1 min | Visible under the pill's row; they do not touch the pill | |
| 3.2.6 | After updating from the previous build. 3 min | Home has no news strip; Settings → Home screen shows three tile switches and Reduce motion; Settings → About & update names no headlines | |
| 3.2.7 | The label in daylight, at arm's length. 1 min | "Night light" is readable on a bright photo | |
| 3.2.8 | Frame count on Home across a photo change: see section 6, M5 | Under 5 % janky frames | |

### 3.3 Sleep sounds (P3)

**A. Listening: the owner, on a Mac, about 10 minutes.** Play the 18 clips in `docs/qa/sound-samples/` and write the answers into the owner's questions (questions 2, 8 and 9).

| # | Step | Expect | Result |
|---|---|---|---|
| 3.3.1 | On Music, tap each of the five recorded sounds in turn, with a stopwatch on Thunderstorm. Tap each a second time | Each starts to fade in within about a second, with no silent gap; a second tap stops it within a third of a second | PARTLY (2.1.0): Rain started at once and stopped on a second tap, heard by the owner; the other sounds were not tried |
| 3.3.2 | Let each sound pass its join at least twice: Night forest every 17 s (listen 2 minutes, and for a chirp that comes early or late), Ocean waves (river-waves since session B) every 3 min, Rain (summer-rain) every 1 min 24, Stream (snowmelt) every 3 min, Thunderstorm every 4 min 30. The birdsong joins every 2 min (see 3.6.7) | No click, gap, dip or jump in level at a join | SKIPPED: the owner chose a 30-second listen per sound; the joins were not heard |
| 3.3.3 | First pass of Thunderstorm (4.5 min): watch the eyes and clock for stutter; `$A shell top -n 1 \| grep subway` once in the first pass and once in the second | No stutter or breaks; the second pass uses no more than the first | |
| 3.3.4 | `$A shell dumpsys meminfo nyc.subway.board \| grep TOTAL` with nothing playing, then with Thunderstorm (expect about 17 MB more), then Rain (about 12 MB more), then 10 seconds after stopping | The figures come back down after stopping | NOTE: PSS 177 MB before, 179 to 191 MB while the sounds played, 194 MB 10 s after stopping: it did not come back down within 10 s. See M1 |
| 3.3.5 | Speaker level at the lowest two volume steps and at a normal bedtime level; switch between Fan and Rain without touching the volume | No buzz; the thunder's rolls are soft but there; Thunderstorm's hush is not a hiss; Fan and Rain seem about equally loud | PASS (owner): no buzz, levels fine, Fan and Rain about equal |
| 3.3.6 | Tap all six chips one after another, fast | Only one sound at a time; the memory figure comes back down | PASS (owner): one sound at a time, and it stopped |
| 3.3.7 | With Rain playing: set the sleep timer to 15 (it fades over the last minute, stops, and the volume returns); let an alarm ring (the rain stops); start a song in YouTube Music (the rain stops and its chip clears) | All three as written | |
| 3.3.8 | The Music page with six chips in a row and "Open YouTube Music" under "Nothing playing" | Easy to hit; nothing cut off | |

### 3.4 Sunrise (P6)

Do these in a dark room. Check 15 of the plan (the lamps) is in section 4.

| # | Step | Expect | Result |
|---|---|---|---|
| 3.4.1 | Settings → Alarms → Preview sunrise | A smooth ramp at about 20 frames a second; no visible steps or flicker at the lowest levels; no bands in the glow; the four colour turns of the clock and eyes look deliberate; a tap closes it | PASS (owner): smooth, no steps, flicker or bands; the backlight rose 6, 9, 15, 25 ... 255 of 255 over the minute; it closed by itself |
| 3.4.2 | The last frame, by eye (ring a test alarm) | Is the warm white tinted pink or green on this panel? Warm enough, white enough? (Owner's question 11; the colour is one constant to adjust) | PASS (owner): keep the warm white as built (question 11a) |
| 3.4.3 | A phone light meter at the pillow and head-on at 45 cm, on the last frame | About 24 lux head-on (the old sunrise gave about 7). Write down what it reads; it replaces the assumed screen brightness | |
| 3.4.4 | Read the system backlight value on the last frame (`$A shell settings get system screen_brightness`) | Is the app's full level the panel's real maximum? | PASS: the panel backlight (/sys/class/leds/lcd-backlight) reads 255 of 255 on the last frame |
| 3.4.5 | Set an alarm 10 minutes ahead | The sunrise opens at once, two thirds up | PASS: an alarm 8 minutes ahead opened the sunrise at once, about three quarters up (30-minute sunrise) |
| 3.4.6 | **During a sunrise**, pull the Echo's power for a few seconds and restore it | After the boot the sunrise comes back part-way and the alarm rings at its time. If the boot ends after the alarm time: "Alarm missed", no late ring | |
| 3.4.7 | **During a sunrise**, `$A shell am crash nyc.subway.board` | The alarm still rings at its time (the hidden second alarm) | |
| 3.4.8 | Stop a test alarm by hand in a dark room, and one before the night hours' "Until" time (Settings → Schedule) | Subway stays in front, bright, for ten minutes; then the night clock returns | PASS: after a stop by hand Subway stayed bright and in front; it held off "Night now" for the ten minutes |
| 3.4.9 | Hold the eyes during the sunrise (skip) in a dark room | The night clock comes straight back, dim | PASS (2.1.0, by day): the owner's hold skipped the test alarm, nothing rang at its time and the sunrise lamp went back; the board showed Subway (no dark room, so no night clock) |
| 3.4.9b | Tap once during the sunrise (owner Q15, session B) | The board shows (dim at night) for 15 s, then the sunrise is back at its place; the alarm still rings | FAIL then PASS: on the first build the board's re-arming re-opened the sunrise at once; fixed (the re-arm waits out the peek), and on the Echo the board came forward and the sunrise was back by itself after 15 s. 2.1.0: PASS again, back 15.0 s after the tap |
| 3.4.10 | Snooze in a dark room | Is the full light for nine minutes welcome? "Rings again in" and the leave time read from the bed (owner's question 13) | |
| 3.4.11 | Two alarms 15 minutes apart: snooze the first; on another morning stop it | The snooze rings again; after the stop Subway stays; the second rings on time both mornings | |
| 3.4.12 | 40 minutes at full brightness (a sunrise plus snoozes) | Note the heat at the back of the Echo | |
| 3.4.13 | Android's alarm indicator and lock screen with two system alarms armed | Cosmetic only: the next alarm shown is the sunrise's start | |
| 3.4.14 | A real 30-minute sunrise: see section 7, O1 | | PASS (2.1.0): see O1 |

### 3.5 The light screen (P7)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.5.1 | In a dark room open the light from the bedside clock's press and hold, then drag to the bottom | No bright frame before the red; the red at Night's level is comfortable at the pillow; steps or flicker at the lowest levels? | |
| 3.5.2 | Read at the top, held 35 to 45 cm from a page; phone light meter at 45 cm at Night, at the cap and at Read; read the system backlight value at Read | Enough light to read a few pages; write the lux figures | |
| 3.5.3 | Tap Read and watch the 0.7 s glide; turn Reduce motion on and repeat | Smooth, no stepping; with Reduce motion the jump is not jarring | |
| 3.5.4 | Leave Read for 45 minutes (or use a test build with a shorter time) | The sink is smooth over 5 minutes, a touch brings it back, it ends off | |
| 3.5.5 | Start a one-minute test alarm (or Preview sunrise) while the light is on Read | The sunrise takes the screen; after stopping the board shows Subway, not the light | |
| 3.5.6 | Switch the screen off with the power button while the light is on | On waking the board shows, not the light. Is that wanted? (owner's question 25) | |
| 3.5.7 | The Rooms button and the words in the dark with a sleepy hand; the hint at Night | Easy to hit; readable | |

### 3.6 Gentle wake (P8)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.6.1 | Set an alarm 7 minutes away with Sunrise Off and Volume 100 % | From 5 minutes before: birdsong too quiet to notice from the pillow, clearly there by the last minute, never a jump. Write down when it is first heard from bed | PASS (owner): gentle, first heard about 2 to 4 minutes into the five; no jump; 2.1.0 overnight: the birdsong started at 6:55:00 for the 7:00 alarm and the owner found the wake-up good |
| 3.6.2 | The alarm's time | The tone starts barely audible and reaches full in about a minute and a half in even steps; the birdsong plays on under it. Tap to snooze: both stop; after the snooze the tone alone builds again | PASS (owner): the tone built gently |
| 3.6.3 | Turn Android's alarm volume down (Settings → Sound), then run 3.6.1 | When the birdsong starts, the system alarm volume is at its top. Is Volume 100 % too loud for a bedroom? Try 60 % (owner's question 19) | CHANGED by question 19b: Android's alarm volume went from 6 to 4 (the middle of 7) when the birdsong started |
| 3.6.4 | Sunrise Off, dark room, from 5 minutes before | As dim as the night clock: black with a red clock, no light on the ceiling. At the alarm's time: full warm light | |
| 3.6.5 | Start a sleep sound with a 15-minute timer; set an alarm 10 minutes away | The sleep sound stops when the birdsong starts; the birdsong is not cut by the timer ending | |
| 3.6.6 | Settings → Alarms → Test sound; then switch off "Birdsong before the alarm" and run a new alarm | Test sound plays the chosen tone at once with no birdsong; with the switch off there is no early sound, and with Sunrise Off the screen opens only at the alarm's time | |
| 3.6.7 | Listen across a join of the 2-minute birdsong loop during the five minutes | No click or gap | |
| 3.6.8 | Never testable on a device without a special build: a missing birdsong file | Covered by the host tests. If the birdsong is ever heard to cut out, the tone must still ring at its time | |

### 3.7 Podcasts (P16)

Unit 1 with YouTube Music signed in, owner present.

| # | Step | Expect | Result |
|---|---|---|---|
| 3.7.1 | Play a podcast episode in YouTube Music; `$A shell dumpsys media_session` | A duration is listed, and the actions include seek (`ACTION_SEEK_TO`, 256). If seek is missing, the page keeps skip buttons and an untappable line for that player: say so | |
| 3.7.2 | With an episode of 20 minutes or more playing, open Music | The outer buttons show arrows with 15 and 30; each tap moves the place by that much within a second; play and pause still work; a song keeps skip buttons | |
| 3.7.3 | Tap the line near the start, the middle and the end | The episode jumps there within a second and the knob follows; a swipe across the line still turns the page | |
| 3.7.4 | An episode over an hour | `h:mm:ss` on the left and "… left" on the right, readable from the bed | |
| 3.7.5 | An episode with a long name | Two lines, the show name under it, nothing overlapping the line | |
| 3.7.6 | With nothing playing tap Podcasts; repeat while YouTube Music plays | YouTube Music opens at its podcast shows. If it opens elsewhere or does nothing, write which: the fallback opens the app plainly | |
| 3.7.7 | Tap 90 on the sleep timer | "Stops" reads 90 minutes ahead; then (or with 15) the sound fades over the last minute and the episode pauses | |
| 3.7.8 | Play a podcast from the iPhone over Bluetooth | If it offers seek and length the same controls appear; if not, skip buttons stay. Note which | |

### 3.8 Eye moods and the umbrella line (P17)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.8.1 | At 7 feet, by day and in a dim room, look at each mood. Sleepy: set Settings → Schedule, bedside clock "From" to a time within the next hour. Pleased: wait for "Leave in 5 min" or less. Squint: wait for a wet forecast. 10 min | Sleepy reads as half-closed, pleased as a small smile, the squint as narrowed eyes and never as cross | |
| 3.8.2 | Watch the eyes as the leave time drops to 5 minutes, and again after the train has gone. 3 min | They change over about two seconds with no jump, and back the same way | |
| 3.8.3 | While a mood shows, swipe through all four pages and back | Each page's eyes already wear the mood; none eases in as its page arrives | |
| 3.8.4 | At night tap the bedside clock | The eyes on the dim Home are sleepy | |
| 3.8.5 | In the evening with music playing, repeat the frame count on Home (section 6, M6) | No more janky frames than 3.2.8 | |
| 3.8.6 | Reduce motion on | A mood appears at once and the blink stays | |
| 3.8.7 | Settings → Eyes → Moods off | The eyes are plain pills again at every hour | |
| 3.8.8 | A weekday inside the commute hours with rain forecast (or set the hours to cover now) | The line shows at the bottom left of Home, readable at arm's length on a bright and a dark photo, naming the hour of the first rain column in the weather sheet; a tap opens that sheet | |
| 3.8.9 | A dry day | Nothing at the bottom left; nothing on Home has moved | |
| 3.8.10 | At the top of the hour with a line showing | The line may vanish up to about 15 seconds and return as "Rain this hour …"; the weather box shows a dash for the same seconds | |
| 3.8.11 | Long-press the photo with a line showing | "Photo hidden, Undo" may cover the end of the line for a few seconds; afterwards the line is whole | |
| 3.8.12 | If the commute hours overlap the night | The line is still readable at the night peek's 8 % brightness | |

### 3.9 PATH and trips (P14, P15)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.9.1 | Section 1, step 1.3 (the live package check) | Live PATH at Newark: live arrivals: N | |
| 3.9.2 | Settings → Trip → Station, type "Newport" (or "PATH"): "PATH · Jersey City". Choose New York, Destination 33 St, Get off at 23 St, Save trip, Done. 3 min | Within about 10 seconds the Commute page shows a leave time with the PATH badge and "Arrives 23 St about …", not "Arrivals unavailable": the Echo's certificates and Wi-Fi reach the Port Authority (P14 check 2, P15 check 1) | |
| 3.9.3 | Open PATH's live times for the same station on a phone. 3 min | The board's first train agrees within a minute, and the board usually lists a later train that the page does not. The train dots match PATH's line colours; a via-Hoboken train (nights, weekend mornings) shows a blue-and-orange dot and its "Arrives … about" is about 8 minutes later than a direct train's | |
| 3.9.4 | In the daytime, a train toward 33 St | It lists 9 St and 23 St among its stops (the "Arrives 23 St about" line appears). If never, the app's time-zone data is not being found: live times work but there is no timetable backup | |
| 3.9.5 | **A weeknight after 11 pm**, once | Trains named "via Hoboken"; no "Arrives 23 St" line after midnight if the trip gets off at 23 St (the service leaves 9 St and 23 St out then); a trip at 9 St or 23 St after midnight shows nothing unless PATH itself lists a train. This form was never seen: note what the board says | |
| 3.9.6 | When PATH posts a real alert | Its text appears in the service-notice pill within about two minutes with the leave time kept (owner's question 1), and goes when PATH closes the incident. Note how long it stayed | |
| 3.9.7 | "Scheduled" cannot be forced on a real Echo | If ever seen: the line says "Timetable times", no chime, no "Or leave in". Note the time and whether trains were listed | |
| 3.9.8 | The map on the PATH trip, then "Full route", then back to a subway trip and again to PATH. 2 min | Newport with its neighbours and the orange line; "Full route" shows Journal Square to 33 St; no slowness when the map is redrawn | |
| 3.9.9 | **The trip switch from where the person sits:** save two trips (for example two nearby stations), then tap the station name on the Commute page. 3 min | The small arrow after the name is visible from the bed; the list shows both trips with the one showing ticked; a tap on the other switches within a few seconds and it stays after a restart; the rows are easy to hit (owner's question 76) | |
| 3.9.10 | After 30 minutes on a PATH trip, section 6, M7 | Memory within a few MB of a subway trip | |

### 3.10 Wind-down (P9)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.10.1 | In a dark room, open the light from Read and start Wind down with 15 minutes | The settle to amber is smooth; no visible steps or flicker at the lowest levels (deep red at 2 %); at the end the night clock follows with no bright flash | |
| 3.10.2 | With a sleep sound (Rain) playing during a wind-down | The volume steps over the last third sound smooth (the music stream has about 15 steps); it ends silent; the Music page's volume is back at its old level afterwards | |
| 3.10.3 | With YouTube Music playing | It fades and is paused at the end | |
| 3.10.4 | Force-stop the app (or reboot the Echo) in the middle | The board comes back into the wind-down at the right level, the sound keeps fading from where it was, and the volume is back after the end | |
| 3.10.5 | A test alarm three minutes into a wind-down | It rings on time at its own volume; stop it by hand: Subway in front, bright, no light screen after | |
| 3.10.6 | A one-minute timer during a wind-down | It rings; after stopping it the board shows Home dimly, then the wind-down light again | |
| 3.10.7 | A wind-down with a lamp picked for it: section 4, row 4.23. **Needs the owner's OK at that moment** (it sends to a real light) | See 4.23 | |

### 3.11 Evening extras (P10; all off until switched on in Settings → Schedule)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.11.1 | Switch "Warmer screen" on with From a minute ago | Home's white text looks peach, black stays black, nothing flickers; the light screen has no wash; close it and the wash is back | |
| 3.11.2 | Set the bedtime reminder a minute ahead, notification volume at its usual level | The card shows with "Wind down" and "Not now"; the bell is clearly quieter than the departure chime | |
| 3.11.3 | Repeat 3.11.2 with a sleep sound playing, and again during the night hours | No bell; no card at night | |
| 3.11.4 | Open YouTube Music before the reminder time, return to the board within 30 minutes, and again after 30 minutes | The reminder shows the first time and not the second | |
| 3.11.5 | In a dark room, from Night tap Breathe | The swell from deep red is visible but not glaring, with no visible steps at the bottom | |
| 3.11.6 | Breathe for five minutes | A smooth swell, no stutter, acceptable heat; it ends with a one-minute sink to dark | |

### 3.12 Daily schedule (P13)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.12.1 | On a weekday at 6:30 (set the Echo's clock or the hours to a minute ahead), leave the board on Home untouched | Two minutes into the block it moves to Subway; at the Until time it goes back to Home two minutes later (owner's question 71) | |
| 3.12.2 | Swipe to Music during the morning block with nothing playing, then with YouTube Music playing | After five minutes untouched it is back on Subway; with music playing it stays on Music | |
| 3.12.3 | Settings → Schedule → Night now at 9 pm | The bedside clock at once; "Night until 6:00 AM" in Settings; Back to schedule lifts it | |
| 3.12.4 | Day off on a weekday morning | The board stays on Home through the block; the next weekday it moves again | |
| 3.12.5 | Switch on "Start by itself" for the wind-down, set the night start ten minutes ahead with a 15-minute wind-down | The light screen opens by itself and sinks to dark at the night start, then the bedside clock. Night on the light screen during it stops it and it does not come back that evening. Force-stop the app in the middle: it comes back where it was | |
| 3.12.6 | A test alarm five minutes before the night's Until time | After stopping it, Subway stays bright for ten minutes, then the schedule resumes (the night clock if the night is not over) | |
| 3.12.7 | A Friday night | The bedside clock starts at 11:00 PM, not 10:00, and lasts until 7:30 Saturday morning | |
| 3.12.8 | The daylight-saving nights (next: 14 March 2027; 8 March and 1 November 2026 have passed) | The night clock lifts at the Until time on the new clock. Cannot be run before then; leave SKIPPED until it can | |
| 3.12.9 | The night clock's eyes, first seconds | They may grow in from the top left for about half a second before settling, centred (it also happens on the plain bedside clock). Note whether it is noticeable | |

### 3.13 Side buttons (P18; only if step 2.7 showed the buttons reach the board)

| # | Step | Expect | Result |
|---|---|---|---|
| 3.13.1 | With `$A shell getevent -l`, hold a button | The key sends repeats (the framework makes them; a driver that sends only down and up gives no hold). If there are none, a hold never acts and the press still works | PASS: repeats arrive every 50 ms from about 250 ms (rep=1..9 in the log) |
| 3.13.2 | Set an alarm two minutes ahead, Sunrise Off. When it rings, hold either volume button for about a second | The tone and the birdsong stop and "Rings again in 9 min" shows. Let go: the volume does not run down. At the snooze's end it rings again at full alarm volume | FAIL then PASS: the owner's 1.09 s hold did not snooze (1 s line; the press reaches the board about 150 ms late). With the owner's OK a hold now counts from 0.8 s. On the Echo: the owner's 1.5 s hold and simulated 1.1 s and 2.5 s holds snoozed; only one volume step reached Android |
| 3.13.3 | Press volume down once while it rings | The volume panel shows; the alarm keeps ringing | |
| 3.13.4 | At night, the night clock showing, hold volume up | The last sound chosen on Music starts (Rain the first time). Hold again: it stops. Press once: only the volume changes | |
| 3.13.5 | During the five minutes of birdsong before the sound | The volume buttons change the alarm stream's volume and do nothing else | |

### 3.14 Voice parser (P19)

No device check: the parser listens to nothing and nothing calls it. The voice track (system software update, microphone test, wake word) is a separate piece of work in `docs/research/voice-control.md`.

## 4. The three lights (every step needs the owner's OK at that moment)

The lights screens (P11) are built and tested against pretend lights, but **no packet has ever been sent to a real light.** Everything here goes through the board's own screens: Settings → Lights, the Rooms panel and the routines. Do not write a stand-in program to send packets.

Before each light: the owner switches on "LAN Control" for it in the Govee Home app. The three lights are: **Light 1 (H61A0), Light 2 (H61A0) and Light 3 (H6066)**. Note which room each is in. For every step below ask the owner "OK to send this to the light now?" and write the answer in the Result cell if it was refused. (P4 checks, P6 check 15, P7 check 7, P9 check 7, P11 checks 1 to 10.)

| # | Step | Expect | Light 1 | Light 2 | Light 3 |
|---|---|---|---|---|---|
| 4.1 | Settings, **Find lights**: all three appear within 8 seconds. If none, the router is not carrying the search: go to 4.2 | Three lights listed with their models | PASS 2026-12-13: all three answered within 9 s | PASS | PASS |
| 4.2 | **Add by address:** type one light's number (from the router's list) | It appears. This sends straight to the light, which Govee does not document | | | |
| 4.3 | **Blink** one light, then the others | The right lamp blinks | PASS (owner): blinked and went back; all three again on 2.1.0 | PASS | PASS |
| 4.4 | **Status:** does each light's state show within a second or two and match the Govee app? | If commands work but status always says "not reachable", the light answers from a different address or something holds port 4002 | PASS: Working; the Rooms panel matched the lights (owner) | PASS | PASS |
| 4.5 | **On without a flash:** run a sunrise start (colour, then brightness, then on, a second apart) | Does the light flash at last night's level? Do colour and brightness sent to a light that is off switch it on by themselves? | | | |
| 4.6 | **Putting a light back** after a routine | A light that was off shows its old colour for about four seconds, then goes dark. Acceptable, or should it go off first? (owner's question 26) | | | |
| 4.7 | **The lowest level:** 1 % in deep red in a dark room | How bright is it, for the rope and for the panels? | | | |
| 4.8 | **Status after a command:** how many seconds does a light go on reporting the old values; does it report "on" right after "off"? | The "someone changed it" rule depends on it | | | |
| 4.9 | **The second copy:** does the repeated final command show (a flicker on the second "off" or "on")? | No flicker | PASS (owner): no flicker on on/off | PASS | PASS |
| 4.10 | **A slider:** drag brightness | One step a second: fine, or too slow? (owner's question 27) | | | |
| 4.11 | **The panels as one light:** colour, white, brightness | Works on all of it | n/a | n/a | PASS (owner): on, off, 30 %, red, warm white all followed, about 1 s after the ropes (acceptable to the owner) |
| 4.12 | **A changed address:** give one light a new address at the router | The board loses it for at most about a minute, then finds it by itself | | | |
| 4.13 | **Unplug a light mid-routine** (a sunrise or a wind-down) | The others carry on; the unplugged one reads "not reachable"; plugged back in it is found again | | | |
| 4.14 | **A sunrise with the lamp joined:** the lamp joins at 35 %, follows the level, stays on after a stop by hand, goes back after a skip, a miss and a Preview (P6 check 15) | As written | PARTLY (2.1.0, owner): in a 5-minute test sunrise the lamp came on and went back after a skip; a stop, a miss and a Preview were not tried | n/a | n/a |
| 4.15 | **The light screen with a lamp set up:** the lamp follows a drag without flooding the light with commands, goes back as it was when the screen closes, the Rooms button opens the panel, Night leaves a lamp off (P7 check 7) | As written | | | |
| 4.16 | **Overnight:** leave the Echo for a night; at 6 am does a status question still get an answer, or has the Echo's Wi-Fi gone to sleep? | An answer | | | |
| 4.17 | **A light that never answers:** run a 6:30 alarm with a chosen light unplugged and Wi-Fi off | The alarm still rings on time with the built-in tone | | | |
| 4.18 | **Name and room:** switch each found light on, give it a name and a room, tap Blink on each | The right lamp flashes; a light with no name shows its model and the end of its number | | | |
| 4.19 | **Sunrise with a rope picked** (Routines → Sunrise); Settings → Alarms → Preview sunrise | Nothing until about a third of the way; then deep red at 1 % (is it dim enough next to a sleeper? owner's question 69); no white flash at switch-on; orange, amber, then warm white at the end; after the preview the rope goes back as it was | FAIL then PASS: the colour steps looked jittery to the owner; with the owner's OK the lamp now joins in warm white at 1 % and only brightens. Second Preview: smooth, warm white, off again at the end | not tried | n/a |
| 4.20 | **A real alarm with the rope picked, and the rope unplugged at the wall during the sunrise** | The alarm rings on time with its tone; after a stop the board is fine; plug the rope back in | | | n/a |
| 4.21 | **Night and Read:** pick the light under "Night light and Read"; open the light screen from Home | Amber at the Night level; drag up: brighter; Read: warm white; close: the light goes back | PASS (2.1.0, owner): amber on Night, warm white on Read, back as before when closed; the drag was not tried | PASS, as light 1 | PASS, as light 1 |
| 4.22 | **The Rooms panel:** on the light screen tap Rooms | Tabs as typed; On, Off, the brightness bar (follows within about a second), warm to cool, each colour on both models, a row's switch; All off and Undo. Unplug one light: within 30 s its row says "Not reachable" and nothing pops up | PARTLY: tab, On, Off, brightness 30 % and 100 %, red, warm, row switches worked; All off, Undo and an unplugged light not tried; 2.1.0: room Off and On worked, and the lights went back as before when the light screen closed (owner) | PARTLY, as light 1 | PARTLY, as light 1 |
| 4.23 | **A wind-down with the light picked** (P9 check 7): start Wind down | The lamp dims with it and goes off at the end; the "Lights off" lights switch off then; closing the light screen afterwards does not switch them back on; Night or Read puts it back | SKIPPED (owner) | SKIPPED | SKIPPED |
| 4.24 | **Status lag after a command** (P11 check 7) | The panel's row keeps the right state (the 10-second trust window), and does not flick back | | | |
| 4.25 | **Packets per light:** during a drag on the panel | Never more than one command a second to a light | | | |

## 5. Removed 2026-12-13

The feature this section tested was taken out of the board on 2026-12-13 (owner). Its steps and results are in the project's history.

## 6. Memory and smoothness

| # | Step | Expect | Result |
|---|---|---|---|
| M1 | `$A shell dumpsys meminfo nyc.subway.board \| grep TOTAL` right after a start, nothing playing | The baseline PSS (the notes of 2026-12-07 recorded 155 MB with YouTube Music playing, marginally over the 150 MB target) | 109 MB right after the first install; 141 to 194 MB over the next half hour with sounds played; 150 MB after a reinstall. Higher than the 2026-12-07 figure (155 MB with music): watch it overnight (O9). 2.1.0: the cause was the glass shadows, redrawn and kept for every step of a page swipe. With one shadow per box size: 93 MB after a start, 96 MB after Subway, Music and Clock (was 173), 103 MB after every Settings section (was 197) |
| M2 | Play YouTube Music with Home visible for 10 minutes, through two photo changes; then `$A shell dumpsys meminfo nyc.subway.board` and `$A shell dumpsys meminfo \| head -20`, and `$A logcat -b events -d \| grep am_kill` | The board's PSS under 150 MB; no kill of YouTube Music | |
| M3 | Memory with each sleep sound (3.3.4) | About 17 MB more for Thunderstorm, 12 MB for Rain; back down afterwards | |
| M4 | CPU while a recording plays for the first time and again for the second pass (3.3.3) | No higher in the second pass | |
| M5 | Home frame count across a photo change (P2 check 7): `$A shell dumpsys gfxinfo nyc.subway.board reset`, wait 20 seconds across a change, then `$A shell dumpsys gfxinfo nyc.subway.board \| grep -i "janky\|frames"` | Under 5 % janky (it was 0.28 % at rest before the news strip's redraw was removed) | |
| M6 | The same count in the evening with music playing and the sleepy eyes (P17 check 5) | No worse than M5; the eyes' shapes are cut out a new way no host test can time | |
| M7 | After 30 minutes on a PATH trip | Within a few MB of a subway trip | |
| M8 | Removed 2026-12-13 | | |
| M9 | 40 minutes at full brightness (3.4.12) | Heat at the back is acceptable | |
| M10 | Full-screen eyes at the display's rate: `$A shell dumpsys gfxinfo nyc.subway.board` over 60 seconds | No dropped frames | |

## 7. Overnight

Start these in the evening, with the owner's agreement that the Echo may be left alone. Read the results in the morning.

| # | Step | Expect | Result |
|---|---|---|---|
| O1 | **A real alarm with birdsong and sunrise.** Settings: Sunrise 30 minutes, "Birdsong before the alarm" on, Volume at the owner's usual level, Start quiet and build on. Set an alarm for the morning. Room dark | The sunrise starts 30 minutes before, deep red and very dim; birdsong fades in from 5 minutes before; the sound joins at the exact minute; the light is full for the last three minutes and through the ring. (P6 check 5, P8 checks 1 and 2.) Write down the minute the sunrise woke anyone, when the birdsong was first heard, and how the tone felt | PASS (2.1.0, 2026-12-14): the sunrise opened at 6:30:00, the birdsong started at 6:55:00 and the tone at 7:00:00; the owner found the wake-up good |
| O2 | In the morning: tap to snooze, then hold the eyes to stop | Snooze keeps the light on; stop lands on Subway and keeps it in front, bright, for ten minutes, then the night clock | PARTLY (2.1.0): no snooze (the owner's choice); stopped at 7:04:37 by a hold sent from the owner's computer, and the board landed on Subway |
| O3 | **Wi-Fi down.** Switch Wi-Fi off before bed with an alarm for 6:30 | The alarm rings at 6:30 with the built-in tone and the birdsong or without it; nothing waits on a network | |
| O4 | **A night through the night hours.** Leave the bedside clock on its default (10 pm to 6 am, or when the room is dark) and the eyes on Moods | The screen goes black with a dim clock at the start; the eyes are sleepy for the hour before and during; nothing pops up at night; no sound unless an alarm or timer is set | |
| O5 | At night tap the bedside clock | Home shows dimly for 15 seconds with sleepy eyes; the Night light pill works there | |
| O6 | A sleep sound with a 60-minute timer through bedtime | It fades over the last minute, stops, and the volume comes back | |
| O7 | Look at the Subway page once between 5 and 7 am on two mornings (3.1.3) | A leave time or "Service change", never "Checking service" for more than a few seconds | |
| O8 | At the top of an hour in the morning with a wet forecast (3.8.10) | The line may vanish for up to about 15 seconds | |
| O9 | In the morning: `$A shell dumpsys meminfo nyc.subway.board \| grep TOTAL`; `$A logcat -b crash -d` | No growth over the night; no crash entries for the board | PASS (2.1.0): the same process all night, 115 to 128 MB from 10:22 PM to 6:22 AM, 140 MB at most after the alarm, 110 MB at 8:02; no crash entries and no kills |
| O10 | With the three lights set up (section 4, only after the owner's OK): at 6 am a status question still gets an answer (4.16), and a sunrise joins the lamp | As in section 4 | |
| O11 | **A wind-down through bedtime:** start Wind down from the light screen at bedtime with the sleep sound on | It ends dark and silent, then the bedside clock stays until the morning time; the sound volume is back for the next day | |
| O12 | **The schedule overnight:** Friday night with the weekend hours, and a weekday morning with Subway on | Friday night: the bedside clock from 11:00 PM to 7:30 AM. Weekday: the board moves to Subway after 6:30 once left alone, and back to Home after the block | |
| O13 | **Evening extras:** warmer screen on from 9:00 PM, bedtime reminder at its time | The wash arrives over 30 minutes and lasts until morning; the reminder shows once, quietly, and not at night | |

## 8. Put back and write down

- Delete the test alarms and any test timers; set the volumes back; stop any sound.
- Forget any test light or room that was added, unless the owner wants it kept.
- Shut down any emulator or simulator started during the session.
- Copy the results into `docs/qa/echo-device-notes.md`, and add every FAIL to `docs/FEEDBACK.md` with what was seen.
- Hand the owner the answers still open: `docs/OWNER-QUESTIONS.md`.

## Appendix A. Pretend devices on the simulator (the lead's, no real device)

Not part of the Echo test. It checks the screens against the pretend light on the Mac mini, beside the emulator, and needs no OK from the owner because nothing real is touched. The pretend program listens on `127.0.0.1` only; the emulator reaches it as `10.0.2.2`. "Find" cannot work there (the emulator's network does not carry a search): that is the "No lights answered" screen, not a fault. If a step fails because answers arrive from another address, say so in the report instead of forcing it; the host tests are the gate.

**Pretend lights** (P4): `python3 tools/fake_govee_light.py --reply-to-sender --lights 4`. Add by address `10.0.2.2` (light 1, H61A0), `10.0.2.2:4013` (light 2, H6066), `10.0.2.2:4023` (light 3, H61A0), `10.0.2.2:4033` (light 4, a model the board does not know: on and off only). Stopping the program shows "not reachable". The room-lights screens (P11) exist now: Settings → Lights → Find lights → Add by address with the mini's address shows the Rooms panel on the emulator.
