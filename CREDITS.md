# Credits, Acknowledgments & Third-Party Licenses

Nightstand OS builds on open-source hardware research, custom ROMs, libraries, fonts, icons, field recordings, and public transit/geographic datasets. Every developer, project, and data source that made this Echo Show 8 transformation possible is credited below.

---

## 1. Echo Show 8 Hardware Unlock & Bootloader Tools

| Project / Component | Author(s) | License / Source | How It Is Used Here |
| --- | --- | --- | --- |
| **`amonet` v2 (`amonet-crown-v2.0.2`)** & **`fastbrick`** | **k4y0z** & **R0rt1z2** | [XDA Echo Show 8 (1st Gen, `crown`) Unlock Thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/) | MT8163 BootROM & Fastboot unlock exploit, `crown` payloads (`lk.bin`, `preloader.img`, `tz.img`, `crown-kaeru.bin`, `tee-payload.bin`), 2 GB RAM unlock, and `TP30` test-point documentation. |
| **firebreak** (`AppleUSBCDC` ZLP technique) | **Gamer92000** | [github.com/Gamer92000/firebreak](https://github.com/Gamer92000/firebreak) | Inspired the 4-byte `mem_read` flush workaround in `amonet-crown-v2.0.2/amonet/bootrom-step-macos.sh` so MT8163 BootROM reads flush cleanly on macOS `AppleUSBCDC`. |
| **macOS `fastboot -S 512M` `fastbrick` workaround** | XDA Community | [XDA Post #90798261](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/post-90798261) | Enables unaligned >`max-download-size` raw transfers with modern macOS Google `fastboot` in `fastbrick-macos.sh`. |
| **Echo Show 5 & 8 Hacking Walkthrough** | **Derek Seaman** | [derekseaman.com](https://www.derekseaman.com/2025/11/home-assistant-hacking-your-echo-show-5-and-8.html) | Community reference walkthrough for unlocking and repurposing Amazon Echo Show displays. |
| **FCC Internal Teardown Filing (`2ARO5-7879`)** | FCC Equipment Authorization | [fccid.io/2ARO5-7879](https://fccid.io/2ARO5-7879/Internal-Photos/EUT-Photo-Internal-4455738) | Public board reference consulted while mapping `CROWN` internal connectors and test points. |

---

## 2. Custom Recovery, Android ROMs & Google Apps

| Project / Component | Author(s) | Link | How It Is Used Here |
| --- | --- | --- | --- |
| **LineageOS 18.1 for Echo Show 8 (`crown`) & MT8163 Kernel** | **R0rt1z2** / **`amazon-oss`** | [github.com/amazon-oss/releases](https://github.com/amazon-oss/releases) · [android_kernel_amazon_mt8163](https://github.com/amazon-oss/android_kernel_amazon_mt8163) · [XDA ROM Thread](https://xdaforums.com/t/rom-unofficial-11-crown-lineageos-18-1-for-the-amazon-echo-show-8-2019.4766709/) | Base Android 11 (API 30) device tree, kernel (`usb20_host.c` reference for ID-pin host-switch fix), and LineageOS 18.1 bring-up for `crown`. |
| **LineageOS 18.1 Kiosk Satellite Edition (`crown`)** | **jxlarrea** | [github.com/jxlarrea/lineageos-echo-kiosk-satellite](https://github.com/jxlarrea/lineageos-echo-kiosk-satellite) | Recommended OS build for Nightstand OS (heavily debloated ~1.1+ GB free RAM, fixed double-tap-to-wake, split Privacy button, bidirectional Bluetooth audio, and `echo_service` CLI). |
| **TWRP `3.7.0_9-0` (`omni_crown`)** | **Team Win Recovery Project** & **R0rt1z2** | [twrp.me](https://twrp.me/) · [XDA Thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/) | Custom recovery for stock partition backups and flashing LineageOS / GApps. |
| **MindTheGapps (Android 11 `arm`)** | **MindTheGapps Team** | [github.com/MindTheGapps/11.0.0-arm](https://github.com/MindTheGapps/11.0.0-arm/releases) · [LineageOS Wiki](https://wiki.lineageos.org/gapps/) | Optional minimal 32-bit ARM Google Apps package for Play Store, YouTube Music, and Google Find Hub. |
| **TECHO5** *(referenced alternative)* | **HuskerMinion** | [github.com/HuskerMinion/techo5](https://github.com/HuskerMinion/techo5) | Documented as an alternative Alpine Linux + ESPHome Voice Satellite OS for Echo Show hardware. |

---

## 3. Nightstand OS App — Code, Libraries, Fonts & Icons

| Component | Author(s) | License | Reference / Source |
| --- | --- | --- | --- |
| **FluxGarage RoboEyes (v1.1.1)** | **Dennis Hoelscher** (FluxGarage) | **GNU GPL v3.0** ([bundled copy](subwayguide/android/src/main/res/raw/roboeyes_license.txt)) | [github.com/FluxGarage/RoboEyes](https://github.com/FluxGarage/RoboEyes) — ported line-for-line to Java in [`RoboEyes.java`](subwayguide/android/src/main/java/nyc/subway/board/RoboEyes.java). Because RoboEyes is GPL-3.0, Nightstand OS is licensed under **GNU GPL v3.0**. |
| **govee-local-api (`light_capabilities.py`)** | **Galorhallen** & contributors | **Apache-2.0** | [github.com/Galorhallen/govee-local-api](https://github.com/Galorhallen/govee-local-api) — Govee LAN SKU capability table (dimming, color, Kelvin ranges) used in [`GoveeModels.java`](subwayguide/android/src/main/java/nyc/subway/board/GoveeModels.java). |
| **QR Code Encoder Specification** | **Project Nayuki** (ISO/IEC 18004 reference) | Reference algorithm | [nayuki.io/page/creating-a-qr-code-step-by-step](https://www.nayuki.io/page/creating-a-qr-code-step-by-step) — followed for the pure-Java local upload QR encoder in [`QrCode.java`](subwayguide/android/src/main/java/nyc/subway/board/QrCode.java). |
| **Chaquopy** (`com.chaquo.python`) | **Chaquo Ltd** | MIT (open-source plugin & runtime) | [github.com/chaquo/chaquopy](https://github.com/chaquo/chaquopy) — embeds Python 3.11 inside the 32-bit ARM Android APK to run the local transit/weather feed service with zero external server. |
| **gtfs-realtime-bindings** | **MobilityData** / **Google** | **Apache-2.0** ([bundled copy](subwayguide/android/src/main/res/raw/gtfs_realtime_bindings_license.txt)) | [github.com/MobilityData/gtfs-realtime-bindings](https://github.com/MobilityData/gtfs-realtime-bindings) — parses MTA GTFS-RT protobuf feeds. |
| **Protocol Buffers (`protobuf`), `certifi`, `tzdata`** | Google / Python Packaging / PSF | BSD-3-Clause / MPL-2.0 / Apache-2.0 | Embedded Python runtime dependencies in [`subwayguide/server/requirements.txt`](subwayguide/server/requirements.txt) and [`subwayguide/android/app/build.gradle`](subwayguide/android/app/build.gradle). |
| **Inter Typeface** | **Rasmus Andersson** / The Inter Project Authors | **SIL Open Font License 1.1** ([bundled copy](subwayguide/android/src/main/res/raw/inter_license.txt)) | [rsms.me/inter](https://rsms.me/inter/) — bundled variable typeface (`Inter.ttf`) used across every screen. |
| **Material Symbols (Rounded)** | **Google** | **Apache-2.0** ([bundled copy](subwayguide/android/src/main/res/raw/material_symbols_license.txt)) | [fonts.google.com/icons](https://fonts.google.com/icons) — vector path icons in [`Icons.java`](subwayguide/android/src/main/java/nyc/subway/board/Icons.java) and [`SleepSounds.java`](subwayguide/android/src/main/java/nyc/subway/board/SleepSounds.java). *(Note: [`tabler_license.txt`](subwayguide/android/src/main/res/raw/tabler_license.txt), MIT © Paweł Kuna, also ships in `res/raw/`.)* |
| **Robolectric** & **JUnit** | Robolectric / JUnit Contributors | MIT / EPL | Host-side native-graphics Android UI rendering and automated visual QA test suite in [`subwayguide/docs/qa/host/`](subwayguide/docs/qa/host/). |

---

## 4. Bundled Sleep & Dawn Birdsong Audio

All bundled Ogg Vorbis loops are loudness-matched (`-24 LUFS`) and seamlessly cross-faded from the recordings below (full source notes in [`subwayguide/android/src/main/res/raw/sounds_credits.txt`](subwayguide/android/src/main/res/raw/sounds_credits.txt) and [`subwayguide/docs/qa/sound-samples/index.md`](subwayguide/docs/qa/sound-samples/index.md)). The *Fan* sleep sound and alarm tones are synthesized on-device.

| Built-In Sound | Original Recording | Recordist / Source | License |
| --- | --- | --- | --- |
| **Thunderstorm** (`thunderstorm.ogg`) | *Thunderstorm Soundscape from the Black Canyon Trail* | **J. Job, U.S. National Park Service** ([NPS Rocky Mountain Sound Library](https://www.nps.gov/romo/learn/photosmultimedia/sounds-ambient-soundscapes.htm)) | Public Domain |
| **Rain** (`rain.ogg`) | *Thunderstorm after hot summer day 17 minutes 01 of 04* | **stephan** via PDSounds ([Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Thunderstorm_after_hot_summer_day_17_minutes_01_of_04.ogg)) | Public Domain |
| **Stream** (`stream.ogg`) | *Snowmelt flowing into lake at Okanagan Mountain Provincial Park* | **Extemporalist** ([Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Snowmelt_flowing_into_lake_at_Okanagan_Mountain_Provincial_Park.flac)) | CC0 (Public Domain Dedication) |
| **Night forest** (`night_forest.ogg`) | *Crickets (Mojave National Preserve)* | **U.S. National Park Service** ([NPS Sound Gallery](https://www.nps.gov/subjects/sound/sounds-crickets.htm)) | Public Domain |
| **Ocean waves** (`ocean_waves.ogg`) | *Sea and river wave sounds (VistulaShort)* | **RandomMind** ([OpenGameArt](https://opengameart.org/content/sea-and-river-wave-sounds)) | CC0 (Public Domain Dedication) |
| **Dawn birdsong** (`dawn_birdsong.ogg`) | *Dawn Soundscape from the Sun Valley Trail* | **J. Job, U.S. National Park Service** ([NPS Rocky Mountain Sound Library](https://www.nps.gov/romo/learn/photosmultimedia/sounds-ambient-soundscapes.htm)) | Public Domain |

---

## 5. Transit, Weather & Offline Map Data Sources

| Data | Provider | Source |
| --- | --- | --- |
| **NYC Subway real-time arrivals, alerts & static GTFS** | **Metropolitan Transportation Authority (MTA)** | [api.mta.info](https://api.mta.info/) · [mta.info/developers](https://www.mta.info/developers) · [MTA Feed Terms](https://www.mta.info/developers/terms-and-conditions) |
| **NYC Subway station directory** | **New York State Open Data / MTA** | [data.ny.gov (`39hk-dx4f`)](https://data.ny.gov/Transportation/MTA-Subway-Stations/39hk-dx4f) |
| **PATH stations, shapes, live times & alerts** | **Port Authority of NY & NJ (PATH)** / Trillium Transit | [panynj.gov/path](https://www.panynj.gov/path/en/index.html) · [PATH GTFS](http://data.trilliumtransit.com/gtfs/path-nj-us/path-nj-us.zip) |
| **Citi Bike dock availability** | **Citi Bike / Lyft (GBFS)** | [gbfs.citibikenyc.com/gbfs/gbfs.json](https://gbfs.citibikenyc.com/gbfs/gbfs.json) |
| **Hourly weather forecasts** | **NOAA / National Weather Service** | [weather.gov API](https://www.weather.gov/documentation/services-web-api) |
| **Offline NYC basemap (boroughs, parks, roads, water)** | **NYC Dept. of City Planning**, **NYC Parks**, & **U.S. Census Bureau (TIGER/Line 2024)** | See [`subwayguide/tools/MAP_SOURCES.md`](subwayguide/tools/MAP_SOURCES.md) for every input URL and rebuild command |
