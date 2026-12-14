"""PATH trains from the Port Authority's own website. Undocumented there, so every read is gentle and lenient."""
from __future__ import annotations

import json
import math
import re
import threading
import time
from datetime import datetime, timedelta, timezone
from itertools import count
from urllib.parse import quote, urlencode
from zoneinfo import ZoneInfo

from context_feeds import _Cache, _fetch

_LIVE_URL = "https://www.panynj.gov/bin/portauthority/ridepath.json"
_ALERTS_URL = "https://www.panynj.gov/bin/portauthority/alerts?agency=PATH&hours=8"
_PLANNER_URL = "https://www.panynj.gov/bin/portauthority/tripplannerapi.json"
_MAX_BYTES = 1024 * 1024
_POLL = 30         # the live file is asked for at most this often, whoever asks and whether or not it answered
_FIRST_WAIT = 8    # only a board with nothing live to show waits for a read, and no longer than this
_FRESH_AGE = 240   # PATH's entries are 1 to 3 minutes old when served; past this they no longer count as live
_SAME_TRAIN = 90   # a predicted time that moves less than this is still the same train
_ALERT_HIDES_LEAVE_TIME = False  # True = strict like the subway: an open PATH alert removes the trains

def _zone(name="America/New_York"):
    try:
        return ZoneInfo(name)
    except Exception:  # no time-zone data here: the subway board loads this module too, so loading must not fail
        return None


# Code in the live file, station number in the official timetable file, name shown, the Port Authority's name, area,
# position. The numbers cannot clash with subway ids (three characters) and do not end in N or S.
_STATIONS = (
    ("NWK", "26733", "Newark", "Newark", "Newark", 40.73454, -74.16375),
    ("HAR", "26729", "Harrison", "Harrison", "Harrison", 40.73942, -74.15587),
    ("JSQ", "26731", "Journal Square", "Journal Square", "Jersey City", 40.73301, -74.06289),
    ("GRV", "26728", "Grove St", "Grove Street", "Jersey City", 40.71966, -74.04245),
    ("EXP", "26727", "Exchange Place", "Exchange Place", "Jersey City", 40.71676, -74.03238),
    ("WTC", "26734", "World Trade Center", "World Trade Center", "Manhattan", 40.71271, -74.01193),
    ("NEW", "26732", "Newport", "Newport", "Jersey City", 40.72699, -74.03383),
    ("HOB", "26730", "Hoboken", "Hoboken", "Hoboken", 40.73586, -74.02922),
    ("CHR", "26726", "Christopher St", "Christopher Street", "Manhattan", 40.73295, -74.00707),
    ("09S", "26725", "9 St", "9th Street", "Manhattan", 40.73424, -73.9991),
    ("14S", "26722", "14 St", "14th Street", "Manhattan", 40.73735, -73.99684),
    ("23S", "26723", "23 St", "23rd Street", "Manhattan", 40.7429, -73.99278),
    ("33S", "26724", "33 St", "33rd Street", "Manhattan", 40.74912, -73.98827),
)
# The Port Authority's five stop lists, New Jersey end first. Its pages tell a train's line by these colours;
# the last is the night and weekend-morning line that reverses at Hoboken.
_LINES = {
    ("D93A30",): "NWK HAR JSQ GRV EXP WTC".split(),
    ("FF9900",): "JSQ GRV NEW CHR 09S 14S 23S 33S".split(),
    ("65C100",): "HOB NEW EXP WTC".split(),
    ("4D92FB",): "HOB CHR 09S 14S 23S 33S".split(),
    ("4D92FB", "FF9900"): "JSQ GRV NEW HOB CHR 09S 14S 23S 33S".split(),
}
# Seconds from leaving one station to leaving the next: the timetable file's usual values, and the trip planner's.
_RIDE = {"NWK HAR": 120, "HAR JSQ": 660, "JSQ GRV": 240, "GRV EXP": 180, "EXP WTC": 240, "GRV NEW": 240,
         "NEW EXP": 180, "NEW HOB": 240, "NEW CHR": 480, "HOB CHR": 540, "CHR 09S": 90, "09S 14S": 90,
         "14S 23S": 90, "23S 33S": 150}
_TURN_AT_HOBOKEN = 210
_SHUT_OVERNIGHT = ("09S", "23S")  # closed from midnight to 5 am: trains run through, and the trip planner lists them
_DIRECTIONS = {"N": "New York", "S": "New Jersey"}
_SIDES = {"ToNY": "N", "ToNJ": "S"}
_ID = {code: station_id for code, station_id, *_ in _STATIONS}
_NAME = {code: name for code, _, name, *_ in _STATIONS}
_OFFICIAL = {code: official for code, _, _, official, *_ in _STATIONS}
_CODE = {official: code for code, official in _OFFICIAL.items()}
_NEW_YORK = _zone()
_STAMP = re.compile(r"(\d{4})-(\d\d)-(\d\d)[T ](\d\d):(\d\d):(\d\d)(?:\.(\d+))?\s*(Z|[+-]\d\d:?\d\d)?")
_CONTROL = re.compile("[\x00-\x08\x0b\x0c\x0e-\x1f\x7f﻿]")
_LIFTS = re.compile(r"\b(?:elevator|escalator)s?\b", re.IGNORECASE)


def _stops(line, direction):
    return line if direction == "N" else line[::-1]


def _directory():
    stations = []
    for code, station_id, name, _, area, lat, lon in _STATIONS:
        terminals = {}
        for direction in _DIRECTIONS:
            ends = [_stops(line, direction)[-1] for line in _LINES.values() if code in line]
            ends = [_ID[end] for end in dict.fromkeys(ends) if end != code]
            if ends:
                terminals[direction] = ends
        stations.append({
            "id": station_id, "code": code, "name": name, "area": area, "lat": lat, "lon": lon, "routes": ["PATH"],
            "directions": {direction: _DIRECTIONS[direction] for direction in terminals},
            "routeDirections": {"PATH": list(terminals)},
            "platforms": [{"stop_id": station_id + direction, "name": name, "direction": direction}
                          for direction in terminals],
            "terminals": terminals,
            "colors": [colors[0] for colors, line in _LINES.items() if len(colors) == 1 and code in line]})
    lines = [{"name": "%s – %s%s" % (_NAME[line[0]], _NAME[line[-1]], " via Hoboken" if len(colors) > 1 else ""),
              "colors": list(colors), "stops": [_ID[code] for code in line]} for colors, line in _LINES.items()]
    return {"stations": stations, "lines": lines}


DIRECTORY = _directory()
STATIONS = {station["id"]: station for station in DIRECTORY["stations"]}


def _epoch(text):
    """Epoch seconds of a time stamp with any number of decimal digits. One without a zone is New York time."""
    match = _STAMP.fullmatch(str(text).strip())
    if not match:
        raise ValueError("Unreadable time stamp")
    *whole, fraction, zone = match.groups()
    if not 2000 <= int(whole[0]) <= 2100:  # a wild year must not reach the clock arithmetic
        raise ValueError("Implausible time stamp")
    if zone is None:
        if _NEW_YORK is None:
            raise ValueError("No time-zone data for a stamp without a zone")
        zone = _NEW_YORK
    elif zone == "Z":
        zone = timezone.utc
    else:
        offset = timedelta(hours=int(zone[1:3]), minutes=int(zone[-2:]))
        zone = timezone(-offset if zone[0] == "-" else offset)
    return datetime(*map(int, whole), int(((fraction or "") + "000000")[:6]), zone).timestamp()


def _json(raw):
    """Lenient JSON: stray control characters and a byte-order mark are dropped first."""
    return json.loads(_CONTROL.sub("", raw.decode("utf-8", "replace")), strict=False)


def _list(value):
    return value if isinstance(value, list) else ()


def _colors(text):
    return tuple(sorted(part.strip().upper() for part in str(text or "").split(",") if part.strip()))


def _parse_live(raw):
    """Every readable train in the live file, by station code and direction; ValueError when there is none."""
    data = _json(raw)
    blocks = {}
    for station in _list(data.get("results")) if isinstance(data, dict) else ():
        for destination in _list(station.get("destinations")) if isinstance(station, dict) else ():
            for message in _list(destination.get("messages")) if isinstance(destination, dict) else ():
                try:
                    code, target = station["consideredStation"], message["target"]
                    updated = _epoch(message["lastUpdated"])
                    seconds = float(message["secondsToArrival"])  # arrives as text
                    side = _SIDES[destination["label"]]
                except (KeyError, TypeError, ValueError):
                    continue
                if not (isinstance(code, str) and isinstance(target, str) and 0 <= seconds < 86400):
                    continue
                name = " ".join(str(message.get("headSign") or "").split())
                colors = _colors(message.get("lineColor"))
                blocks.setdefault((code, side), []).append({
                    "target": target, "colors": colors, "via": len(colors) > 1 or "via hoboken" in name.lower(),
                    "name": name, "time": int(updated + seconds), "updated": updated})  # its own stamp, never "now"
    if not blocks:
        raise ValueError("No trains in the PATH live file")
    return {"blocks": blocks, "stamp": max(entry["updated"] for block in blocks.values() for entry in block)}


def _in_background(job, *args):
    threading.Thread(target=job, args=args, name="path-live", daemon=True).start()


class _LiveFile:
    """The last good read of the live file. One request at a time; only a caller with nothing live to show waits."""

    def __init__(self):
        self.lock = threading.Lock()
        self.snapshot = None
        self.next_read = float("-inf")
        self.reading = None

    def get(self):
        with self.lock:
            now = time.monotonic()
            start = self.reading is None and now >= self.next_read
            if start:
                self.next_read = now + _POLL
                self.reading = threading.Event()
            reading = self.reading
            # After a pause (nobody asks under the Bedside clock) the last read is old: wait for the new one too.
            waits = reading is not None and (self.snapshot is None
                                             or time.time() - self.snapshot["stamp"] > _FRESH_AGE)
        if start:
            try:
                _in_background(self._read, reading)
            except RuntimeError:  # no thread to spare: the next poll tries again
                self._done(None, reading)
        if waits:
            reading.wait(_FIRST_WAIT)
        with self.lock:
            return self.snapshot

    def _read(self, done):
        try:
            snapshot = _parse_live(_fetch(_LIVE_URL, "application/json", _MAX_BYTES))
        except Exception:  # unreachable, slow, oversized or unreadable: the last good read stays
            snapshot = None
        self._done(snapshot, done)

    def _done(self, snapshot, done):
        with self.lock:
            if snapshot and (self.snapshot is None or snapshot["stamp"] >= self.snapshot["stamp"]):
                self.snapshot = snapshot
            self.reading = None
        done.set()


def _parse_alerts(raw):
    """The newest still-open incident's text, decided the way the Port Authority's own pages do, or None."""
    rows = _json(raw)
    latest = {}
    for row in _list(rows.get("data") if isinstance(rows, dict) else rows):
        if not isinstance(row, dict):
            continue
        sent = re.search(r"\d+", str(row.get("sentdate2") or ""))
        sent = int(sent[0]) if sent else 0
        incident = "e%s" % row["ebid"] if row.get("ebid") is not None else "m%s" % row.get("messageid")
        if incident not in latest or sent >= latest[incident][0]:
            latest[incident] = (sent, row)  # an incident's newest message says whether it is over
    still_open = [(sent, row) for sent, row in latest.values()
                  if str(row.get("state") or "").strip().lower() != "closed"
                  and not _LIFTS.search("%s %s" % (row.get("TemplateName"), row.get("Subject")))]
    if not still_open:
        return None
    row = max(still_open, key=lambda pair: pair[0])[1]
    text = " ".join(str(row.get("SentMessage") or "").split()) or " ".join(str(row.get("Subject") or "").split())
    return text[:159].rstrip() + "…" if len(text) > 160 else text or None


def _load_alerts(url, previous):
    return _parse_alerts(_fetch(url, "application/json", _MAX_BYTES))


def _parse_plan(raw, origin):
    """Direct trains from one station in a trip-planner answer; ValueError when it holds none."""
    data = _json(raw)
    plan = data.get("data") if isinstance(data, dict) and data.get("succeeded") else None
    trains = []
    for trip in _list(plan.get("trips")) if isinstance(plan, dict) else ():
        try:
            leg, = trip["legs"]  # a trip with a change of trains is not a train at this platform
            first, *later = leg["stops"]
            if first["stopName"] != _OFFICIAL[origin]:
                continue
            colors = _colors(leg.get("routeColor"))
            trains.append({
                "time": int(_epoch(first["departureTime"])), "colors": colors,
                "via": len(colors) > 1 or "via hoboken" in str(leg.get("routeDisplayName")).lower(),
                "stops": [(_CODE[stop["stopName"]], int(_epoch(stop["departureTime"])))
                          for stop in later if stop.get("stopName") in _CODE]})
        except (KeyError, TypeError, ValueError, AttributeError):
            continue
    if not trains:
        raise ValueError("No direct train in the trip planner's answer")
    return tuple(trains)


def _load_plan(key, previous):
    if _NEW_YORK is None:  # the planner asks and answers in New York wall time
        raise ValueError("No time-zone data for the trip planner")
    origin, end = key
    when = datetime.fromtimestamp(time.time(), _NEW_YORK).strftime("%Y-%m-%d %H:%M:%S")
    query = urlencode({"dateTime": when, "originStation": _OFFICIAL[origin], "destinationStation": _OFFICIAL[end]},
                      quote_via=quote)
    return _parse_plan(_fetch(_PLANNER_URL + "?" + query, "application/json", _MAX_BYTES), origin)


_live = _LiveFile()
_alerts = _Cache(_load_alerts, workers=1, capacity=1, refresh=120, expire=600, retry=120)
# Asked only while live times are missing: one question at a time, each again after 20 minutes at the earliest.
_planner = _Cache(_load_plan, workers=1, capacity=8, refresh=1200, expire=6 * 3600, retry=300)
_ids = count(1)
_seen = {}
_ids_lock = threading.Lock()


def _ride(start, end, via):
    seconds = _RIDE.get(start + " " + end) or _RIDE[end + " " + start]
    return seconds + (_TURN_AT_HOBOKEN if via and end == "HOB" else 0)


def _open(code, when):
    """False for the two stations shut overnight, at that hour (or at any hour if the hour cannot be told)."""
    return code not in _SHUT_OVERNIGHT or bool(_NEW_YORK) and datetime.fromtimestamp(when, _NEW_YORK).hour >= 5


def _trains(snapshot, code, direction, now, live):
    """The station's own trains, then later ones worked out from stations up the line. live leaves out old entries."""
    def counts(entry):
        return not live or -60 <= now - entry["updated"] <= _FRESH_AGE

    blocks = snapshot["blocks"]
    found = [dict(entry) for entry in blocks.get((code, direction), ()) if counts(entry)]
    for colors, line in _LINES.items():
        stops = _stops(line, direction)
        if code not in stops[:-1]:
            continue
        here, service, ride = stops.index(code), (colors, stops[-1]), 0
        latest = max((train["time"] for train in found if (train["colors"], train["target"]) == service),
                     default=-math.inf)
        for back in range(here - 1, -1, -1):  # the nearest station first: its estimate is the best
            ride += _ride(stops[back], stops[back + 1], len(colors) > 1)
            for entry in sorted(blocks.get((stops[back], direction), ()), key=lambda entry: entry["time"]):
                when = entry["time"] + ride
                # Trains keep their order, so only one clearly after the last known is new. The allowance grows
                # with the ride because the estimate does too; a train missed here turns up from a nearer station.
                if (counts(entry) and (entry["colors"], entry["target"]) == service
                        and when > latest + _SAME_TRAIN + ride // 8 and _open(code, when)):
                    found.append(dict(entry, time=when))
                    latest = when
    return found


def _ahead(code, direction, train):
    """The stops after this station, each with the time the train should leave it: [(code, epoch), ...]."""
    line = _LINES.get(train["colors"])
    stops = _stops(line, direction) if line else ()
    if code not in stops[:-1] or train["target"] != stops[-1]:
        return []
    ahead, when = [], train["time"]
    for start, end in zip(stops[stops.index(code):], stops[stops.index(code) + 1:]):
        when += _ride(start, end, train["via"])
        ahead.append((end, when))
    return ahead


def _row(code, direction, train):
    target = train["target"]
    name = _NAME.get(target, "")
    ahead = [stop for stop in train.get("stops", _ahead(code, direction, train)) if _open(*stop)]
    return {"id": train.get("id", ""), "time": train["time"],
            "destination": name + " via Hoboken" * train["via"] if name else train.get("name") or target,
            "terminalId": _ID.get(target, ""), "terminalName": name, "colors": list(train["colors"]),
            "onward": _ID[ahead[0][0]] + direction if ahead else "",
            "onwardStops": [_ID[stop] + direction for stop, _ in ahead], "onwardTimes": [when for _, when in ahead]}


def _name_trains(key, trains, now):
    """Each train takes the id of the remembered train of its line and terminal nearest in time, if one is near."""
    with _ids_lock:
        known = [train for train in _seen.get(key, ()) if train[1] >= now - _SAME_TRAIN]
        for train in trains:
            service = (train["colors"], train["target"])
            near = [old for old in known if old[2] == service and abs(old[1] - train["time"]) < _SAME_TRAIN]
            match = min(near, key=lambda old: abs(old[1] - train["time"])) if near else None
            if match:
                known.remove(match)
            train["id"] = match[0] if match else "P%d" % next(_ids)
        # A train missing from this read keeps its id for when it comes back.
        _seen[key] = [(train["id"], train["time"], (train["colors"], train["target"])) for train in trains] + known


def board(station, direction, terminal=None):
    """Trains at one PATH station ('N' toward New York, 'S' toward New Jersey); terminal narrows them by its id.

    Never asks MTA's notices: PATH has none a machine can read, so noticesReady is always true.
    """
    now = int(time.time())
    code, snapshot = station["code"], _live.get()
    end = STATIONS[terminal]["code"] if terminal else None
    reply = {"status": "unavailable", "feedTime": None, "arrivals": [], "scheduled": False, "noticesReady": True,
             "alert": _alerts.get(_ALERTS_URL) or None}
    stamp, live, trains = None, False, []
    if snapshot:
        own = snapshot["blocks"].get((code, direction), ())
        stamp = max((entry["updated"] for entry in own), default=snapshot["stamp"])
        live = -60 <= now - stamp <= _FRESH_AGE
        trains = sorted((train for train in _trains(snapshot, code, direction, now, live) if train["time"] >= now),
                        key=lambda train: train["time"])
        if live:
            _name_trains((code, direction), trains, now)
    if not live:
        # Timetable times while live ones are missing; until that answer is here, the trains already known.
        ends = [end] if end else [STATIONS[each]["code"] for each in station["terminals"].get(direction, ())]
        timetable = [dict(train, target=each) for each in ends for train in _planner.get((code, each)) or ()
                     if train["time"] >= now and _open(code, train["time"])]
        trains = sorted(timetable, key=lambda train: train["time"]) or trains
    trains = [train for train in trains if end in (None, train["target"])]
    if live or trains:
        reply.update(status="ok", feedTime=now, scheduled=not live,
                     arrivals=[dict(_row(code, direction, train),
                                    **({"validUntil": int(train["updated"]) + _FRESH_AGE} if live else {}))
                               for train in trains])
    elif snapshot:
        reply.update(status="stale", feedTime=int(stamp))
    if reply["alert"] and _ALERT_HIDES_LEAVE_TIME:
        reply.update(status="disrupted", arrivals=[])
    return reply
