# Step 2 — Disassembly & BootROM (`TP30`) Hardware Unlock

If your Echo Show 8 (1st Gen, `crown`) shipped with or updated to **Fire OS `6575.1+`** (2026 LK bootloader, e.g., `fbacd25-20260415_110052`), Amazon patched the fastboot overflow used by `fastbrick`.

The reliable way to unlock it is to bypass Little Kernel completely and talk directly to the **MediaTek MT8163 BootROM (BROM)** — mask ROM baked into silicon that OTA updates cannot patch — by momentarily shorting hardware test point **`TP30`** to ground (`GND`) at power-on. **No soldering is required**, and `TP30` sits right out in the open on the underside of the Main Logic Board (no EMI shield removal required!).

> [!NOTE]
> **Credits:** The MT8163 BootROM exploit (`amonet`), `crown` payload, TWRP `3.7.0_9-0` build, and `TP30` test-point discovery are the work of **R0rt1z2** and **k4y0z** ([XDA Echo Show 8 unlock thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/)). The macOS `AppleUSBCDC` Zero-Length Packet (ZLP) workaround in `bootrom-step-macos.sh` adapts the technique pioneered by **Gamer92000** in [firebreak](https://github.com/Gamer92000/firebreak).

> [!WARNING]
> **Late-production factory eFuse caveat:** On early-production `crown` units (including 2019 and early-2020 batches), `BROM USBDL` is enabled in silicon and this procedure works cleanly. On some later factory batches, Amazon blew the `BROM USBDL` eFuse at manufacturing. **Section 4 below runs a 100% read-only USB probe first** (writes zero bytes) so you know immediately whether your board's BROM is open before running any exploit.

---

## 1. Tools & Workspace Checklist

- **Screwdrivers:** Small Phillips (`PH0`/`PH1`) and Torx (`T6` for base screws)
- **Plastic pry tool / guitar pick / spudger** (to release plastic clips and ZIF ribbon latches safely)
- **Conductive shorting tool:** Metal precision tweezers, a bent bare metal paperclip, or a short solid-core jumper wire
- **Non-conductive work mat:** Silicone repair mat, bare wooden desk, or clean cardboard — keep all loose screws well away from the exposed PCB!
- **Data-capable Micro-USB cable** + the Echo Show 8's **original DC barrel power adapter**
- *(Optional)* **Digital multimeter** with continuity beep mode to confirm `GND` before shorting

> [!CAUTION]
> **Unplug BOTH the DC barrel power brick and the Micro-USB cable** before prying open the housing, unscrewing boards, or disconnecting/reconnecting any ribbon cable. Never let a loose screw roll under a powered PCB.

---

## 2. Bench Wiring Overview (Why Only 2 Boards Are Needed)

You do **not** need the screen, touchscreen, camera, top buttons, or speakers connected during the BROM unlock or TWRP flash. Only the **Main Logic Board (`MLB`)** and the small **I/O Board (`IOB`)** connected by the flat black **`CROWN IO-MLB` (`J44`)** ribbon are needed on the bench:

![BROM Unlock Bench Wiring Diagram](images/hardware/brom-bench-wiring.svg)

---

## 3. Step-by-Step Disassembly

### Step A — Open the Rear Fabric Shell
1. Unplug power and Micro-USB.
2. Peel up the rubber foot pad on the bottom of the Echo Show 8 (a little warmth from a hair dryer helps soften the adhesive) and remove the base screws underneath.
3. Work a plastic pry tool gently around the seam between the white front display bezel and the fabric-wrapped rear shell to pop the plastic clips.
4. Hinge the rear fabric shell upward **slowly** — the **Top Button & Mic Board** stays inside the rear shell and connects down to the chassis via a short ribbon cable. Prop the rear shell gently so you never tug on that flex!

![Step A — Rear Housing Open](images/hardware/01-rear-shell-open.jpg)

Inside, you are looking at:
- **Top Button & Mic Board** (attached to the flipped-open rear shell)
- **I/O Board (`IOB`)** sitting in the center cutout (left to right: **DC power barrel jack**, **Micro-USB port**, **3.5 mm audio jack**)
- **Sealed black stereo speaker enclosure** covering the entire Main Logic Board beneath it

---

### Step B — Lift Out the Sealed Speaker Box as One Piece
You do **not** need to open the speaker box itself — lift it out intact:

1. Remove the **perimeter screws** holding the black speaker enclosure to the white front frame (circled in orange in Step A: the upper ridge screws below the top button board, and the bottom lip screws).
2. Lift the black speaker box slowly (~1–2 inches) and peek underneath:
   - Unplug the **4-wire speaker plug (`J56`)** by gripping its **plastic connector housing** — never pull the colored wires.
   - Open the white ZIF latch on the **I/O Board (`IOB`)** (right below the 3.5 mm jack) and slide out the flat black **`CROWN IO-MLB` (`J44`)** ribbon cable.

![Step B — Speaker Box Lifted and J44 Ribbon Disconnected](images/hardware/02-speaker-box-lifted.jpg)

> [!WARNING]
> **Common pitfall — do not mistake `J56` for power!** The 4-wire cable at `J56` (shown below) is **stereo speakers only**. Power and USB travel exclusively through the flat black **`CROWN IO-MLB` (`J44`)** ribbon cable.

![Common Pitfall — J56 4-Wire Speaker Plug vs Flex Connectors](images/hardware/04-speaker-plug-j56.jpg)

---

### Step C — Free & Flip the Main Logic Board (`MLB`)
With the speaker box lifted away, you are looking at the **front (EMI shield) side** of the green **Main Logic Board (`MLB`)**. The 4 silver EMI cans cover the MT8163 SoC, RAM, eMMC, and Wi-Fi chip. **`TP30` is on the opposite side (underside)** of this board.

![Step C — Main Logic Board Front and Ribbon Map](images/hardware/03-mlb-front-ribbons.jpg)

1. Confirm all screws through the gold mounting holes around the green MLB are removed.
2. Gently peel back the black fabric tape strips covering the ribbon connectors on the left and top edges:
   - **Top Camera / Mic flex**
   - **`CROWN LCM FPC`** (display flex)
   - **`WTP-C18`** (touchscreen flex)
3. Flip each tiny ZIF latch upward gently with a fingernail or plastic spudger and slide the ribbons straight out.
4. **Keep `CROWN IO-MLB` (`J44`) attached to the MLB** (or note that its MLB end plugs into the shield side directly beneath the 3rd silver EMI shield).
5. Lift the green MLB out and flip it **silver-shields DOWN** (underside facing UP) onto your insulating mat beside the speaker box / I/O Board.

![Step D — Bench Setup with MLB Flipped Shields-Down](images/hardware/05-mlb-flipped-bench.jpg)

6. **Reconnect `CROWN IO-MLB` (`J44`) to the I/O Board** (with DC power still UNPLUGGED!):
   - Follow the ribbon's natural fold (do not twist it 180°).
   - Shine a flashlight into the white ZIF socket on the I/O Board (right below the 3.5 mm jack) and confirm the **gold fingers on `J44` face the metal pins inside the socket**.
   - Slide `J44` straight and fully into the socket, then press the ZIF latch shut cleanly.
7. **Match the orientation:** Rotate the flipped MLB on your mat so the long rectangular silver shield (`CROWN MLB DVT`, `PN:30-005003-01`) sits on the **left side** — this matches the `TP30` guide below 1:1.

---

### Step D — Locate `TP30` & `GND` (Optional Multimeter Check)

Look closely at the test-point cluster just to the left of the long rectangular silver EMI shield on the underside of the MLB (`TP25–TP30`, `TP69`). **`TP30` is the bottom-most round pad of that cluster.**

![Step E — BootROM Hardware Test Point TP30 and GND](images/hardware/06-tp30-brom-guide.png)

- **Target pad (`TP30`, red circle):** Bottom-most round pad next to the `TP30` silkscreen.
- **Nearest solid ground (`GND`, cyan circle on right):** The adjacent **silver rectangular EMI shield** right next to `TP30`.
- **Alternative solid ground (`Alt GND`, cyan circle on left):** The large bare **copper mounting screw ring** near the left board edge.
- **Keep-out zone (yellow box):** Stay clear of the tiny surface-mount capacitors/resistors directly above `TP30`, and do not confuse `TP30` with `TP55` (UART).

#### Optional: Confirm `GND` with a Multimeter (Power & USB Unplugged)
If you want 100% peace of mind before touching the board with tweezers:
1. Unplug **both** DC power and Micro-USB.
2. Set your multimeter to **Continuity / Diode (`)))`)** mode (red lead in `VΩmA`, black lead in `COM`).
3. Touch the two probes together to hear the beep (`000`).
4. Place one probe on the **metal outer shell of the Micro-USB port** (guaranteed ground) and touch the other to the **silver EMI shield** beside `TP30` (or the **copper screw ring**). A steady beep (`000`–`002`) confirms solid `GND`.
5. Turn the multimeter `OFF` and set it aside — **use metal tweezers or a bent paperclip** (not multimeter probes) to do the actual short.

<img src="images/hardware/07-multimeter-continuity.jpg" alt="Optional Multimeter Continuity Check for GND" width="420">

---

## 4. Non-Destructive USB Probe (Verify BROM Is Open — Zero Writes)

Before running the exploit, test your wiring and verify your board enters BROM (`0e8d:0003`) using a read-only USB watcher.

### Start the USB Watcher

Plug the **Micro-USB data cable** into the I/O Board and your computer. Keep **DC barrel power UNPLUGGED**.

**macOS Terminal:**
```bash
python3 -u -c '
import subprocess, re, time, glob
print("Watching USB for MediaTek (0e8d:0003 = BROM, 0e8d:2000 = Preloader)... Ctrl+C to stop")
last = None
while True:
    out = subprocess.check_output(["ioreg", "-p", "IOUSB", "-l", "-w", "0"], text=True)
    hits = []
    for block in out.split("+-o ")[1:]:
        v = re.search(r"\"idVendor\" = (\d+)", block)
        p = re.search(r"\"idProduct\" = (\d+)", block)
        n = re.search(r"\"USB Product Name\" = \"([^\"]+)\"", block)
        if v and p:
            vid, pid = int(v.group(1)), int(p.group(1))
            if vid == 0x0e8d or vid == 0x1949:
                name = n.group(1) if n else "?"
                tag = ">>> BROM OPEN! <<<" if (vid, pid) == (0x0e8d, 0x0003) else ("PRELOADER" if (vid, pid) == (0x0e8d, 0x2000) else "AMAZON")
                hits.append(f"{vid:04x}:{pid:04x} ({name}) [{tag}]")
    ports = glob.glob("/dev/cu.usbmodem*")
    state = (tuple(hits), tuple(ports))
    if state != last:
        print(time.strftime("%H:%M:%S"), "USB:", hits or "none", "| serial:", ports or "none")
        last = state
    time.sleep(0.1)
'
```

**Linux Terminal:**
```bash
watch -n 0.2 'lsusb | grep -iE "0e8d|1949"; ls /dev/ttyACM* 2>/dev/null'
```

### Test 1 — Baseline Sanity Check (NO Short)
1. Touch nothing on the board and plug in the **DC barrel power** jack.
2. Within 1–2 seconds you should see **`0e8d:2000 (MT65xx Preloader) [PRELOADER]`** blink briefly (~0.8 s) and then disappear as Fire OS boots.
   - *If nothing appears at all:* Your `CROWN IO-MLB` (`J44`) ribbon is not seated straight (or upside down), or your Micro-USB cable is charge-only. Fix that before trying `TP30`.
3. Unplug **DC barrel power** (leave Micro-USB plugged in so both hands are free) and wait **3 seconds** for capacitors to drain.

### Test 2 — Short `TP30` ↔ `GND`
1. With **DC barrel power unplugged** and Micro-USB connected:
2. Press your **metal tweezers or bent paperclip firmly** across **`TP30`** and the **silver EMI shield (`GND`)** right next to it (staying clear of the tiny SMD parts above `TP30`).
3. While **holding that short steady**, plug in the **DC barrel power** jack with your other hand.
4. Keep holding for **2–3 seconds** while watching the terminal, then unplug DC power.

### Interpret Your Result

| What Printed in Terminal | Meaning | What to Do |
| --- | --- | --- |
| **`0e8d:0003 (Generic CDC) [>>> BROM OPEN! <<<]`** + `/dev/cu.usbmodem...` (or `/dev/ttyACM0`) | **Success!** Your MT8163 BootROM is open and accepting USB download mode! | Press **Ctrl+C** to stop the watcher, unplug DC power, and proceed to **Section 5** below. |
| **`0e8d:2000 [PRELOADER]`** immediately (same as Test 1) | The short did not make solid metal-to-metal contact at the moment power came up. | Unplug DC power, wait 3 s, press firmer across `TP30` + EMI shield (or copper ring), and retry 3–4 times. |
| **Completely silent (`none`) while shorted**, while Test 1 (no short) reliably shows `0e8d:2000` | `TP30` successfully halted eMMC boot, and Amazon factory-fused `BROM USBDL` off on this production batch. | Software BROM unlock cannot enumerate on this unit; reassemble carefully. |

---

## 5. Run the BROM Exploit & Flash TWRP

> [!IMPORTANT]
> **Keep other Echo Show units unplugged from your computer.** The exploit identifies the board only by `device_type_id` (`A1Z88NGR2BK6A2` = `crown`) and cannot distinguish one `crown` board from another until the fastboot stage.

### Step 5.1 — Start `bootrom-step`
With the USB watcher stopped (**Ctrl+C**), **DC barrel power UNPLUGGED**, and **Micro-USB connected**:

**On macOS:**
```bash
cd amonet-crown-v2.0.2/amonet
./bootrom-step-macos.sh
```

**On Linux:**
```bash
cd amonet-crown-v2.0.2/amonet
sudo ./bootrom-step.sh
```

> **Why macOS needs `bootrom-step-macos.sh`:** Stock `bootrom-step.sh` fails on macOS for three reasons, all handled transparently by `bootrom-step-macos.sh` without modifying upstream `amonet` code:
> 1. **No `/proc` filesystem:** Stubs out Linux's `ModemManager` check in `modules/main.py`.
> 2. **Strict USB filtering:** Waits exclusively for MediaTek BROM (`0e8d:0003`) or a `PWNED` preloader (`0e8d:2000`), ignoring stock preloader blinks and unrelated serial ports.
> 3. **`AppleUSBCDC` Zero-Length Packet (ZLP) fix:** MT8163 BootROM `send_data()` does not emit a USB ZLP after transfers that are exact multiples of 64/512 bytes (`emmc_read` = `0x200`, `rpmb_read` = `0x100`). macOS's `AppleUSBCDC` driver buffers those bytes forever waiting for a short packet. Following **Gamer92000/firebreak**, `bootrom-step-macos.sh` appends a 4-byte `mem_read` flush so every read completes as 516 or 260 bytes immediately.

The script prints **`Waiting for device`** and blocks.

### Step 5.2 — Trigger BROM, Remove Short FIRST, Then Press Enter
1. Press your **metal tweezers** firmly across **`TP30` ↔ `GND` (silver EMI shield)**.
2. While holding the short steady, plug in the **DC barrel power** jack.
3. Keep holding (~3–5 seconds) until the terminal prints:

```text
Found port = /dev/cu.usbmodem101
Device is in bootrom mode
Handshake

* * * If you have a short attached, remove it now * * *
* * * Press Enter to continue * * *
```

4. **CRITICAL — IN THIS EXACT ORDER:**
   - **FIRST:** Lift the tweezers/wire **completely off the board** and set it aside. *(The script kicks the hardware watchdog every second while waiting, so do not rush!)*
   - **SECOND:** Press **Enter** on your computer.
5. **Do NOT unplug DC power or Micro-USB** while the exploit runs (~2–4 minutes). Under the hood, `modules/main.py` automatically:
   - Loads `brom-payload/build/payload.bin` into BootROM
   - Verifies `device_type_id == A1Z88NGR2BK6A2` (`crown`), checks GPT and `boot0`
   - Clears the `boot0` header temporarily (so any interrupted run drops back into BROM automatically without re-shorting)
   - Zeroes RPMB to permit bootloader downgrade
   - Flashes `tz.img` → `tee2`, unlocked `lk.bin` → `lk`, `crown-kaeru.bin` → `expdb`, `tee-payload.bin` → `tee1`, and downgraded `preloader.img` → `boot0` *(which also unlocks the full **2 GB physical RAM**!)*
   - Writes `force_fastboot` to `MISC`, waits 5 seconds, and prints **`Reboot to unlocked fastboot`**

> [!NOTE]
> **If you are retrying after an interrupted run:** `main.py` may pause once with `rpmb looks broken (i.e. you're retrying the exploit); if this is expected press enter, otherwise terminate with Ctrl+C`. Only press Enter if you know you are intentionally retrying.

### Step 5.3 — Flash TWRP `3.7.0_9-0` from Unlocked Fastboot
Wait ~5 seconds after **`Reboot to unlocked fastboot`** (still no screen needed — unlocked fastboot enumerates automatically over USB), then run:

**On macOS:**
```bash
./fastboot-step-macos.sh
```

**On Linux:**
```bash
sudo ./fastboot-step.sh
```

`fastboot-step-macos.sh` verifies `unlock_status: true` (aborting if locked), flashes `bin/twrp.img` to both **`recovery`** and **`swdl`**, and reboots into TWRP recovery.

### Step 5.4 — Verify TWRP Over USB Before Reassembly
Wait ~15–20 seconds after `fastboot reboot recovery`, then run:

```bash
adb devices -l                      # should show: <serial> recovery ... product:omni_crown
adb shell getprop ro.twrp.version   # must print: 3.7.0_9-0
```

Once you see `3.7.0_9-0`, **your bootloader unlock and custom recovery installation are complete!**

---

## 6. Reassembly & Verification

1. **Unplug DC barrel power and Micro-USB** before touching the boards.
2. Seat the **Main Logic Board (`MLB`)** back into the white front chassis with the **4 silver EMI shields facing UP**.
3. Reconnect every ribbon cable cleanly (lift ZIF latch → slide straight in until flush → close latch → replace fabric tape):
   - **`CROWN LCM FPC`** (display)
   - **`WTP-C18`** (touchscreen)
   - **Top Camera / Mic flex**
   - **`CROWN IO-MLB` (`J44`)** (MLB end under the 3rd EMI shield; IOB end into the white ZIF socket below the 3.5 mm jack)
4. Plug the **4-wire speaker connector (`J56`)** straight into its socket on the MLB, lower the **black speaker box** into place, and reinstall its perimeter screws.
5. Snap the **rear fabric shell** back onto the white frame (making sure the top-button flex is not pinched), reinstall the base screws, and press the rubber foot back on.
6. **Verify post-reassembly:**
   - **Hold Volume Up (`+`)** while plugging in **DC barrel power** — keep holding until **TWRP `3.7.0_9-0`** lights up on the 8" display!
   - *(Note: Stock Fire OS will **not** boot cleanly once `amonet` v2 is installed — a black screen on a normal boot is expected until you flash LineageOS in Step 3. Always test with **Vol+ = TWRP** or **Vol− = Hacked Fastboot**!)*
   - If the screen stays black even with **Vol+**, or if TWRP shows on screen but disappears from `adb` after ~13 seconds, see **[Troubleshooting](troubleshooting.md)** (covers loose `CROWN IO-MLB` / `CROWN LCM FPC` ribbons and the MT8163 `USB_IDDIG` host-mode drop!).

---

**Next:** [Step 3 — Stock Fire OS Backup, LineageOS 18.1 & Optional GApps →](03-lineageos-and-gapps.md)
