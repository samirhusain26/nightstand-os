# amonet-crown-v2.0.2 (Bootloader Unlock & macOS Wrappers)

This directory contains the MediaTek MT8163 bootloader unlock payload (`amonet` v2.0.2) and TWRP `3.7.0_9-0` recovery image for the **Amazon Echo Show 8 (1st Gen, 2019, codename `crown`, model `C7H6N3`)**, together with macOS-compatible wrapper scripts.

## Upstream Credits

- **`amonet` v2 (`crown`) & TWRP `3.7.0_9-0`:** [R0rt1z2](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/) and **k4y0z** (original `amonet` MT8163 BootROM exploit framework).
- **macOS `AppleUSBCDC` ZLP flush workaround (`bootrom-step-macos.sh`):** Adapted from the technique pioneered by [Gamer92000/firebreak](https://github.com/Gamer92000/firebreak).
- **macOS `fastboot -S 512M` sparse bypass (`fastbrick-macos.sh`):** Documented on the [XDA Echo Show 8 unlock thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/post-90798261).

## What Is Included vs. Downloaded Separately

- **Included in git (ready to use for the BROM `TP30` hardware unlock & TWRP flash):**
  - `amonet/bootrom-step.sh` (Linux) and `amonet/bootrom-step-macos.sh` (macOS)
  - `amonet/fastboot-step.sh` (Linux) and `amonet/fastboot-step-macos.sh` (macOS)
  - `amonet/fastbrick.sh` (Linux), `amonet/fastbrick-macos.sh` (macOS), `amonet/fastbrick.ps1` / `fastbrick.bat` (Windows)
  - `amonet/bin/lk.bin`, `preloader.img`, `tz.img`, `crown-kaeru.bin`, `tee-payload.bin`, `twrp.img`
  - `amonet/brom-payload/build/payload.bin` and `amonet/modules/`
- **Not stored in git (only needed for the software-only `fastbrick` path on Fire OS `6574.1` and older):**
  - `amonet/bin/fastbrick.img` (`114,294,812` bytes — exceeds GitHub's 100 MB file size limit). If your unit still runs an unpatched 2024-or-older bootloader, download `amonet-crown-v2.0.2.zip` from the [XDA thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-show-8-1st-gen-2019-crown.4766687/) and place `fastbrick.img` in `amonet/bin/`.

## Usage

Do not run scripts here blindly — follow the step-by-step guides first:

1. [Step 1 — Hardware Check & Choosing Your Unlock Path](../docs/01-unlock-overview.md)
2. [Step 2 — Disassembly & BROM (`TP30`) Hardware Unlock](../docs/02-disassembly-and-brom-unlock.md)
3. [Troubleshooting (USB, BROM, TWRP, and ID-Pin Fix)](../docs/troubleshooting.md)
