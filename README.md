# Nightstand OS — Amazon Echo Show 8 (1st Gen)

Turn a locked-down **Amazon Echo Show 8 (1st Gen, 2019, `crown`, model `C7H6N3`)** into a private, ad-free, local-first bedside smart display running **LineageOS 18.1 (Android 11)** and **Nightstand OS** — complete with personal photos behind frosted glass, a gentle sunrise & birdsong alarm, warm bedside night light, six sleep sounds, animated RoboEyes, direct Wi-Fi Govee room-light control, and an offline-capable NYC Subway / PATH / Citi Bike departure board.

**Project page and illustrated guides:** [Nightstand OS on samirhusain.info](https://www.samirhusain.info/artifacts/echo-show-bedside) · [Build guide: LineageOS and Nightstand OS on an Echo Show 8](https://www.samirhusain.info/blog/echo-show-8-lineageos-nightstand-os-guide) · [Hardware unlock photo guide (TP30)](https://www.samirhusain.info/blog/echo-show-8-tp30-bootrom-unlock)

This repository contains **everything needed from start to finish**:
- Complete bootloader unlock guides & macOS/Linux tooling — covering **both** the software-only `fastbrick` path (unpatched Fire OS ≤ `6574.1`) **and** the illustrated disassembly + **MediaTek BootROM (`TP30`)** hardware unlock for patched 2026+ bootloaders (`6575.1+`)
- Stock Fire OS backup, TWRP recovery, and LineageOS 18.1 + optional GApps installation runbooks
- Full **Nightstand OS** Android app source (`nightstand/`), embedded Python 3.11 transit/weather feed service, offline NYC map generator, test suites, and prebuilt [GitHub Releases](https://github.com/samirhusain26/nightstand-os/releases/latest)

![Nightstand OS Home Screen](nightstand/docs/qa/echo/home.png)

---

## What Nightstand OS Gives You

- **Calm Glass Home Screen & Local QR Photo Frame:** Rotating personal photos under dark frosted glass tiles (clock, transit, weather, now playing). Upload photos directly from your phone's browser over local Wi-Fi by scanning an on-screen QR code — no app, no cloud, automatic face-aware `1280 × 800` cropping.
- **Gentle Sunrise Alarm & Dawn Birdsong:** Full-screen sunrise ramp (deep red → orange → amber → warm white) with 5 minutes of recorded dawn birdsong before a smoothly rising chime. Hold either physical Volume button to snooze; hold the eyes to dismiss.
- **Bedside Night Light, Wind-Down & Govee LAN Room Lights:** One-tap drag-to-dim bedside light (**Night**, **Read**, **Wind down**, **Breathe**) with direct local Wi-Fi UDP control of Govee smart lights by room — no Home Assistant or cloud required.
- **Music, Podcasts & Built-In Sleep Sounds:** Media controls for YouTube Music or Bluetooth speaker audio (phone → Echo), podcast skip controls, a fading sleep timer, and six offline sleep sounds (*Thunderstorm*, *Rain*, *Stream*, *Night forest*, *Ocean waves*, *Fan*).
- **Animated RoboEyes Mascot & Ultra-Dim Night Clock:** Subtle expressive eyes ported from FluxGarage's RoboEyes that blink, bop to music, and shift moods; automatic black-screen dim night clock in dark rooms or at bedtime.
- **NYC Subway, PATH & Citi Bike (Optional):** Embedded Python feed service fetches live MTA GTFS-RT arrivals, active service-change exclusions, PATH trains, NWS hourly weather, and nearest Citi Bike docks over an offline NYC basemap. *(Outside NYC? Toggle the Train tile off in **Settings → Home screen** to use everything else anywhere in the world!)*
- **Built-in Wi-Fi Updates:** Once installed, update Nightstand OS right from **Settings → About & update → Update app** (pulls directly from [GitHub Releases](https://github.com/samirhusain26/nightstand-os/releases/latest)).

| | | |
| --- | --- | --- |
| ![Subway and PATH board](nightstand/docs/qa/echo/subway.png) | ![Music and sleep sounds](nightstand/docs/qa/echo/music.png) | ![Clock, alarms and timer](nightstand/docs/qa/echo/clock.png) |
| ![Sunrise alarm](nightstand/docs/qa/echo/alarm.png) | ![Night light modes](nightstand/docs/qa/light/echo-light-four-words.png) | ![Govee room lights panel](nightstand/docs/qa/lights/lights-rooms-panel.png) |

---

## Hardware Compatibility

| Spec | Verified Supported Hardware |
| --- | --- |
| **Device** | **Amazon Echo Show 8 (1st Gen, 2019)** — Model **`C7H6N3`** |
| **Codename / SoC** | `crown` / MediaTek **MT8163** (32-bit `armeabi-v7a` Android 11 userland) |
| **RAM** | **2 GB physical** *(stock Fire OS caps it at 1 GB; `amonet` v2 unlocks the full ~1.89 GB usable)* |
| **Display / Storage** | 8" `1280 × 800` IPS touchscreen (`213 dpi`), 8 GB eMMC |
| **Not Supported** | Echo Show 8 (2nd Gen / 3rd Gen) and Echo Show 5 use different hardware and unlock packages. |

> [!IMPORTANT]
> **Keep a stock Echo Show 8 OFF Wi-Fi until you unlock it!** Connecting a locked device to Wi-Fi allows Amazon to silently push patched bootloaders via OTA.

---

## Complete End-to-End Guide

Follow the guides in order — whether your Echo has an older unpatched bootloader or a 2026+ patched bootloader that needs the hardware BootROM (`TP30`) unlock:

![Echo Show 8 Unlock and Installation Roadmap](docs/images/hardware/unlock-flowchart.svg)

| Step | Guide | What You'll Do |
| --- | --- | --- |
| **1** | **[Hardware Check & Software Unlock (`fastbrick`)](docs/01-unlock-overview.md)** | Verify model `C7H6N3` (`CROWN`), install `adb`/`fastboot`, check `lk_build_desc` in stock Fastboot, and run the 60-second software unlock if on Fire OS ≤ `6574.1`. |
| **2** | **[Disassembly & BootROM (`TP30`) Hardware Unlock](docs/02-disassembly-and-brom-unlock.md)** | *Required for patched Fire OS `6575.1+` (2026 LK).* Illustrated teardown with annotated photos, `TP30 ↔ GND` macro guide, non-destructive BROM probe, macOS/Linux `bootrom-step`, TWRP flash, and reassembly. |
| **3** | **[Stock Backup, LineageOS 18.1 & Optional GApps](docs/03-lineageos-and-gapps.md)** | Back up every unique stock Fire OS partition with SHA-256 verification, flash debloated LineageOS 18.1 + optional 32-bit ARM MindTheGapps, and enable cable-free Wi-Fi ADB (`5555`). |
| **4** | **[Installing & Using Nightstand OS](docs/04-nightstand-os-guide.md)** | Install `NightstandOS.apk` from Releases (or build from source), set as Home screen, grant permissions, tour every screen & setting, and run the test suites. |
| **?** | **[Troubleshooting Guide](docs/troubleshooting.md)** | BROM not enumerating, macOS `AppleUSBCDC` ZLP hang, black screen after reassembly, TWRP USB disconnecting after ~13 s (MT8163 `USB_IDDIG` grounded ID-pin workaround), photo QR & Govee tips. |

### Sneak Peek: Hardware BootROM (`TP30`) Unlock Guide
On units with patched 2026+ bootloaders, `TP30` sits exposed on the underside of the Main Logic Board (no soldering and no EMI shield removal required). See [Step 2](docs/02-disassembly-and-brom-unlock.md) for the full 7-photo teardown and exact macOS/Linux commands:

![BootROM TP30 and GND Annotated Board Guide](docs/images/hardware/06-tp30-brom-guide.png)

### Quick Install (Already Unlocked & Running LineageOS 18.1?)
Download **`NightstandOS.apk`** from the [latest release](https://github.com/samirhusain26/nightstand-os/releases/latest) and run:

```bash
adb install -r NightstandOS.apk
adb shell cmd package set-home-activity os.nightstand.app/.MainActivity
adb shell cmd notification allow_listener os.nightstand.app/os.nightstand.app.MediaWatcher
adb shell pm grant os.nightstand.app android.permission.RECORD_AUDIO
```

*(Why `RECORD_AUDIO`? Android requires it to attach a `Visualizer` to the speaker output mix for the music-reactive eyes; the microphone is never opened. See [Step 4 §1](docs/04-nightstand-os-guide.md#permissions-explained-transparently).)*

---

## Repository Structure

```text
.
├── README.md                              # Project overview and end-to-end roadmap (you are here)
├── LICENSE                                # GNU General Public License v3.0
├── CREDITS.md                             # Full upstream attributions, licenses, sound & data credits
├── docs/
│   ├── 01-unlock-overview.md              # Step 1: Compatibility check, Fastboot inspection, Path A (fastbrick)
│   ├── 02-disassembly-and-brom-unlock.md  # Step 2: Illustrated teardown, TP30 BROM unlock & TWRP flash
│   ├── 03-lineageos-and-gapps.md          # Step 3: Stock backup, LineageOS 18.1, MindTheGapps & Wi-Fi ADB
│   ├── 04-nightstand-os-guide.md          # Step 4: Installing, using, building & testing Nightstand OS
│   ├── troubleshooting.md                 # USB, BROM, TWRP ID-pin host-switch & runtime fixes
│   └── images/hardware/                   # Annotated Echo Show 8 teardown photos & SVG wiring/flow diagrams
├── amonet-crown-v2.0.2/                   # MT8163 bootloader unlock payload, TWRP 3.7.0_9-0 & macOS/Linux scripts
└── nightstand/                           # Nightstand OS Android app & embedded Python service
    ├── README.md                          # App architecture, feed API, build & test reference
    ├── android/                           # Native Android 11+ Java views, Chaquopy Gradle build, policy tests & lint
    ├── server/                            # Embedded Python 3.11 MTA / PATH / Citi Bike / NWS feed service + tests
    ├── tools/                             # Offline NYC basemap atlas builder, Govee simulator & photo push helper
    ├── docs/qa/                           # Robolectric host UI test harness, visual QA renders & sound sample notes
    └── hardware/                          # Legacy 3D-printable Moto G dock from an earlier prototype
```

---

## Credits & Acknowledgments

This project stands on the shoulders of an awesome open-source hardware-hacking and developer community. Please see **[CREDITS.md](CREDITS.md)** for the full list of licenses, URLs, and recording/data attributions — highlights include:

- **Bootloader Unlock, TWRP & Base LineageOS 18.1 (`crown`):** **[R0rt1z2](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/)** (`amazon-oss`, `amonet` v2, `crown` TWRP `3.7.0_9-0`, LineageOS 18.1, MT8163 kernel, and `TP30` test-point documentation) and **k4y0z** (original `amonet` MT8163 BootROM exploit framework).
- **Debloated Echo Show LineageOS 18.1 ROM:** **[jxlarrea / lineageos-echo-kiosk-satellite](https://github.com/jxlarrea/lineageos-echo-kiosk-satellite)** (double-tap-to-wake fix, split Privacy button, bidirectional Bluetooth audio, and `echo_service` CLI).
- **macOS BootROM USB ZLP Technique:** **[Gamer92000 / firebreak](https://github.com/Gamer92000/firebreak)** (`AppleUSBCDC` 4-byte flush workaround used in `bootrom-step-macos.sh`).
- **Animated Mascot Eyes:** **Dennis Hoelscher / [FluxGarage RoboEyes](https://github.com/FluxGarage/RoboEyes)** (GPL-3.0) — ported to Java for `RoboEyes.java`.
- **Govee LAN Device Capabilities:** **[Galorhallen / govee-local-api](https://github.com/Galorhallen/govee-local-api)** (Apache-2.0) — model capability table in `GoveeModels.java`.
- **Embedded Runtime, UI Assets & Tooling:** **[Chaquopy](https://chaquo.com/chaquopy/)** (Python 3.11 inside Android), **[Inter](https://rsms.me/inter/)** (Rasmus Andersson, OFL 1.1), **[Material Symbols](https://fonts.google.com/icons)** (Google, Apache-2.0), **Project Nayuki** (ISO/IEC 18004 QR reference), **MobilityData `gtfs-realtime-bindings`** (Apache-2.0), **MindTheGapps**, **TWRP**, **LineageOS**, and **Robolectric**.
- **Sleep & Wake Audio:** **J. Job / U.S. National Park Service** (Public Domain), **U.S. National Park Service Mojave Sound Gallery** (Public Domain), **stephan** via PDSounds / Wikimedia Commons (Public Domain), **Extemporalist** / Wikimedia Commons (CC0), and **RandomMind** / OpenGameArt (CC0).
- **Transit, Weather & Map Data:** **MTA**, **Port Authority of NY & NJ (PATH)**, **Citi Bike / Lyft (GBFS)**, **NOAA / National Weather Service**, **NYC Department of City Planning**, **NYC Parks**, and the **U.S. Census Bureau (TIGER/Line 2024)**.

---

## License

Nightstand OS is free software licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE). Third-party components, ROMs, fonts, icons, and audio files remain under their respective licenses as documented in [CREDITS.md](CREDITS.md) and [`nightstand/android/src/main/res/raw/`](nightstand/android/src/main/res/raw/).
