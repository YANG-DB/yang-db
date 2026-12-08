"""Unit tests for check_index_settings.py without a running stack.

    python3 -m unittest discover -s docker/e2e -p 'test_check_index_settings.py'
"""
import os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_index_settings as c  # noqa: E402


def idx(codec, shards="1", replicas="0"):
    return {"settings": {"index": {"codec": codec, "number_of_shards": shards, "number_of_replicas": replicas}}}


class CheckIndexSettingsTest(unittest.TestCase):

    def testMatchingSettingsHaveNoProblems(self):
        self.assertEqual([], c.problems({"dragon": idx("zstd_no_dict")}, "zstd_no_dict", 1, 0))

    def testAMissingCodecIsReported(self):
        bad = c.problems({"dragon": {"settings": {"index": {"number_of_shards": "1", "number_of_replicas": "0"}}}},
                         "zstd_no_dict", 1, 0)
        self.assertEqual(["dragon: index.codec is None, expected 'zstd_no_dict'"], bad)

    def testShardAndReplicaMismatchesAreReported(self):
        bad = c.problems({"know": idx("zstd_no_dict", "3", "1")}, "zstd_no_dict", 1, 0)
        self.assertEqual(2, len(bad))

    def testNoIndicesIsAProblem(self):
        self.assertEqual(["no graph index found"], c.problems({}, "zstd_no_dict", 1, 0))


if __name__ == "__main__":
    unittest.main()
