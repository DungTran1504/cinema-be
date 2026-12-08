"""Test ceiling.py: trần = mức tải ở đầu cửa sổ 30 giây đầu tiên có lỗi > 1% hoặc p95 > 1 giây."""
import csv
import gzip
import io
import os
import tempfile
import unittest

import ceiling

HEADER = ["metric_name", "timestamp", "metric_value", "status"]


def write_csv(rows):
    f = tempfile.NamedTemporaryFile("w", suffix=".csv", delete=False, newline="")
    w = csv.writer(f)
    w.writerow(HEADER)
    w.writerows(rows)
    f.close()
    return f.name


class CeilingTest(unittest.TestCase):

    def run_case(self, rows, **kw):
        path = write_csv(rows)
        try:
            return ceiling.analyze(path, start_rate=10, max_rate=100, ramp_s=120, window_s=30, **kw)
        finally:
            os.unlink(path)

    def test_errors_above_one_percent_set_ceiling(self):
        rows = []
        for t in range(1000, 1120):
            status = 502 if t >= 1090 and t % 2 == 0 else 200
            rows.append(["http_reqs", t, 1, status])
            rows.append(["http_req_duration", t, 50, status])
        r = self.run_case(rows)
        self.assertEqual(r["reason"], "errors")
        self.assertEqual(r["at_s"], 90)
        self.assertAlmostEqual(r["ceiling_rate"], 10 + 90 * 90 / 120)

    def test_slow_p95_sets_ceiling(self):
        rows = []
        for t in range(1000, 1120):
            rows.append(["http_reqs", t, 1, 200])
            rows.append(["http_req_duration", t, 1500 if t >= 1060 else 80, 200])
        r = self.run_case(rows)
        self.assertEqual(r["reason"], "p95")
        self.assertEqual(r["at_s"], 60)

    def test_no_violation_reports_at_least_max(self):
        rows = [["http_reqs", t, 1, 200] for t in range(1000, 1120)]
        rows += [["http_req_duration", t, 30, 200] for t in range(1000, 1120)]
        r = self.run_case(rows)
        self.assertEqual(r["reason"], "none")
        self.assertEqual(r["ceiling_rate"], 100)

    def test_unexpected_4xx_counts_as_error_like_k6(self):
        rows = []
        for t in range(1000, 1120):
            status = 403 if t >= 1060 and t % 3 == 0 else (409 if t % 2 == 0 else 200)
            rows.append(["http_reqs", t, 1, status])
            rows.append(["http_req_duration", t, 50, status])
        r = self.run_case(rows)
        self.assertEqual(r["reason"], "errors")
        self.assertEqual(r["at_s"], 60)

    def test_409_410_are_not_errors(self):
        rows = []
        for t in range(1000, 1120):
            rows.append(["http_reqs", t, 1, 409 if t % 2 else 410])
            rows.append(["http_req_duration", t, 50, 409])
        r = self.run_case(rows)
        self.assertEqual(r["reason"], "none")

    def test_reports_start_epoch(self):
        rows = [["http_reqs", t, 1, 200] for t in range(1000, 1060)]
        r = self.run_case(rows)
        self.assertEqual(r["t0"], 1000)

    def test_reads_gzip(self):
        buf = io.StringIO()
        w = csv.writer(buf)
        w.writerow(HEADER)
        w.writerows([["http_reqs", t, 1, 0 if t >= 1030 else 200] for t in range(1000, 1060)])
        path = tempfile.mktemp(suffix=".csv.gz")
        with gzip.open(path, "wt") as f:
            f.write(buf.getvalue())
        try:
            r = ceiling.analyze(path, start_rate=10, max_rate=100, ramp_s=120, window_s=30)
            self.assertEqual(r["reason"], "errors")
        finally:
            os.unlink(path)


if __name__ == "__main__":
    unittest.main()
