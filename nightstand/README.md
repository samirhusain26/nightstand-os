# Nightstand OS

The Android bedside home screen inside **Nightstand OS**, built for an unlocked Amazon Echo Show 8 (1st gen, Android 11). It shows your own photos behind dark glass tiles, a live NYC Subway or PATH departure board (optional — toggleable in Settings), music & podcast controls with a sleep timer and six sleep sounds, a sunrise & birdsong alarm, animated RoboEyes, Govee LAN room lights, and an ultra-dim clock at night. Arrivals, service changes, and weather come from the MTA, PATH, Citi Bike, and NWS through a Python 3.11 feed service embedded right inside the APK. Nothing needs a phone app or external server.

> For the full Echo Show 8 unlock, disassembly/BROM, LineageOS 18.1, and installation walkthrough, start at the [repository README](../README.md) or [Step 4 — Installing & Using Nightstand OS](../docs/04-nightstand-os-guide.md).

![Home on a generated test photo: clock, next alarm, leave-in time, weather and now playing on dark glass, with the Night light pill at the bottom right. Sample data.](docs/qa/echo/home.png)

## What's new in 3.0.0

- **A new name:** the app is now called **Nightstand OS** everywhere (it was Subway Board). The subway board is one page of it.
- **A one-time reinstall:** the app's Android ID changed to `os.nightstand.app`, so an Echo on 2.1.0 or earlier can't get this version from Update app. Install it once by cable or Wi-Fi, set it up again, and remove the old app (see [Update the app](#update-the-app)). Updates after 3.0.0 work from the Settings button again.
- The release file is now `NightstandOS.apk`.

## What's new in 2.1.0

- **Lower memory:** about 120 MB in use, all night long. Swiping between pages used to push it to about 200 MB, because every glass box redrew its soft shadow at each step of a swipe; each box size now has one shadow, drawn once.
- **Music is about this Echo only,** and the Settings section for room lights is called **Lights**.
- **Update app** downloads from the [Nightstand OS](https://github.com/samirhusain26/nightstand-os) releases. An Echo on an older build needs this version installed once by cable or Wi-Fi before the button finds it.
- Everything from the December feedback round: the sunrise with birdsong in its last five minutes, the light screen (Night, Read, Wind down, Breathe), six recorded sleep sounds, podcast controls, eye moods and the umbrella line, the daily schedule, saved trips and PATH, room lights, and the volume-button holds.

## Pages

Swipe left and right between the four pages; the dots at the bottom show where you are. The pages follow your finger. Subway, Music and Clock share a top bar: the time on the left, then the leave chip, the status pill, the small eyes and the gear.

The **status pill** shows the first of these that applies: a missed alarm, no Wi-Fi, a running timer, the sleep timer, the next alarm.

- **Home:** your photos, changing every 5 minutes by default, under glass tiles for the train, the weather and the music. The clock has three faces: Bold, Light and Analog. Each tile can be turned off in Settings. Tap the train tile for Subway, the weather tile for the weather sheet, the music tile for Music and the status pill for Clock. The **Night light** pill at the bottom right opens the night light in one tap. On a commute morning with rain, a storm or snow in the forecast, one line shows at the bottom left, such as "Rain around 8, take the umbrella"; tap it for the hourly forecast. On any other day nothing shows there. Long-press the bare photo to hide it; a snackbar under the tiles offers Undo. With no photos, Home shows a gradient and an Add photos pill.
- **Subway:** the departure board and the offline route map, with the two nearest Citi Bike docks. The Citi Bike strip is a readout: tapping it opens nothing. The map follows the room: cream by day, tinted navy when the room is dim. Settings → Trip → Map can force Light or Dark. Saved trips switch with one tap on the station name (a small arrow after it): a list of saved trips opens and a tap on another changes the trip by hand, never by itself. A PATH station is chosen like a subway one (type its name or "PATH"): the board shows PATH's mark, each train in its line colour (two colours for a train via Hoboken), and an alert in the usual notice pill with the leave time kept. A PATH trip can also name the stop where you get off, and the board then says when the train should reach it ("Arrives 23 St about 8:28"). When PATH's live times are missing it shows timetable times, marked as such, with no chime.
- **Music:** what's playing in YouTube Music or over Bluetooth, with controls and a sleep timer (15, 30, 45, 60 or 90 minutes, fading at the end). Something long (20 minutes or more, when the player allows seeking) gets back 15 s and forward 30 s buttons, a progress line you can tap, times in hours and a two-line title; a **Podcasts** button opens YouTube Music's podcast shows, or else just the app. Six chips start **sleep sounds**: Thunderstorm, Rain, Stream, Night forest and Ocean waves are recordings built into the app, and Fan is a low hiss generated on the Echo. They take audio focus, so other music pauses, and they end with the sleep timer. The first time, the page asks for music access (Android's notification-listener permission).
- **Clock:** alarm cards with switches and **Add alarm**, a countdown timer, **Find my phone** and **Night light**. Find my phone opens Google's Find Hub (the app if it is installed, otherwise the browser).

Over the pages:

- **Weather sheet:** tap the weather tile for now and the next 12 hours. It closes on a tap outside, a swipe down or after 30 seconds.
- **Eyes:** small eyes sit in a glass capsule. They blink, drift a little and bop to music. They wear one mood at a time, as a change of shape that eases in over two seconds: sleepy from an hour before the night hours until they end, pleased when it is time to leave, and a level squint in rain, a storm or snow. Settings → Eyes → Moods switches the moods off. Tap them for full-screen eyes; any tap closes them. The eyes colour is Midnight, Amber, Sage or Plum. The eyes no longer appear by themselves when the room is idle.
- **Night light:** the whole screen as one warm light, one tap away on Home's Night light pill and on the Clock page. Drag up for brighter and whiter, down for dimmer and redder; tap to close. **Night** opens dim (never above about a third of the way up) and switches off after 10 minutes untouched; **Read** goes to warm white and, after 45 minutes untouched, sinks to dark over 5 minutes, and a touch brings it back. Beside them are **Wind down** and, when switched on, **Breathe**. With room lights set up, a **Rooms** button sits at the top right and opens a panel: a tab per room with On and Off, brightness, warm to cool and six colours, a row per light with its switch, and All off with Undo. Lights picked in Settings follow Night and Read, and go back as they were when the light closes. An alarm takes the screen from the light.
- **Bedside:** at night the screen goes black with a dim clock. By default it starts from 10 pm to 6 am, or when the room is dark; Settings → Schedule changes the trigger, times, clock colour and brightness. A tap shows Home dimly for 15 seconds, and the Night light pill works there too. Press and hold opens the night light.
- **Wind-down:** the **Wind down** word on the light screen runs the sun curve downward from where the light is (never above amber) to dark over 30 minutes (15 to 60 in Settings → Schedule), fades a sleep sound over the last third, then pauses the player and puts the volume back, and ends on the bedside clock until the morning time, even when the bedside clock is switched off. It starts only by a tap, from the bedtime reminder or from its block in the daily schedule (off until turned on); Night or Read stops it. It survives a restart, an alarm inside it still rings on time, and stopping an alarm by hand ends it. Lights picked for the wind-down dim with it and go off at the end.
- **Evening extras** (all off until switched on in Settings → Schedule): a **bedtime reminder** at a time you set, a card drawn by the board with "Wind down" and "Not now" and one quiet bell, never during the night hours or an alarm; a **warmer screen** from a time you set until morning; and a slow **breathing light** on the light screen (4, 5 or 6 breaths a minute, five minutes, then a sink to dark).
- **Schedule:** the board moves to Subway on weekday mornings (6:30 to 9:30, days and hours in Settings → Schedule) once it has been left alone for 2 minutes, and goes back to Home after the block; later bedside-clock hours apply on Friday and Saturday nights (11 pm to 7:30 am); the wind-down block starts a wind-down by itself so it ends dark at the night start. **Night now**, **Day off today** and **Back to schedule** sit at the top of Settings → Schedule. It changes pages, never the saved trip, and never moves the board while something plays on Music, while Settings or the light screen is open, or in the ten minutes Subway is held after an alarm is stopped.
- **Side buttons:** holding either volume button for about a second (0.8 s counts) snoozes a ringing alarm; on the night clock the same hold starts the last sleep sound (Rain if none yet) or stops it. A normal press changes the volume as always, and a hold also moves it one step. The Echo passes its volume buttons to the board (checked on a real Echo, 2026-12-13).
- **Alarm:** the screen rises with a sunrise (30 minutes unless changed; Off, 5, 15 or 30 in Settings): deep red first, through orange and amber, until the whole screen is plain warm light at full brightness for the last tenth. The light stays on while the alarm rings and through snooze. For the last five minutes before the alarm recorded birdsong fades in from silence (also with Sunrise Off, when the screen stays dark at the night clock's level); then a built-in tone joins: Chime, Marimba or Birdsong. By default the tone starts near silence and builds evenly over a minute and a half. If the birdsong cannot play, the tone still rings at its time. The screen shows the current time with the alarm's time beneath. Once the sound has started, tap to snooze (9 minutes by default); the snooze screen says when it rings again and when to leave. Hold the eyes for a second to stop it: a ring traces around them, the eyes go happy and the board lands on Subway, which stays in front at full brightness for ten minutes, also in a dark room or during the night hours. During the sunrise, before the sound, a tap shows the board for 15 seconds and then the sunrise comes back (sooner if the sound starts); the same hold skips that day's alarm and the board goes back to how it was. After 10 minutes untouched (5, 10, 20 or Never in Settings) it stops and shows "Alarm missed". Settings → Alarms → Preview sunrise runs the whole sunrise in a minute, silently. Lights picked for the sunrise join a third of the way in as warm white at their lowest and only brighten, reaching full at the alarm's time; they stay on after a stop and go back if the alarm is skipped or missed.
- **Missed alarms:** an alarm that came due while the Echo was off does not ring late. The status pill shows "Alarm missed" with its time until tapped.
- **Welcome list:** on first start, a glass sheet lists five steps: join Wi-Fi, choose a station, add photos, set an alarm, and sign in to Google then get YouTube Music and Find Hub (optional). Rows open the right place. "Skip for now" closes it, and Settings → About & update shows it again.

| | |
|---|---|
| ![Subway page with Citi Bike strip](docs/qa/echo/subway.png) | ![Clock page](docs/qa/echo/clock.png) |
| ![Music page](docs/qa/echo/music.png) | ![The alarm's sunrise, half-way up](docs/qa/echo/alarm.png) |
| ![Full-screen eyes](docs/qa/echo/mascot.png) | ![Bedside clock](docs/qa/echo/bedside.png) |

The previews are host renders with generated photos and sample data.

## Settings

The gear opens one full-screen page: sections on the left, the chosen section on the right, Done at the top right. Changes apply at once. Trip keeps its own **Save trip**, because it needs a valid station, line and direction.

| Section | What is in it |
|---|---|
| Trip | Saved trips, station search (subway or PATH), direction, lines, destination, Get off at (PATH), walk time, extra boarding time, Map (Auto, Light, Dark) |
| Alarms | The alarm list and Add alarm. For every alarm: Sound with a test button, Volume, Start quiet and build, Birdsong before the alarm, Snooze, Sunrise with a one-minute Preview, Stop ringing after |
| Home screen | Clock face, 12 or 24 hour, °F or °C, switches for the Train, Weather and Music tiles, Reduce motion |
| Photos | Count, Add photos, Manage photos (hide, unhide, delete with Undo, Unhide all), Change every 1, 5, 15 or 60 minutes, Show photos |
| Eyes | Small eyes on every page, full-screen eyes when tapped, eyes colour, bop to music, moods |
| Schedule | Night now, Day off today and Back to schedule; Subway on weekday mornings with its days and hours; the bedside clock on or off, when it starts, From and Until, later Friday and Saturday nights, clock colour (Red, Amber, Dim white), brightness (Low, Lower, Lowest); the wind-down length and its block; bedtime reminder, warmer screen and breathing pace |
| Sound | Departure chime with its days, commute hours and Test chime |
| Lights | Find lights or add one by its address, a name and a room for each (typed here, with Blink to tell them apart), rooms, and which lights each routine uses (Sunrise, Night light and Read, Wind-down, Lights off) |
| Device | Wi-Fi and Bluetooth (open Android's panels), volume, brightness (Auto or Manual), Google account, **Apps**, Date & time, All Android settings |
| About & update | Version, Update app, the welcome list, licences and credits |

**Apps** is a grid of every launchable app. The board is the Home app, so there is no app drawer; this is how to reach the Play Store, YouTube Music and Find Hub. Device rows show only "Connected" or "Not connected", never the Wi-Fi name, because reading it needs the location permission. Brightness Auto follows the light sensor; Manual sets the daytime level. Dialogs, pickers and toasts inside the board are drawn by the app, not stock Android. Times are set on a clock dial.

| Preview | Section |
| --- | --- |
| [Trip](docs/qa/settings-trip.png) | Trip |
| [Home screen](docs/qa/settings-home.png) | Home screen |
| [Photos](docs/qa/settings-photos.png) | Photos |
| [Schedule](docs/qa/settings-night.png) | Schedule (the picture is the bedside-clock part) |
| [Sound](docs/qa/settings-sound.png) | Sound |
| [Device](docs/qa/settings-device.png) | Device |

## Photos

Personal photos never enter this repo, the APK or the tests.

- **Add photos** (Settings → Photos, the welcome list, or the Add photos pill) opens a page with a QR code, three lines of instructions and live thumbnails. Scan the code with your phone's camera and pick photos in the phone's browser. No app is needed on either side.
- The code holds a link on the Echo's Wi-Fi address with a random token that changes each time the page opens. The upload server runs only while that page is open, plus 60 seconds for uploads in flight, and stops after 10 idle minutes. Any other path is a 404, and it never serves a file from the Echo.
- It takes JPEG, PNG, WebP and HEIF, up to 40 MB each and 200 per visit. Each photo goes through the same import as the adb inbox: duplicates are dropped, it is cropped to 1280 × 800 around faces, and a blurred copy is made for the glass. The original is left alone. The library holds up to 500 photos.
- If no phone connects within 30 seconds, the page suggests putting the phone on the same Wi-Fi.
- You can also bulk-load a local folder of photos over adb with `tools/push_starter_photos.sh /path/to/photos`.

## Permissions

The app asks for these: internet and network state, install packages (for Update app), boot completed and wake lock (alarms), modify audio settings, and `RECORD_AUDIO`. It also holds `CHANGE_WIFI_MULTICAST_STATE`, used only for the few seconds the board searches the home Wi-Fi for lights that someone has set up or asked it to find; Android grants it at install and never asks. The music bop reads the Echo's output mix through Android's audio visualizer. The microphone is never opened; Android requires `RECORD_AUDIO` for the visualizer. There is no storage permission. Music access is Android's notification-listener setting for `MediaWatcher`, granted once over adb or on the Music page. The manifest also names YouTube Music and Find Hub so Android 11 lets the board see them.

## Set up the Echo

See [Step 4 — Installing & Using Nightstand OS](../docs/04-nightstand-os-guide.md) for the complete walkthrough (including prebuilt APK downloads and clean factory-reset steps). In short:

```sh
adb install -r dist/NightstandOS.apk
adb shell cmd package set-home-activity os.nightstand.app/.MainActivity
adb shell cmd notification allow_listener os.nightstand.app/os.nightstand.app.MediaWatcher
adb shell pm grant os.nightstand.app android.permission.RECORD_AUDIO
# Optional bulk photo upload:
# tools/push_starter_photos.sh /path/to/photos
```

### Push builds over Wi-Fi

The Echo keeps adb listening on Wi-Fi port 5555 across reboots (`persist.adb.tcp.port`, set once over USB with `adb shell setprop persist.adb.tcp.port 5555`; a factory reset clears it). Put the Echo's IP in `~/.local/share/nightstand/echo-host` (or set `ECHO_HOST`), give it a DHCP reservation on the router, then:

```sh
android/build.sh && android/push.sh   # set the build exports first (see Build and verification)
```

`push.sh` connects, runs `adb install -r` (keeping Home, grants and data) and reopens the board. Any other adb command works the same way: `adb -s <echo-ip>:5555 logcat`.

## Update the app

Open **Settings → About & update → Update app → Download latest update**. When the download is ready, tap **Install update**, then confirm **Install** on Android's screen. Installing over the existing app keeps your trip, alarms, photos and preferences.

**Coming from Subway Board (2.1.0 or earlier)?** The app's old name and ID (`nyc.subway.board`) were replaced by Nightstand OS (`os.nightstand.app`). Update app can't cross that change. Install the new app once with the steps in "Set up the Echo", set up the trip, alarms and photos again, then remove the old app with `adb uninstall nyc.subway.board`.

## Reading the board

- **Time to leave** is the train prediction minus the walk and optional boarding allowance. With predictions in 4 and 13 minutes and a ten-minute walk, the display targets the second train and says **3 min**. Waiting time rounds down. The platform ETAs round up. A zero allowance gives a visual “Leave now” during the final reachable minute. A positive allowance starts the cue at its exact threshold.
- **Sound** is opt-in under **Settings → Sound → Departure chime**. During the chosen New York commute hours the board pings once at **2 minutes** and once at **30 seconds** before it is time to leave home. Both reminders use the exact countdown after walking and boarding time. By default they follow one train per window. The repeat setting also allows reminders for subsequent recommended trains. A train must remain the recommendation across the reminder threshold. The board must be visible with fresh data and the same identifiable train. Starting the board mid-countdown skips earlier reminders. Tap **Test chime** to check the volume. Silent or vibrate mode suppresses both reminders.
- **Map** starts with the selected station and the scheduled stops on either side. Tap **Full route** to see the line across NYC and **Nearby stops** to return. The basemap includes streets, waterways, parks and borough outlines and works offline. The board uses the target train’s reported route, onward stop and destination to choose among scheduled patterns where available. Without a match it uses a representative scheduled pattern. The train cards below show live arrival estimates. PATH's stations and lines come from the Port Authority's timetable file (see `tools/MAP_SOURCES.md`).
- **Departure details (1.4.0)** open when you tap the countdown. The explanation includes the target ETA, walk and boarding allowance. A partial-service label names lines with missing times or unconfirmed notices. The service-notice bar has its own action.
- **Weather** is an hourly forecast for the selected station. It can disappear while the weather source is unavailable. The train service polls independently.
- **Service changes** can override ordinary arrival predictions. The board suppresses leave advice and sound for confirmed, active boarding exclusions at the selected platform. Tap a service notice on the board to read its text. The board downloads MTA's notice list again every minute and trusts its last good download for five minutes, however long ago MTA last edited the list. A list stamped more than 24 hours old is not trusted. While the list loads, after a start or a long visit to Settings, the board says **Checking service**, shows the train times and asks again every 3 seconds.
- **Late or missing data** gets its own state. A feed more than 60 seconds old cannot trigger advice. An empty live prediction list, an unreachable service and a retired trip selection have distinct messages. A normal connection failure retries automatically. If the service changes still cannot be checked after 30 seconds, the board says **Train times only**: it lists the next trains on the Subway page and the next one on Home, with no leave time and no chime until the check works again.

## Data and refresh

The directory joins the MTA’s station records to static GTFS scheduled pickup events. The API uses GTFS parent IDs and directional platforms. The four Manhattan stops called 125 St have different IDs; Broadway is `116` and the downtown platform is `116S`. The directory covers the five boroughs, the Staten Island Railway, shuttles and scheduled express variants. A saved route/direction can legitimately have no current predictions overnight or during a service change.

The service fetches the relevant realtime route group on demand and shares its cache across clients. It keeps train, service notice and weather requests separate. The service runs inside the Android app and listens on the Echo’s loopback interface. The display reads a filtered snapshot from that local cache approximately every 15 seconds while visible (every 3 seconds, for at most 30 seconds, while it waits for service notices) and updates its countdown between pulls. The service uses MTA timestamps, and the Echo advances the service time using its monotonic clock. The Echo checks periodically for a weekly catalog update. A failed validation retains the previous version. An operator can acknowledge a confirmed route retirement when manually refreshing with `--retire-route ROUTE`. To regenerate the source directory manually, run `python3 server/refresh_catalog.py`, then restart the service.

PATH trains come from the Port Authority's own website, which publishes no supported feed. The service reads its live file at most once every 30 seconds while a PATH board is showing, its alert list at most once every 2 minutes and, only while the live times cannot be used, its trip planner. A PATH train's time is counted from that entry's own update time, and an entry counts as live for 4 minutes after it. Timetable times are marked scheduled and never sound the departure chime. PATH has no service notices a machine can read, so a PATH board never waits on MTA's notices: an open PATH alert is shown and the leave time stays.

The API exposes `GET /v1/stations`, `GET /v1/board?station=116&route=1&direction=S` and `GET /v1/extras?station=116` (the two nearest renting Citi Bike docks, from the public GBFS feed). PATH has its own two: `GET /v1/path/stations` (13 stations and five lines, kept apart from the subway directory) and `GET /v1/path?station=26731&direction=N`, with an optional `&terminal=26724`. All times are Unix seconds. Unsupported selections return HTTP 400. When the Citi Bike feed is down, the list comes back empty and the board shows “—”.

[MTA real-time feeds](https://api.mta.info/) · [Citi Bike GBFS](https://gbfs.citibikenyc.com/gbfs/gbfs.json) · [MTA developer resources and static schedules](https://www.mta.info/developers) · [MTA feed terms](https://www.mta.info/developers/terms-and-conditions) · [Station directory](https://data.ny.gov/Transportation/MTA-Subway-Stations/39hk-dx4f) · [NWS weather API](https://www.weather.gov/documentation/services-web-api) · [PATH](https://www.panynj.gov/path/en/index.html) (live times, alerts and trip planner as its own pages read them; undocumented)

## Run the feed service on a computer

The Echo does not need this. The service in `server/` is what the app embeds, and you can run it on its own for development. On the development Mac, from this project directory:

```sh
uv run --python 3.11 --with-requirements server/requirements.txt python server/serve.py --refresh-catalog
```

It listens on the computer's loopback interface only. The board never reads a server address: the Echo always uses its own embedded service, and an address saved by an older build is ignored.

## Build and verification

The APK includes both geographic map scales. See [offline map sources and regeneration](tools/MAP_SOURCES.md).

The APK includes the native Android app, the station catalog, the Inter typeface and an embedded Python feed service. It targets the Echo's 32-bit ARM userland only (`armeabi-v7a`), and the minimum Android version is 11 (API 30). Version 2.1.0 is build 10. The build uses JDK 17 or 21, Android SDK platform and build tools 36, and Python 3.11. The release script requires the original local signing key and checks its public SHA-256 fingerprint before promoting the APK. Supply the keystore password through `NIGHTSTAND_SIGN_STORE_PASSWORD` from your local credential store. Set `NIGHTSTAND_SIGN_KEY_PASSWORD` when different. `NIGHTSTAND_KEYSTORE` and `NIGHTSTAND_KEY_ALIAS` can select a different location or alias for the same key. `NIGHTSTAND_APK_OUTPUT` selects a candidate output path.

The build uses JDK 17 or 21, Android SDK platform and build tools 36, and Python 3.11 (Android Studio's bundled JDK 25+ is rejected by Gradle/AGP 8.5.2). Set `JAVA_HOME`, `ANDROID_HOME` (and `ANDROID_SDK_ROOT`), and optionally `GRADLE_USER_HOME` for your machine (example macOS Homebrew paths below):

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home PATH="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home/bin:$PATH"
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools ANDROID_SDK_ROOT=/opt/homebrew/share/android-commandlinetools
export GRADLE_USER_HOME="$HOME/.gradle-local"
./android/build.sh
uv run --python 3.11 --with-requirements server/requirements.txt python -m unittest discover -s server
bash android/tests/run.sh
android/lint.sh   # calls newer than Android 11 (the host tests run at API 35 and miss them)
```

*(Contributors without the original release signing keystore can build a debug APK with `cd android && CHAQUOPY_BUILD_PYTHON="$(uv python find 3.11)" ./gradlew assembleDebug`.)*

Quick checks run the Java policy and Python service suites; the full set adds atlas generation and the native-graphics Android host tests (host prerequisites in [visual QA](docs/qa/README.md)):

```sh
uv run --no-project --python 3.11 -- bash android/tests/run.sh
uv run --python 3.11 --with-requirements server/requirements.txt python -m unittest discover -s server
# full only:
uv run --python 3.11 --with 'pyshp<3' --with Pillow python -m unittest discover -s tools
uv run --no-project --python 3.11 -- bash docs/qa/host/run.sh
```

The build also checks the packaged atlas, service, shared direction data and dependencies before promoting the APK.

Version 1.4.0 passed 78 service tests, 4 atlas tests, 36 Android host tests and three Java policy suites. Its signer matches the prior release. The [release verification and previews](docs/qa/README.md#version-140-verification) record the tested APK fingerprint, rendered cue sizes, live feed checks and remaining physical-device checks.

For future releases, increase `versionCode` and update `versionName` in `android/app/build.gradle`, then build with the original signing key. Compare the signing certificate to the previous release with `apksigner verify --print-certs`. Publish a GitHub Release in the public [Nightstand OS repository](https://github.com/samirhusain26/nightstand-os) for the tested code, attach `dist/NightstandOS.apk` with the filename **NightstandOS.apk**, and mark the release as latest. The same Settings button will pick it up.

See [visual QA](docs/qa/) for rendered host examples and the full Robolectric/policy/Python test suite documentation. The sample screenshots use controlled predictions and generated photos.

## License and credits

Nightstand OS is **GNU GPL v3.0** (see [LICENSE](LICENSE) and the root [CREDITS.md](../CREDITS.md)), because its mascot is a port of [RoboEyes](https://github.com/FluxGarage/RoboEyes) © Dennis Hoelscher, FluxGarage, GPL-3.0. It bundles the [Inter](https://rsms.me/inter/) typeface (SIL Open Font License 1.1) and [Material Symbols](https://fonts.google.com/icons) icons (Apache-2.0); their licenses ship in `android/src/main/res/raw/`. The Tabler Icons license (MIT) also ships there; the board's icons are Material Symbols. The built-in sleep and wake sounds are recordings by J. Job / U.S. National Park Service (public domain), U.S. National Park Service Mojave Sound Gallery (public domain), stephan via PDSounds / Wikimedia Commons (public domain), Extemporalist / Wikimedia Commons (CC0), and RandomMind / OpenGameArt (CC0), each cut to a seamless loop; their exact sources and terms are in [`android/src/main/res/raw/sounds_credits.txt`](android/src/main/res/raw/sounds_credits.txt), and candidate comparisons are in [docs/qa/sound-samples/](docs/qa/sound-samples/index.md). The list of Govee LAN models and capabilities comes from [govee-local-api](https://github.com/Galorhallen/govee-local-api) (Apache-2.0). PATH station numbers and positions come from the Port Authority's published timetable file.

### Prior APK verification (Moto, 1.x)

- The directory includes 496 GTFS station records and 1,953 selectable station/line/direction combinations, including the northbound 7 and 7X from Hudson Yards and the downtown 1 from Broadway at 125 St.
- On November 25, the verification harness loaded the Python bytecode and dependencies directly from the signed APK on the Mac. The embedded service fetched live trains, a platform skip notice at 125 St and the station’s NWS forecast. Once the notice arrived it suppressed the leave advice. The check also exercised the on-phone service’s private loopback interface and rejected an unsupported trip. The November 24 service checks covered all eight MTA feed groups.
- Android SDK tools verified the APK signature for API 22 and confirmed that its signing certificate matches the previous APK. The packaged directory matched the service catalog byte for byte.
- The Python service, Java decision and chime suites, and five API 35 host UI tests passed. The host UI suite exercised a fresh standalone selection, source switching, chime deduplication, error recovery, settings and native rendering. Physical Moto testing is pending.
