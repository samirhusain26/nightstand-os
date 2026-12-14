"""Offline tests of the PATH module: saved Port Authority replies and a hand-moved clock. No network."""
import inspect
import itertools
import json
import sys
import threading
import time
import unittest
from collections import OrderedDict
from datetime import datetime, timedelta
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import urlopen
from zoneinfo import ZoneInfo

import path_trains
import serve

SAMPLES = Path(__file__).resolve().parents[1] / "docs" / "qa" / "path-samples"
FRI = "ridepath-2026-12-11T2015-fri-evening.json"        # a weekday evening, all four day lines
SAT_EARLY = "ridepath-2026-12-12T0743-sat-morning.json"  # a weekend morning, trains via Hoboken
SAT = "ridepath-2026-12-12T0908-sat-morning.json"        # the same, with a 5-digit time stamp and "0 min" trains
ALERTS_EARLY = "alerts-2026-12-12T0743-sat-morning.json"
ALERTS = "alerts-2026-12-12T0908-sat-morning.json"
PLAN_MON = "tripplanner-2026-12-14T0800-mon-morning.json"  # Newport to 23rd Street, asked for Monday 08:00
PLAN_SAT = "tripplanner-2026-12-12T0800-sat-morning.json"
PLAN_TUE = "tripplanner-2026-12-15T0030-tue-night.json"
# Answers to the question the service itself asks (a station to one of its terminals), Saturday 09:46.
PLAN_NEWPORT = "tripplanner-2026-12-12T0946-sat-morning-newport-33st.json"
PLAN_GROVE = "tripplanner-2026-12-12T0946-sat-morning-grove-st-newark.json"
PLAN_HOBOKEN = "tripplanner-2026-12-12T0947-sat-morning-hoboken-journal-sq.json"
NEW_YORK = ZoneInfo("America/New_York")
STATION = {entry["code"]: entry for entry in path_trains.DIRECTORY["stations"]}


def sample(name):
    return (SAMPLES / name).read_bytes()


def at(text):
    """Epoch seconds of a New York wall time; every sample is from December, when New York is UTC-5."""
    return datetime.fromisoformat(text + "-05:00").timestamp()


def clocks(rows):
    return [datetime.fromtimestamp(row["time"], NEW_YORK).strftime("%H:%M:%S") for row in rows]


def rewritten(name, change):
    """A saved live file with every train passed through change(station code, direction label, message)."""
    data = json.loads(sample(name))
    for station in data["results"]:
        for destination in station["destinations"]:
            for message in destination["messages"]:
                change(station["consideredStation"], destination["label"], message)
    return json.dumps(data).encode()


class PathCase(unittest.TestCase):
    """The Port Authority is self.answers (address prefix -> bytes or an error); the clock is self.clock."""

    def setUp(self):
        self.clock = at("2026-12-11T20:15:17")  # the moment the Friday file was fetched
        self.answers = {path_trains._LIVE_URL: sample(FRI)}
        self.asked = []
        self.jobs = []
        self.patch(path_trains, "_fetch", side_effect=self.fetch)
        self.patch(path_trains, "_in_background", side_effect=lambda job, *args: job(*args))
        self.patch(path_trains, "_live", path_trains._LiveFile())
        self.patch(path_trains, "_ids", itertools.count(1))
        self.patch(path_trains, "_seen", {})
        for cache in (path_trains._alerts, path_trains._planner):
            self.patch(cache, "entries", OrderedDict())
            self.patch(cache, "busy", 0)  # a read an earlier test asked for and never ran
            self.patch(cache.pool, "submit", side_effect=lambda job, *args: self.jobs.append((job, args)))
        self.patch(path_trains.time, "time", side_effect=lambda: self.clock)
        self.patch(path_trains.time, "monotonic", side_effect=lambda: self.clock)

    def patch(self, target, name, *args, **kwargs):
        patcher = patch.object(target, name, *args, **kwargs)
        self.addCleanup(patcher.stop)
        return patcher.start()

    def fetch(self, url, accept, limit):
        self.asked.append(url)
        self.assertEqual(accept, "application/json")
        for prefix, body in self.answers.items():
            if url.startswith(prefix):
                if isinstance(body, Exception):
                    raise body
                return body
        raise OSError("offline")

    def settle(self):
        """Run the alert and trip-planner reads a board asked for; the next board sees their answers."""
        jobs, self.jobs[:] = list(self.jobs), []
        for job, args in jobs:
            job(*args)

    def board(self, code, direction, terminal=None):
        return path_trains.board(STATION[code], direction, STATION[terminal]["id"] if terminal else None)

    def trains(self, code, direction, terminal=None):
        return self.board(code, direction, terminal)["arrivals"]

    def requests(self, address):
        return [url for url in self.asked if url.startswith(address)]


class StationListTests(unittest.TestCase):
    def test_thirteen_stations_whose_ids_cannot_clash_with_the_subway(self):
        subway = {s["id"] for s in json.loads(serve.CATALOG.read_text(encoding="utf-8"))["stations"]}
        ids = [entry["id"] for entry in path_trains.DIRECTORY["stations"]]
        self.assertEqual(len(ids), 13)
        self.assertEqual(len(set(ids)), 13)
        self.assertEqual(set(ids), set(path_trains.STATIONS))
        for station_id in ids:
            self.assertNotIn(station_id, subway)
            self.assertFalse(station_id.endswith(("N", "S")), station_id)
        self.assertEqual(STATION["NEW"]["id"], "26732")  # the research checked this one in the timetable file

    def test_every_entry_passes_the_apps_directory_rule(self):
        for entry in path_trains.DIRECTORY["stations"]:
            with self.subTest(station=entry["name"]):
                self.assertTrue(entry["id"] and entry["name"] and entry["area"])
                self.assertEqual(entry["routes"], ["PATH"])
                self.assertEqual(list(entry["routeDirections"]), ["PATH"])
                self.assertTrue(entry["routeDirections"]["PATH"])
                platforms = {p["stop_id"]: p["direction"] for p in entry["platforms"]}
                for direction in entry["routeDirections"]["PATH"]:
                    self.assertIn(direction, ("N", "S"))
                    self.assertTrue(entry["directions"][direction])
                    self.assertEqual(platforms[entry["id"] + direction], direction)
                    self.assertTrue(entry["terminals"][direction])
                self.assertEqual(set(entry["directions"]), set(entry["routeDirections"]["PATH"]))
                self.assertTrue(40.4 <= entry["lat"] <= 41.1 and -74.3 <= entry["lon"] <= -73.6)
                self.assertTrue(entry["colors"])

    def test_directions_and_terminals_come_from_the_lines(self):
        ids = lambda *codes: [STATION[code]["id"] for code in codes]
        self.assertEqual(STATION["NEW"]["directions"], {"N": "New York", "S": "New Jersey"})
        self.assertEqual(STATION["NEW"]["terminals"], {"N": ids("33S", "WTC"), "S": ids("JSQ", "HOB")})
        self.assertEqual(STATION["NWK"]["terminals"], {"N": ids("WTC")})
        self.assertEqual(STATION["33S"]["terminals"], {"S": ids("JSQ", "HOB")})
        self.assertEqual(STATION["HOB"]["terminals"], {"N": ids("WTC", "33S"), "S": ids("JSQ")})
        self.assertEqual(STATION["NEW"]["colors"], ["FF9900", "65C100"])
        self.assertEqual(STATION["CHR"]["colors"], ["FF9900", "4D92FB"])

    def test_the_five_lines_list_station_ids(self):
        lines = path_trains.DIRECTORY["lines"]
        self.assertEqual([line["colors"] for line in lines],
                         [["D93A30"], ["FF9900"], ["65C100"], ["4D92FB"], ["4D92FB", "FF9900"]])
        for line in lines:
            self.assertTrue(line["name"])
            self.assertTrue(set(line["stops"]) <= set(path_trains.STATIONS))
        self.assertEqual(lines[2]["stops"], [STATION[code]["id"] for code in ("HOB", "NEW", "EXP", "WTC")])
        self.assertEqual(lines[4]["name"], "Journal Square – 33 St via Hoboken")

    def test_nothing_is_chosen_for_anyone(self):
        """No station, direction or terminal is built in: a board is only ever what the caller names."""
        parameters = inspect.signature(path_trains.board).parameters
        self.assertEqual(list(parameters), ["station", "direction", "terminal"])
        self.assertIs(parameters["station"].default, inspect.Parameter.empty)
        self.assertIs(parameters["direction"].default, inspect.Parameter.empty)
        self.assertIsNone(parameters["terminal"].default)
        keys = {"id", "code", "name", "area", "lat", "lon", "routes", "directions", "routeDirections", "platforms",
                "terminals", "colors"}
        self.assertEqual({key for entry in path_trains.DIRECTORY["stations"] for key in entry}, keys)


class ParseTests(unittest.TestCase):
    def test_every_saved_live_file_parses(self):
        for name, trains in ((FRI, 52), (SAT_EARLY, 43), (SAT, 47)):
            with self.subTest(file=name):
                parsed = path_trains._parse_live(sample(name))
                self.assertEqual({code for code, _ in parsed["blocks"]}, set(STATION))
                self.assertEqual(sum(len(block) for block in parsed["blocks"].values()), trains)
        self.assertEqual(path_trains._parse_live(sample(SAT))["stamp"], at("2026-12-12T09:07:00.69008"))

    def test_a_stamp_with_five_or_six_decimal_digits(self):
        blocks = path_trains._parse_live(sample(SAT))["blocks"]
        self.assertEqual(blocks["HAR", "N"][0]["updated"], at("2026-12-12T09:07:00.69008"))
        self.assertEqual(blocks["NWK", "N"][0]["updated"], at("2026-12-12T09:06:30.691144"))
        self.assertEqual(blocks["NWK", "N"][0]["time"], int(at("2026-12-12T09:06:30.691144") + 209))

    def test_numbers_may_be_text_or_numbers(self):
        text = path_trains._parse_live(sample(SAT))["blocks"]
        for kind in (int, float):
            def as_number(code, label, message, kind=kind):
                message["secondsToArrival"] = kind(message["secondsToArrival"])
            self.assertEqual(path_trains._parse_live(rewritten(SAT, as_number))["blocks"], text)

    def test_a_stamp_without_a_zone_is_new_york_time(self):
        def no_zone(code, label, message):
            message["lastUpdated"] = message["lastUpdated"][:-6]
        self.assertEqual(path_trains._parse_live(rewritten(SAT, no_zone))["blocks"],
                         path_trains._parse_live(sample(SAT))["blocks"])

    def test_stray_control_characters_and_a_byte_order_mark(self):
        clean = sample(SAT)
        dirty = (b"\xef\xbb\xbf\x00" + clean.replace(b'"World Trade Center"', b'"World Trade\x1f\n Center"', 3)
                 .replace(b'{"consideredStation"', b'\x01{"consideredStation"', 2) + b"\x00\x1a")
        self.assertNotEqual(dirty, clean)
        self.assertEqual(path_trains._parse_live(dirty)["blocks"], path_trains._parse_live(clean)["blocks"])

    def test_one_bad_entry_is_skipped_and_the_rest_kept(self):
        data = json.loads(sample(SAT))
        data["results"][0]["destinations"][0]["messages"][0]["secondsToArrival"] = "soon"   # Newark: 2 trains, 1 kept
        data["results"][1]["destinations"][0]["messages"][0]["lastUpdated"] = "yesterday"   # Harrison toward NJ: gone
        del data["results"][2]["destinations"][0]["messages"][0]["target"]                  # Journal Square: 1 gone
        data["results"][3] = None                                                           # Grove St: 4 gone
        data["results"][4]["destinations"].append({"label": "Sideways", "messages": [{}]})
        data["results"].append({"consideredStation": "NEW"})
        parsed = path_trains._parse_live(json.dumps(data).encode())
        self.assertEqual(sum(len(block) for block in parsed["blocks"].values()), 47 - 7)
        self.assertEqual(len(parsed["blocks"]["NWK", "N"]), 1)

    def test_absurd_numbers_are_skipped(self):
        """One wild value must not reach the clock arithmetic that every board at that station runs."""
        data = json.loads(sample(SAT))
        late = data["results"][11]["destinations"][1]["messages"]  # 23 St toward New York
        self.assertEqual(data["results"][11]["consideredStation"], "23S")
        late[0]["secondsToArrival"] = "1e15"
        late[1]["lastUpdated"] = "9999-12-31T23:59:59.999999-05:00"
        data["results"][0]["destinations"][0]["messages"][0]["lastUpdated"] = "0001-01-01T00:00:00-05:00"
        data["results"][0]["destinations"][0]["messages"][1]["secondsToArrival"] = "86400"
        parsed = path_trains._parse_live(json.dumps(data).encode())
        self.assertEqual(sum(len(block) for block in parsed["blocks"].values()), 47 - 4)
        self.assertNotIn(("23S", "N"), parsed["blocks"])
        self.assertEqual(parsed["stamp"], at("2026-12-12T09:07:00.69008"))

    def test_an_empty_or_broken_file_is_refused(self):
        whole = sample(SAT)
        for raw in (b"", b"{}", b'{"results": []}', b'{"results": null}', b"[]", b"<html>Busy</html>",
                    whole[:len(whole) // 2], b'{"results": [{"consideredStation": "NEW", "destinations": []}]}'):
            with self.subTest(raw=raw[:30]):
                with self.assertRaises(ValueError):
                    path_trains._parse_live(raw)


class ArrivalTests(PathCase):
    def test_arrival_counts_from_the_entrys_own_update_time(self):
        expected = int(at("2026-12-11T20:14:24.593967") + 358)  # its own stamp, not the clock
        self.assertEqual(self.trains("NEW", "N", "33S")[0]["time"], expected)
        self.clock += 43
        self.assertEqual(self.trains("NEW", "N", "33S")[0]["time"], expected)
        self.assertEqual(clocks(self.trains("NEW", "N", "33S"))[0], "20:20:22")

    def test_a_terminal_lists_two_trains_per_line(self):
        rows = self.trains("33S", "S")
        self.assertEqual(clocks(rows), ["20:18:00", "20:22:00", "20:30:00", "20:32:00"])
        self.assertEqual([row["destination"] for row in rows], ["Journal Square", "Hoboken"] * 2)
        self.assertEqual([row["colors"] for row in rows], [["FF9900"], ["4D92FB"]] * 2)

    def test_a_row_names_its_terminal_for_the_apps_destination_filter(self):
        row = self.trains("NEW", "N", "33S")[0]
        self.assertEqual((row["destination"], row["terminalId"], row["terminalName"]),
                         ("33 St", STATION["33S"]["id"], "33 St"))
        self.assertNotIn("route", row)  # the app then takes the line it asked for

    def test_the_via_hoboken_form(self):
        self.answers[path_trains._LIVE_URL] = sample(SAT)
        self.clock = at("2026-12-12T09:08:12")
        rows = self.trains("NEW", "N")
        self.assertEqual(clocks(rows), ["09:14:30", "09:27:41"])
        for row in rows:
            self.assertEqual(row["destination"], "33 St via Hoboken")
            self.assertEqual((row["terminalId"], row["terminalName"]), (STATION["33S"]["id"], "33 St"))
            self.assertEqual(row["colors"], ["4D92FB", "FF9900"])
            self.assertEqual(row["onward"], STATION["HOB"]["id"] + "N")
        self.assertEqual(rows[0]["onwardTimes"][:2], [rows[0]["time"] + 450, rows[0]["time"] + 990])

    def test_trains_that_have_left_are_dropped(self):
        self.answers[path_trains._LIVE_URL] = sample(SAT)
        self.clock = at("2026-12-12T09:08:12")
        rows = self.trains("JSQ", "N")  # its first train left at 09:06:20 ("0 min")
        self.assertEqual(clocks(rows), ["09:19:59", "09:22:41", "09:42:41"])
        self.assertTrue(all(row["time"] >= self.clock for row in rows))

    def test_the_terminal_filter(self):
        every = self.trains("NEW", "N")
        self.assertEqual(clocks(every), ["20:17:57", "20:20:22", "20:28:59", "20:31:59", "20:43:59"])
        self.assertEqual([row["terminalName"] for row in every],
                         ["World Trade Center", "33 St", "World Trade Center", "33 St", "33 St"])
        self.assertEqual(clocks(self.trains("NEW", "N", "WTC")), ["20:17:57", "20:28:59"])
        self.assertEqual({row["terminalId"] for row in self.trains("NEW", "N", "WTC")}, {STATION["WTC"]["id"]})

    def test_a_train_to_an_unknown_place_is_listed_under_its_own_name(self):
        def elsewhere(code, label, message):
            if code == "NEW" and message["target"] == "WTC":
                message.update(target="XYZ", headSign="Somewhere New", lineColor="123456")
        self.answers[path_trains._LIVE_URL] = rewritten(FRI, elsewhere)
        row = next(row for row in self.trains("NEW", "N") if row["destination"] == "Somewhere New")
        self.assertEqual((clocks([row]), row["terminalId"], row["terminalName"], row["colors"], row["onwardStops"]),
                         (["20:17:57"], "", "", ["123456"], []))
        self.assertTrue(row["id"])
        self.assertNotIn("Somewhere New", [r["destination"] for r in self.trains("NEW", "N", "33S")])


class LaterTrainsTests(PathCase):
    def test_later_trains_come_from_stations_up_the_line(self):
        # Newport's own block lists one 33 St train; Journal Square's two are 8 minutes up the line.
        self.assertEqual(clocks(self.trains("NEW", "N", "33S")), ["20:20:22", "20:31:59", "20:43:59"])

    def test_a_train_already_listed_is_not_added_again(self):
        own = int(at("2026-12-11T20:14:24.593967") + 358)
        from_grove_st = int(at("2026-12-11T20:14:14.345126") + 159) + 240
        self.assertLess(abs(own - from_grove_st), 90)
        times = [row["time"] for row in self.trains("NEW", "N", "33S")]
        self.assertIn(own, times)
        self.assertNotIn(from_grove_st, times)

    def test_a_train_the_file_left_out_is_filled_in(self):
        self.answers[path_trains._LIVE_URL] = sample(SAT)
        self.clock = at("2026-12-12T09:08:12")
        # Grove St toward New York lists two 33 St trains and no WTC train; Journal Square, 4 minutes back, lists two.
        self.assertEqual(clocks(self.trains("GRV", "N", "WTC")), ["09:26:41", "09:46:41"])

    def test_two_lines_to_one_terminal_are_both_kept(self):
        rows = self.trains("CHR", "N")
        self.assertEqual(clocks(rows),
                         ["20:16:06", "20:20:36", "20:28:22", "20:30:59", "20:39:59", "20:40:59", "20:51:59"])
        self.assertEqual([row["colors"][0] for row in rows],
                         ["FF9900", "4D92FB", "FF9900", "4D92FB", "FF9900", "4D92FB", "FF9900"])

    def test_stops_ahead_carry_times(self):
        row = self.trains("NEW", "N", "33S")[0]
        ahead = [STATION[code]["id"] + "N" for code in ("CHR", "09S", "14S", "23S", "33S")]
        self.assertEqual(row["onward"], ahead[0])
        self.assertEqual(row["onwardStops"], ahead)
        self.assertEqual(row["onwardTimes"], [row["time"] + seconds for seconds in (480, 570, 660, 750, 900)])

    def test_a_far_estimate_of_a_known_train_is_not_a_second_train(self):
        """Harrison to Journal Square takes 9 to 14 minutes by the timetable, so an estimate from there is rough."""
        def late(code, label, message):  # Harrison's train, worked out for Journal Square, lands 150 s after its own
            if code == "HAR" and label == "ToNY":
                message["secondsToArrival"] = "1631"
        self.answers[path_trains._LIVE_URL] = rewritten(SAT, late)
        self.clock = at("2026-12-12T09:08:12")
        self.assertEqual(clocks(self.trains("JSQ", "N", "WTC")), ["09:22:41", "09:42:41"])

    def test_a_terminal_has_no_trains_in_the_direction_it_ends(self):
        self.assertEqual(self.trains("33S", "N"), [])
        self.clock = at("2026-12-11T20:30:00")  # and no question to the trip planner once live times are missing
        reply = self.board("33S", "N")
        self.settle()
        self.assertEqual((reply["status"], reply["arrivals"]), ("stale", []))
        self.assertEqual(self.requests(path_trains._PLANNER_URL), [])


class FreshnessTests(PathCase):
    def test_a_live_reply_renews_feed_time(self):
        reply = self.board("NEW", "N", "33S")
        self.assertEqual((reply["status"], reply["feedTime"], reply["scheduled"], reply["noticesReady"]),
                         ("ok", int(self.clock), False, True))
        self.assertIsNone(reply["alert"])
        own, later = reply["arrivals"][:2]
        self.assertEqual(own["validUntil"], int(at("2026-12-11T20:14:24.593967")) + 240)
        self.assertEqual(later["validUntil"], int(at("2026-12-11T20:13:59.596213")) + 240)  # Journal Square's stamp

    def test_entries_older_than_four_minutes_are_not_live(self):
        self.board("NEW", "N")
        self.answers.clear()  # the Port Authority stops answering
        updated = at("2026-12-11T20:14:24.593967")
        self.clock = updated + 240
        reply = self.board("NEW", "N")
        self.assertEqual((reply["status"], reply["scheduled"]), ("ok", False))
        self.clock = updated + 241
        reply = self.board("NEW", "N")
        self.assertFalse(reply["status"] == "ok" and not reply["scheduled"])
        self.assertFalse(any(row["id"] for row in reply["arrivals"]))

    def test_a_frozen_file_is_not_live_even_though_it_is_read(self):
        self.clock = at("2026-12-11T20:25:00")  # the file is still served, its times stopped at 20:14
        reply = self.board("NEW", "N")
        self.assertFalse(reply["status"] == "ok" and not reply["scheduled"])
        self.assertEqual(self.requests(path_trains._LIVE_URL), [path_trains._LIVE_URL])

    def test_a_station_with_no_trains_listed_is_live_while_the_file_is(self):
        def none_at_harrison(code, label, message):
            if code == "HAR":
                message["lastUpdated"] = "never"
        self.answers[path_trains._LIVE_URL] = rewritten(FRI, none_at_harrison)
        reply = self.board("HAR", "S")  # its Newark trains are then worked out from Journal Square and beyond
        self.assertEqual((reply["status"], reply["scheduled"], reply["feedTime"]), ("ok", False, int(self.clock)))
        self.assertEqual(clocks(reply["arrivals"]), ["20:26:54", "20:36:12", "20:46:00", "20:56:00"])

    def test_a_stamp_far_in_the_future_is_not_trusted(self):
        self.clock = at("2026-12-11T20:12:00")  # the Echo's clock is two minutes behind the file
        reply = self.board("NEW", "N")
        self.assertFalse(reply["status"] == "ok" and not reply["scheduled"])


class ReaderTests(PathCase):
    def test_reads_at_most_once_in_thirty_seconds(self):
        start = self.clock
        for seconds in (0, 10, 29):
            self.clock = start + seconds
            self.board("NEW", "N")
            self.board("33S", "S")
        self.assertEqual(len(self.requests(path_trains._LIVE_URL)), 1)
        self.clock = start + 30
        self.board("NEW", "N")
        self.assertEqual(len(self.requests(path_trains._LIVE_URL)), 2)

    def test_one_failed_read_keeps_live_times(self):
        start = self.clock
        before = clocks(self.trains("NEW", "N"))
        self.answers[path_trains._LIVE_URL] = TimeoutError("slow Wi-Fi")
        self.clock = start + 30
        reply = self.board("NEW", "N")
        self.assertEqual((reply["status"], reply["scheduled"], reply["feedTime"]), ("ok", False, int(self.clock)))
        self.assertEqual(clocks(reply["arrivals"]), before)
        self.assertTrue(all(row["id"] for row in reply["arrivals"]))
        self.clock = start + 59
        self.board("NEW", "N")
        self.assertEqual(len(self.requests(path_trains._LIVE_URL)), 2)  # the failed one counts toward the 30 s
        self.clock = start + 60
        self.board("NEW", "N")
        self.assertEqual(len(self.requests(path_trains._LIVE_URL)), 3)

    def test_a_broken_file_keeps_the_last_good_read(self):
        before = clocks(self.trains("NEW", "N"))
        self.answers[path_trains._LIVE_URL] = b"<html>Busy</html>"
        self.clock += 30
        self.assertEqual(clocks(self.trains("NEW", "N")), before)

    def test_an_older_copy_does_not_replace_a_newer_one(self):
        self.answers[path_trains._LIVE_URL] = sample(SAT)
        self.clock = at("2026-12-12T09:08:12")
        before = clocks(self.trains("NEW", "N"))
        self.answers[path_trains._LIVE_URL] = sample(SAT_EARLY)  # a cache somewhere hands out the 07:43 file
        self.clock += 30
        reply = self.board("NEW", "N")
        self.assertEqual((reply["status"], reply["scheduled"], clocks(reply["arrivals"])), ("ok", False, before))
        self.assertEqual(len(self.requests(path_trains._LIVE_URL)), 2)

    def test_nothing_read_yet_is_unavailable(self):
        self.answers.clear()
        reply = self.board("NEW", "N")
        self.assertEqual((reply["status"], reply["feedTime"], reply["arrivals"], reply["scheduled"]),
                         ("unavailable", None, [], False))
        self.assertTrue(reply["noticesReady"])

    def test_after_a_long_pause_the_first_board_waits_for_a_fresh_read(self):
        """Nobody asks while the Bedside clock shows. Coming back must not flash "Arrivals delayed" or ask for a
        timetable just because the last read is ten minutes old."""
        self.board("NEW", "N")
        threads = []

        def soon(job, *args):  # a real read takes a moment
            threads.append(threading.Thread(target=lambda: (time.sleep(0.05), job(*args)), daemon=True))
            threads[-1].start()

        def ten_minutes_on(code, label, message):
            stamp = datetime.fromisoformat(message["lastUpdated"]) + timedelta(minutes=10)
            message["lastUpdated"] = stamp.isoformat()

        self.addCleanup(lambda: [thread.join() for thread in threads])
        self.patch(path_trains, "_in_background", side_effect=soon)
        self.answers[path_trains._LIVE_URL] = rewritten(FRI, ten_minutes_on)
        self.clock += 600
        reply = self.board("NEW", "N")
        self.assertEqual((reply["status"], reply["scheduled"]), ("ok", False))
        self.assertEqual(clocks(reply["arrivals"])[0], "20:27:57")
        self.settle()
        self.assertEqual(self.requests(path_trains._PLANNER_URL), [])

    def test_only_a_caller_with_nothing_to_show_waits(self):
        held, threads = threading.Event(), []

        def slow(job, *args):  # a read that has not come back yet
            threads.append(threading.Thread(target=lambda: (held.wait(10), job(*args)), daemon=True))
            threads[-1].start()

        self.addCleanup(lambda: (held.set(), [thread.join() for thread in threads]))  # before the stand-ins go
        self.patch(path_trains, "_in_background", side_effect=slow)
        self.patch(path_trains, "_FIRST_WAIT", 0.05)
        started = time.perf_counter()
        self.assertEqual(self.board("NEW", "N")["status"], "unavailable")  # waited its 0.05 s; the read is still out
        self.assertGreaterEqual(time.perf_counter() - started, 0.04)
        held.set()
        threads[0].join()
        held.clear()
        self.patch(path_trains, "_FIRST_WAIT", 30)
        self.clock += 30
        started = time.perf_counter()
        self.assertEqual(self.board("NEW", "N")["status"], "ok")  # a new read starts and nobody waits for it
        self.assertLess(time.perf_counter() - started, 5)
        self.assertEqual(len(threads), 2)


class OvernightTests(PathCase):
    """9 St and 23 St are closed from midnight to 5 am; trains run through without stopping."""

    def setUp(self):
        super().setUp()
        back = timedelta(hours=8, minutes=7)  # the 09:08 file re-stamped to 01:01

        def earlier(code, label, message):
            message["lastUpdated"] = (datetime.fromisoformat(message["lastUpdated"]) - back).isoformat()

        self.night = rewritten(SAT, earlier)
        self.answers[path_trains._LIVE_URL] = sample(SAT)
        self.clock = at("2026-12-12T09:08:12")

    def test_no_train_is_worked_out_for_a_closed_station(self):
        self.assertEqual(clocks(self.trains("23S", "N")), ["09:09:11", "09:34:29", "09:48:11"])
        self.setUp()
        self.answers[path_trains._LIVE_URL] = self.night
        self.clock = at("2026-12-12T01:01:12")
        self.assertEqual(clocks(self.trains("23S", "N")), ["01:02:11", "01:27:29"])  # its own entries only
        self.assertEqual(clocks(self.trains("09S", "N")), ["01:25:00", "01:38:11"])
        self.assertEqual(clocks(self.trains("14S", "N")), ["01:26:30", "01:39:41"])  # an open station: one later train

    def test_closed_stations_are_not_stops_ahead(self):
        self.answers[path_trains._LIVE_URL] = self.night
        self.clock = at("2026-12-12T01:01:12")
        row = self.trains("CHR", "N")[0]
        self.assertEqual(clocks([row]), ["01:23:10"])
        self.assertEqual(row["onwardStops"], [STATION["14S"]["id"] + "N", STATION["33S"]["id"] + "N"])
        self.assertEqual(row["onwardTimes"], [row["time"] + 180, row["time"] + 420])


class NoZoneTests(PathCase):
    """PATH is the service's first use of time-zone data. Without it live times must still work, and nothing may
    stop the module loading, because the subway board loads it too."""

    def setUp(self):
        super().setUp()
        self.patch(path_trains, "_NEW_YORK", None)

    def test_a_missing_zone_does_not_stop_the_module_loading(self):
        self.assertIsNone(path_trains._zone("No/Such_Place"))
        self.assertEqual(str(path_trains._zone()), "America/New_York")

    def test_live_times_need_no_time_zone_data(self):
        reply = self.board("NEW", "N", "33S")
        self.assertEqual((reply["status"], reply["scheduled"]), ("ok", False))
        self.assertEqual(clocks(reply["arrivals"]), ["20:20:22", "20:31:59", "20:43:59"])

    def test_the_two_night_stations_then_get_only_their_own_trains_at_any_hour(self):
        self.answers[path_trains._LIVE_URL] = sample(SAT)
        self.clock = at("2026-12-12T09:08:12")
        self.assertEqual(clocks(self.trains("23S", "N")), ["09:09:11", "09:34:29"])
        self.assertEqual(self.trains("CHR", "N")[0]["onwardStops"],
                         [STATION["14S"]["id"] + "N", STATION["33S"]["id"] + "N"])
        self.assertEqual(len(self.trains("14S", "N")), 2)

    def test_no_timetable_question_is_sent(self):
        self.answers[path_trains._PLANNER_URL] = sample(PLAN_MON)
        self.clock = at("2026-12-14T07:58:00")
        self.board("NEW", "N", "33S")
        self.settle()
        reply = self.board("NEW", "N", "33S")
        self.assertEqual((reply["status"], reply["arrivals"]), ("stale", []))
        self.assertEqual(self.requests(path_trains._PLANNER_URL), [])

    def test_a_stamp_without_a_zone_cannot_be_read(self):
        with self.assertRaises(ValueError):
            path_trains._epoch("2026-12-12T09:07:00")
        self.assertEqual(path_trains._epoch("2026-12-12T09:07:00-05:00"), at("2026-12-12T09:07:00"))


class TrainIdTests(PathCase):
    def moved(self, seconds):
        def later(code, label, message):
            if code == "33S" and message["secondsToArrival"] == "221":
                message["secondsToArrival"] = str(221 + seconds)
        return rewritten(FRI, later)

    def test_the_id_follows_a_train_between_reads(self):
        first = self.trains("33S", "S")
        ids = [row["id"] for row in first]
        self.assertEqual(len(set(ids)), 4)
        self.assertTrue(all(isinstance(i, str) and i for i in ids))
        self.assertEqual([row["id"] for row in self.trains("33S", "S")], ids)  # the same read again
        self.answers[path_trains._LIVE_URL] = self.moved(60)
        self.clock += 30
        second = self.trains("33S", "S")
        self.assertEqual(clocks(second), ["20:19:00", "20:22:00", "20:30:00", "20:32:00"])
        self.assertEqual([row["id"] for row in second], ids)  # one minute later: the same train
        self.answers[path_trains._LIVE_URL] = self.moved(260)
        self.clock += 30
        third = self.trains("33S", "S")
        self.assertEqual(clocks(third), ["20:22:00", "20:22:20", "20:30:00", "20:32:00"])
        moved = next(row for row in third if clocks([row]) == ["20:22:20"])
        self.assertNotIn(moved["id"], ids)  # 200 s later in one step: treated as another train
        self.assertEqual([row["id"] for row in third if row is not moved], ids[1:])

    def test_a_train_worked_out_from_up_the_line_keeps_its_id_when_its_own_entry_appears(self):
        first = self.trains("NEW", "N", "33S")
        self.assertEqual(clocks(first), ["20:20:22", "20:31:59", "20:43:59"])
        data = json.loads(sample(FRI))
        block = next(d for s in data["results"] if s["consideredStation"] == "NEW"
                     for d in s["destinations"] if d["label"] == "ToNY")
        block["messages"].append(dict(block["messages"][1], secondsToArrival="1075"))  # 20:32:19 in its own block
        self.answers[path_trains._LIVE_URL] = json.dumps(data).encode()
        self.clock += 30
        second = self.trains("NEW", "N", "33S")
        self.assertEqual(clocks(second), ["20:20:22", "20:32:19", "20:43:59"])
        self.assertEqual([row["id"] for row in second], [row["id"] for row in first])

    def test_every_live_train_has_its_own_id(self):
        ids = [row["id"] for row in self.trains("NEW", "N")]
        self.assertEqual(len(set(ids)), 5)
        other = [row["id"] for row in self.trains("33S", "S")]
        self.assertFalse(set(ids) & set(other))

    def test_two_lines_to_one_terminal_do_not_share_ids(self):
        first = self.trains("CHR", "N")
        self.assertEqual(len({row["id"] for row in first}), 7)
        self.assertEqual(clocks(first)[4:6], ["20:39:59", "20:40:59"])
        journal_square, hoboken = first[4], first[5]
        self.assertEqual((journal_square["colors"], hoboken["colors"]), (["FF9900"], ["4D92FB"]))

        def crossing(code, label, message):  # a minute apart, then the Hoboken train is predicted ahead
            if (code, message["secondsToArrival"]) == ("JSQ", "600"):
                message["secondsToArrival"] = "640"
            if (code, message["secondsToArrival"]) == ("HOB", "1085"):
                message["secondsToArrival"] = "1045"
        self.answers[path_trains._LIVE_URL] = rewritten(FRI, crossing)
        self.clock += 30
        second = self.trains("CHR", "N")
        self.assertEqual(clocks(second)[4:6], ["20:40:19", "20:40:39"])
        self.assertEqual([row["colors"] for row in second[4:6]], [["4D92FB"], ["FF9900"]])
        self.assertEqual([row["id"] for row in second[4:6]], [hoboken["id"], journal_square["id"]])


def alerts(change):
    rows = json.loads(sample(ALERTS_EARLY))
    return json.dumps(change(rows) or rows).encode()


def open_newport(rows):
    """The 05:16 Newport incident before its 06:08 "Final Update" was sent, shown as still open."""
    rows[:] = [row for row in rows if row["messageid"] != 107577]
    next(row for row in rows if row["messageid"] == 107574)["state"] = "Open"


NEWPORT_TEXT = ("05:16 AM: All service at Newport temporarily runs from 33 St-bound track. "
                "We will issue an update when trains resume service from their normal tracks.")


class AlertTests(PathCase):
    def alert(self, body):
        self.answers[path_trains._ALERTS_URL] = body
        self.board("NEW", "N")
        self.settle()
        return self.board("NEW", "N")

    def test_finished_incidents_are_not_shown(self):
        for name in (ALERTS_EARLY, ALERTS):
            self.assertIsNone(path_trains._parse_alerts(sample(name)))
        reply = self.alert(sample(ALERTS))
        self.assertIsNone(reply["alert"])
        self.assertEqual(self.requests(path_trains._ALERTS_URL), [path_trains._ALERTS_URL])
        self.assertTrue(path_trains._ALERTS_URL.endswith("/alerts?agency=PATH&hours=8"))

    def test_an_open_incident_is_shown_with_the_leave_time_kept(self):
        reply = self.alert(alerts(open_newport))
        self.assertEqual(reply["alert"], NEWPORT_TEXT)
        self.assertEqual((reply["status"], reply["scheduled"], reply["noticesReady"]), ("ok", False, True))
        self.assertEqual(len(reply["arrivals"]), 5)
        self.assertTrue(all(row["id"] for row in reply["arrivals"]))

    def test_the_newest_message_of_an_incident_decides(self):
        def reopened_then_closed(rows):  # the saved order: opened 05:16, closed by the 06:08 message
            next(row for row in rows if row["messageid"] == 107574)["state"] = "Open"
        self.assertIsNone(path_trains._parse_alerts(alerts(reopened_then_closed)))

        def still_open(rows):
            next(row for row in rows if row["messageid"] == 107577)["state"] = "Open"
        self.assertTrue(path_trains._parse_alerts(alerts(still_open)).startswith("06:08 AM: Trains at Newport"))

        def two_open(rows):  # the newest open incident is the one shown
            for row in rows:
                if row["messageid"] in (107576, 107569):
                    row["state"] = "Open"
        self.assertTrue(path_trains._parse_alerts(alerts(two_open)).startswith("Weekend Service (Sat 12/12"))

    def test_elevator_notices_are_left_out(self):
        def elevator(rows):
            rows[0].update(state="Open", TemplateName="PATH Elevator - GRV - Street to Mezzanine",
                           Subject="Elevator out of service", ebid=1)
        self.assertIsNone(path_trains._parse_alerts(alerts(elevator)))

    def test_long_text_is_cut_at_160(self):
        def long(rows):
            rows[0].update(state="Open", ebid=1, SentMessage="Trains are  delayed.\n\n" + "word " * 80)
        text = path_trains._parse_alerts(alerts(long))
        self.assertEqual(len(text), 160)
        self.assertTrue(text.startswith("Trains are delayed. word word") and text.endswith("…"))

    def test_a_message_without_text_shows_its_subject(self):
        def bare(rows):
            rows[0].update(state="Open", ebid=1, SentMessage="  ", Subject="PATHAlert: delays on all lines")
        self.assertEqual(path_trains._parse_alerts(alerts(bare)), "PATHAlert: delays on all lines")

    def test_a_broken_list_shows_nothing(self):
        for body in (b"", b"<html>Busy</html>", b"{}", b"[null, 7]", b'{"data": "none"}'):
            with self.subTest(body=body):
                self.setUp()
                reply = self.alert(body)
                self.assertIsNone(reply["alert"])
                self.assertEqual(len(reply["arrivals"]), 5)

    def test_the_list_is_read_at_most_every_two_minutes(self):
        self.alert(alerts(open_newport))
        for seconds in (30, 60, 90):
            self.clock += 30
            self.board("NEW", "N")
            self.settle()
        self.assertEqual(len(self.requests(path_trains._ALERTS_URL)), 1)
        self.clock += 30
        self.board("NEW", "N")
        self.settle()
        self.assertEqual(len(self.requests(path_trains._ALERTS_URL)), 2)

    def test_the_strict_switch_is_one_line(self):
        self.patch(path_trains, "_ALERT_HIDES_LEAVE_TIME", True)
        reply = self.alert(alerts(open_newport))
        self.assertEqual((reply["status"], reply["arrivals"], reply["alert"]), ("disrupted", [], NEWPORT_TEXT))
        self.assertTrue(reply["noticesReady"])
        self.assertEqual(self.alert(sample(ALERTS))["status"], "disrupted")  # the list is re-read only after 2 min
        self.clock += 120
        self.assertEqual(self.alert(sample(ALERTS))["status"], "ok")


def plan(*trains):
    """A trip-planner answer in the saved shape: each train is (line name, colours, [(stop name, time), ...])."""
    trips = [{"tripSequence": n, "legs": [{"legSequence": 1, "routeDisplayName": name, "routeColor": colors,
                                           "stops": [{"stopSequence": i, "stopName": stop, "departureTime": when}
                                                     for i, (stop, when) in enumerate(stops, 1)]}]}
             for n, (name, colors, stops) in enumerate(trains, 1)]
    return json.dumps({"errorCode": 0, "httpCode": 200, "succeeded": True, "data": {"trips": trips}}).encode()


class ScheduledTests(PathCase):
    def stale(self, moment):
        """The Friday file is still served, long after its times stopped."""
        self.clock = at(moment)

    def test_the_saved_planner_replies_parse(self):
        monday = path_trains._parse_plan(sample(PLAN_MON), "NEW")
        self.assertEqual([row["time"] for row in monday],
                         [int(at("2026-12-14T08:01:00")) + 240 * n for n in range(10)])
        self.assertEqual({(row["colors"], row["via"]) for row in monday}, {(("FF9900",), False)})
        self.assertEqual(monday[0]["stops"], [("CHR", int(at("2026-12-14T08:09:00"))),
                                              ("09S", int(at("2026-12-14T08:10:30"))),
                                              ("14S", int(at("2026-12-14T08:12:00"))),
                                              ("23S", int(at("2026-12-14T08:13:30")))])
        saturday = path_trains._parse_plan(sample(PLAN_SAT), "NEW")
        self.assertEqual(clocks(saturday), ["08:08:00", "08:48:00", "09:08:00", "09:28:00", "09:48:00",
                                            "10:08:00", "10:18:00", "10:28:00", "10:38:00"])  # not the 09:52 change
        self.assertEqual([row["via"] for row in saturday], [True] * 4 + [False] * 5)
        self.assertEqual(saturday[0]["colors"], ("4D92FB", "FF9900"))
        self.assertEqual(saturday[0]["stops"][0], ("HOB", int(at("2026-12-12T08:15:00"))))
        tuesday = path_trains._parse_plan(sample(PLAN_TUE), "NEW")
        self.assertEqual(clocks(tuesday), ["00:48:00", "01:28:00", "02:08:00", "02:48:00", "03:28:00", "04:08:00"])

    def test_answers_to_the_services_own_questions(self):
        newport = path_trains._parse_plan(sample(PLAN_NEWPORT), "NEW")  # one of its ten trips changes at Hoboken
        self.assertEqual(clocks(newport), ["09:48:00", "10:08:00", "10:18:00", "10:28:00", "10:38:00", "10:48:00",
                                           "10:58:00", "11:08:00", "11:18:00"])
        # The timetable's own ride to each stop ahead is the one the live trains are given.
        self.assertEqual([(stop, when - newport[0]["time"]) for stop, when in newport[0]["stops"]],
                         [("CHR", 480), ("09S", 570), ("14S", 660), ("23S", 750), ("33S", 900)])
        grove = path_trains._parse_plan(sample(PLAN_GROVE), "GRV")
        self.assertEqual([row["time"] for row in grove], [int(at("2026-12-12T09:49:00")) + 1200 * n for n in range(10)])
        self.assertEqual({row["colors"] for row in grove}, {("D93A30",)})
        self.assertEqual(clocks([{"time": when} for _, when in grove[0]["stops"]]),
                         ["09:53:30", "10:04:30", "10:07:00"])
        hoboken = path_trains._parse_plan(sample(PLAN_HOBOKEN), "HOB")  # two trains via Hoboken, then changes only
        self.assertEqual(clocks(hoboken), ["09:59:30", "10:19:30"])
        self.assertEqual({(row["colors"], row["via"]) for row in hoboken}, {(("4D92FB", "FF9900"), True)})
        self.assertEqual([stop for stop, _ in hoboken[0]["stops"]], ["NEW", "GRV", "JSQ"])

    def test_a_new_jersey_bound_timetable_train(self):
        self.answers[path_trains._PLANNER_URL] = sample(PLAN_GROVE)
        self.stale("2026-12-12T09:47:00")
        self.board("GRV", "S", "NWK")
        self.settle()
        reply = self.board("GRV", "S", "NWK")
        self.assertEqual((reply["status"], reply["scheduled"], len(reply["arrivals"])), ("ok", True, 10))
        row = reply["arrivals"][0]
        self.assertEqual((clocks([row]), row["destination"], row["terminalId"], row["colors"], row["id"]),
                         (["09:49:00"], "Newark", STATION["NWK"]["id"], ["D93A30"], ""))
        self.assertEqual(row["onwardStops"], [STATION[code]["id"] + "S" for code in ("JSQ", "HAR", "NWK")])
        self.assertIn("originStation=Grove%20Street&destinationStation=Newark",
                      self.requests(path_trains._PLANNER_URL)[0])

    def test_an_answer_for_another_station_or_with_no_train_is_refused(self):
        for raw, origin in ((sample(PLAN_MON), "GRV"), (b"", "NEW"), (b"{}", "NEW"), (b"<html>", "NEW"),
                            (b'{"succeeded": false, "data": {"trips": []}}', "NEW"), (plan(), "NEW")):
            with self.subTest(raw=raw[:30], origin=origin):
                with self.assertRaises(ValueError):
                    path_trains._parse_plan(raw, origin)

    def test_known_trains_bridge_the_gap(self):
        live = self.board("NEW", "N", "33S")
        self.assertEqual(clocks(live["arrivals"]), ["20:20:22", "20:31:59", "20:43:59"])
        self.answers.clear()  # the Port Authority stops answering: no live file, no timetable either
        self.clock = at("2026-12-11T20:21:00")
        reply = self.board("NEW", "N", "33S")
        self.settle()
        reply = self.board("NEW", "N", "33S")
        self.assertEqual((reply["status"], reply["scheduled"], reply["feedTime"], reply["noticesReady"]),
                         ("ok", True, int(self.clock), True))
        self.assertEqual(clocks(reply["arrivals"]), ["20:31:59", "20:43:59"])
        for row in reply["arrivals"]:
            self.assertEqual(row["id"], "")  # no chime on times that are not live
            self.assertNotIn("validUntil", row)
            self.assertEqual((row["destination"], row["terminalName"]), ("33 St", "33 St"))

    def test_the_timetable_answer_replaces_the_bridge(self):
        self.answers[path_trains._PLANNER_URL] = sample(PLAN_MON)
        self.stale("2026-12-14T07:58:00")
        first = self.board("NEW", "N", "33S")
        self.assertEqual((first["status"], first["arrivals"]), ("stale", []))  # asked, not answered yet
        self.settle()
        reply = self.board("NEW", "N", "33S")
        self.assertEqual((reply["status"], reply["scheduled"], reply["feedTime"]), ("ok", True, int(self.clock)))
        self.assertEqual(clocks(reply["arrivals"]), ["08:%02d:00" % minute for minute in range(1, 38, 4)])
        row = reply["arrivals"][0]
        self.assertEqual((row["id"], row["destination"], row["terminalId"], row["colors"]),
                         ("", "33 St", STATION["33S"]["id"], ["FF9900"]))
        self.assertNotIn("validUntil", row)
        # The saved answer is for a ride to 23rd Street, so its stops end there.
        self.assertEqual(row["onwardStops"], [STATION[code]["id"] + "N" for code in ("CHR", "09S", "14S", "23S")])
        self.assertEqual(clocks([{"time": t} for t in row["onwardTimes"]]),
                         ["08:09:00", "08:10:30", "08:12:00", "08:13:30"])
        self.clock = at("2026-12-14T08:02:00")
        self.assertEqual(clocks(self.trains("NEW", "N", "33S"))[0], "08:05:00")  # the 08:01 has gone

    def test_a_via_hoboken_timetable_train_says_so(self):
        self.answers[path_trains._PLANNER_URL] = sample(PLAN_SAT)
        self.stale("2026-12-12T08:00:00")
        self.board("NEW", "N", "33S")
        self.settle()
        rows = self.trains("NEW", "N", "33S")
        self.assertEqual([row["destination"] for row in rows], ["33 St via Hoboken"] * 4 + ["33 St"] * 5)
        self.assertEqual(rows[0]["colors"], ["4D92FB", "FF9900"])
        self.assertEqual(rows[0]["onward"], STATION["HOB"]["id"] + "N")

    def test_the_planner_is_asked_only_when_live_times_are_missing(self):
        self.answers[path_trains._PLANNER_URL] = sample(PLAN_MON)
        for _ in range(3):
            self.board("NEW", "N")
            self.settle()
            self.clock += 30
        self.assertEqual(self.requests(path_trains._PLANNER_URL), [])
        self.stale("2026-12-14T07:58:00")
        for seconds in (0, 15, 600, 1199):
            self.clock = at("2026-12-14T07:58:00") + seconds
            self.board("NEW", "N")
            self.settle()
        self.assertEqual(len(self.requests(path_trains._PLANNER_URL)), 2)  # one per terminal, one at a time
        self.assertIn("destinationStation=33rd%20Street", self.requests(path_trains._PLANNER_URL)[0])
        self.assertIn("destinationStation=World%20Trade%20Center", self.requests(path_trains._PLANNER_URL)[1])
        for seconds, questions in ((1200, 3), (1215, 4), (1300, 4)):  # each again 20 minutes after its answer
            self.clock = at("2026-12-14T07:58:00") + seconds
            self.board("NEW", "N")
            self.settle()
            self.assertEqual(len(self.requests(path_trains._PLANNER_URL)), questions)

    def test_a_failed_question_is_asked_again_after_five_minutes(self):
        self.stale("2026-12-14T07:58:00")
        for seconds in (0, 15, 299):
            self.clock = at("2026-12-14T07:58:00") + seconds
            self.board("NEW", "N", "33S")
            self.settle()
        self.assertEqual(len(self.requests(path_trains._PLANNER_URL)), 1)
        self.clock = at("2026-12-14T07:58:00") + 300
        self.board("NEW", "N", "33S")
        self.settle()
        self.assertEqual(len(self.requests(path_trains._PLANNER_URL)), 2)

    def test_the_request_names_the_station_and_new_york_time(self):
        self.stale("2026-12-14T08:00:00")
        self.board("NEW", "N", "33S")
        self.settle()
        self.assertEqual(self.requests(path_trains._PLANNER_URL), [
            "https://www.panynj.gov/bin/portauthority/tripplannerapi.json"
            "?dateTime=2026-12-14%2008%3A00%3A00&originStation=Newport&destinationStation=33rd%20Street"])

    def test_nothing_left_to_show_is_stale_with_the_last_update_time(self):
        self.stale("2026-12-12T03:00:00")
        reply = self.board("NEW", "N")
        self.settle()
        reply = self.board("NEW", "N")
        self.assertEqual((reply["status"], reply["arrivals"], reply["scheduled"]), ("stale", [], False))
        self.assertEqual(reply["feedTime"], int(at("2026-12-11T20:14:24.593967")))
        self.assertTrue(reply["noticesReady"])

    def test_a_closed_station_gets_no_timetable_train(self):
        night = ("Journal Square - 33rd Street via Hoboken", "FF9900,4d92fb")
        day = "2026-12-15T0"
        self.answers[path_trains._PLANNER_URL] = plan(
            *[night + ([("23rd Street", "%s%d:08:54" % (day, hour)), ("33rd Street", "%s%d:11:00" % (day, hour))],)
              for hour in (1, 2, 3, 4)],
            night + ([("23rd Street", day + "5:28:54"), ("33rd Street", day + "5:31:00")],))
        self.stale("2026-12-15T00:30:00")
        self.board("23S", "N")
        self.settle()
        self.assertEqual(clocks(self.trains("23S", "N")), ["05:28:54"])

    def test_timetable_stops_ahead_skip_closed_stations(self):
        self.answers[path_trains._PLANNER_URL] = sample(PLAN_TUE)
        self.stale("2026-12-15T00:30:00")
        self.board("NEW", "N", "33S")
        self.settle()
        row = self.trains("NEW", "N", "33S")[0]
        self.assertEqual(clocks([row]), ["00:48:00"])
        self.assertEqual(row["onwardStops"], [STATION[code]["id"] + "N" for code in ("HOB", "CHR", "14S")])


class RouteTests(PathCase):
    def setUp(self):
        super().setUp()
        self.subway = {"id": "116", "name": "125 St", "area": "Manhattan", "lat": 40.816, "lon": -73.96,
                       "routes": ["1"], "directions": {"S": "Downtown"}, "routeDirections": {"1": ["S"]}}
        self.server = serve.BoardServer(("127.0.0.1", 0), {"stations": [self.subway]})
        self.thread = threading.Thread(target=self.server.serve_forever, kwargs={"poll_interval": 0.01})
        self.thread.start()
        self.addCleanup(self.close)
        self.base = "http://127.0.0.1:%s" % self.server.server_port
        self.weather = self.patch(serve, "weather_for", return_value={"kind": "sun"})
        self.notices = self.patch(serve, "notice_states_for", side_effect=AssertionError("PATH asked MTA's notices"))
        self.subway_trains = self.patch(serve, "get_arrivals", side_effect=AssertionError("PATH asked MTA's trains"))

    def close(self):
        self.server.shutdown()
        self.thread.join()
        self.server.server_close()

    def read(self, path):
        with urlopen(self.base + path, timeout=3) as response:
            return json.load(response)

    def refused(self, path):
        with self.assertRaises(HTTPError) as error:
            self.read(path)
        error.exception.close()
        return error.exception.code

    def test_the_station_list_route(self):
        self.assertEqual(self.read("/v1/path/stations"), path_trains.DIRECTORY)
        self.assertEqual(self.asked, [])

    def test_the_subway_directory_does_not_change(self):
        self.assertEqual(self.read("/v1/stations"), {"stations": [self.subway]})

    def test_a_path_board_never_waits_on_mtas_notices(self):
        reply = self.read("/v1/path?station=26732&direction=N")
        self.assertEqual((reply["status"], reply["noticesReady"], reply["scheduled"]), ("ok", True, False))
        self.assertEqual(reply["serverTime"], int(self.clock))
        self.assertEqual(reply["feedTime"], int(self.clock))
        self.assertEqual(reply["weather"], {"kind": "sun"})
        self.assertEqual(clocks(reply["arrivals"]), ["20:17:57", "20:20:22", "20:28:59", "20:31:59", "20:43:59"])
        self.weather.assert_called_once_with(40.72699, -74.03383)
        self.notices.assert_not_called()
        self.subway_trains.assert_not_called()

    def test_the_terminal_in_the_request(self):
        reply = self.read("/v1/path?direction=N&terminal=26724&station=26732")
        self.assertEqual(clocks(reply["arrivals"]), ["20:20:22", "20:31:59", "20:43:59"])

    def test_bad_selections_read_nothing(self):
        for query in ("", "?station=26732", "?direction=N", "?station=116&direction=S", "?station=26732&direction=E",
                      "?station=26733&direction=S",                 # Newark is the end of the line that way
                      "?station=26732&direction=N&terminal=26731",  # Journal Square is the other way
                      "?station=26732&direction=N&direction=S",
                      "?station=26732&direction=N&terminal=26724&route=PATH"):
            with self.subTest(query=query):
                self.assertEqual(self.refused("/v1/path" + query), 400)
        self.assertEqual(self.refused("/v1/path/"), 404)
        self.assertEqual(self.asked, [])

    def test_bikes_near_a_path_station(self):
        with patch.object(serve, "bikes_near", return_value=[{"name": "Near"}]) as bikes:
            self.assertEqual(self.read("/v1/extras?station=26732"), {"bikes": [{"name": "Near"}]})
            bikes.assert_called_once_with(40.72699, -74.03383)
            self.assertEqual(self.refused("/v1/extras?station=26799"), 400)

    def test_the_android_bridge_asks_the_same_routes(self):
        bridge = str(Path(__file__).resolve().parents[1] / "android" / "src" / "main" / "python")
        self.patch(sys, "path", [bridge] + sys.path)
        import embedded_board
        with patch.object(embedded_board, "_server", self.server), \
                patch.object(embedded_board, "_request", side_effect=lambda path, params=None: (path, params)) as ask:
            self.assertEqual(embedded_board.path_stations_json(), ("/v1/path/stations", None))
            self.assertEqual(embedded_board.path_board_json("26732", "N"),
                             ("/v1/path", {"station": "26732", "direction": "N"}))
            self.assertEqual(embedded_board.path_board_json("26732", "N", ""),
                             ("/v1/path", {"station": "26732", "direction": "N"}))
            self.assertEqual(embedded_board.path_board_json("26732", "N", "26724"),
                             ("/v1/path", {"station": "26732", "direction": "N", "terminal": "26724"}))
            self.assertEqual(ask.call_count, 4)
        with patch.object(embedded_board, "_server", None):
            for call in (embedded_board.path_stations_json, lambda: embedded_board.path_board_json("26732", "N")):
                with self.assertRaises(RuntimeError):
                    call()


if __name__ == "__main__":
    unittest.main()
