# Step 4 — Installing & Using Nightstand OS

**Nightstand OS** (package `os.nightstand.app`, APK `NightstandOS.apk`) replaces stock Android's launcher with a calm, low-memory (~120 MB RAM all night), touch-first bedside operating system built specifically for the Echo Show 8's `1280 × 800` landscape display.

It runs completely locally on the Echo — an embedded Python 3.11 service inside the APK fetches live transit and weather directly over HTTPS, photos upload straight from your phone over local Wi-Fi via QR code, sleep sounds and the NYC basemap are bundled offline, and Govee room lights are controlled over local Wi-Fi UDP. **No cloud account, companion phone app, or home server is required.**

![Nightstand OS Home Screen](../nightstand/docs/qa/echo/home.png)

---

## 1. Quick Install (Prebuilt APK — Recommended)

You do **not** need Android Studio or a build toolchain to install Nightstand OS.

1. Download **`NightstandOS.apk`** from the [latest GitHub Release](https://github.com/samirhusain26/nightstand-os/releases/latest).
2. Connect to your unlocked Echo Show 8 running LineageOS 18.1 (over USB or Wi-Fi `adb connect <echo-ip>:5555`).
3. Install the APK, set Nightstand OS as the default Home screen, and grant its two runtime permissions:

```bash
adb install -r NightstandOS.apk
adb shell cmd package set-home-activity os.nightstand.app/.MainActivity
adb shell cmd notification allow_listener os.nightstand.app/os.nightstand.app.MediaWatcher
adb shell pm grant os.nightstand.app android.permission.RECORD_AUDIO
```

4. Launch it immediately (or tap the Home button / reboot):
```bash
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n os.nightstand.app/.MainActivity
```

### Permissions Explained Transparently
| Permission | Why It Is Needed |
| --- | --- |
| `INTERNET` / `ACCESS_NETWORK_STATE` | Live MTA Subway, PATH, Citi Bike, NWS weather, and GitHub Release self-update checks |
| `MediaWatcher` (Notification Listener) | Reads active media playback (YouTube Music, Spotify, Bluetooth audio) to display album art and playback controls on Home and Music |
| `RECORD_AUDIO` | Used **only** to attach Android's `Visualizer` API to the Echo's speaker output mix so the RoboEyes mascot bops to music. **The Echo's microphone is never opened.** |
| `CHANGE_WIFI_MULTICAST_STATE` | Used briefly during LAN discovery when you explicitly search for Govee Wi-Fi lights in Settings |
| `REQUEST_INSTALL_PACKAGES` | Lets **Settings → About & update** install newer signed GitHub Release APKs with your confirmation |
| `RECEIVE_BOOT_COMPLETED` / `WAKE_LOCK` | Reschedules alarms cleanly across reboots and wakes the screen for sunrise alarms |
| Storage permission | **Not requested.** Photos are stored inside the app's private directory via local Wi-Fi QR upload. |

---

## 2. First-Time Setup on the Echo

On first boot, Nightstand OS displays a **Welcome checklist** walking you through five optional steps (you can re-open it anytime from **Settings → About & update**):

1. **Join Wi-Fi** (if not already configured via `echo_service`).
2. **Choose a transit station** (NYC Subway or PATH — or skip and toggle off the Train tile in **Settings → Home screen** if you live outside NYC/NJ!).
3. **Add personal photos** — tap **Add photos** to display a QR code, scan it with your phone's camera on the same Wi-Fi, and select photos directly in your phone's browser.
4. **Set an alarm** (sunrise duration, dawn birdsong, tone, snooze, and optional room lights).
5. *(Optional, if MindTheGapps was flashed)* **Sign in to Google** and install **YouTube Music** and **Google Find Hub** via **Settings → Device → Apps → Play Store** (or launch Play Store via `adb shell am start -n com.android.vending/.AssetBrowserActivity`).

> [!TIP]
> **Using Nightstand OS outside New York City:** Every tile on the Home screen can be toggled independently in **Settings → Home screen**. Turning off the Train tile turns Nightstand OS into a clean bedside photo frame, clock, music/podcast/sleep-sound player, sunrise alarm, night light, RoboEyes companion, and Govee room-light controller anywhere in the world.

---

## 3. Feature Tour

Swipe left and right across four main pages — **Home**, **Subway**, **Music**, and **Clock**. Subtle page dots sit at the bottom, and Subway, Music, and Clock share a top bar with the time, leave chip, status pill (missed alarm → offline → active timer → sleep timer → next alarm), small eyes, and Settings gear.

| | |
| --- | --- |
| ![Subway departure board with offline NYC map and Citi Bike](../nightstand/docs/qa/echo/subway.png) | ![Music page with sleep timer and six sleep sounds](../nightstand/docs/qa/echo/music.png) |
| **Subway / PATH Board & Offline Map** | **Music, Podcasts & Built-In Sleep Sounds** |
| ![Clock page with alarms, timer, Find my phone and Night light](../nightstand/docs/qa/echo/clock.png) | ![Sunrise alarm rising from deep red through warm amber](../nightstand/docs/qa/echo/alarm.png) |
| **Alarms, Timer & Bedside Shortcuts** | **Gentle Sunrise Alarm & Dawn Birdsong** |
| ![Full-screen animated RoboEyes mascot](../nightstand/docs/qa/echo/mascot.png) | ![Ultra-dim bedside night clock](../nightstand/docs/qa/echo/bedside.png) |
| **Animated RoboEyes Mascot** | **Ultra-Dim Bedside Night Clock** |

### Home Screen & Local QR Photo Frame
- **Dark glass tiles** over your personal photo library (rotating every 1, 5, 15, or 60 minutes) for the train, weather, and now-playing music, plus three clock faces (**Bold**, **Light**, **Analog**).
- **Local QR photo upload:** Tap **Add photos** to start a temporary, single-session local upload server on the Echo's LAN IP with a fresh random token (auto-stops after 10 idle minutes, rejects all other paths, and never serves files back out). Accepts JPEG, PNG, WebP, and HEIF (up to 40 MB each, 200 per visit, 500 library cap), deduplicates, performs **face-aware 1280 × 800 cropping**, and precomputes a blurred backdrop for the glass tiles.
- **Umbrella line:** On commute mornings with rain, storms, or snow in the NWS forecast, shows a concise reminder at the bottom left (tap for the 12-hour forecast).
- **Quick hide:** Long-press any bare photo to hide it (with instant Undo), or manage/unhide in **Settings → Photos**.

### NYC Subway, PATH & Citi Bike
- **Leave-in countdown:** Computes exact leave time (`platform ETA − walk time − optional boarding buffer`) with live MTA GTFS-RT feeds and active **service-change exclusion** (suppresses misleading leave advice when your platform is skipped).
- **Saved trips & PATH support:** Switch between saved trips with one tap on the station name. Supports all 496 NYC subway stations (5 boroughs + Staten Island Railway) and all 13 **PATH** stations (with optional destination arrival estimate and live/timetable fallback).
- **Offline NYC basemap:** Multi-scale geographic map bundled inside the APK (switches automatically between cream day mode and dark navy night mode) showing nearby stops or full route + the **two nearest Citi Bike docks** via live GBFS.
- **Optional departure chime:** Opt-in gentle chimes at 2 minutes and 30 seconds before it's time to leave during configured commute hours.

![PATH departure board with service notice and offline map](../nightstand/docs/qa/trips/trips-path-board.png)

### Music, Podcasts & Six Sleep Sounds
- Controls active playback from **YouTube Music**, **Bluetooth audio** (phone → Echo speakers), or other media apps with album-art backdrops and a **sleep timer** (`15`, `30`, `45`, `60`, or `90` min with smooth volume fade and automatic pause).
- **Podcast mode:** For tracks ≥ 20 minutes that allow seeking, automatically shows **−15 s / +30 s** skip buttons, a tappable seek bar, hour-formatted timestamps, and a **Podcasts** shortcut.
- **Six built-in sleep sounds:** *Thunderstorm*, *Rain*, *Stream*, *Night forest*, *Ocean waves* (seamless Ogg Vorbis loops recorded by the U.S. National Park Service & public-domain/CC0 contributors), plus synthesized *Fan* noise. All respect the sleep timer and volume fade.

### Sunrise Alarm, Dawn Birdsong & Side Buttons
- **Sunrise lamp:** Rises smoothly over `5`, `15`, or `30` minutes (or Off) from deep red → orange → amber → full warm white, staying bright while ringing and through snooze. **Settings → Alarms → Preview sunrise** plays the full curve in 1 minute silently.
- **Dawn birdsong:** Recorded birdsong fades in gently over the final 5 minutes before the alarm tone (*Chime*, *Marimba*, or *Birdsong*), which itself ramps up smoothly over 90 seconds.
- **Tactile controls:**
  - **Tap screen** (or **hold either physical Volume button for ~0.8 s**) to **snooze** (default 9 min).
  - **Hold the eyes for 1 second** to **stop** — lands on the Subway board at full brightness for 10 minutes.
  - During the pre-alarm sunrise, a tap peeks at the board for 15 seconds; holding the eyes skips that day's alarm.
  - Holding either Volume button while on the **bedside night clock** toggles your last-used sleep sound!
- **Power-cut safety:** Alarms missed while unplugged never ring hours late; instead, the status pill shows **"Alarm missed"** with the time until dismissed.

### Night Light, Wind-Down, Breathing & Govee LAN Room Lights
- One tap on the **Night light** pill turns the entire 8" screen into a warm, drag-to-dim bedside light with four modes:
  - **Night** (dim amber, auto-off after 10 min)
  - **Read** (warm white, gently fades out after 45 min)
  - **Wind down** (reverses the sun curve over 15–60 min, fades out any sleep sound, dims paired Govee lights to off, and transitions into the bedside clock)
  - **Breathe** (slow 4–6 breaths/min light guide for 5 minutes)
- **Govee LAN Room Lights:** Direct local Wi-Fi UDP discovery and control (enable *LAN Control* per light in the Govee Home app first — no cloud or Home Assistant needed!). Group lights by room, control brightness / warm-to-cool white / 6 colors from the **Rooms** overlay, and bind lights to **Sunrise**, **Night light / Read**, and **Wind-down** routines.

| | |
| --- | --- |
| ![Night light screen with Night, Read, Wind down and Breathe modes](../nightstand/docs/qa/light/echo-light-four-words.png) | ![Rooms panel controlling local Govee Wi-Fi lights](../nightstand/docs/qa/lights/lights-rooms-panel.png) |

### Animated RoboEyes Mascot & Daily Schedule
- **RoboEyes** (Java port of Dennis Hoelscher / FluxGarage's GPL-3.0 RoboEyes) sit in a compact glass capsule in the top bar: they blink, glance around, bop to audio output, and shift subtly between moods (*sleepy* around bedtime, *pleased* when it's time to leave, *squinting* in rain/snow). Tap them for full-screen eyes; toggle moods or colors (*Midnight*, *Amber*, *Sage*, *Plum*) in **Settings → Eyes**.
- **Daily Schedule (`Settings → Schedule`):** Automatically switches to the Subway board on weekday commute mornings, activates the ultra-dim bedside clock at night or in a dark room (with later Friday/Saturday hours), and offers **Night now**, **Day off today**, bedtime reminders, and a warmer evening screen tint.

---

## 4. Updating Nightstand OS Over Wi-Fi

Once Nightstand OS `3.0.0+` is installed, future updates require **no cables or computer**. (An Echo on 2.1.0 or earlier, when the app was called Subway Board, needs 3.0.0 installed once by cable or Wi-Fi: see [the app README](../nightstand/README.md#update-the-app).)

1. Tap the **gear icon** → **About & update** → **Update app** → **Download latest update**.
2. Once downloaded from [GitHub Releases](https://github.com/samirhusain26/nightstand-os/releases/latest), tap **Install update** and confirm Android's prompt.
3. All your photos, saved trips, alarms, Govee lights, and preferences are preserved.

*(Because Nightstand OS replaces the Android launcher, you can reach any other installed app — including Play Store, YouTube Music, and Android Settings — via **Settings → Device → Apps**.)*

---

## 5. Building & Testing from Source (Developers)

All app source code lives under [`nightstand/`](../nightstand/). See [`nightstand/README.md`](../nightstand/README.md) for deep technical details on the embedded Python feed API, offline map schema, and verification harness.

### Build Prerequisites
- **JDK 17 or 21** (Homebrew `openjdk@17` on macOS — JDK 25+ is rejected by Gradle/AGP 8.5.2)
- **Android SDK** with `platforms;android-36` and `build-tools;36.0.0`
- **Python 3.11** + [`uv`](https://docs.astral.sh/uv/) (for Chaquopy embedded Python packaging and test runners)
- **Maven 3.9+** (only if running the Robolectric host visual QA suite)

### Build a Custom-Signed Debug APK (For Contributors)
`android/build.sh` verifies the official release signing certificate so OTA updates match existing installs. If you are building your own modified APK, build and sign a debug or custom release APK with Gradle:

```bash
cd nightstand/android
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home   # adjust for Linux/your JDK 17 path
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools                  # adjust for your Android SDK path
export CHAQUOPY_BUILD_PYTHON="$(uv python find 3.11)"

./gradlew assembleDebug
# Output APK: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

*(Note: To run on an **x86_64 or arm64 Android Emulator** instead of a 32-bit Echo Show 8, pass `-PnightstandAbi=arm64-v8a` or use `nightstand/android/build-emulator.sh`.)*

### Run the Test & Lint Suites
From inside `nightstand/`:

```bash
# 1. Python feed service tests (MTA, PATH, NWS, Citi Bike, HTTP)
uv run --python 3.11 --with-requirements server/requirements.txt python -m unittest discover -s server

# 2. Pure Java policy & state-machine tests (alarms, sun curve, chimes, eyes, Govee models, schedule)
bash android/tests/run.sh

# 3. Offline NYC map & Govee emulator tests
uv run --python 3.11 --with 'pyshp<3' --with Pillow python -m unittest discover -s tools

# 4. Android API 30 compatibility lint (catches calls newer than Android 11)
bash android/lint.sh

# 5. Full Robolectric host UI rendering & visual QA suite (writes PNG screenshots to /tmp/nightstand-qa)
bash docs/qa/host/run.sh /tmp/nightstand-qa
```

### Wireless Development Push Script
To iterate rapidly over Wi-Fi ADB (`persist.adb.tcp.port=5555`), save your Echo's LAN IP to `~/.local/share/nightstand/echo-host` (or export `ECHO_HOST=<ip>`) and run:

```bash
cd nightstand
android/push.sh path/to/your.apk
```

---

## 6. Clean Factory Reset (Passing an Echo to Someone Else)

If you tested an Echo Show 8 with your own Google account or photos before gifting or resetting it:

1. **Remove your Google account first:** **Settings → Device → All Android settings → Passwords & accounts → Google → Remove** *(prevents Android Factory Reset Protection lockouts!)*.
2. **Factory reset in TWRP:** Reboot to TWRP (`adb reboot recovery`, or hold **Volume Up `+`** at power-on) → **Wipe → Factory Reset**. This wipes `/data` (apps, photos, settings) while leaving LineageOS and MindTheGapps intact in `/system`.
3. **Reboot**, re-enable **ADB over network** (Developer options) or run `adb shell setprop persist.adb.tcp.port 5555` over USB, verify timezone, and re-run the 4 install commands from **Section 1**.
4. Optionally pre-load a folder of starter photos over USB/Wi-Fi ADB with `nightstand/tools/push_starter_photos.sh /path/to/photos`.
