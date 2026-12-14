# Step 3 — Stock Backup, LineageOS 18.1 & Optional GApps

With your Echo Show 8 unlocked and booted into **TWRP `3.7.0_9-0`**, this guide walks through backing up your stock Fire OS partitions, flashing **LineageOS 18.1 (Android 11)** + optional **MindTheGapps**, and setting up clean base settings (including cable-free Wi-Fi ADB).

---

## 1. Critical Safety Rules & Post-Unlock Button Combos

### Hardware Button Combos (`amonet` v2)
- **Boot TWRP Recovery:** Unplug DC power → hold **Volume Up (`+`)** → plug DC power back in → keep holding until TWRP appears. *(From a running Android ROM, you can also run `adb reboot recovery`.)*
- **Boot Hacked Fastboot:** Unplug DC power → hold **Volume Down (`−`)** → plug DC power back in.
- **Pwned USBDL / Preloader recovery:** Hold **Mute + Volume Down** while plugging in power *(unbricking only)*.

### Safety Rules (Read Before Wiping Anything!)
1. **Single-slot device** (no A/B slots): if a ROM flash fails, **do NOT reboot** — stay in TWRP, inspect the error, and re-flash.
2. **Never** wipe or overwrite `preloader`, `boot0`, `boot1`, `lk_real`, `tee1_real`, `tee2_real`, `kb`, `dkb`, or `persist`. (`amonet` v2 symlinks `lk`, `tee1`, and `tee2` to `/dev/null` inside TWRP as an extra safeguard.)
3. **Always push ROM zips to `/sdcard/`**, **not** `/tmp/` — TWRP's `/tmp` RAM disk (~946 MB) can run out of space during install. `twrp wipe data` preserves `/sdcard/`.
4. **Keep your stock backup forever:** There is no documented clean return-to-stock-Alexa procedure, and partitions like `boot1` (IDME), `kb`, `dkb`, and `persist` are unique to your specific unit.

---

## 2. Verify TWRP Over USB

Plug Micro-USB into your computer and confirm TWRP is stable:

```bash
adb devices -l                      # <serial> recovery ... product:omni_crown
adb shell getprop ro.twrp.version   # must print: 3.7.0_9-0
```

If you have more than one Android device attached, pin your Echo for the whole session:
```bash
export ANDROID_SERIAL=<your-echo-serial>
```

> [!TIP]
> If TWRP shows **"Swipe to Allow Modifications"** on screen, tap **Keep Read Only** first so your stock `/system` backup is completely untouched.
>
> If your Echo briefly appears in `adb devices` in TWRP and then disappears after ~13 seconds while the TWRP screen stays open, your USB ID pin is reading grounded — see **[Fixing the MT8163 ID-Pin Host Switch](troubleshooting.md#twrp-disappears-from-usb-after-13-seconds-mt8163-id-pin-host-switch)** before starting the backup!

---

## 3. Take a Full Verified Stock Partition Backup (Before Any Wipe!)

This streams every critical, calibration, and system partition read-only from the Echo to your computer (~1.5 GB total, ~15–20 minutes for `system.img.gz`). Note that TWRP's busybox `dd` rejects `bs=1M`, so we use `bs=1048576`:

```bash
D="backups/stock-crown-$(adb get-serialno)"
mkdir -p "$D"

# Critical, boot, and device-unique calibration/key partitions
for p in kb dkb lk_real tee1_real tee2_real logo MISC boot recovery persist metadata; do
  echo "Backing up $p..."
  adb exec-out "dd if=/dev/block/platform/bootdevice/by-name/$p bs=1048576 2>/dev/null" > "$D/$p.img"
done

# eMMC hardware boot partitions & GPT table
adb exec-out "dd if=/dev/block/mmcblk0boot0 bs=1048576 2>/dev/null" > "$D/boot0.img"
adb exec-out "dd if=/dev/block/mmcblk0boot1 bs=1048576 2>/dev/null" > "$D/boot1.img"
adb exec-out "dd if=/dev/block/mmcblk0 bs=1048576 count=1 2>/dev/null" > "$D/gpt_first1M.img"
adb shell 'cat /proc/partitions; ls -l /dev/block/platform/bootdevice/by-name/' > "$D/partitions.txt"

# Full stock Fire OS system partition (~3.25 GB raw -> ~1.4 GB gzipped)
echo "Backing up system.img.gz (takes ~15 min)..."
adb exec-out "dd if=/dev/block/platform/bootdevice/by-name/system bs=1048576 2>/dev/null" | gzip -1 > "$D/system.img.gz"
```

### Verify Backup Checksums Against the Device
Before wiping anything, verify that your computer's copies match the live partitions on the Echo:

```bash
# Example verification for system and persist (repeat for other partitions as desired)
adb shell sha256sum /dev/block/platform/bootdevice/by-name/system
gzip -dc "$D/system.img.gz" | shasum -a 256    # Linux: sha256sum

adb shell sha256sum /dev/block/platform/bootdevice/by-name/persist
shasum -a 256 "$D/persist.img"

# Record local checksums for future integrity checks
(cd "$D" && shasum -a 256 *.img system.img.gz > SHA256SUMS.txt)
```

Expected sizes on `crown`: `system` = `3,253,731,328` bytes uncompressed, `persist` = `16,778,240` bytes, `metadata` = `41,418,752` bytes. Store `$D` safely outside git (`backups/` is `.gitignore`d).

---

## 4. Download Your Custom OS & Optional Google Apps

### Recommended ROM: LineageOS 18.1 Kiosk Satellite Edition (`jxlarrea`)
Built on **R0rt1z2 / `amazon-oss`'s LineageOS 18.1 (Android 11)** base by **[jxlarrea/lineageos-echo-kiosk-satellite](https://github.com/jxlarrea/lineageos-echo-kiosk-satellite)**, this is the ideal base for Nightstand OS:

- Heavily debloated (**~1.1–1.4 GB free RAM** on the 2 GB unlocked board)
- **Double-tap-to-wake** fixed (stock LineageOS 18.1 base lacks it)
- **Smart Privacy button split:** short press = screen on/off, 1.5 s hold = hardware mic privacy
- **Bidirectional Bluetooth audio** (use your Echo Show 8 as a Bluetooth speaker from your phone, or output to Bluetooth headphones)
- No setup wizard or lockscreen; includes the handy `echo_service` CLI for configuring Wi-Fi, timezone, screen timeout, and hostname from `adb shell`
- Setting `persist.echo.ks_install=0` before joining Wi-Fi disables the Kiosk Satellite auto-installer so the OS stays completely clean for Nightstand OS!

**Download:** Grab the latest `crown` zip (tested with **`lineageos-echo-kiosk-satellite-2026.11.8-crown.zip`**) and its `.sha256` from:
- https://github.com/jxlarrea/lineageos-echo-kiosk-satellite/releases?q=crown

<details>
<summary>Alternative OS Options (Standard LineageOS 18.1 &amp; Alpine Linux)</summary>

- **Standard LineageOS 18.1 (`amazon-oss` / R0rt1z2):** Full LineageOS 18.1 for general Android tablet use ([GitHub Releases](https://github.com/amazon-oss/releases) · [XDA ROM Thread](https://xdaforums.com/t/rom-unofficial-11-crown-lineageos-18-1-for-the-amazon-echo-show-8-2019.4766709/)). Note: does not include the double-tap-to-wake fix or `echo_service` CLI.
- **TECHO5 (`HuskerMinion/techo5`):** Lightweight Alpine Linux + ESPHome Voice Satellite with zero Android overhead ([GitHub](https://github.com/HuskerMinion/techo5)) — for pure Home Assistant voice satellite builds rather than Nightstand OS.

</details>

### Optional: MindTheGapps 11 (**32-bit ARM — NOT `arm64`!**)
Flash MindTheGapps if you want **Play Store**, **YouTube Music**, or **Google Find Hub** ("Find my phone"). Skip it if you want a 100% Google-free bedside display (Nightstand OS works great either way — Bluetooth speaker audio, sleep sounds, photos, sunrise alarm, transit, and Govee room lights need zero Google services!).

- Download **`MindTheGapps-11.0.0-arm-...zip`** (specifically **`arm`** / 32-bit `armeabi-v7a`, Android 11) from [MindTheGapps](https://github.com/MindTheGapps/11.0.0-arm/releases) or [LineageOS Wiki — Google Apps](https://wiki.lineageos.org/gapps/).
  - Tested archive: `MindTheGapps-11.0.0-arm-20230922_081034.zip` (SHA-256 `cd54071df4ccd43e1c290b57508a003d253a20f23e59bba1f3d90c5fc6ad1dd0`).

---

## 5. Flash LineageOS 18.1 (+ Optional GApps) in TWRP

Verify your downloaded zip hashes on your computer first, then push to `/sdcard/` and install:

```bash
# 1. Wipe old Fire OS cache and userdata (keeps /sdcard intact)
adb shell twrp wipe cache
adb shell twrp wipe dalvik
adb shell twrp wipe data

# 2. Push ROM (and optional MindTheGapps) to /sdcard/
adb push path/to/lineageos-echo-kiosk-satellite-2026.11.8-crown.zip /sdcard/update.zip
# Optional GApps (omit if going Google-free):
adb push path/to/MindTheGapps-11.0.0-arm-20230922_081034.zip /sdcard/gapps.zip

# 3. Verify hashes on the Echo match your computer before flashing
adb shell sha256sum /sdcard/update.zip /sdcard/gapps.zip

# 4. Install ROM — wait for: "script succeeded: result was [1.000000]"
adb shell twrp install /sdcard/update.zip

# 5. Optional: Install MindTheGapps right after ROM, before first boot
adb shell twrp install /sdcard/gapps.zip

# 6. Clean up temporary zips and reboot into Android 11
adb shell twrp wipe dalvik
adb shell rm -f /sdcard/update.zip /sdcard/gapps.zip
adb reboot
```

> [!WARNING]
> **If either `twrp install` prints an error, do NOT run `adb reboot`!** Stay in TWRP, inspect the output, and re-flash a verified zip.

First boot takes about **2 minutes**. Wait until Android finishes booting:
```bash
adb wait-for-device
adb shell getprop sys.boot_completed    # wait until this prints: 1
```

---

## 6. Base Android Configuration & Cable-Free Wi-Fi ADB

Run these commands **over USB before joining Wi-Fi** (especially `persist.echo.ks_install 0` so Kiosk Satellite never auto-installs):

```bash
# 1. Keep the OS clean for Nightstand OS (skip Kiosk Satellite auto-install)
adb shell setprop persist.echo.ks_install 0

# 2. Enable ADB over Wi-Fi on port 5555 (survives reboots; cleared only by factory reset)
adb shell setprop persist.adb.tcp.port 5555

# 3. Set clock, timezone (replace with your IANA timezone if outside New York), and screen timeout
adb shell "echo_service time sync $(date +%s) America/New_York"
adb shell echo_service time auto on
adb shell echo_service screen timeout never

# 4. Optional: give your Echo a friendly network hostname
adb shell echo_service hostname nightstand-echo-8
```

*(Run `adb shell echo_service` with no arguments to see all built-in Wi-Fi, Bluetooth, brightness, and screen commands.)*

### Connect to Wi-Fi & Switch to Wireless ADB
You can join Wi-Fi right on the Echo touchscreen (**Settings → Network & internet → Wi-Fi**, 5 GHz recommended) — or straight from `adb`:

```bash
adb shell "echo_service wifi connect 'YourWiFiName' 'YourWiFiPassword'"
adb shell echo_service wifi    # prints the Echo's IP address
```

Once connected, unplug the Micro-USB cable and test wireless ADB from your computer:
```bash
adb connect <echo-ip>:5555
adb devices -l
```

*(Tip: Give your Echo a static DHCP reservation in your router so its IP stays the same for wireless ADB.)*

---

**Next:** [Step 4 — Installing & Using Nightstand OS →](04-nightstand-os-guide.md)
