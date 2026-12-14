# Step 1 — Hardware Check & Choosing Your Unlock Path

Before opening anything or flashing a single file, verify your Echo Show model and stock bootloader date. Depending on when your unit last updated Fire OS, you will either unlock it **in 60 seconds over USB** (Path A) or via the **MediaTek BootROM (`TP30`) hardware test point** (Path B).

![Echo Show 8 to Nightstand OS Roadmap](images/hardware/unlock-flowchart.svg)

---

## 1. Confirm Hardware Compatibility

This guide and the bundled `amonet-crown-v2.0.2` unlock package apply **only** to the **Amazon Echo Show 8 (1st Generation, 2019)**.

| Property | Required / Verified Value |
| --- | --- |
| **Product** | Amazon Echo Show 8 (1st Gen, 2019) |
| **Model Number** | **`C7H6N3`** (printed on the underside rubber foot or box) |
| **Codename / ID** | `crown` (`CROWN` / `AEOCW` / `A1Z88NGR2BK6A2`) |
| **SoC** | MediaTek **MT8163** — Quad-core ARM Cortex-A53 |
| **Android OS ABI** | **32-bit ARM (`armeabi-v7a`)** — always use `arm` APKs & GApps, never `arm64` |
| **Physical RAM** | **2 GB** *(stock Fire OS caps it at 1 GB; `amonet` v2 unlocks the full ~1.89 GB usable RAM)* |
| **Display** | 8" IPS touchscreen, `1280 × 800` landscape (`213 dpi`, `~961 × 600 dp`) |
| **Internal Storage** | 8 GB eMMC (`~3.7 GB` `/data`) |
| **Ports** | DC barrel power jack, **Micro-USB** (data-capable, back panel), 3.5 mm audio out |
| **Physical Buttons** | Volume Down (`−`), Volume Up (`+`), Mic/Camera Privacy (mute) |

> [!WARNING]
> **Do NOT use this unlock package on Echo Show 8 (2nd Gen / 3rd Gen) or Echo Show 5.** Those have different SoCs, partition tables, and payloads. `bootrom-step` and `fastbrick` both check the device ID (`A1Z88NGR2BK6A2` / `CROWN`) and abort on a mismatch, but never force-flash mismatched images.

> [!IMPORTANT]
> **Keep a stock unit OFF Wi-Fi until it is unlocked!** Amazon OTA updates silently patch bootloader vulnerabilities. Never connect a newly purchased or still-locked Echo Show 8 to Wi-Fi before finishing the unlock.

---

## 2. Host Computer Prerequisites

You need a **macOS** or **Linux** computer (Windows also works for Path A using `fastbrick.ps1` / `fastbrick.bat`) and a **data-capable Micro-USB cable** (many cheap Micro-USB cables are charge-only and will never enumerate in `fastboot` or `adb`).

### macOS (Apple Silicon or Intel)
```bash
# Android Platform-Tools (adb + fastboot)
brew install --cask android-platform-tools

# For Path A (fastbrick-macos.sh): Bash 4+ and GNU timeout (gtimeout)
brew install bash coreutils

# For Path B (bootrom-step-macos.sh): uv (auto-fetches pyserial) OR pip3 install pyserial
brew install uv
```

### Linux (Debian / Ubuntu / Fedora / Raspberry Pi OS)
```bash
sudo apt update
sudo apt install android-tools-adb android-tools-fastboot python3 python3-serial

# Recommended before BROM work so ModemManager doesn't grab /dev/ttyACM0:
sudo systemctl stop ModemManager
sudo systemctl disable ModemManager
```

---

## 3. Enter Stock Fastboot & Inspect Your Bootloader

1. Keep the Echo Show 8 **unplugged** from DC power.
2. Connect the **Micro-USB data cable** between the Echo's rear Micro-USB port and your computer.
3. Hold the **Volume Down (`−`)** button on the top edge of the Echo.
4. While still holding **Volume Down (`−`)**, plug in the **DC barrel power** adapter.
5. Keep holding for ~5 seconds until **`=> FASTBOOT mode...`** appears in small text on the screen, then release.
6. Verify the connection and read your bootloader metadata (read-only; changes nothing):

```bash
fastboot devices
fastboot getvar product
fastboot getvar unlock_status
fastboot getvar lk_build_desc
fastboot getvar pl_build_desc
```

### How to Read the Output

| `lk_build_desc` | Fire OS Generation | What It Means | Next Step |
| --- | --- | --- | --- |
| **2024 or earlier** (e.g., `44072a3-20240709_164449`) | Fire OS **`6574.1`** (`NS65741/8151`) or older | Vulnerable to the `fastbrick` fastboot download overflow — **no disassembly needed!** | Follow **Path A** below |
| **2026 or newer** (e.g., `fbacd25-20260415_110052`) | Fire OS **`6575.1+`** (patched) | Amazon patched `lk.bin` to reject the oversized `fastbrick.img` download. | Go straight to **[Step 2 — Disassembly & BROM (`TP30`) Unlock](02-disassembly-and-brom-unlock.md)** |
| `unlock_status: true` | Already unlocked | `amonet` v2 is already installed. | Flash TWRP or jump to **[Step 3 — Backup & LineageOS 18.1](03-lineageos-and-gapps.md)** |

> [!NOTE]
> **Do not update Fire OS hoping Amazon reverted the patch.** While Amazon briefly reverted `lk.bin` on some Echo Show 5 models in builds `8851`/`8892`, binary inspection of Amazon's `crown` OTA archives (`8848`, `8851`, `8890`, `8892`) confirmed every `6575.1+` Echo Show 8 build still ships the patched `20260415` bootloader. Updating will not restore `fastbrick` access.

---

## 4. Path A — Software-Only Unlock (`fastbrick`, Unpatched Bootloaders Only)

*Skip this section if your `lk_build_desc` is from 2026 or newer — go to [Step 2 — Disassembly & BROM Unlock](02-disassembly-and-brom-unlock.md).*

The `fastbrick` exploit by **k4y0z** and **R0rt1z2** ([XDA Echo Show 8 unlock thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/)) sends a specially crafted `fastbrick.img` (`114,294,812` bytes — intentionally 28 bytes larger than stock LK's `0x6d00000` `max-download-size`) to trigger an overflow, flash `amonet` v2 + TWRP `3.7.0_9-0`, and reboot straight into TWRP recovery.

### 4.1 Download `fastbrick.img`
Because `fastbrick.img` is **114 MB** (above GitHub's 100 MB file limit), it is not checked into git:

1. Download **`amonet-crown-v2.0.2.zip`** from [R0rt1z2's XDA thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/).
2. Extract `amonet/bin/fastbrick.img` and copy it into `amonet-crown-v2.0.2/amonet/bin/fastbrick.img` in this repository.

### 4.2 Run the Exploit

With the Echo sitting in stock Fastboot mode (`=> FASTBOOT mode...`):

**On macOS:**
```bash
cd amonet-crown-v2.0.2/amonet
./fastbrick-macos.sh
```

> **Why macOS needs `fastbrick-macos.sh`:** The upstream `amonet/bin/fastboot` binary is Linux x86-64 ELF, and modern Google `fastboot` on macOS refuses unaligned images larger than `max-download-size` unless `-S 512M` is passed to force a single raw download ([XDA macOS workaround](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/post-90798261)). `fastbrick-macos.sh` handles this automatically using your local `fastboot` and Homebrew `gtimeout`.

**On Linux:**
```bash
cd amonet-crown-v2.0.2/amonet
sudo ./fastbrick.sh
```

**On Windows (PowerShell):**
```powershell
cd amonet-crown-v2.0.2\amonet
.\fastbrick.ps1
```

### 4.3 What to Expect
- Attempt 1 typically transfers `111616 KB` and returns a normal locked-hardware error.
- Attempt 2 (or 3) triggers the overflow (`timeout` / exit code `124`). **Do NOT unplug power or USB.** Wait ~30–60 seconds while the device flashes `amonet` v2 and TWRP `3.7.0_9-0` on-device and automatically reboots into TWRP.
- Once TWRP appears on screen, verify over USB:

```bash
adb devices -l                      # <serial> recovery ... product:omni_crown
adb shell getprop ro.twrp.version   # must print: 3.7.0_9-0
```

You are now unlocked and in TWRP! Skip Step 2 and continue directly to **[Step 3 — Stock Backup, LineageOS 18.1 & Optional GApps](03-lineageos-and-gapps.md)**.
