# Troubleshooting Guide — Echo Show 8 (1st Gen, `crown`)

Solutions to the most common hardware, USB, BootROM, TWRP, and Nightstand OS issues encountered on the Echo Show 8 (1st Gen).

---

## 1. `fastbrick` Fails or Rejects Firmware (`6575.1+`)

**Symptom:** `fastbrick-macos.sh` prints `Error: Firmware from 2026 is patched`, or stock fastboot rejects `fastbrick.img` (`max-download-size` overflow blocked).

**Cause:** Amazon patched Little Kernel (`lk.bin`) in Fire OS `6575.1` (2026 builds such as `fbacd25-20260415_110052`).

**Fix:** Follow **[Step 2 — Disassembly & BootROM (`TP30`) Hardware Unlock](02-disassembly-and-brom-unlock.md)** to unlock via MediaTek BROM directly. Do **not** connect the Echo to Wi-Fi or take Fire OS OTA updates hoping for a revert — Amazon did not revert `lk.bin` on `crown`.

---

## 2. `bootrom-step` Stays Stuck at `Waiting for device`

**Symptom:** You hold tweezers on `TP30 ↔ GND` and plug in power, but nothing appears (`0e8d:0003` never enumerates).

Work through these checks in order using the read-only USB watcher from [Step 2 §4](02-disassembly-and-brom-unlock.md#4-non-destructive-usb-probe-verify-brom-is-open--zero-writes):

1. **Test without shorting first:** Plug Micro-USB + DC barrel power with **no short**. You MUST see `0e8d:2000 (MT65xx Preloader)` blink briefly (~0.8 s).
   - If you see **nothing even without a short**:
     - Confirm your Micro-USB cable carries **data** (many Micro-USB cables are charge-only).
     - Reseat both ends of the flat black **`CROWN IO-MLB` (`J44`)** ribbon cable — make sure its gold contacts face the metal pins inside the white I/O Board ZIF socket and the latch is closed flat.
     - Remember that the 4-wire `J56` plug is **speakers only**, not power or USB.
     - On macOS, keep the Mac unlocked and click **Allow** if macOS prompts to allow a new USB accessory ([Apple USB accessory support](https://support.apple.com/en-us/102282)).
2. **Short quality & timing:** Press metal tweezers firmly across **`TP30`** and the adjacent **silver EMI shield** (or left-edge copper screw ring) **before** plugging in DC power, and hold steadily for 3–4 seconds after plugging power in. If `0e8d:2000` still appears immediately, the short was not making firm contact at power-up — unplug DC power, wait 3 seconds for capacitors to drain, and retry.
3. **Factory-fused BROM:** If Test 1 (unshorted) reliably prints `0e8d:2000`, whereas Test 2 (firmly shorted) is **completely silent** (`none` the entire time, black screen), `TP30` successfully halted eMMC boot and Amazon factory-fused `BROM USBDL` off on that board's batch.

---

## 3. macOS `bootrom-step` Hangs on `Check GPT` or `emmc_read`

**Symptom:** Running upstream `./bootrom-step.sh` on macOS gets past `Handshake` and `Load payload`, then stalls or throws `read fail` / `FileNotFoundError: '/proc'`.

**Cause:** Two macOS-specific issues:
1. Upstream `modules/main.py` checks Linux `/proc` for `ModemManager`.
2. MediaTek's MT8163 BootROM does not transmit a USB Zero-Length Packet (ZLP) after transfers that are exact multiples of 64/512 bytes (`emmc_read` = 512 B, `rpmb_read` = 256 B). macOS's `AppleUSBCDC` driver buffers those bytes indefinitely waiting for a short packet.

**Fix:** Always use **`./bootrom-step-macos.sh`** (not `./bootrom-step.sh`) on macOS. It stubs the `/proc` check, filters strictly for `0e8d:0003` / `PWNED` preloader, and appends a 4-byte `mem_read` flush (adapted from [Gamer92000/firebreak](https://github.com/Gamer92000/firebreak)) so every read flushes immediately.

---

## 4. Black Screen After Reassembly

After flashing `amonet` v2 + TWRP and putting the enclosure back together, the screen stays black when you plug in power.

**First, remember:** Stock Fire OS **does not boot cleanly** once `amonet` v2 is installed! A normal power-on will stay black until you flash LineageOS 18.1 in [Step 3](03-lineageos-and-gapps.md). Always boot using:
- **Hold Volume Up (`+`)** + plug DC power → **TWRP Recovery**
- **Hold Volume Down (`−`)** + plug DC power → **Hacked Fastboot**

If the screen **still** stays black while holding **Volume Up (`+`)** or **Volume Down (`−`)**, run a 10-second USB check to pinpoint which ribbon came loose:

```bash
# macOS quick USB watcher (Linux: watch -n 0.2 lsusb)
python3 -u -c '
import subprocess, re, time
print("Watching USB... Ctrl+C to stop")
last = None
while True:
    out = subprocess.check_output(["ioreg", "-p", "IOUSB", "-l", "-w", "0"], text=True)
    hits = [f"{int(v.group(1)):04x}:{int(p.group(1)):04x}" for b in out.split("+-o ")[1:]
            if (v:=re.search(r"\"idVendor\" = (\d+)", b)) and (p:=re.search(r"\"idProduct\" = (\d+)", b))]
    if hits != last:
        print(time.strftime("%H:%M:%S"), hits or "none")
        last = hits
    time.sleep(0.1)
'
```

- **USB shows `0e8d:2000` blink or `1949:...` / `18d1:...` (and `fastboot devices` or `adb devices` works), but screen is dark:** The board IS alive and powered — reopen and reseat **`CROWN LCM FPC`** (the display flex ribbon) straight into its ZIF socket.
- **Complete USB silence (`none`, not even a 0.8 s `0e8d:2000` blink):** The MLB is not getting power/USB from the I/O Board — reopen and reseat both ends of **`CROWN IO-MLB` (`J44`)**.

---

## 5. TWRP Disappears from USB After ~13 Seconds (MT8163 ID-Pin Host Switch)

**Symptom:** Your unlocked Echo Show 8 stays reliably connected in **Fastboot**, boots into **TWRP `3.7.0_9-0`**, briefly shows up in `adb devices` for a few seconds, and then **completely disappears from USB and ADB** while the TWRP screen remains open and untouched. Swapping cables, toggling MTP, or switching to ADB Sideload does not fix it.

### Root Cause
If the Micro-USB port's **ID pin** reads grounded (commonly caused by a misseated I/O board or tiny debris after opening the enclosure), the MT8163 USB driver (`USB_IDDIG` interrupt) fires at boot, schedules its role check (`musb_id_pin_work`) 7 seconds later, sees the ID pin low, and forces the Echo's USB controller into **USB Host (OTG) mode** (`usb_is_host = 1`, `force PHY to host mode`, `otg_state a_idle`) — disconnecting it from your computer! ([MT8163 USB host driver source](https://github.com/amazon-oss/android_kernel_amazon_mt8163/blob/lineage-18.1/drivers/misc/mediatek/usb20/mt8163/usb20_host.c))

Fastboot never polls the ID pin, which is why Fastboot stays rock-solid while TWRP and Android drop USB ~13 seconds after boot.

### Confirming the Diagnosis (in TWRP → Advanced → Terminal)
Open **Advanced → Terminal** on the Echo touchscreen and run:
```sh
dmesg | grep -i usb | tail -15
grep IDDIG /proc/interrupts
cat /sys/devices/platform/mt_usb/cmode
```
If `dmesg` shows `usb_is_host = 1` / `force PHY to host mode` / `otg_state a_idle` and `USB_IDDIG` already fired, you have this exact issue.

### Workaround 1 — Keep USB Alive in TWRP (for Backups & Flashing)
ADB comes up ~8 seconds after TWRP starts, and the host-mode switch fires at ~13 seconds — giving you a **~5-second window**. Writing `0` to `cmode` sets `in_ipo_off` (aborting the pending host check and masking the ID interrupt), and writing `1` after 15 seconds brings USB back in device mode with the interrupt still masked until the next reboot.

Start this polling one-liner on your computer **before** rebooting into TWRP (`fastboot reboot recovery` or **Vol+ + power**):

```bash
while ! adb shell 'cd /sys/devices/platform/mt_usb && nohup sh -c "echo 0 > cmode; sleep 15; echo 1 > cmode" </dev/null >/dev/null 2>&1 &' 2>/dev/null; do
  sleep 0.1
done
echo "cmode workaround sent! Wait ~15 seconds for ADB to come back and stay up."
```

USB will drop for 15 seconds, then reconnect and **stay connected indefinitely** for your entire stock backup and ROM flash.

### Workaround 2 — Make USB Stay Alive in LineageOS 18.1 Across Reboots
Right after flashing LineageOS 18.1 + GApps in TWRP (before your first reboot into Android), mount `/system` in TWRP and drop an `init` `.rc` file that applies the same `cmode` 0 → 1 sequence automatically at every boot:

```bash
adb shell mount /system || adb shell mount /system_root
# Determine mount prefix (/system/system on system-as-root, or /system)
SYS=$(adb shell 'if [ -d /system_root/system/etc/init ]; then echo /system_root/system; elif [ -d /system/system/etc/init ]; then echo /system/system; else echo /system; fi' | tr -d '\r')

adb shell "cat <<'EOF' > $SYS/etc/init/echo_usb_idpin.rc
on early-init
    write /sys/devices/platform/mt_usb/cmode 0

on property:sys.boot_completed=1
    write /sys/devices/platform/mt_usb/cmode 1
EOF
chmod 644 $SYS/etc/init/echo_usb_idpin.rc"
```

*(Note: A future full ROM flash replaces `/system`, so re-apply this file if you reflash — or reopen the enclosure and inspect/reseat the I/O board and Micro-USB connector to resolve the grounded ID pin permanently. Once Wi-Fi ADB on port `5555` is active, you rarely need USB again anyway!)*

### Optional: Verify Your Installed TWRP Recovery Partitions Match the Bundled Image
If you suspect a corrupted recovery partition rather than an ID-pin switch, compare the first `15,529,984` bytes of `recovery` and `swdl` in TWRP's terminal against `amonet-crown-v2.0.2/amonet/bin/twrp.img` (`SHA-256: b6b1446436de27cf860ebc170d4e3dffe3068ab90396ec915a123589d0d6f7d8`):

```sh
# In TWRP → Advanced → Terminal:
head -c 15529984 /dev/block/platform/bootdevice/by-name/recovery | sha256sum
head -c 15529984 /dev/block/platform/bootdevice/by-name/swdl | sha256sum
```
If either hash differs, re-flash TWRP via Fastboot (`./fastboot-step-macos.sh` or `sudo ./fastboot-step.sh`).

---

## 6. Nightstand OS Runtime Troubleshooting

### Photo Upload QR Code Doesn't Load on Phone
- Make sure your phone and Echo Show 8 are on the **same Wi-Fi network / subnet** (disable mobile data or VPNs temporarily if your phone routes local IPs through a VPN).
- Leave the **Add photos** screen open on the Echo while uploading — the local HTTP server shuts down 60 seconds after you leave that screen (or after 10 idle minutes) for security.

### Music Page Doesn't Show What's Playing
- Grant Android's notification-listener access once via ADB:
  ```bash
  adb shell cmd notification allow_listener os.nightstand.app/os.nightstand.app.MediaWatcher
  ```
  Or tap the prompt directly on the Music page to open Android's Notification access screen and enable **Nightstand OS**.

### Govee Room Lights Don't Appear When Searching
1. Open the official **Govee Home** app on your phone, open each light's device settings, and turn **LAN Control** ON.
2. Confirm the lights and Echo Show 8 share the same 2.4/5 GHz LAN (no guest-network client isolation or multicast blocking).
3. If multicast UDP discovery is blocked by your router, you can still add any light directly by its LAN IP in **Settings → Lights → Add by address**.

### Wireless ADB (`adb connect <ip>:5555`) Stopped Working
- Check if your router gave the Echo a new DHCP IP (assign it a DHCP reservation in your router settings).
- If you factory-reset the Echo, `persist.adb.tcp.port` is cleared — reconnect Micro-USB briefly and run:
  ```bash
  adb shell setprop persist.adb.tcp.port 5555
  ```
