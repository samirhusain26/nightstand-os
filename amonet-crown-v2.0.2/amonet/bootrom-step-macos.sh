#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/modules"

if command -v uv >/dev/null 2>&1; then
    PY_CMD=(uv run --no-project --with pyserial python3 -u -c)
elif python3 -c "import serial" >/dev/null 2>&1; then
    PY_CMD=(python3 -u -c)
else
    echo "Error: either 'uv' (https://docs.astral.sh/uv/) or Python 3 with 'pyserial' ('pip3 install pyserial') is required." >&2
    exit 1
fi

exec "${PY_CMD[@]}" '
import sys, time
import common, main

# 1. Linux /proc does not exist on macOS
if not sys.platform.startswith("linux"):
    main.check_modemmanager = lambda: None

# 2. Strict macOS device filter: wait only for MTK BROM (0e8d:0003)
#    or PWNED preloader (0e8d:2000, manufacturer == "PWNED").
_orig_port_info = common.port_info
def _safe_stock_preloader(port):
    info = _orig_port_info(port)
    if info is None:
        return True
    if info.vid == 0x0e8d and info.pid == 0x0003:
        return False
    if info.vid == 0x0e8d and info.pid == 0x2000 and info.manufacturer == "PWNED":
        return False
    return True

common.stock_preloader = _safe_stock_preloader

# 3. macOS AppleUSBCDC ZLP workaround (same technique as firebreak):
#    MTK BootROM send_data() does not emit a USB Zero-Length Packet (ZLP) after
#    transfers whose length is an exact multiple of 64/512 bytes (such as 0x200
#    for emmc_read and 0x100 for rpmb_read). AppleUSBCDC holds those bytes until
#    a short packet arrives. Appending a 4-byte mem_read (0x5000 @ 0x201000)
#    turns 512 -> 516 bytes and 256 -> 260 bytes, flushing immediately.
PAYLOAD_ADDR = 0x201000
FLUSH_CMD = (
    common.p32_be(0xf00dd00d)
    + common.p32_be(0x5000)
    + common.p32_be(PAYLOAD_ADDR)
    + common.p32_be(4)
)

def _read_exact(dev, n, timeout=10.0):
    buf = bytearray()
    deadline = time.monotonic() + timeout
    while len(buf) < n:
        chunk = dev.dev.read(n - len(buf))
        if chunk:
            buf.extend(chunk)
        elif time.monotonic() >= deadline:
            break
    return bytes(buf)

def _emmc_read_macos(self, idx):
    cmd = (
        common.p32_be(0xf00dd00d)
        + common.p32_be(0x1000)
        + common.p32_be(idx)
        + FLUSH_CMD
    )
    self.dev.write(cmd)
    data = _read_exact(self, 0x200 + 4)
    if len(data) != 0x200 + 4:
        raise RuntimeError(f"read fail (got {len(data)} of {0x200 + 4} bytes)")
    return data[:0x200]

def _rpmb_read_macos(self):
    cmd = (
        common.p32_be(0xf00dd00d)
        + common.p32_be(0x2000)
        + FLUSH_CMD
    )
    self.dev.write(cmd)
    data = _read_exact(self, 0x100 + 4)
    if len(data) != 0x100 + 4:
        raise RuntimeError(f"rpmb read fail (got {len(data)} of {0x100 + 4} bytes)")
    return data[:0x100]

def _emmc_write_macos(self, idx, data):
    if len(data) != 0x200:
        raise RuntimeError("data must be 0x200 bytes")
    if self.preloader and self.part == 1:
        raise RuntimeError("refusing to write to boot0 in preloader mode")
    # Send 12-byte header + 512-byte block as one 524-byte write (non-multiple of 64/512)
    frame = (
        common.p32_be(0xf00dd00d)
        + common.p32_be(0x1001)
        + common.p32_be(idx)
        + data
    )
    self.dev.write(frame)
    code = _read_exact(self, 4, timeout=15.0)
    if code != b"\xd0\xd0\xd0\xd0":
        raise RuntimeError(f"device failure (ack={code!r})")

def _rpmb_write_macos(self, data):
    if len(data) != 0x100:
        raise RuntimeError("data must be 0x100 bytes")
    # Send 8-byte header + 256-byte block as one 264-byte write (non-multiple of 64/512)
    frame = common.p32_be(0xf00dd00d) + common.p32_be(0x2001) + data
    self.dev.write(frame)

def _emmc_switch_macos(self, part):
    frame = common.p32_be(0xf00dd00d) + common.p32_be(0x1002) + common.p32_be(part)
    self.dev.write(frame)
    self.part = part
    time.sleep(0.6)

if sys.platform == "darwin":
    common.Device.emmc_read = _emmc_read_macos
    common.Device.rpmb_read = _rpmb_read_macos
    common.Device.emmc_write = _emmc_write_macos
    common.Device.rpmb_write = _rpmb_write_macos
    common.Device.emmc_switch = _emmc_switch_macos

main.main()
'
