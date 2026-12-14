#!/usr/bin/env python3
"""Pretend Govee lights, to try the board with no real light.

They speak Govee's local Wi-Fi protocol the way docs/research/home-control.md section 9.4 lists it:
a scan and a status question are answered, on/off, brightness, colour and white change the light
and are never answered, and anything else is ignored. Every packet is printed with its time.
Standard library only. Nothing here searches the network or sends to anything that did not ask.

    python3 tools/fake_govee_light.py                     three lights, on this computer only
    python3 tools/fake_govee_light.py --reply-to-sender   for an Android emulator on this computer

Light 1 listens on the protocol's own ports (scans 4001, commands 4003). Each further light takes
everything on one port of its own: 4013, 4023 and so on. They do not answer a search: in the app
use "Add by address". From an emulator on this computer that is 10.0.2.2 for light 1 and
10.0.2.2:4013 for light 2.
"""
import argparse
import datetime
import json
import select
import socket
import sys
import time

REPLY_PORT = 4002  # real lights always answer to this port on the asker
MODELS = ["H61A0", "H6066", "H61A0", "H0000"]  # the fourth is a model the board does not know: on and off only
START = [  # on, brightness, (r, g, b), kelvin; the first two are the values in section 9.4
    (1, 100, (139, 0, 255), 0),
    (0, 50, (0, 0, 0), 3400),
    (1, 80, (255, 170, 85), 0),
    (1, 100, (255, 255, 255), 0),
]


def usual_ports(count):
    """Light 1 on the protocol's own ports; each further light takes everything on one port of its own."""
    return [(4001, 4003)] + [(4003 + 10 * k,) for k in range(1, count)]


def whole(value, least, most):
    return type(value) is int and least <= value <= most


def compact(cmd, data):
    return json.dumps({"msg": {"cmd": cmd, "data": data}}, separators=(",", ":")).encode()


class Light:
    def __init__(self, number, ip):
        self.number, self.ip = number, ip
        self.device = "AA:BB:CC:DD:EE:FF:00:%02d" % (10 + number)  # made up
        self.sku = MODELS[(number - 1) % len(MODELS)]
        self.on, self.brightness, self.color, self.kelvin = START[(number - 1) % len(START)]

    def describe(self):
        look = "white %d K" % self.kelvin if self.kelvin else "colour %d,%d,%d" % self.color
        return "%s %d%% %s" % ("on" if self.on else "off", self.brightness, look)

    def hear(self, raw, scans, commands):
        """Returns (what to print, the answer or None). Changes the light when the packet is a valid command."""
        try:
            msg = json.loads(raw)["msg"]
            cmd, data = msg["cmd"], msg["data"]
            said = "%s %s" % (cmd, json.dumps(data, separators=(",", ":")))
        except (ValueError, KeyError, TypeError, RecursionError):
            return "ignored: %d bytes" % len(raw), None
        if not isinstance(data, dict):
            return "ignored: " + said, None
        if cmd == "scan" and scans:
            return "scan, answered", compact("scan", {
                "ip": self.ip, "device": self.device, "sku": self.sku,
                "bleVersionHard": "1.00.00", "bleVersionSoft": "1.00.00",
                "wifiVersionHard": "1.00.00", "wifiVersionSoft": "1.00.00"})
        if cmd == "devStatus" and commands:
            r, g, b = self.color
            return "devStatus, answered: " + self.describe(), compact("devStatus", {
                "onOff": self.on, "brightness": self.brightness, "color": {"r": r, "g": g, "b": b},
                "colorTemInKelvin": self.kelvin})
        value, rgb, kelvin = data.get("value"), data.get("color"), data.get("colorTemInKelvin")
        if not commands:
            return "ignored: " + said, None
        if cmd == "turn" and whole(value, 0, 1):
            self.on = value
        elif cmd == "brightness" and whole(value, 1, 100):
            self.brightness = value
        elif (cmd == "colorwc" and isinstance(rgb, dict) and whole(kelvin, 0, 20000)
              and all(whole(rgb.get(part), 0, 255) for part in "rgb")):
            # White above 0 K is white mode and reports colour 0,0,0; white 0 means the colour counts.
            self.color = (0, 0, 0) if kelvin else (rgb["r"], rgb["g"], rgb["b"])
            self.kelvin = kelvin
        else:
            return "ignored: " + said, None
        return "%s -> %s" % (said, self.describe()), None


class Lights:
    """The lights and their sockets. step() handles what has arrived; main() calls it for ever."""

    def __init__(self, bind="127.0.0.1", count=3, reply_to_sender=False, delay_ms=0, ports=None,
                 reply_port=REPLY_PORT, out=None):
        self.reply_to_sender, self.delay, self.reply_port = reply_to_sender, delay_ms / 1000.0, reply_port
        self.out = out or sys.stdout
        self.lights = [Light(number + 1, bind) for number in range(count)]
        self.sockets, self.owner, self.ports, self.waiting = [], {}, [], []
        try:
            for light, wanted in zip(self.lights, ports or usual_ports(count)):
                bound = []
                for index, port in enumerate(wanted):
                    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                    self.sockets.append(sock)
                    sock.bind((bind, port))
                    alone = len(wanted) == 1
                    self.owner[sock] = (light, alone or index == 0, alone or index == 1)  # takes scans, takes commands
                    bound.append(sock.getsockname()[1])
                self.ports.append(tuple(bound))
        except OSError:
            self.close()
            raise

    def close(self):
        for sock in self.sockets:
            sock.close()

    def step(self, timeout=None):
        """Waits up to timeout seconds (None = as long as it takes) for a packet or a held-back answer, and handles it."""
        due = min((answer[0] for answer in self.waiting), default=None)
        if due is not None:
            until_due = max(0.0, due - time.monotonic())
            timeout = until_due if timeout is None else min(timeout, until_due)
        for sock in select.select(self.sockets, [], [], timeout)[0]:
            raw, sender = sock.recvfrom(4096)
            light, scans, commands = self.owner[sock]
            what, answer = light.hear(raw, scans, commands)
            clock = datetime.datetime.now().strftime("%H:%M:%S.%f")[:-3]
            print("%s light %d (%s) %s  [from %s:%d]" % (clock, light.number, light.sku, what, sender[0], sender[1]),
                  file=self.out, flush=True)
            if answer:
                to = sender if self.reply_to_sender else (sender[0], self.reply_port)
                self.waiting.append((time.monotonic() + self.delay, sock, answer, to))
        now = time.monotonic()
        for answer in [a for a in self.waiting if a[0] <= now]:
            self.waiting.remove(answer)
            answer[1].sendto(answer[2], answer[3])


def parse_args(argv):
    parser = argparse.ArgumentParser(description="Pretend Govee lights, to try the board with no real light.")
    parser.add_argument("--bind", default="127.0.0.1", metavar="ADDRESS",
                        help="address to listen on (default 127.0.0.1: this computer only)")
    parser.add_argument("--lights", type=int, default=3, choices=range(1, 10), metavar="1-9",
                        help="how many lights (default 3; the fourth is a model the board does not know)")
    parser.add_argument("--reply-to-sender", action="store_true",
                        help="answer to the port a question came from, not port 4002 (for an Android emulator)")
    parser.add_argument("--delay", type=int, default=0, metavar="MS", help="hold every answer back this long")
    return parser.parse_args(argv)


def main():
    args = parse_args(sys.argv[1:])
    try:
        lights = Lights(args.bind, args.lights, args.reply_to_sender, args.delay)
    except OSError as error:
        sys.exit("Could not listen on %s: %s. Is another copy already running?" % (args.bind, error))
    print("Pretend Govee lights on %s. Ctrl-C stops them. Answers go to %s." % (
        args.bind, "the port each question came from" if args.reply_to_sender else "port %d of the asker" % REPLY_PORT))
    for light, ports in zip(lights.lights, lights.ports):
        where = args.bind if len(ports) == 2 else "%s:%d" % (args.bind, ports[0])
        print("  light %d  %s  %s  %s  add by address: %s" % (
            light.number, light.sku, light.device,
            "scans %d, commands %d" % ports if len(ports) == 2 else "everything on %d" % ports, where), flush=True)
    try:
        while True:
            lights.step()
    except KeyboardInterrupt:
        pass
    finally:
        lights.close()


if __name__ == "__main__":
    main()
