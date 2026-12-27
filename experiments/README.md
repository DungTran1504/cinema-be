# Thí nghiệm (spec §16)

`TARGET=k3d` (mặc định, máy local) hoặc `TARGET=gcp` (cụm GCP; k6 chạy trên VM4, bắn thẳng NodePort 3 nút qua mạng nội bộ).
Bất biến kiểm bằng SQL trên bản Postgres chính (`lib/invariants.sql`); mọi lệnh kubectl ghim context của môi trường.

| Lệnh | Thí nghiệm | Môi trường | Thời gian |
|---|---|---|---|
| `./run-e1.sh` | E1 — 1.000 người giành 20 ghế | k3d, gcp | ~3 phút |
| `./run-e2.sh` | E2 — 500 khách online + 5 thu ngân (phòng 216 ghế, mỗi thu ngân bán một lượt/10 giây), ghi số bản HPA | k3d, gcp | ~4 phút |
| `./run-e7.sh` | E7 — thanh toán hỗn loạn (6 pha) | k3d, gcp | ~40 phút |
| `./run-e8.sh` | E8 — token rạp A quét dữ liệu rạp B | k3d, gcp | ~2 phút |
| `./run-e9.sh` | E9 — tắt toàn bộ Redis giữa lúc tải | k3d, gcp | ~7 phút |
| `./run-e3.sh` | E3 — tăng tải tới khi gãy, ghi trần + CPU VM4 quanh điểm gãy; tự bật giám sát nhẹ (`LIGHT=1`) rồi trả lại | gcp | ~22 phút |
| `./run-e4.sh` | E4 — tắt cứng VM chứa Postgres chính | gcp | ~15 phút |
| `./run-e5.sh` | E5 — giết pod Postgres chính, Redis master, gateway | k3d, gcp | ~13 phút |
| `./run-e6.sh` | E6 — deploy lại 4 service giữa lúc tải | k3d, gcp | ~11 phút |
| `./run-e10.sh` | E10 — cắt mạng một nút (iptables) | gcp | ~12 phút |

Khách ảo ở E2, E9 chỉ mua khi phòng còn ≥ nửa ghế trống, dưới mức đó giữ rồi nhả (`canBuy` trong `k6/lib/api.js`): nếu mua thoải mái, phòng hết ghế trong ~5 giây và phần còn lại của thí nghiệm không còn gì để kiểm.

Thứ tự trên cụm khi thiếu thời gian (spec §16): E4 → E6 → E3 → E5 → E10, rồi chạy lại E1, E7.
Mỗi script in `E<n> PASS` / `E<n> FAIL: <lý do>` (E3 in trần); dữ liệu thô ở `docs/experiments/raw/`, báo cáo `docs/experiments/E<n>.md`.

- `lib/env.sh` — cấu hình theo `TARGET`, `psql_cinema`, `k6run` (gcp: chép kịch bản lên VM4, chạy, chép kết quả về).
- `lib/seed.sh` — dựng rạp/phòng/suất (`--showtimes N` nhiều suất)/thu ngân, in JSON.
- `lib/check-invariants.sh`, `lib/steady.sh` (đơn PAID bị mất, chỉ số k6, image đang chạy), `lib/outage-window.sh` (cửa sổ lỗi từ CSV k6), `lib/ceiling.py` (trần E3 theo cửa sổ 30 giây, lỗi định nghĩa giống k6), `lib/vm4-cpu.sh`, `lib/chaos.sh`.
- `lib/chaos.sh` (nút vặn sự cố, E7): k3d gọi `pay.cinema.localhost:8088`; gcp tự mở `kubectl port-forward svc/payment-mock` ở cổng 18094 vì `/admin` nằm sau Cloudflare Access, thoát là đóng. Đặt sẵn `PAY` thì dùng `PAY` đó, không mở đường nối.
- `k6/steady.js` — tải đều dùng chung cho E4/E5/E6/E10 (kèm client realtime `lib/observer.js`).

Test offline (không cần cụm): `lib/test-env.sh`, `lib/test-chaos.sh`, `lib/test-seed.sh`, `lib/test-steady.sh`, `lib/test-k6run.sh`, `lib/test-outage-window.sh`, `e8/test-scan.sh`,
`(cd lib && python3 -m unittest test_ceiling)`, `node k6/lib/test-api.mjs`, `node k6/lib/test-e3.mjs`.
