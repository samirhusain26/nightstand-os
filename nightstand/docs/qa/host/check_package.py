"""Check the locally built APK with its build interpreter (CPython 3.11, -I -S)."""
import argparse
import hashlib
import importlib.metadata
import importlib.util
import io
import json
import marshal
import struct
import sys
import tempfile
import time
import zipfile
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import ProxyHandler, build_opener

ROOT = Path(__file__).resolve().parents[3]


def live_board(read, pause=time.sleep):
    """Ask for the live downtown 1 board at 125 St, up to 12 times a second apart, until notices and weather arrive."""
    for _ in range(12):
        board = json.loads(read("116", "1", "S"))
        if board["noticesReady"] and board.get("weather"):
            break
        pause(1)
    assert board["feedTime"] and board["status"] in ("ok", "stale", "disrupted")
    assert board["noticesReady"], "live service notices were not ready after 12 s"
    return board


def _prove_live_rule():
    """The live rule must be able to fail: a board whose notices never arrive is rejected. No network."""
    stuck = json.dumps({"feedTime": 1, "status": "ok", "noticesReady": False, "weather": {"kind": "sun"}})
    try:
        live_board(lambda *trip: stuck, pause=lambda seconds: None)
    except AssertionError:
        return
    raise AssertionError("the live check accepted service notices that never became ready")


def check_path(embedded_board, serve, subway):
    """PATH's stations are listed apart from the subway's, and a PATH board never asks MTA's notices. No network."""
    listed = json.loads(embedded_board.path_stations_json())["stations"]
    assert len(listed) == 13 and not {s["id"] for s in listed} & {s["id"] for s in subway}, "PATH station list"
    assert json.loads(embedded_board.path_board_json(listed[0]["id"], "X"))["__httpStatus"] == 400
    canned = {"status": "ok", "feedTime": 1, "arrivals": [{"id": "sample", "time": 600}], "scheduled": False,
              "noticesReady": True, "alert": None}
    with patch.object(serve.path_trains, "board", return_value=canned), patch.object(
        serve, "notice_states_for", side_effect=AssertionError("a PATH board asked MTA's notices")
    ), patch.object(serve, "weather_for", return_value=None):
        sample = json.loads(embedded_board.path_board_json(listed[0]["id"], "N"))
        assert sample["arrivals"][0]["id"] == "sample" and sample["noticesReady"] and sample["serverTime"] > 0
    return listed


def check(apk_path, work, live):
    _prove_live_rule()
    with zipfile.ZipFile(apk_path) as apk:
        seed = apk.read("assets/stations.json")
        assert seed == (ROOT / "server/stations.json").read_bytes(), "outdated APK station directory"
        atlas = ROOT / "android/app/src/main/assets/nyc"
        tiles = {f"8-{x}-{y}.png" for x in range(16) for y in range(16)}
        tiles.update(f"64-{x}-{y}.png" for x in range(-4, 4) for y in range(-3, 5))
        assert {p.name for p in atlas.glob("*.png")} == tiles, "incomplete source atlas"
        manifest = json.loads((atlas / "manifest.json").read_bytes())
        assert set(manifest["files"]) == tiles | {"network.json"}, "incomplete atlas manifest"
        for name, digest in manifest["files"].items():
            assert hashlib.sha256(apk.read("assets/nyc/" + name)).hexdigest() == digest, name
        packaged = {key.removeprefix("assets/nyc/") for key in apk.namelist() if key.startswith("assets/nyc/")}
        assert packaged == {p.name for p in atlas.iterdir() if p.is_file()}, "APK atlas inventory differs"
        for file in sorted((ROOT / "android/app/src/main/assets").glob("*.json")):
            assert apk.read("assets/" + file.name) == file.read_bytes(), f"outdated configuration: {file.name}"
        directions = (ROOT / "server/trip_data/trip_direction_overrides.json").read_bytes()
        assert apk.read("assets/trip_direction_overrides.json") == directions, "outdated Android directions"
        network = json.loads(apk.read("assets/nyc/network.json"))
        corridor = ["M11", "M12", "M13", "M14", "M16", "M18"]
        for index, station in enumerate(corridor):
            mappings = json.loads(directions)[station]["directions"]["Manhattan"]
            for route in ("J", "M"):
                platform = station + mappings[route]
                onward = {stops[i + 1][:-1] for _, _, stops in network["routes"][route]
                          for i, stop in enumerate(stops[:-1]) if stop == platform}
                if index + 1 < len(corridor):
                    expected = corridor[index + 1]
                else:
                    expected = "D21" if route == "M" else "M19"
                assert expected in onward, f"invalid {route} boarding direction at {station}"
        for file in atlas.iterdir():
            assert apk.read("assets/nyc/" + file.name) == file.read_bytes(), f"outdated map asset: {file.name}"
        for abi, machine in (("armeabi-v7a", 40),):
            header = apk.read(f"lib/{abi}/libpython3.11.so")[:20]
            assert header[:4] == b"\x7fELF" and struct.unpack_from("<H", header, 18)[0] == machine
        for name in ("app", "requirements-common"):
            with zipfile.ZipFile(io.BytesIO(apk.read(f"assets/chaquopy/{name}.imy"))) as inner:
                inner.extractall(work / "modules")

    modules = work / "modules"
    assert (modules / "trip_data/trip_direction_overrides.json").read_bytes() == directions, "outdated service directions"
    for name in ("context_feeds", "embedded_board", "extras", "path_trains", "refresh_catalog", "serve", "transit",
                 "trip_data/__init__", "update_downloader"):
        shipped = (modules / f"{name}.pyc").read_bytes()
        assert shipped[:4] == importlib.util.MAGIC_NUMBER, "run with the Python 3.11 build interpreter"
        code = marshal.loads(shipped[16:])
        source_dir = "android/src/main/python" if name in ("embedded_board", "update_downloader") else "server"
        source = (ROOT / source_dir / f"{name}.py").read_bytes()
        assert compile(source, code.co_filename, "exec") == code, f"outdated APK module: {name}"

    sys.path.insert(0, str(modules))
    for name, version in {"certifi": "2026.11.20", "tzdata": "2026.6", "protobuf": "6.33.6",
                          "gtfs-realtime-bindings": "1.0.0"}.items():
        assert importlib.metadata.version(name) == version, f"unexpected packaged {name} version"
    import certifi
    import embedded_board
    import serve
    from google.transit import gtfs_realtime_pb2

    for module in (certifi, embedded_board, serve, serve.path_trains, gtfs_realtime_pb2):
        assert Path(module.__file__).is_relative_to(modules)
    embedded_board.initialize(seed.decode(), str(work / "app-files"))
    try:
        stations = json.loads(embedded_board.stations_json())["stations"]
        assert stations == json.loads(seed)["stations"]
        assert json.loads(embedded_board.board_json("116", "Q", "N"))["__httpStatus"] == 400
        public_url = f"http://127.0.0.1:{embedded_board._server.server_port}/v1/stations"
        try:
            build_opener(ProxyHandler({})).open(public_url, timeout=2).close()
        except HTTPError as error:
            assert error.code == 403
            error.close()
        else:
            raise AssertionError("private service accepted an unauthenticated request")

        with patch.object(serve, "get_arrivals", return_value={
            "status": "ok", "feedTime": 1, "arrivals": [{"id": "sample", "time": 600}]
        }), patch.object(serve, "notice_states_for", return_value=(True, {"1": None})), patch.object(
            serve, "weather_for", return_value=None
        ):
            sample = json.loads(embedded_board.board_json("116", "1", "S"))
            assert sample["arrivals"][0]["id"] == "sample" and sample["noticesReady"]
        path_stations = check_path(embedded_board, serve, stations)
        print(f"Packaged modules, ARM runtimes, {len(stations)} stations, {len(path_stations)} PATH stations "
              "and private board API passed.")

        if live:
            board = live_board(embedded_board.board_json)
            print("Live downtown 1:", board["status"], "notices ready:", board["noticesReady"],
                  "weather:", (board.get("weather") or {}).get("kind"), "arrivals:", len(board["arrivals"]))
            # One read of the Port Authority's live file, from the first station of the list toward New York.
            board = json.loads(embedded_board.path_board_json(path_stations[0]["id"], "N"))
            assert board["status"] == "ok" and board["noticesReady"], "live PATH times were not available"
            print("Live PATH at", path_stations[0]["name"] + ":", "timetable times" if board["scheduled"] else "live",
                  "arrivals:", len(board["arrivals"]))
    finally:
        embedded_board._server.shutdown()
        embedded_board._server.server_close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", action="store_true", help="also check live MTA, NWS and PATH data")
    parser.add_argument("apk", type=Path, nargs="?", default=ROOT / "dist/NightstandOS.apk")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as folder:
        check(args.apk, Path(folder), args.live)
