import json
import unittest
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from unittest.mock import patch

import extras


def gbfs(stations):
    return json.dumps({"data": {"stations": stations}}).encode()


INFO = gbfs([
    {"station_id": "a", "name": "Near", "lat": 40.7319792, "lon": -73.9816},
    {"station_id": "b", "name": "Mid", "lat": 40.7350, "lon": -73.9816},
    {"station_id": "c", "name": "Closed", "lat": 40.7310, "lon": -73.9816},
    {"station_id": "d", "name": "Far", "lat": 40.7500, "lon": -73.9816},
])
STATUS = gbfs([
    {"station_id": "a", "num_bikes_available": 6, "num_ebikes_available": 2,
     "num_docks_available": 9, "is_renting": 1},
    {"station_id": "b", "num_bikes_available": 1, "num_ebikes_available": 0,
     "num_docks_available": 20, "is_renting": 1},
    {"station_id": "c", "num_bikes_available": 9, "num_ebikes_available": 9,
     "num_docks_available": 0, "is_renting": 0},
    {"station_id": "d", "num_bikes_available": 3, "num_ebikes_available": 1,
     "num_docks_available": 5, "is_renting": 1},
])

UPSTREAM = {extras.INFO_URL: INFO, extras.STATUS_URL: STATUS}


class ExtrasTests(unittest.TestCase):
    def setUp(self):
        # Fresh entries and pools so each test starts cold.
        for cache in extras.CACHES:
            for name, value in (("entries", OrderedDict()),
                                ("pool", ThreadPoolExecutor(max_workers=cache.workers))):
                patcher = patch.object(cache, name, value)
                patcher.start()
                self.addCleanup(patcher.stop)

    def settled(self, fn, *args):
        """Trigger background loads, wait for them, then read the snapshots."""
        fn(*args)
        for cache in extras.CACHES:
            cache.pool.shutdown(wait=True)
        return fn(*args)

    def test_bikes_near_sorts_and_filters(self):
        with patch.object(extras, "_fetch", side_effect=lambda url, *a: UPSTREAM[url]):
            out = self.settled(extras.bikes_near, 40.7309, -73.9816)
        self.assertEqual([b["name"] for b in out], ["Near", "Mid"])
        self.assertEqual(out[0], {"name": "Near", "bikes": 4, "ebikes": 2, "docks": 9, "meters": 120})

    def test_extras_survive_feed_failures(self):
        for failure in (OSError("offline"), b"{not json"):
            with self.subTest(failure=failure):
                self.setUp()
                fake = {"side_effect": failure} if isinstance(failure, Exception) else {"return_value": failure}
                with patch.object(extras, "_fetch", **fake):
                    self.assertEqual(self.settled(extras.bikes_near, 40.7, -73.9), [])

    def test_nothing_names_a_news_feed(self):
        """The headlines were removed on 2026-12-12: the service and its Android bridge ask no news site."""
        server = Path(__file__).parent
        shipped = [path for path in server.glob("*.py") if not path.name.startswith("test_")]
        shipped += (server.parent / "android" / "src" / "main" / "python").glob("*.py")
        self.assertIn("extras.py", [path.name for path in shipped])
        for path in shipped:
            text = path.read_text(encoding="utf-8").lower()
            for word in ("npr.org", "gothamist", "news_json", "/v1/news"):
                self.assertFalse(word in text, "%s still names %s" % (path.name, word))


if __name__ == "__main__":
    unittest.main()
