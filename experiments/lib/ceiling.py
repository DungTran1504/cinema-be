"""ceiling.py <k6.csv[.gz]> --start-rate N --max-rate N --ramp-s N — trần tải của E3 (spec §16).

Chia CSV của k6 thành cửa sổ 30 giây; cửa sổ đầu tiên có lỗi > 1% hoặc p95 > 1 giây là điểm gãy;
trần = mức tải (hành trình/giây) ở đầu cửa sổ đó theo đường tăng tuyến tính của e3-ramp.js.
Lỗi định nghĩa giống expectedStatuses của e3-ramp.js: ngoài 200–399, 409, 410 (gồm 0 = không kết nối được).
t0 = epoch giây đầu tiên, để đối chiếu CPU VM4 quanh điểm gãy.
"""
import argparse
import csv
import gzip
import math


def _open(path):
    with open(path, "rb") as f:
        magic = f.read(2)
    return gzip.open(path, "rt", newline="") if magic == b"\x1f\x8b" else open(path, newline="")


def _p95(values):
    if not values:
        return 0.0
    s = sorted(values)
    return s[min(len(s) - 1, math.ceil(0.95 * len(s)) - 1)]


def is_error(status):
    return not (200 <= status <= 399 or status in (409, 410))


def analyze(path, start_rate, max_rate, ramp_s, window_s=30, error_limit=0.01, p95_limit_ms=1000):
    reqs, durs = {}, {}
    t0 = None
    with _open(path) as f:
        for row in csv.DictReader(f):
            name = row["metric_name"]
            if name not in ("http_reqs", "http_req_duration"):
                continue
            t = int(float(row["timestamp"]))
            t0 = t if t0 is None else min(t0, t)
            w = t
            if name == "http_reqs":
                status = int(float(row.get("status") or 0))
                reqs.setdefault(w, []).append(is_error(status))
            else:
                durs.setdefault(w, []).append(float(row["metric_value"]))
    if t0 is None:
        return {"reason": "no-data", "ceiling_rate": 0, "at_s": 0, "t0": 0}

    def rate_at(sec):
        return start_rate + (max_rate - start_rate) * min(1.0, sec / ramp_s)

    end = max(list(reqs) + list(durs))
    for ws in range(t0, end + 1, window_s):
        errs = [e for t in range(ws, ws + window_s) for e in reqs.get(t, [])]
        ds = [d for t in range(ws, ws + window_s) for d in durs.get(t, [])]
        at = ws - t0
        if errs and sum(errs) / len(errs) > error_limit:
            return {"reason": "errors", "ceiling_rate": rate_at(at), "at_s": at, "t0": t0, "error_rate": sum(errs) / len(errs)}
        if ds and _p95(ds) > p95_limit_ms:
            return {"reason": "p95", "ceiling_rate": rate_at(at), "at_s": at, "t0": t0, "p95_ms": _p95(ds)}
    # Không gãy: trần ≥ mức tải lúc kết thúc (tính hết giây cuối cùng).
    return {"reason": "none", "ceiling_rate": rate_at(end - t0 + 1), "at_s": end - t0 + 1, "t0": t0}


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("csv")
    ap.add_argument("--start-rate", type=float, required=True)
    ap.add_argument("--max-rate", type=float, required=True)
    ap.add_argument("--ramp-s", type=float, required=True)
    a = ap.parse_args()
    r = analyze(a.csv, a.start_rate, a.max_rate, a.ramp_s)
    for k, v in r.items():
        print(f"{k}={round(v, 3) if isinstance(v, float) else v}")
