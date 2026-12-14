# Echo Show 8 recovery USB troubleshooting

Use this runbook when an already-unlocked Echo Show 8 (1st gen, `crown`) reaches TWRP but disappears from macOS USB or ADB. Use barrel power and a Micro-USB data cable. Keep the cable and Mac port fixed when comparing units, and connect only the Echo under test.

## Results from December 11, 2026

| Test | Result |
| --- | --- |
| Echo-1 on the M3 MacBook Air | LineageOS appeared in macOS USB and ADB. With the same cable in TWRP, echo-1 stayed visible across eight checks, one second apart. ADB reported `crown` and TWRP `3.7.0_9-0`. |
| Echo-2 on the M3 MacBook Air | While validating this runbook, ADB detected suffix `0095` in recovery on all eight checks. It reported `crown` and TWRP `3.7.0_9-0`. Both recovery copies matched the bundled image. |
| Unit with USB serial ending in `0233` in Fastboot | Both the M3 Air and Mac mini detected it in Fastboot on repeated checks. The mini also saw the MediaTek preloader during the reboot from TWRP to Fastboot. |
| Unit ending in `0233` in TWRP | The M3 briefly saw it in USB and ADB and read `crown` and `3.7.0_9-0`. Both USB and ADB then lost it while the TWRP screen stayed open and the cable stayed still. The mini also showed no Echo while it was in TWRP. |
| Cable, MTP, and sideload | A cable swap, MTP on and off, and TWRP's ADB sideload mode did not restore a sustained connection. |
| Reboot behavior | TWRP's **Reboot → Recovery** returned to Fastboot during one attempt. Running `fastboot reboot recovery` on the M3 successfully opened TWRP. |

The fleet registry and the local serial map label `0233` as echo-3. The [stock USB session](README.md#usb-diagnostics-for-the-still-locked-third-echo-2026-12-11) refers to a separate unit by its physical label and records no serial suffix. Confirm the suffix before attributing either result to a physical unit.

The recovery kernel log showed `usb_is_host = 1`, `force PHY to host mode`, a host disconnect, and then `otg_state a_idle`. It confirms the Echo switched into USB host mode during the failed recovery session. The trigger is still unknown. [MT8163 USB host driver](https://github.com/amazon-oss/android_kernel_amazon_mt8163/blob/lineage-18.1/drivers/misc/mediatek/usb20/mt8163/usb20_host.c)

## Fix the ID-pin host switch

Found and verified on `0233` on 2026-12-11. That unit's Micro-USB ID pin reads grounded: `grep IDDIG /proc/interrupts` shows `USB_IDDIG` already fired at boot. The driver schedules its role check 7 s later (`musb_id_pin_work`), sees ID low, and switches to host mode. Fastboot never reads the pin, so it stays connected. [MT8163 ID-pin handler](https://github.com/amazon-oss/android_kernel_amazon_mt8163/blob/lineage-18.1/drivers/misc/mediatek/usb20/mt8163/usb20_host.c)

The workaround has to run before that check, which comes about 13 s after boot. ADB is up from about 8 s. Writing `cmode` 0 sets `in_ipo_off`, so the pending check exits without switching. It also masks the ID interrupt. Writing 1 later restores device mode, and the interrupt stays masked. Run this the moment the unit appears in `adb devices` after TWRP boots (a script polling every 0.1 s works). USB drops for 15 s, then stays up until the next reboot:

```sh
adb shell 'cd /sys/devices/platform/mt_usb && nohup sh -c "echo 0 > cmode; sleep 15; echo 1 > cmode" </dev/null >/dev/null 2>&1 &'
```

In LineageOS, `/system/etc/init/echo_usb_idpin.rc` applies the same fix at every boot: `cmode` 0 on `early-init`, then 1 on `sys.boot_completed=1`. A ROM flash replaces it. The likely cause is hardware: stray solder or a misseated USB board from opening the enclosure. Reseating it would make the workaround unnecessary.

## Check USB, ADB, and Fastboot on the Mac

Run in macOS Terminal. Use Android platform-tools on `PATH` or set `platform_tools` to their directory on this Mac. The output shows serial suffixes. Match the suffix against [DEVICES.md](DEVICES.md) before running a device command.

```sh
platform_tools="${platform_tools:-$HOME/Library/Android/sdk/platform-tools}"
if [ ! -d "$platform_tools" ]; then
    platform_tools="$HOME/Library/Android/sdk.before-devscratch-20261113/platform-tools"
fi
adb_bin=$(command -v adb || printf '%s\n' "$platform_tools/adb")
fastboot_bin=$(command -v fastboot || printf '%s\n' "$platform_tools/fastboot")

usb_snapshot() {
    ioreg -p IOUSB -w 0 | awk '/<class IOUSBHostDevice/ { sub(/@.*/, ""); print }'
    "$adb_bin" devices -l | awk '$2 ~ /^(recovery|sideload|device|offline|unauthorized)$/ && $1 !~ /:/ {
        print "ADB", substr($1, length($1) - 3), $2
    }'
    "$fastboot_bin" devices | awk '$2 == "fastboot" {
        print "Fastboot", substr($1, length($1) - 3), $2
    }'
}

usb_snapshot
```

Repeat the snapshot to check whether the connection stays visible. Short USB transitions can fall between samples.

```sh
for attempt in 1 2 3 4 5 6 7 8; do
    date '+%H:%M:%S'
    usb_snapshot
    sleep 1
done
```

If the Mac confirms the intended Echo is the only device in Fastboot, this command reboots it into recovery. It worked when echo-3’s TWRP menu sent it back to Fastboot.

```sh
"$fastboot_bin" reboot recovery
```

## Check the USB state in TWRP

Open **Advanced → Terminal** on the Echo and run each read-only command separately.

```sh
getprop ro.twrp.version
getprop ro.product.device
getprop sys.usb.config
getprop sys.usb.state
cat /sys/class/android_usb/android0/enable
cat /sys/class/android_usb/android0/state
dmesg | grep -i usb | tail -15
cat /sys/devices/platform/mt_usb/cmode
cat /proc/mchange
```

On `0233`, TWRP initially requested `mtp,adb`, and `sys.usb.state` was blank. The Android USB interface reported `enable=1`. Its state was `CONFIGURED` once, then `DISCONNECTED` both with the cable removed and after replugging. The MediaTek `cmode` reported `1`, the normal setting, which still allows the controller to switch roles. `/proc/mchange` was absent on this build. [MediaTek cable-mode definitions](https://github.com/amazon-oss/android_kernel_amazon_mt8163/blob/lineage-18.1/drivers/misc/mediatek/usb20/mt8163/usb20.h#L75)

These temporary changes were run in the TWRP terminal. Check the Mac after each if reproducing the diagnostic. The resets completed without restoring a sustained connection.

```sh
# Request ADB-only mode.
setprop sys.usb.config adb

# Restart the Android USB interface in ADB-only mode.
setprop sys.usb.config none; sleep 2; setprop sys.usb.config adb

# Reset the MediaTek cable-mode setting and return it to normal.
cd /sys/devices/platform/mt_usb && echo 0 > cmode && sleep 2 && echo 1 > cmode
```

TWRP’s **Mount → Disable MTP** also requests ADB-only mode. To test sideload connectivity, open **Advanced → ADB Sideload**, leave both wipe boxes unchecked, and start sideload. Check for `sideload` on the Mac, then cancel on the Echo. Sending a ZIP would install it. [TWRP sideload guide](https://twrp.me/faq/ADBSideload.html)

## Compare the recovery image before reflashing

The bundled `crown` TWRP image is 15,529,984 bytes. Its SHA-256 matched the copy inside the local distribution ZIP, the image bytes in echo-1’s verified recovery backup, and live reads of the two recovery copies on each of echo-1 and echo-2. The check below compares only the image-length prefix of each partition. The ROM guide specifies TWRP `3.7.0_9-0`. [Crown recovery guide](https://github.com/jxlarrea/lineageos-echo-kiosk-satellite/blob/main/docs/twrp.md#echo-show-8-1st-gen)

To check the bundled file from the workspace root on the Mac, run:

```sh
shasum -a 256 amonet-crown-v2.0.2/amonet/bin/twrp.img
```

Expected image digest:

```text
b6b1446436de27cf860ebc170d4e3dffe3068ab90396ec915a123589d0d6f7d8
```

Run one line at a time in the `0233` unit’s TWRP terminal and compare each digest. If the shorter block-device path is missing, use `/dev/block/platform/bootdevice/by-name/` in its place. If a read reports an error, resolve the error before comparing its digest.

```sh
head -c 15529984 /dev/block/by-name/recovery | sha256sum
head -c 15529984 /dev/block/by-name/swdl | sha256sum
```

- **Both hashes match.** The installed recovery copies contain the same image bytes as echo-1. Continue investigating the USB role change.
- **One differs.** Repeat the read and check the partition path. A confirmed mismatch is a reason to consider restoring the verified `crown` image via Fastboot.

With the ID-pin workaround, `0233` was backed up and flashed to the fleet baseline on 2026-12-11 ([DEVICES.md](DEVICES.md)). Its recovery checksum comparison was not run. Once the intended unit has a verified backup, see the [ROM runbook](README.md#6-quick-flashing-runbook-when-you-pick-an-android-rom).
