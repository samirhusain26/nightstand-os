# Simulator screenshots

Every picture here is from the Android emulator `EchoShow8_API30` (Android 11, 1280 x 800, 213 dpi), not from an Echo. The emulator has a different processor, no light sensor, no real speakers or microphones, and it runs the emulator-only build (`android/build-emulator.sh`, 64-bit ARM), not the Echo's APK. The photos behind the glass are generated pictures; no real photo is used. Train times, weather and service notices are live data from the moment of the screenshot.

## How the simulator is set up

1. Open the emulator through T3's device tools (`device_open`, device `EchoShow8_API30`, host `macmini`). Taps, swipes, app launches and screenshots go through the command it returns.
2. `NIGHTSTAND_SIGN_STORE_PASSWORD=<local signing password> android/build-emulator.sh`, then that command's `install os.nightstand.app dist/NightstandOS-emulator.apk`.
3. Once, with the emulator's own adb on the Mac mini and always `-s emulator-5554`:
   - `cmd package set-home-activity os.nightstand.app/.MainActivity`
   - `cmd notification allow_listener os.nightstand.app/os.nightstand.app.MediaWatcher`
   - `pm grant os.nightstand.app android.permission.RECORD_AUDIO`
   - The time zone is already `America/New_York`.
4. Photos: the emulator's shell cannot write to the app's inbox (`/sdcard/Android/data/os.nightstand.app/files/inbox`), so push the generated pictures to `/data/local/tmp`, then copy them into `/data/media/0/Android/data/os.nightstand.app/files/inbox` with `su 0` and give them the folder's owner. Restart the app and it imports them.

The app draws its own views, so the emulator's accessibility tree has one node per page. Use coordinates for taps: swipe `1000 400 250 400` moves one page to the right.

## Index

### before/ (untouched app, version 2.0.0, 2026-12-12, before any session A change)

| File | Shows |
|---|---|
| [before/home.png](before/home.png) | Home: clock, train, weather and music tiles, the headline strip |
| [before/commute.png](before/commute.png) | Commute: the map card and the Citi Bike shelf. 125 St downtown shows "Service change" because downtown 1 trains skip it until early 2027 |
| [before/music.png](before/music.png) | Music: nothing playing, the sleep timer, the Rain and Brown noise chips |
| [before/clock.png](before/clock.png) | Clock: alarms, the timer, Find my phone and Night light |

### wave1/ (after packages P1 to P5, commit `f5c0b37`, 2026-12-12)

The simulator's music volume was set to zero for the sound checks, so nothing was heard: these show that each recording starts, not how it sounds.

| File | Shows |
|---|---|
| [wave1/home.png](wave1/home.png) | Home without the news: the tiles sit lower, the "Night light" pill is at the bottom right, the page dots stay clear |
| [wave1/night-light-from-home.png](wave1/night-light-from-home.png) | The night light, opened by one tap on that pill |
| [wave1/commute-after-bike-tap.png](wave1/commute-after-bike-tap.png) | Commute right after a tap on the Citi Bike strip: no panel opened. A swipe that started on the strip then turned the page to Music |
| [wave1/music.png](wave1/music.png) | Music with the six sleep sounds and "Open YouTube Music" under the hint |
| [wave1/music-thunderstorm.png](wave1/music-thunderstorm.png) | Thunderstorm playing. Rain, Stream, Night forest and Ocean waves were each started the same way and the system showed each one as playing |

Not shown, because the simulator cannot reach it: "Train times only" (MTA's notices cannot be blocked by themselves). Host-drawn pictures of that state are written by the host suite as `board-train-times-only.png` and `home-train-times-only.png`.

### wave2/ (after P6, P7, P8, P12, P16, P17 and P19, commit `10f3087`, 2026-12-12)

No light is set up on the simulator, so the Rooms button and the lamps do not show; host-drawn pictures of those states are in `docs/qa/light/`, `docs/qa/lights/` and the host suite's output.

| File | Shows |
|---|---|
| [wave2/home.png](wave2/home.png) | Home: the leave tile says "Service change" (125 St downtown is skipped until early 2027), weather, music, the Night light pill. Right after a start the tile said "Arrivals unavailable" for a few seconds until the notices arrived |
| [wave2/light-night.png](wave2/light-night.png) | The light screen opened from the pill, on Night |
| [wave2/light-read.png](wave2/light-read.png) | The same screen after a tap on Read: full warm light |
| [wave2/music.png](wave2/music.png) | Music with nothing playing: Open YouTube Music, the new Podcasts button, the 90-minute sleep timer, the six sounds |
| [wave2/settings.png](wave2/settings.png) | Settings with the new section for lights in the rail (named "Lights" since 2026-12-13) |
| [wave2/settings-alarms.png](wave2/settings-alarms.png) | Settings → Alarms: "Birdsong before the alarm" under "Start quiet and build" |
| [wave2/sunrise-preview-half.png](wave2/sunrise-preview-half.png) | Settings → Alarms → Preview sunrise, half-way: deep orange, light clock and eyes |
| [wave2/sunrise-preview-end.png](wave2/sunrise-preview-end.png) | The preview's last tenth: the whole screen plain warm light, the clock and eyes turned dark |

### wave3/ (after P9, P11, P15 and P18, commit `3e35481`, 2026-12-12)

| File | Shows |
|---|---|
| [wave3/wind-down-started.png](wave3/wind-down-started.png) | The light screen a few seconds after a tap on "Wind down": "Dark at 12:09", 30 minutes on. A tap on Night ended it |
| [wave3/commute.png](wave3/commute.png) | Commute with one saved trip: no trip arrow (the switch shows from two saved trips; host pictures in `docs/qa/trips/`) |
| [wave3/settings-night.png](wave3/settings-night.png) | Settings → Night with the new Wind-down length row |

Not reached on the simulator: the night clock after a wind-down (30 minutes), PATH trips (no PATH trip saved; host pictures in `docs/qa/trips/`), the Rooms panel (no lights), the side buttons (the emulator's volume keys were not pressed: a hold cannot be sent through the device tools).

### final/ (every package in, commit `ef568f8`, 2026-12-12)

| File | Shows |
|---|---|
| [final/home.png](final/home.png) | Home |
| [final/commute.png](final/commute.png) | Commute |
| [final/music.png](final/music.png) | Music |
| [final/clock.png](final/clock.png) | Clock: alarms, timer, Find my phone, Night light |
| [final/settings-schedule.png](final/settings-schedule.png) | Settings → Schedule (was Night): Night now, Day off today, Subway on weekday mornings with its days and hours |
| [final/settings-night-now.png](final/settings-night-now.png) | After "Night now": "Back to schedule" and "Night until 7:30 AM." (a Saturday, so the later weekend morning) |
| [final/night-now-clock.png](final/night-now-clock.png) | The night clock about 15 seconds after Settings closed (the usual peek first); the sleepy eyes have faded as designed. "Back to schedule" then ended it |

Not reached on the simulator, with host pictures instead (`../host-pictures/` and the feature folders): lights set up, PATH trips, the trip switch with two trips, a real alarm ringing, the bedtime reminder, the warmer evening screen, Breathe, the side buttons, eye moods and the umbrella line, "Train times only".
