# Echo Show previews

The [Echo previews](echo/) are 1280 × 800 host renders of the production views at the Echo Show 8's 961 × 600 dp, tvdpi (`w961dp-h600dp-land-tvdpi`). Pages with photos use generated stand-in photos (a sky gradient over a block skyline), never his photos. Every Echo host test writes its PNG to the output folder. The names are:

- Home: `echo-home-*` (bright photo, dark photo, no photos, light and analog faces, two tiles, clock only, `page-dots` for Home inside the page host with the dots under the Night light pill's band, `message` and `long-message` for the Snackbar in that band, `umbrella` and `umbrella-dark` for the umbrella line in that band)
- Subway: `echo-subway`, `echo-subway-day-map`, `echo-subway-night-map`, `echo-subway-no-bikes`; the notice states `board-checking-service`, `board-train-times-only` and `home-train-times-only` (host-drawn, Echo size)
- Music: `echo-music`, `echo-music-idle`, `echo-music-no-access`, `echo-music-phone`, `echo-music-rain`, `echo-music-top-bar`
- Podcasts: `podcast-playing`, `podcast-long-title`, `podcast-nothing-playing`, `podcast-sleep-90` (copies for the owner in [podcasts/](podcasts/))
- Clock: `echo-clock`, `echo-clock-missed`, `echo-clock-offline`
- Alarm: `echo-alarm-dawn`, `echo-alarm-ringing`, `echo-alarm-snoozed`, `echo-alarm-holding`, `echo-alarm-happy`, `echo-alarm-editor`, `echo-alarm-editor-night`
- Sunrise: `echo-sunrise-first`, `echo-sunrise-midway`, `echo-sunrise-three-quarters`, `echo-sunrise-last`, `echo-sunrise-snoozed`, `echo-sunrise-preview`, `echo-timer-done`, `settings-alarms` (copies for the owner in [sunrise/](sunrise/))
- Gentle wake: `echo-wake-sunrise-off` and `settings-alarms-sound` (the dark screen before the alarm with Sunrise Off, and the alarm settings with the birdsong switch), drawn by `WakeFlowTest`; copies in [wake/](wake/)
- Eyes and night: `echo-eyes`, `echo-eyes-dawn`, `echo-eyes-night`, `echo-eyes-plum`, `echo-eyes-moods` (the small eyes' four states, real size and four times larger), `echo-bedside`
- Wind-down: `echo-wind-down-start`, `echo-wind-down-midway`, `echo-wind-down-last`, `echo-wind-down-night-clock` (copies in [wind-down/](wind-down/))
- Evening: `echo-evening-reminder`, `echo-evening-warm-home`, `echo-evening-breathe-top`, `echo-evening-breathe-bottom`, `echo-settings-evening` (copies in [evening/](evening/))
- Lights: `echo-lights-rooms-panel`, `echo-lights-rooms-other`, `echo-lights-rooms-over-light`, `echo-settings-lights`, `echo-settings-lights-empty`, `echo-settings-lights-found`, `echo-settings-light`, `echo-settings-lights-routine` (copies for the owner in [lights/](lights/))
- Schedule: `settings-schedule`, `settings-schedule-bedside`, `settings-schedule-night`, `settings-schedule-night-now`, `schedule-wind-down`, `schedule-night-clock` (copies in [schedule/](schedule/); Settings → Night is now Settings → Schedule)
- Trips and PATH: `trips-path-board`, `trips-path-full-route`, `trips-path-timetable`, `trips-path-home`, `trips-settings-path`, `trips-switch-board`, `trips-switch-sheet` (copies in [trips/](trips/))
- The final host run's pictures of states the simulator cannot reach are gathered in [host-pictures/](host-pictures/); simulator screenshots are in [simulator/](simulator/)
- Light: `echo-light-night`, `echo-light-lowest`, `echo-light-read`, `echo-light-four-words` (room for Wind down and one more), `echo-light-rooms` (with room lights set up); copies in [light/](light/)
- Settings: `settings-trip`, `settings-home`, `settings-photos`, `settings-night`, `settings-sound`, `settings-device`

`docs/qa/echo/` holds the committed copies of the home, subway, music, clock, alarm, mascot (full-screen eyes) and bedside renders that the README shows. `home.png` is `echo-home-bright-photo` and `subway.png` is `echo-subway`, both refreshed on 2026-12-12 with the six `settings-*` pictures. `alarm.png` is `echo-sunrise-midway`.

## Test suites

Java policy suites (`android/tests/run.sh`, each prints `<Name> passed`): `AlarmsTest`, `BreathingTest`, `ChimePolicyTest`, `DecisionTest`, `EveningTest`, `EyeMoodTest`, `GentleWakeTest`, `GoveeModelsTest`, `LongListenTest`, `MultiRoutePolicyTest`, `NightPolicyTest`, `PhotoMathTest`, `RoboEyesTest`, `ScenePolicyTest`, `SleepFadeTest`, `StatusPillTest`, `SunCurveTest`, `SunsetTest`, `TripTrainTest`, `UmbrellaLineTest`, `VoiceCommandTest`.

Android host suites (`docs/qa/host/run.sh`, Robolectric, native graphics):

- Look and parts: `LookTest`, `GlassTest`, `PressTest`, `SnackbarTest`, `PhotoBackdropTest`
- Screens: `EchoScreensTest`, `MusicTest`, `PodcastTest`, `SmallEyesTest`, `UmbrellaHomeTest`, `EveningExtrasTest`, `LightsTest`, `LightSettingsTest`, `RoomsPanelTest`, `PathTripTest`, `TripSwitchTest`, `HostUiTest`, `BoardMapRegressionTest`
- Alarms and the night: `AlarmStoreTest`, `AlarmEditorTest`, `AlarmFlowTest`, `SunriseTest`, `WakeFlowTest`, `WindDownTest`, `ScheduleTest`, `SideButtonsTest`
- Photos: `PhotoLibraryTest`, `QrCodeTest`, `UploadServerTest`, `AddPhotosViewTest`
- Sound and additions: `SoundsTest`, `AdditionsTest` (welcome list, weather sheet, night light over the board), `LightTest` (the light screen and its ways in)
- Home network (lights, against pretend lights on `127.0.0.1`): `HomeNetTest`, `GoveeLightsTest`
- App flow: `AppFlowTest`, `NoticesGateTest`, `PollLifecycleTest`, `IdleRedrawTest`, `UpdateInstallerTest`

Python: `server/test_*.py` (service; `test_path_trains.py` runs from the saved Port Authority replies in `docs/qa/path-samples/`; `test_path_fixture.py` keeps the host tests' copy of PATH's stations, `docs/qa/host/path-stations.json`, equal to the service's: regenerate it from `path_trains.DIRECTORY` when PATH's list changes) and `tools/test_build_nyc_map.py` (map atlas). The pretend light has its own test, which touches `127.0.0.1` only: `python3 tools/test_fake_govee_light.py`.

Lint for calls newer than Android 11, which the host tests (API 35) miss: `android/lint.sh` ("Lint NewApi passed.").

None of these touch a real Echo. The checks that need the device are in [echo-device-notes.md](echo-device-notes.md); the step-by-step test of the 2026-12 feedback round on one Echo is [device-test-plan.md](device-test-plan.md).

Robolectric 4.16.1 can't run on JDK 27 (`Unsupported class file major version 71`). On the owner's Mac, run the host tests with the same Homebrew JDK 17 as the build (the exports under Reproduce). The harness passes `--add-opens java.base/java.io=ALL-UNNAMED` so `BitmapFactory.decodeFile` works on JDK 17 and newer.

# Landscape board previews

The [nearby stops](board-rain.png) and [full route](board-full-route.png) views use the same sample arrivals for the downtown 1 at 125 St.

These 1280 × 720 PNGs were rendered on the Mac from the production Android views using Robolectric 4.16.1 native graphics and Android API 35. The viewport represents a 640 × 360 dp landscape screen at 320 dpi. All train times, service notices and weather in the images are test fixtures.

| Preview | State |
| --- | --- |
| [Walking decision](board-rain.png) | A ten-minute walk to the platform. After skipping the four-minute train, the rider can leave in three minutes for the thirteen-minute train. The umbrella shows a rain forecast. |
| [Leave now](board-leave-now.png) | The target train reaches the ten-minute walking threshold. |
| [Express service](board-express.png) | The F express uses an orange diamond, and trains to different destinations have separate rows. |
| [Partial service](board-partial-lines.png) | At Union Square an N train can still produce a departure cue while W times are unavailable. |
| [Delayed feed](board-delayed.png) | The feed is over 60 seconds old. The board displays the last update time and clears the predictions. |
| [Service change](board-service-change.png) | A synthetic platform suspension. The board explains the change and displays the matching notice. |
| [Trip settings](settings-trip.png) | Settings over the veiled photo: sections on the left, Trip on the right with the station, direction, line bullets, steppers, Map and Save trip. |
| [Sound settings](settings-sound.png) | Departure chime on: Test chime, day chips and the commute hours. |
| [Home screen settings](settings-home.png) | Clock face, 12/24 hour, temperature, tile switches and Reduce motion, each saved at once. |
| [Night settings](settings-night.png) | Bedside clock schedule, clock colour and brightness. |
| [Device settings](settings-device.png) | Wi-Fi and Bluetooth state, volume, Auto brightness and the Android shortcuts. |
| [Photos settings](settings-photos.png) | Photo count, Add and Manage photos, change interval and Show photos. |

## Reproduce

Use a JDK 21 or later, Maven 3.9, unzip and Android SDK platform 35 or 36. Set `JAVA_HOME` and `ANDROID_HOME`. Set `MAVEN` if the executable is outside PATH. The first run retrieves the test dependencies and instrumented Android framework. `SUBWAY_QA_CACHE` can point at a dedicated cache folder; give each thread its own so they do not overwrite each other's classes. On the owner's Mac, set the exports from the workspace `AGENTS.md` and run directly from the project directory (no external drive, no `dev-storage`).

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home PATH="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home/bin:$PATH"
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools ANDROID_SDK_ROOT=/opt/homebrew/share/android-commandlinetools
export GRADLE_USER_HOME="$HOME/.gradle-local"
docs/qa/host/run.sh
```

On other machines run `docs/qa/host/run.sh`. The harness writes PNGs under the temporary directory by default. Pass an output directory as the first argument or set `SUBWAY_QA_OUTPUT` to retain them. The harness compiles the app source, exercises native view listeners and lays out the screens at the dimensions above. Its activity test serves synthetic responses on an ephemeral loopback port.

To verify a freshly built APK, use the CPython 3.11 interpreter used to build it and run `python3.11 -I -S docs/qa/host/check_package.py path/to/SubwayBoard.apk` on the development Mac. It compares the packaged station directory, shared boarding directions, seven application modules and offline atlas with the checkout, inspects the 32-bit ARM library, and exercises the shipped Python bytecode and dependencies on the host. Add `--live` to request MTA and NWS updates for 125 St. It also asks for one PATH board (Newark toward New York). It fails if the service notices are not ready after 12 seconds. Android system libraries and the JNI startup path require an Android device.

## Version 1.4.0 verification

Foundry full verification passed 78 service tests, 4 atlas tests, 36 Android host tests and all three Java policy suites. The signed build 8 APK includes both ARM runtimes and verifies for API 22 with the same certificate as the previous release. Its SHA-256 is `b67518be82a26ec0468055d7f25c72884f2269d785ed44d574709b54fb5a242f`.

At 1280 × 720, the “3” measured 236 pixels high and “Now” measured 233. On the Mac host, the production view updated and drew text in 7 ms while the map composed in the background. The Canal St Q fixture measured 538 ms for synchronous cold composition, 384 ms for a changed scale and 2 ms for the cached draw. These are single-run host measurements. The dedicated emulator exited before startup and its retry stayed offline. Handset installation, JNI startup, readability in the dock, frame times, speaker output and overnight behavior still require the Moto.

The signed APK’s embedded service also read the public MTA and NWS feeds on the Mac. It withheld arrivals during a confirmed downtown 1 disruption at 125 St. At Marcy Av it returned nine J arrivals on M16S and nine M arrivals on M16N, each with terminal and expiry evidence. A separate live feed import validated 496 stations and 1,953 station/line/direction selections against the seed.

## Version 1.2.1 verification

The eight API 35 host tests passed, including both audible-tone requests, duplicate suppression, the manual sound check, express and branch selection, and the map fade behind the countdown. The two pure Java suites and 61 Python service tests also passed. The release build and package checks verified the embedded service, both ARM runtimes, the catalog and every packaged map asset. The API 22 signing certificate matches the earlier APK. Physical Moto speaker volume and screen appearance still require a handset check.

The tested release APK has SHA-256 `7e62af9e4753b074fd486c0e3b4cd819d11404babda1cd032c5548f8d24dfb24`.

## Earlier dashboard verification

Five host tests passed on November 25. A fresh activity used the on-phone source automatically for 116/1/S. The test substitutes a fixture for the Android Python bridge, switches to a real loopback HTTP fixture, and switches back. It exercises malformed and empty responses, stale data, platform service changes, and chime deduplication, including missing or mistyped train identities. A distinct test rejects a selected route that disappears from a replacement directory.

The settings test searched the bundled directory for Columbus Circle, selected the C train uptown, edited walking and boarding times, changed commute days and the ending time, saved, and reopened the selection. Scroll checks confirmed that the full 48 dp walking and buffer controls, the sound window’s ending time and the fixed Save button can be reached. The larger-type check verifies that the Connection tab fits on one line.

The 1.3.1 host fixtures measured 192 pixels for the visible “3” and 181 pixels for “Now” at 1280 × 720. Readability depends on the panel, dock placement and room lighting. Earlier mockup measurements do not apply to the current native board.

## Earlier device coverage

The device panel reported “The emulator process for ‘SubwayBoard_Embedded_QA_20261124’ exited with code 1 before coming online.” The dedicated Android 16 emulator started on a separate port during the retry, but the panel again selected the occupied port. The PNGs are host renders. The target handset still needs an install and cold-start check, a live Wi-Fi test, and checks for readability at seven to ten feet, sound and overnight operation.
