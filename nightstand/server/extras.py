"""Optional bedside extras: nearby Citi Bike docks. Never waits on the network."""
from __future__ import annotations

import json
import math

from context_feeds import _Cache, _fetch

INFO_URL = "https://gbfs.citibikenyc.com/gbfs/en/station_information.json"
STATUS_URL = "https://gbfs.citibikenyc.com/gbfs/en/station_status.json"
_EARTH_M = 6371000


def _gbfs(url):
    return json.loads(_fetch(url, "application/json", 8 * 1024 * 1024))["data"]["stations"]


def _load_info(url, previous):
    return {s["station_id"]: (s["name"], float(s["lat"]), float(s["lon"])) for s in _gbfs(url)}


def _load_status(url, previous):
    return {s["station_id"]: (s["num_bikes_available"] - s.get("num_ebikes_available", 0),
                              s.get("num_ebikes_available", 0), s["num_docks_available"])
            for s in _gbfs(url) if s.get("is_renting") == 1}


_info_cache = _Cache(_load_info, workers=1, capacity=1, refresh=86400, expire=7 * 86400, retry=300)
_status_cache = _Cache(_load_status, workers=1, capacity=1, refresh=60, expire=600, retry=30)
CACHES = (_info_cache, _status_cache)


def bikes_near(lat: float, lon: float, n: int = 2) -> list[dict]:
    """Nearest renting Citi Bike stations, closest first; [] until both feeds have loaded."""
    info, status = _info_cache.get(INFO_URL), _status_cache.get(STATUS_URL)
    if not info or not status:
        return []
    scale = math.cos(math.radians(lat))
    rows = []
    for station_id, (bikes, ebikes, docks) in status.items():
        if station_id not in info:
            continue
        name, slat, slon = info[station_id]
        x = math.radians(slon - lon) * scale
        y = math.radians(slat - lat)
        rows.append({"name": name, "bikes": bikes, "ebikes": ebikes, "docks": docks,
                     "meters": round(_EARTH_M * math.hypot(x, y))})
    return sorted(rows, key=lambda row: row["meters"])[:n]
