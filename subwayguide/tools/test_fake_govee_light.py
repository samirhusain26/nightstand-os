"""Checks the pretend Govee lights against docs/research/home-control.md section 9.4.

Run: python3 tools/test_fake_govee_light.py
Everything stays on 127.0.0.1, on ports the system picks.
"""
import io
import json
import socket
import unittest

import fake_govee_light as fake

SCAN = b'{"msg":{"cmd":"scan","data":{"account_topic":"reserve"}}}'
STATUS = b'{"msg":{"cmd":"devStatus","data":{}}}'


def command(cmd, data):
    return json.dumps({"msg": {"cmd": cmd, "data": data}}, separators=(",", ":")).encode()


class FakeLightTest(unittest.TestCase):
    def setUp(self):
        self.board = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)  # stands in for the board's port 4002
        self.board.bind(("127.0.0.1", 0))
        self.board.settimeout(0.2)
        self.asker = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)  # a second socket, like a command sent from any port
        self.asker.bind(("127.0.0.1", 0))
        self.asker.settimeout(0.2)
        self.log = io.StringIO()
        self.lights = self.start()

    def start(self, **options):
        if getattr(self, "lights", None):
            self.lights.close()
        self.lights = fake.Lights(count=2, ports=[(0, 0), (0,)], reply_port=self.board.getsockname()[1],
                                  out=self.log, **options)
        return self.lights

    def tearDown(self):
        self.lights.close()
        self.board.close()
        self.asker.close()

    def send(self, port, raw, sock=None):
        (sock or self.asker).sendto(raw, ("127.0.0.1", port))
        self.lights.step(0.5)

    def answer(self, sock=None):
        try:
            raw, sender = (sock or self.board).recvfrom(4096)
        except socket.timeout:
            return None
        msg = json.loads(raw)["msg"]
        return msg["cmd"], msg["data"], sender

    def status(self, port):
        self.send(port, STATUS)
        cmd, data, _ = self.answer()
        self.assertEqual("devStatus", cmd)
        return data

    def test_binds_to_this_computer_only_unless_told_otherwise(self):
        for sock in self.lights.sockets:
            self.assertEqual("127.0.0.1", sock.getsockname()[0])
        self.assertEqual("127.0.0.1", fake.parse_args([]).bind)
        self.assertEqual([(4001, 4003), (4013,), (4023,)], fake.usual_ports(3))

    def test_a_scan_is_answered_to_the_askers_reply_port(self):
        scan_port, command_port = self.lights.ports[0]
        self.send(scan_port, SCAN)
        cmd, data, sender = self.answer()
        self.assertEqual("scan", cmd)
        self.assertEqual({"ip", "device", "sku", "bleVersionHard", "bleVersionSoft", "wifiVersionHard",
                          "wifiVersionSoft"}, set(data))
        self.assertEqual("H61A0", data["sku"])
        self.assertEqual("127.0.0.1", data["ip"])
        self.assertEqual(scan_port, sender[1])
        self.assertIsNone(self.answer(self.asker), "the answer goes to the reply port, not back to the sender")
        self.send(command_port, SCAN)
        self.assertIsNone(self.answer(), "light 1 takes scans on its scan port only")
        self.send(self.lights.ports[1][0], SCAN)
        cmd, data, _ = self.answer()
        self.assertEqual("H6066", data["sku"], "a light on a port of its own takes scans there")
        self.assertNotEqual(self.lights.lights[0].device, data["device"])

    def test_start_values_are_the_ones_in_section_9_4(self):
        self.assertEqual({"onOff": 1, "brightness": 100, "color": {"r": 139, "g": 0, "b": 255}, "colorTemInKelvin": 0},
                         self.status(self.lights.ports[0][1]))
        self.assertEqual({"onOff": 0, "brightness": 50, "color": {"r": 0, "g": 0, "b": 0}, "colorTemInKelvin": 3400},
                         self.status(self.lights.ports[1][0]))

    def test_commands_change_the_light_and_are_never_answered(self):
        port = self.lights.ports[0][1]
        for raw in (command("turn", {"value": 0}), command("brightness", {"value": 42}),
                    command("colorwc", {"color": {"r": 255, "g": 100, "b": 0}, "colorTemInKelvin": 0})):
            self.send(port, raw)
            self.assertIsNone(self.answer())
            self.assertIsNone(self.answer(self.asker))
        self.assertEqual({"onOff": 0, "brightness": 42, "color": {"r": 255, "g": 100, "b": 0}, "colorTemInKelvin": 0},
                         self.status(port))
        self.send(port, command("colorwc", {"color": {"r": 9, "g": 9, "b": 9}, "colorTemInKelvin": 2700}))
        self.assertEqual({"onOff": 0, "brightness": 42, "color": {"r": 0, "g": 0, "b": 0}, "colorTemInKelvin": 2700},
                         self.status(port), "white above 0 K is white mode and reports colour 0,0,0")
        self.assertEqual(50, self.status(self.lights.ports[1][0])["brightness"], "the other light is untouched")

    def test_anything_but_whole_numbers_in_range_is_ignored(self):
        port = self.lights.ports[0][1]
        before = self.status(port)
        for raw in (command("turn", {"value": 2}), command("turn", {"value": "1"}), command("turn", {"value": True}),
                    command("brightness", {"value": 0}), command("brightness", {"value": 101}),
                    command("brightness", {"value": 1.5}), command("brightness", {"value": "80"}),
                    command("colorwc", {"color": {"r": 256, "g": 0, "b": 0}, "colorTemInKelvin": 0}),
                    command("colorwc", {"color": {"r": 1, "g": 1}, "colorTemInKelvin": 0}),
                    command("colorwc", {"color": {"r": 1, "g": 1, "b": 1}, "colorTemInKelvin": -1}),
                    command("colorwc", {"color": {"r": 1, "g": 1, "b": 1}}),
                    command("ptReal", {"command": ["MwUE"]}),
                    b"", b"\x00\xff\xfe", b"not json", b"[1,2,3]", b'{"msg":"hello"}', b'{"msg":{"cmd":"turn","data":5}}',
                    b'{"msg":{"cmd":"turn"}}'):
            self.send(port, raw)
            self.assertIsNone(self.answer(), raw)
        self.assertEqual(before, self.status(port))

    def test_every_packet_is_logged_with_its_time(self):
        port = self.lights.ports[0][1]
        self.send(port, command("brightness", {"value": 7}))
        self.send(port, b"junk")
        self.send(port, STATUS)
        lines = self.log.getvalue().splitlines()
        self.assertEqual(3, len(lines), lines)
        for line in lines:
            self.assertRegex(line, r"^\d\d:\d\d:\d\d\.\d\d\d ")
        self.assertIn("light 1 (H61A0)", lines[0])
        self.assertIn('brightness {"value":7}', lines[0])
        self.assertIn("ignored", lines[1])
        self.assertIn("devStatus", lines[2])

    def test_reply_to_sender_is_for_an_emulator_behind_its_own_network(self):
        self.start(reply_to_sender=True)
        self.send(self.lights.ports[0][1], STATUS)
        self.assertIsNone(self.answer(), "nothing on the reply port")
        cmd, data, _ = self.answer(self.asker)
        self.assertEqual("devStatus", cmd)

    def test_a_delay_holds_answers_back(self):
        self.start(delay_ms=300)
        self.send(self.lights.ports[0][1], STATUS)
        self.assertIsNone(self.answer(), "not yet")
        self.lights.step(0.6)
        self.assertEqual("devStatus", self.answer()[0])


if __name__ == "__main__":
    unittest.main()
