"""The host tests' copy of PATH's station list must stay what the service serves."""
import json
import unittest
from pathlib import Path

import path_trains

FIXTURE = Path(__file__).resolve().parents[1] / "docs/qa/host/path-stations.json"


class PathFixtureTest(unittest.TestCase):
    def test_host_copy_matches_the_service(self):
        self.assertEqual(json.loads(FIXTURE.read_text(encoding="utf-8")), path_trains.DIRECTORY,
                         "regenerate docs/qa/host/path-stations.json from path_trains.DIRECTORY")


if __name__ == "__main__":
    unittest.main()
