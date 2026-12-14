# Amazon Echo Show 8 (1st Gen, `crown`) — Unlock Log, Specs & Continuation Guide

**Last updated:** 2026-12-11

**Development unit status (2026-12-02):** Running **LineageOS 18.1 (`2026.11.8`, Android 11 / SDK 30)** on `amonet-crown-v2.0.2` + TWRP `3.7.0_9-0`. Clean base configured (`persist.echo.ks_install=0`, ADB over Wi-Fi enabled on port `5555`, clock synced to `America/New_York`). Full stock Fire OS backup saved and verified. **Ready for custom Android app development.**

---

## 0. Live Android 11 Environment (Dev Target Specs)

| Property | Live Value |
| --- | --- |
| **OS / Release** | LineageOS 18.1 — `jxlarrea` `2026.11.8` (`Echo Show 8 1st Gen (KS)`) |
| **Android / API** | Android `11` (`API 30` / `RQ3A.211001.001`) |
| **CPU ABI** | `armeabi-v7a` (32-bit ARM — target `armeabi-v7a` / universal APKs) |
| **Screen Canvas** | `1280×800 px` landscape @ `213 dpi` (`~961×600 dp`) |
| **Available RAM** | `~1,472 MB` free (`1,888 MB` total + `937 MB` zram swap) |
| **Hostname** | `echo-show-8-ks-` and the serial's last three characters |
| **ADB Access** | USB on + **Wi-Fi on (port `5555`)**, keys never expire (`adb connect <show-ip>:5555`) |
| **Kiosk Satellite Auto-Install** | Disabled (`persist.echo.ks_install=0`) — Device Owner slot kept clean for our custom app |
| **Power / Screen** | Lock screen off, screen timeout never, double-tap-to-wake active; Privacy button short press = screen on/off, hold = hardware mic privacy |

### Connecting Wirelessly Over Wi-Fi (Cable-Free Desk Workflow)
1. Join your Wi-Fi network on the Echo Show screen (**Settings → Network & internet → Wi-Fi**, prefer 5 GHz) — or via USB: `adb shell "echo_service wifi connect '<ssid>' '<password>'"`.
2. Check its IP (on screen or via `adb shell echo_service wifi`), unplug USB, and connect from your Mac:
   ```bash
   adb connect <show-ip>:5555
   ```

---

## 1. Hardware & Verified Device Specs

| Property | Value (Verified on Device) |
| --- | --- |
| **Product / Model** | Amazon Echo Show 8 (1st Gen, 2019) — Model `C7H6N3` |
| **Codename** | `crown` (`CROWN` / `AEOCW` / `A1Z88NGR2BK6A2`) |
| **SoC / CPU** | MediaTek MT8163 — Quad-core ARM Cortex-A53 (`armv8-a`) |
| **Android OS ABI** | **32-bit ARM (`armeabi-v7a` / `armeabi`)** — use `arm` / `armeabi-v7a` APKs & GApps (not `arm64`) |
| **RAM** | **2 GB physical** (`1,936,476 kB` / `1,891 MB` usable — extra 1 GB unlocked by `amonet` v2; stock was capped at 1 GB) |
| **Display** | 8" IPS touchscreen, `800×1280` panel (`1280×800` landscape) |
| **Internal Storage** | 8 GB eMMC (`7,820,083,200` bytes raw; `/data` ~3.7 GB total, ~3.3 GB free) |
| **eMMC Chip** | SanDisk (`manfid: 0x000045`) `DG4008`, manufactured `11/2019` |
| **eMMC Health** | `life_time: 0x03 0x06` (SLC 20–30% used, MLC 50–60% used), `pre_eol_info: 01` (**Normal** — healthy, still avoid write-heavy logging) |
| **Audio / I/O** | Dual stereo speakers, 3.5 mm audio out, far-field 4-mic array, Bluetooth, dual-band Wi-Fi |
| **Camera** | 1 MP front camera with physical sliding privacy shutter |
| **Ports** | DC barrel power jack, **Micro-USB** (data-capable, back panel), 3.5 mm audio jack |
| **Physical Buttons** | Volume Down (`-`), Volume Up (`+`), Mic/Camera Privacy (mute) |

### Original Stock State (Captured Offline Before Unlock)
- **Fire OS:** `Fire OS 6574.1 (NS65741/8151)` (Android 7.1.2 / SDK 25, security patch `2026-03-01`) — the last vulnerable build before Amazon patched `fastbrick` in `6575.1`.
- **Stock LK bootloader:** `lk_build_desc: 44072a3-20240709_164449` (`antirback_lk_version: 0x0001`)
- **Stock Preloader:** `pl_build_desc: 79a3b50-20231019_080950` (`antirback_pl_version: 0x0001`)
- **TEE / RPMB:** `antirback_tee_version: 0x0102`, `rpmb_state: 1`
- **Stock Fastboot max-download-size:** `0x6d00000` (`114,294,784` bytes)

### USB diagnostics for the still-locked third Echo (2026-12-11)

- **Device.** The owner identified this as the third Echo Show 8, still locked when tested. The earlier unit with TWRP and recovery-specific USB disconnects was a different device.
- **USB data verified.** The M3 Air initially listed only its USB controllers. Once the third Echo was powered and connected, macOS registered `Alexa (1949:01a1)` and listed an `MTP` interface. No ADB interface was visible in that snapshot. A later snapshot listed only the controllers again.
- **Screen.** The owner reported the Echo logo with a red triangle and clarified that the device had stopped before reaching the home screen. The cause was outside the scope of the USB check.
- **Recovery status.** Boot ROM (BROM) access and fuse state remain unverified. No unlock or recovery installation was performed during this USB check.

#### Watch USB connections on macOS

Paste this into Terminal with Python 3 installed. Leave the board pads untouched, connect the Micro-USB cable, and power the Echo normally with its barrel adapter. Keep the Mac unlocked and approve the accessory if prompted. Unplug both cables before checking the `J44` ribbon or handling the exposed board. [Apple’s USB accessory guidance](https://support.apple.com/en-us/102282)

```bash
python3 -u - <<'PY'
import plistlib
import subprocess
import time

def usb_devices():
    data = subprocess.check_output([
        "/usr/sbin/ioreg", "-a", "-p", "IOUSB",
        "-r", "-c", "IOUSBHostDevice", "-l", "-w0",
    ])
    if not data.strip():
        return {}

    devices = {}
    for item in plistlib.loads(data):
        vid = item.get("idVendor")
        pid = item.get("idProduct")
        if isinstance(vid, int) and isinstance(pid, int):
            name = item.get("USB Product Name") or "USB device"
            key = (item.get("locationID"), vid, pid)
            devices[key] = f"{name} ({vid:04x}:{pid:04x})"
    return devices

print("Watching for USB devices. Press Control-C to stop.")
previous = {}
try:
    while True:
        current = usb_devices()
        now = time.strftime("%H:%M:%S")
        for key in current.keys() - previous.keys():
            print(f"{now}  Connected     {current[key]}")
        for key in previous.keys() - current.keys():
            print(f"{now}  Disconnected  {previous[key]}")
        previous = current
        time.sleep(0.5)
except KeyboardInterrupt:
    print("\nStopped.")
PY
```

Look for `Connected     Alexa (1949:01a1)`. Press **Control-C** to stop. The watcher samples the Mac’s USB list roughly twice a second, so a brief connection can fall between samples.

---

## 2. Workspace Layout & Backups

Everything is stored in the workspace folder (`echoshow/`):

| Path | Purpose |
| --- | --- |
| `amonet-crown-v2.0.2.zip` | Original untouched `amonet` v2.0.2 archive downloaded from XDA |
| `amonet-crown-v2.0.2/amonet/` | Extracted exploit & recovery tools (`twrp.img`, `fastbrick.img`, `fastbrick.sh`, `boot-recovery.sh`, etc.) |
| `amonet-crown-v2.0.2/amonet/fastbrick-macos.sh` | macOS-adapted unlock runner used to unlock this device |
| `backups/stock-crown-<serial>/` | Full verified backup of stock `system` and all critical/device-unique partitions |
| `backups/stock-crown-<serial>/SHA256SUMS.txt` | SHA-256 checksums for every backed-up image |
| `backups/stock-crown-<serial>/partitions.txt` | Exact `/proc/partitions` and `/dev/block/platform/bootdevice/by-name/` layout |
| `roms/lineageos-echo-kiosk-satellite-2026.11.8-crown.zip` | SHA-256 verified LineageOS 18.1 (`2026.11.8`) ROM flashed to the device |

### Backed-Up Partitions (`backups/stock-crown-<serial>/`)
- **`system.img.gz`** (`1.4 GB` compressed; verified bit-exact `3,253,731,328` bytes uncompressed — streamed read-only with zero eMMC writes)
- **Device-unique / calibration / keys:** `boot0.img` (4 MB), `boot1.img` (4 MB, contains IDME), `kb.img` (1 MB), `dkb.img` (1 MB), `persist.img` (16 MB), `metadata.img` (40 MB), `gpt_first1M.img` (1 MB)
- **Boot & recovery:** `boot.img` (16 MB, stock Fire OS boot), `recovery.img` (32 MB, TWRP `3.7.0_9-0`), `lk_real.img` (1 MB), `tee1_real.img` (5 MB), `tee2_real.img` (5 MB), `logo.img` (1 MB), `MISC.img` (512 KB)

To re-verify backup integrity at any time:
```bash
cd backups/stock-crown-<serial>
shasum -a 256 -c SHA256SUMS.txt
```

---

## 3. How the Unlock Was Done on macOS (For Future Reference)

1. **Host prerequisites installed on Apple Silicon Mac:**
   - Existing Android Platform-Tools (`fastboot 37.0.1`, `adb 1.0.41`) at `/Volumes/DevScratch/android/sdk/platform-tools/`
   - Homebrew `bash` (`5.3.20`, needed for `declare -A`) and `coreutils` (`9.12_1`, provides GNU `gtimeout`)
2. **Why `fastbrick.sh` needed adaptation for macOS:**
   - The bundled `bin/fastboot` is a Linux x86-64 ELF binary.
   - `bin/fastbrick.img` is `114,294,812` bytes (`0x6d0001c`) — intentionally **28 bytes larger** than LK's `max-download-size` (`0x6d00000`) to trigger the overflow.
   - Modern Google `fastboot` rejects unaligned files larger than `max-download-size` unless `-S 512M` is passed, which allows raw transfer in a single download.
3. **Execution result:**
   - Ran `amonet-crown-v2.0.2/amonet/fastbrick-macos.sh` in stock Fastboot mode.
   - Attempt 1 transferred `111616 KB` in `3.274s` (expected locked-hw error).
   - Attempt 2 triggered the exploit (exit code `124`), flashed `amonet` v2 + TWRP `3.7.0_9-0` on-device, and automatically booted into TWRP recovery (`omni_crown`).

---

## 3b. Unlocking a PATCHED Bootloader — BROM Test-Point Method (`echo-2` / `echo-3` class)

**When you need this:** The `fastbrick.sh` path in §3 exploits a bug in stock Fire OS `6574.1`'s fastboot that Amazon **patched in `6575.1`**. Units shipped with the 2026-04-15 bootloader (`lk_build_desc: fbacd25-20260415_110052`, `pl_build_desc: 8d92e82-20260415_110052`, Fire OS `6575.1+`) reject the oversized `fastbrick.img` download, so `fastbrick.sh` cannot unlock them.

The fix is to attack the **MediaTek BootROM (BROM) directly** by forcing the SoC into USB download mode with a hardware test point, which works regardless of the LK/preloader patch level. This requires opening the enclosure and exposing the motherboard.

> ⚠️ **Identity caveat:** The exploit identifies the unit only by `device_type_id` (`A1Z88NGR2BK6A2` = `crown`). It **cannot distinguish one physical `crown` from another** (`echo-2` and `echo-3` are the same board from the same batch). It will unlock whatever board is wired up. Confirm you have the intended board on the bench and keep other units away from any cable. Serial identity is only re-checkable at the fastboot step (`fastboot getvar product`/serial), so verify there.

### Two-Step Flow

1. **BROM step** (`bootrom-step-macos.sh`) — short the test point to drop into BROM, run the `amonet` exploit over USB, which downgrades rpmb, flashes the unlocked `lk`/`tee`/`kaeru`/`tee-payload`, downgrades the preloader, and reboots into **unlocked fastboot**.
2. **Fastboot step** (`fastboot-step-macos.sh`) — with the device now in unlocked fastboot (`unlock_status: true`), flash TWRP to `recovery` + `swdl` and reboot into TWRP.

### Host Prerequisites (verified on this Mac, 2026-12-11)
- `uv` (`0.11.7`) — the macOS wrapper runs the exploit via `uv run --with pyserial python3`, so `pyserial` is pulled in on demand.
- Homebrew `bash` (`5.3.20`, for `declare -A`).
- A **data-capable** Micro-USB cable (the one used for `adb` is the safe bet; charge-only cables will not enumerate).
- `fastboot` discoverable on `PATH` or at one of the paths `fastboot-step-macos.sh` probes.

### Step 1 — Run the BROM listener, then short the test point
```bash
cd amonet-crown-v2.0.2/amonet
./bootrom-step-macos.sh
```
It prints `Waiting for device` and blocks. **With both cables unplugged**, short **TP30** to ground (metal shield can / a ground pad), and *while holding the short* plug the Micro-USB into the Mac; hold ~3–4 s until the Mac enumerates the SoC as MTK BROM (`0e8d:0003`), then release. The script then runs automatically.

**`bootrom-step-macos.sh` (macOS adaptation — why it differs from the Linux `bootrom-step.sh`):**
```bash
#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/modules"
exec uv run --with pyserial python3 -u -c '
import sys, time
import common, main
# 1. Linux /proc does not exist on macOS -> skip the ModemManager check
if not sys.platform.startswith("linux"):
    main.check_modemmanager = lambda: None
# 2. Strict macOS device filter: accept only MTK BROM (0e8d:0003) or
#    PWNED preloader (0e8d:2000, manufacturer == "PWNED").
_orig_port_info = common.port_info
def _safe_stock_preloader(port):
    info = _orig_port_info(port)
    if info is None: return True
    if info.vid == 0x0e8d and info.pid == 0x0003: return False
    if info.vid == 0x0e8d and info.pid == 0x2000 and info.manufacturer == "PWNED": return False
    return True
common.stock_preloader = _safe_stock_preloader
# 3. AppleUSBCDC ZLP workaround: MTK BootROM send_data() emits no USB
#    Zero-Length Packet after transfers that are an exact multiple of 64/512
#    bytes (0x200 emmc_read, 0x100 rpmb_read). AppleUSBCDC holds those bytes
#    until a short packet arrives, so appending a 4-byte mem_read turns
#    512 -> 516 and 256 -> 260 bytes and flushes immediately.
# ... (emmc_read/rpmb_read/emmc_write/rpmb_write/emmc_switch are overridden on
#     darwin to carry the flush header; see the file for the full bodies) ...
main.main()
'
```
The three macOS-specific reasons this wrapper exists, rather than calling `bootrom-step.sh` (which just does `cd modules && python3 main.py`):
1. **No `/proc`** — `main.check_modemmanager()` reads `/proc`, so it is stubbed out.
2. **Device filtering** — only the MTK BROM / PWNED-preloader USB IDs are treated as "ours".
3. **AppleUSBCDC ZLP quirk** — reads that are an exact multiple of 64/512 bytes stall on macOS because no zero-length packet is sent; the overrides append a 4-byte dummy read so every transfer ends on a short packet and flushes.

**What `main.main()` does once BROM is caught** (`modules/main.py`, in order — all over USB, nothing is typed):
```
handshake + load brom-payload/build/payload.bin   # take over the BootROM
identify_device()                                 # must be device_type_id A1Z88NGR2BK6A2 (crown), else refuses
check GPT, check boot0
clear preloader header                            # lets us re-enter BROM without shorting on retry
check rpmb  -> if not "AMZN": warn_and_continue()  # <-- the ONLY interactive prompt (retry case)
rpmb_write(0x00 * 0x100)                           # zero rpmb to allow downgrade
flash bin/tz.img        -> tee2
flash bin/lk.bin        -> lk    (unlocked little-kernel)
flash bin/crown-kaeru.bin -> expdb
flash bin/tee-payload.bin -> tee1
flash bin/preloader.img -> boot0 (downgraded preloader)
force_fastboot() via MISC, wait 5s, reboot        # -> reboots into UNLOCKED fastboot
```
The one place it can pause is the rpmb check: if you are **re-running** the exploit on a unit whose rpmb was already zeroed, it prints `rpmb looks broken (i.e. you're retrying the exploit); if this is expected press enter, otherwise terminate with Ctrl+C`. Only press Enter if you know you are retrying.

### Step 2 — Flash TWRP from unlocked fastboot
```bash
cd amonet-crown-v2.0.2/amonet
./fastboot-step-macos.sh
```
**`fastboot-step-macos.sh`:**
```bash
#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"
# Locate a fastboot binary (PATH, then known SDK locations)
FASTBOOT=""
for cand in \
    "$(command -v fastboot 2>/dev/null || true)" \
    "/Volumes/DevScratch/android/sdk/platform-tools/fastboot" \
    "$HOME/Library/Android/sdk/platform-tools/fastboot" \
    "$HOME/Library/Android/sdk.before-devscratch-20261113/platform-tools/fastboot"
do
    if [ -n "$cand" ] && [ -x "$cand" ]; then FASTBOOT="$cand"; break; fi
done
[ -z "$FASTBOOT" ] && { echo "Error: fastboot binary not found." >&2; exit 1; }

echo "Using fastboot: $FASTBOOT"
"$FASTBOOT" getvar product
"$FASTBOOT" getvar unlock_status
# Abort unless the device reports it is unlocked
UNLOCK_STATUS=$("$FASTBOOT" getvar unlock_status 2>&1 | grep -i "unlock_status:" | awk '{print tolower($2)}' | tr -d '\r' | head -n1)
if [ "$UNLOCK_STATUS" != "true" ]; then
    echo "Error: unlock_status is '$UNLOCK_STATUS' (expected 'true'). Aborting." >&2
    exit 1
fi
"$FASTBOOT" flash recovery bin/twrp.img
"$FASTBOOT" flash swdl bin/twrp.img
"$FASTBOOT" reboot recovery
```
This hard-aborts unless `unlock_status: true`, flashes TWRP `3.7.0_9-0` to both `recovery` and `swdl`, and reboots into TWRP. From here the normal §6 flashing runbook applies (verify `adb shell getprop ro.twrp.version` → `3.7.0_9-0`, then wipe/push/install the ROM + GApps).

### Driving it headless (how this run was monitored)
Because the exploit only blocks on the one rpmb prompt, it can be run in the background while a human watches the device and controls the TP30 short, with a FIFO wired to its stdin so the Enter keypress at the rpmb prompt is sent deliberately rather than auto-confirmed:
```bash
SCR=<scratch-dir>; PIPE="$SCR/brom.in"; LOG="$SCR/brom.log"
mkfifo "$PIPE"
( exec 9>"$PIPE"; sleep 86400 ) &           # hold the write end open so stdin never hits EOF
./bootrom-step-macos.sh < "$PIPE" > "$LOG" 2>&1 &
# tail "$LOG" to follow; `printf '\n' > "$PIPE"` to answer the rpmb prompt only when intended
```

### Troubleshooting — nothing enumerates (`Waiting for device` never advances)
Observed on the `echo-2` attempt (2026-12-11): the Mac saw **no** MTK device (`system_profiler SPUSBDataType | grep 0x0e8d` → 0) and **no** new `/dev/cu.*`. The exploit was fine; the SoC simply never entered BROM. Work through, in order:
1. **Short quality** — bridge TP30 to a *known* ground firmly; a glancing touch won't divert boot. Hold it *before* and *through* the USB plug-in.
2. **Cable** — confirm the Micro-USB carries **data**, not charge-only (reuse your working `adb` cable).
3. **Timing** — some boards need the short held 3–4 s after USB is connected, then released.
4. **Power** — USB alone normally powers the SoC for BROM; if still dead, that is the next variable to test.

## 4. Button Combos & Safety Rules (Post-Unlock)

### Hardware Button Combos (`amonet` v2)
- **Enter TWRP Recovery:** Unplug power → hold **Volume Up (`+`)** → plug power back in → keep holding until TWRP appears. *(Or from a running Android ROM: `adb reboot recovery`.)*
- **Enter Hacked Fastboot:** Unplug power → hold **Volume Down (`-`)** → plug power back in.
- **Pwned USBDL / Preloader recovery:** Hold **Mute + Volume Down** while plugging in power (only for unbricking).

### Verify TWRP Over USB Before Flashing Anything
```bash
adb devices -l                      # should show: <serial> recovery ... product:omni_crown
adb shell getprop ro.twrp.version   # must print: 3.7.0_9-0
```

For an already-unlocked unit that is visible in Fastboot but disappears in TWRP, see the [recovery USB troubleshooting runbook](RECOVERY-USB.md).

### Critical Safety Rules
- **Single-slot device** (no A/B slots): if a ROM install fails, do **not** reboot — stay in TWRP and re-flash.
- **Never** wipe or overwrite `preloader`, `boot0`, `boot1`, `lk_real`, `tee1_real`, `tee2_real`, `kb`, `dkb`, or `persist`. (`amonet` v2 symlinks `lk`, `tee1`, and `tee2` to `/dev/null` in TWRP as an extra safeguard.)
- Always push ROM zips to `/sdcard/` (internal storage), **not** `/tmp/`, because TWRP's `/tmp` RAM disk (~946 MB) can be tight during install. `twrp wipe data` preserves `/sdcard/`.
- There is **no documented clean return-to-stock-Alexa procedure**; keep `backups/stock-crown-<serial>/` safe.

---

## 5. Custom OS Options to Brainstorm & Flash

### Option A — Standard LineageOS 18.1 (Android 11) by R0rt1z2 / `amazon-oss`
- **Best for:** General-purpose Android tablet / desk companion — MacroDeck, View Assist, Fully Kiosk, Spotify, YouTube, Plexamp, AirPlay receiver, calendar/clock/weather, F-Droid, etc.
- **Latest release (as of 2026-12-02):** `lineage-18.1-crown-v0.7` (`lineage-18.1-20261101-UNOFFICIAL-crown.zip`)
  - URL: https://github.com/amazon-oss/releases/releases/tag/lineage-18.1-crown-v0.7
  - SHA-256: `0b8a8071235023ff446b2e93dead15cc33a7db4e263ac9ed467128e6e9ca2934`
  - XDA thread: https://xdaforums.com/t/rom-unofficial-11-crown-lineageos-18-1-for-the-amazon-echo-show-8-2019.4766709/
- **Known quirks:**
  - 32-bit `armeabi-v7a` Android 11 (use `arm` APKs / OpenGApps / MindTheGapps if needed; keep Google bloat minimal on 2 GB RAM / 8 GB storage).
  - SELinux is Permissive.
  - Physical **Mute/Privacy** button acts as **Power**.
  - Battery permanently reports `100%`; deep sleep disabled.
  - Touch driver does not double-tap-to-wake when screen is off on base image (fixed in Option B).

### Option B — LineageOS 18.1 Kiosk Satellite Edition (`jxlarrea/lineageos-echo-kiosk-satellite`)
- **Best for:** Home Assistant dashboard + local voice satellite + intercom + Bluetooth speaker, OR a cleaner, debloated LineageOS 18.1 base with quality-of-life fixes.
- **Latest release (as of 2026-12-02):** `crown-2026.11.8` (`lineageos-echo-kiosk-satellite-2026.11.8-crown.zip`)
  - Releases: https://github.com/jxlarrea/lineageos-echo-kiosk-satellite/releases?q=crown
  - Device guide: https://github.com/jxlarrea/lineageos-echo-kiosk-satellite/blob/main/docs/echo-show-8.md
- **Extras over base LineageOS 18.1:**
  - Built on R0rt1z2's LineageOS 18.1 base, heavily debloated (~1.1 GB free RAM).
  - **Double-tap to wake** fixed.
  - Privacy button split: short press = screen on/off, 1.5s hold = mic privacy on/off.
  - Raw mic capture for local echo cancellation + optional local wake-word (`pryond`).
  - Bidirectional Bluetooth audio (phone → Echo speaker, or Echo → BT headphones/speaker).
  - No setup wizard/lockscreen; `echo_service` CLI configures Wi-Fi/timezone/brightness/ADB-over-Wi-Fi straight from `adb shell`.
  - Automatic OTA updates managed in Home Assistant.
  - *(Tip: To run this cleaner OS **without** auto-installing Kiosk Satellite, run `adb shell setprop persist.echo.ks_install 0` after boot.)*

### Option C — TECHO5 (Alpine Linux + ESPHome Voice Satellite)
- **Best for:** Zero Android overhead — pure lightweight Alpine Linux, SSH (key-only), local `microWakeWord`, native ESPHome API to Home Assistant, Bluetooth audio proxy, A/B OTA with rollback.
- **Repo:** https://github.com/HuskerMinion/techo5

### Use-Case Ideas to Pair With Either Android ROM
- **Home Assistant Control Panel:** Kiosk Satellite, HA Companion App, View Assist, or Fully Kiosk Browser.
- **Desk Macro / Status Display:** MacroDeck (Stream Deck alternative), Pomodoro/calendar/agenda, Grafana/homelab status, Spotify/Apple Music/Plexamp Now Playing.
- **Kitchen / Nightstand Smart Display:** Large ambient clock, weather, timers, recipes, digital photo frame (Immich / PhotoFrame), local radio/podcast speaker.

---

## 6. New Unit Runbook: TWRP to the Fleet Baseline

Brings an unlocked unit sitting in TWRP to the baseline in `DEVICES.md`. Verified on `echo-2` on 2026-12-11 from the M3 Air over USB (about 25 minutes, most of it the `system` backup).

### 0. Host setup
- Platform-tools: `brew install --cask android-platform-tools`. If brew crashes on `~/Library/Caches/Homebrew` (that path links to the DevScratch SSD), prefix with `HOMEBREW_CACHE=~/.cache/homebrew-local`.
- Pin the unit for every command: `export ANDROID_SERIAL=<serial>` (from `adb devices -l`). In zsh, `A="adb -s X"; $A ...` does not word-split, so use the env var.
- Check TWRP:
  ```bash
  adb devices -l                       # <serial> recovery ... product:omni_crown
  adb shell getprop ro.twrp.version    # 3.7.0_9-0
  ```

### 1. Stock backup (before any wipe)
TWRP's busybox `dd` rejects `bs=1M`: use `bs=1048576`.
```bash
D=backups/stock-crown-<serial>; mkdir -p $D
for p in kb dkb lk_real tee1_real tee2_real logo MISC boot recovery persist metadata; do
  adb exec-out "dd if=/dev/block/platform/bootdevice/by-name/$p bs=1048576 2>/dev/null" > $D/$p.img; done
adb exec-out "dd if=/dev/block/mmcblk0boot0 bs=1048576 2>/dev/null" > $D/boot0.img
adb exec-out "dd if=/dev/block/mmcblk0boot1 bs=1048576 2>/dev/null" > $D/boot1.img
adb exec-out "dd if=/dev/block/mmcblk0 bs=1048576 count=1 2>/dev/null" > $D/gpt_first1M.img
adb shell 'cat /proc/partitions; ls -l /dev/block/platform/bootdevice/by-name/' > $D/partitions.txt
adb exec-out "dd if=/dev/block/platform/bootdevice/by-name/system bs=1048576 2>/dev/null" | gzip -1 > $D/system.img.gz
```
Verify each image against the device: `adb shell sha256sum <block-device>` must equal `shasum -a 256 $D/<name>.img`, and for `system` compare against `gzip -dc $D/system.img.gz | shasum -a 256`. Expected sizes: `system` 3,253,731,328 bytes raw (about 1.4 GB gzipped), `persist` 16,778,240, `metadata` 41,418,752. Then `shasum -a 256 $PWD/*.img $PWD/system.img.gz > SHA256SUMS.txt`.

### 2. Flash ROM and GApps
Check the zips first: `shasum -a 256 roms/*.zip` against `roms/*.sha256` and the MindTheGapps hash in `DEVICES.md`.
```bash
adb shell twrp wipe cache; adb shell twrp wipe dalvik; adb shell twrp wipe data   # keeps /sdcard
adb push roms/lineageos-echo-kiosk-satellite-2026.11.8-crown.zip /sdcard/update.zip
adb push roms/MindTheGapps-11.0.0-arm-20230922_081034.zip /sdcard/gapps.zip
adb shell sha256sum /sdcard/update.zip /sdcard/gapps.zip   # must match the host
adb shell twrp install /sdcard/update.zip                   # "script succeeded: result was [1.000000]"
adb shell twrp install /sdcard/gapps.zip                    # MindTheGapps installer ... "Done!"
adb shell twrp wipe dalvik
adb shell rm /sdcard/update.zip /sdcard/gapps.zip
adb reboot
```
If either install errors, do **not** reboot: stay in TWRP and inspect. First boot takes about 2 minutes; wait for `adb shell getprop sys.boot_completed` to print `1`.

### 3. Base config (in Android, still over USB)
```bash
adb shell setprop persist.echo.ks_install 0        # do this before Wi-Fi so Kiosk Satellite never installs
adb shell setprop persist.adb.tcp.port 5555
adb shell "echo_service time sync $(date +%s) America/New_York"
adb shell echo_service time auto on
adb shell echo_service hostname echo-show-8-ks-<short-tag-suffix>   # e.g. echo-show-8-ks-095
adb shell echo_service screen timeout never
```
`adb shell echo_service` with no arguments lists Wi-Fi, Bluetooth, screen and update commands.

### 4. Subway Board
From `subwayguide/`:
```bash
adb install -r dist/SubwayBoard.apk
adb shell cmd package set-home-activity nyc.subway.board/.MainActivity
adb shell cmd notification allow_listener nyc.subway.board/nyc.subway.board.MediaWatcher
adb shell pm grant nyc.subway.board android.permission.RECORD_AUDIO
```

### 5. Verify after a reboot
`adb reboot`, then check: `persist.echo.ks_install` = `0`, `persist.adb.tcp.port` = `5555`, `persist.sys.timezone` = `America/New_York`, `pm list packages | grep -i kiosk` prints nothing, `pm list packages` has `com.android.vending` / `com.google.android.gms` / `com.google.android.gsf`, and `dumpsys activity activities | grep mResumedActivity` shows `nyc.subway.board/.MainActivity` with the Welcome list on screen.

### 6. On the device (owner)
1. Join Wi-Fi from the Welcome list, then note the IP in `~/.local/share/subwayguide/devices.tsv` (never in the repo).
2. Sign in to Google; open Play Store with `adb shell am start -n com.android.vending/.AssetBrowserActivity` (Subway Board as Home has no app drawer) and install YouTube Music and Find Hub.
3. Photos only if this unit is meant to have them: `subwayguide/tools/push_starter_photos.sh ../starter-photos`.
4. Record the unit's state in `DEVICES.md`.

---

## 7. Reference Links

- **XDA Unlock / Amonet v2 (`crown`):** https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/
- **XDA macOS `fastbrick.sh` workaround:** https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/post-90798261
- **XDA LineageOS 18.1 (`crown`) ROM thread:** https://xdaforums.com/t/rom-unofficial-11-crown-lineageos-18-1-for-the-amazon-echo-show-8-2019.4766709/
- **LineageOS 18.1 (`amazon-oss`) GitHub releases:** https://github.com/amazon-oss/releases
- **Kiosk Satellite LineageOS 18.1 (`crown`):** https://github.com/jxlarrea/lineageos-echo-kiosk-satellite
- **TECHO5 (Alpine Linux):** https://github.com/HuskerMinion/techo5
- **Derek Seaman walkthrough:** https://www.derekseaman.com/2025/11/home-assistant-hacking-your-echo-show-5-and-8.html

---

## Bedside Board project (gift build), status 2026-12-07

The Echo is becoming a bedside home screen for a friend: photos behind glass, the 1-train board, music, an alarm, mascot eyes and a night clock. It builds on the app in `subwayguide/`.

- Start here: `subwayguide/docs/superpowers/2026-12-07-handoff.md`. The spec and plan sit beside it.
- Mockups: `design-mockups/` (outside the public repo because they use the friend's photos).
- Starter photos: `starter-photos/` (50 picked; never commit them).
