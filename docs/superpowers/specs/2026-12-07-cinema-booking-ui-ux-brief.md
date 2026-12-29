# Yêu cầu thiết kế UI/UX — Hệ thống đặt vé xem phim đa rạp

- Ngày: 07/12/2026
- Dùng cho: **Claude Design** (thiết kế giao diện), sau đó chuyển sang code Angular
- Đi kèm: bản thiết kế hệ thống `2026-12-06-cinema-booking-design.md` (cùng thư mục)

## Cách dùng file này

1. Đính kèm (hoặc dán) **toàn bộ file này** vào Claude Design làm bối cảnh.
2. Gửi lần lượt các **đợt yêu cầu ở §11** — mỗi lần một đợt, chốt đợt trước rồi mới sang đợt sau.
3. Đợt cuối: xuất token (màu, chữ, khoảng cách, bo góc, đổ bóng) và danh sách component để chuyển sang Angular.

---

## 1. Sản phẩm là gì

Phần mềm bán vé xem phim cho **nhiều rạp dùng chung một hệ thống**. Mỗi rạp (hoặc chuỗi rạp) có **trang bán vé riêng mang thương hiệu của mình** (`<rạp>.<tên-miền>`), một trang quản trị để vận hành (lịch chiếu, phòng chiếu, bán vé tại quầy, soát vé), và chủ nền tảng có một trang quản trị riêng để quản lý các rạp.

Điểm đặc biệt cần lộ ra ở giao diện: **sơ đồ ghế cập nhật trực tiếp** — khách online và thu ngân tại quầy tranh cùng một ghế, ai giữ trước được trước, mọi người thấy ghế đổi trạng thái ngay lập tức.

## 2. Người dùng, thiết bị, bối cảnh

| Người dùng | Ứng dụng | Thiết bị chính | Bối cảnh, điều quan trọng nhất |
|---|---|---|---|
| Khách xem phim | `booking-web` | **Điện thoại** (390px), cả máy tính | Đặt nhanh trong vài phút, đang tranh ghế với người khác; tin tưởng khi trả tiền |
| Thu ngân | Bán tại quầy (trong `cinema-admin`) | Máy tính/tablet **ngang** tại quầy (1366×768 trở lên), chuột hoặc chạm | Có hàng khách chờ ⇒ **ít bước, phím tắt, chữ to**; thấy ghế khách online đang giữ |
| Nhân viên soát vé | Soát vé (trong `cinema-admin`) | **Điện thoại cầm một tay**, camera | Cửa phòng chiếu tối, đông người ⇒ kết quả **to, rõ, màu + âm thanh**, nhìn lướt là biết |
| Quản lý rạp, chủ rạp | `cinema-admin` | Máy tính | Lên lịch chiếu cả tuần, vẽ phòng chiếu, xem doanh thu, xử lý đơn |
| Chủ nền tảng | `platform-admin` | Máy tính | Tạo/khóa rạp, cấu hình thanh toán thử nghiệm, xem tình trạng |
| Người chạy thí nghiệm | Trang nút vặn của cổng thanh toán thử nghiệm | Máy tính | Bật/tắt các kiểu sự cố thanh toán |

## 3. Nguyên tắc thiết kế

1. **Sơ đồ ghế là trái tim.** Đẹp, dễ đọc, rõ trạng thái; một component dùng cho 3 chế độ: khách chọn, thu ngân chọn, quản lý vẽ phòng.
2. **Trạng thái thật, thấy ngay.** Mọi thay đổi trạng thái ghế (của mình, của người khác) phải có phản hồi trực quan tức thì; khi mất kết nối thì nói thật ("đang kết nối lại") chứ không giả vờ dữ liệu vẫn mới.
3. **Không chỉ dựa vào màu.** Mọi trạng thái phân biệt được bằng hình/biểu tượng/hoa văn (người mù màu, màn hình quầy chói, cửa phòng tối).
4. **Mỗi rạp một thương hiệu.** `booking-web` đổi logo + màu chủ đạo theo rạp mà vẫn đẹp và đủ tương phản với bất kỳ màu nào.
5. **Nhanh ở quầy và ở cửa.** Bán một đơn tại quầy ≤ 3 thao tác sau khi chọn ghế; soát một vé = đưa QR vào camera, không bấm gì.
6. **Thân thiện mobile, sẵn cho app.** Mẫu tương tác của `booking-web` (thanh dưới cố định, bảng trượt từ dưới lên) phải chuyển được sang app mobile sau này.
7. **Tiếng Việt, định dạng Việt Nam** (xem §5.3).

## 4. Hướng hình ảnh

- **`booking-web` (khách):** mặc định **nền tối** gợi không khí phòng chiếu, sơ đồ ghế nổi bật trên nền tối; có chế độ sáng. Màu chủ đạo lấy theo rạp (token `--brand`).
- **`cinema-admin`, `platform-admin`, Bán tại quầy:** **nền sáng**, trung tính, mật độ thông tin cao, rõ ràng kiểu công cụ làm việc. Màn Soát vé: nền tối, tương phản cao.
- **Trước khi đi tiếp, đưa 2 hướng phong cách khác nhau cho màn Chọn ghế** (ví dụ: một hướng tối giản/hiện đại, một hướng giàu cảm xúc/điện ảnh) để chọn một.
- **Không bắt chước thương hiệu có thật** (CGV, Lotte Cinema, Galaxy, BHD, Beta, VNPay, MoMo…). Tên rạp, tên phim, poster đều **giả tưởng**; poster dùng ảnh minh họa trừu tượng/gradient, không dùng poster phim thật.
- Tên nền tảng: **CineOn** (chốt 29/12/2026), ô chữ `CO`; bản vẽ cũ còn ghi «Tên nền tảng».

## 5. Hệ thống thiết kế

### 5.1 Token

- Màu, chữ, khoảng cách, bo góc, đổ bóng, chuyển động — đặt tên theo vai trò (ví dụ `surface`, `on-surface`, `brand`, `on-brand`, `success`, `warning`, `danger`, `seat-available`, `seat-mine`, `seat-held`, `seat-sold`, `seat-blocked`…), xuất được thành biến CSS.
- **Thương hiệu theo rạp:** mỗi rạp chỉ cấu hình **logo + 1 màu chủ đạo**; hệ thống tự suy ra các sắc độ và màu chữ trên nền thương hiệu sao cho đạt tương phản WCAG AA. Phải minh họa bằng **2 rạp mẫu khác màu** (§12).
- Phông chữ hỗ trợ tốt tiếng Việt có dấu (kiểm tra các chữ ă, ơ, ư, ệ, ỗ…), có kiểu số cố định độ rộng cho giá tiền và đồng hồ đếm ngược.

### 5.2 Component cần có

Nút, ô nhập, chọn, công tắc, chip chọn ngày, thẻ phim, chip giờ chiếu (kèm "còn X ghế" / "sắp hết" / "hết vé"), **ghế + chú thích ghế**, **sơ đồ ghế**, **đồng hồ đếm ngược giữ ghế**, thanh tóm tắt cố định dưới đáy, bảng trượt từ dưới (mobile), thẻ vé có QR, thông báo nhanh (toast), hộp thoại, bảng dữ liệu có lọc + phân trang, ngăn kéo chi tiết, nhãn trạng thái, nhãn phân loại tuổi, thẻ số liệu, biểu đồ đơn giản, **dòng thời gian lịch chiếu**, **chỉ báo kết nối trực tiếp**, khung trống / khung đang tải / khung lỗi.

### 5.3 Định dạng và nội dung

- Tiền: `75.000 ₫`; giờ 24h: `19:30`; ngày: `T7 · 12/12`, `Hôm nay`, `Ngày mai`.
- Thời lượng: `2 giờ 8 phút` hoặc `128 phút`.
- Phân loại tuổi theo quy định Việt Nam: **P, K, T13, T16, T18**, mỗi loại một nhãn màu riêng có chú thích khi chạm/rê chuột.
- Định dạng chiếu: `2D`, `3D`; phụ đề / lồng tiếng.
- Câu chữ ngắn, thân thiện, xưng hô "bạn".

## 6. Sơ đồ ghế (component quan trọng nhất)

### 6.1 Bố cục

- **Màn hình** là dải cong ở trên cùng, ghi "MÀN HÌNH".
- Nhãn hàng (A, B, C…) ở **cả hai bên**; số ghế trên mỗi ô (hoặc hiện khi chạm/rê chuột nếu ô nhỏ).
- Có **lối đi** (khoảng trống giữa các khối ghế) và ô trống.
- Kích thước phòng: từ phòng nhỏ **8 hàng × 12 ghế** đến phòng lớn **16 hàng × 24 ghế** (~380 ghế).
- **Chú thích** luôn thấy được: các loại ghế kèm giá, các trạng thái.

### 6.2 Loại ghế

| Loại | Ghi chú |
|---|---|
| Thường | Ô chuẩn |
| VIP | Khác biệt rõ bằng hình (viền/biểu tượng), thường ở các hàng giữa |
| Đôi | **Một ô rộng gấp đôi**, bán như một đơn vị, một giá; thường ở hàng cuối |

### 6.3 Trạng thái ghế

| Trạng thái | Nghĩa | Gợi ý hiển thị | Bấm được? |
|---|---|---|---|
| Trống | Còn bán | Ô sáng/viền theo loại ghế | Có |
| Của tôi | Tôi đang giữ | Màu thương hiệu đặc + dấu ✓ | Có (bấm lại để bỏ) |
| Người khác đang giữ | Khách khác/quầy đang giữ hoặc đang trả tiền | Màu hổ phách + hoa văn sọc + biểu tượng đồng hồ | Không |
| Đã bán | Đã có vé | Xám đậm, mờ | Không |
| Không bán | Ghế hỏng / khóa | Dấu ✕ mờ | Không |

Ở chế độ **thu ngân**, "người khác đang giữ" phải phân biệt được **khách online giữ** và **quầy khác giữ** (biểu tượng nhỏ khác nhau).

### 6.4 Hành vi realtime

- Ghế đổi trạng thái do người khác: **hiệu ứng nhẹ** (nhấp nháy/đổi màu mượt ~300ms), không giật cả sơ đồ.
- Bấm vào ghế mà ngay lúc đó người khác vừa lấy: ghế **rung nhẹ** + chuyển sang "người khác đang giữ" + toast: *"Ghế F7 vừa có người khác chọn"*.
- Chỉ báo kết nối ở góc sơ đồ:
  - Bình thường: chấm xanh **"Trực tiếp"**.
  - Mất kết nối: dải vàng *"Đang kết nối lại… sơ đồ ghế có thể chưa mới nhất"*; vẫn cho xem, chặn bấm ghế mới.
  - Nối lại xong: toast ngắn *"Đã cập nhật sơ đồ ghế"*.

### 6.5 Giữ ghế và đếm ngược

- Bấm ghế đầu tiên ⇒ bắt đầu **đồng hồ 10:00**, hiện cố định ở thanh tóm tắt. Bấm thêm ghế không gia hạn.
- Còn **2:00**: đổi màu cảnh báo. Còn **0:30**: nhấn mạnh hơn (rung nhẹ trên điện thoại).
- Hết giờ: hộp thoại *"Hết thời gian giữ ghế"* + nút **Chọn lại**; các ghế tự nhả.
- Tối đa **8 ghế** một lượt; bấm ghế thứ 9 ⇒ thông báo nhẹ, không chọn.

### 6.6 Trên điện thoại

- Phòng lớn phải **phóng to/thu nhỏ và kéo** được bằng hai ngón; có **bản đồ thu nhỏ** cho biết đang xem phần nào; nút về vừa màn hình.
- Ô ghế đủ lớn để chạm chính xác khi phóng to (≥ 32px khi phóng); khi thu nhỏ vẫn đọc được trạng thái.
- **Thanh tóm tắt cố định dưới đáy:** ghế đã chọn (F7, F8), tổng tiền, đồng hồ, nút **Tiếp tục**.

### 6.7 Truy cập không dùng chuột

- Di chuyển giữa các ghế bằng **phím mũi tên**, chọn bằng Enter/Space.
- Trình đọc màn hình đọc: *"Ghế F7, VIP, 95.000 đồng, còn trống"*.

### 6.8 Ba chế độ của cùng một component

1. **Khách** (`booking-web`) — như trên.
2. **Thu ngân** (Bán tại quầy) — ô to hơn, chọn nhiều ghế nhanh (kéo chuột chọn vùng), phân biệt online/quầy đang giữ.
3. **Trình vẽ phòng** (quản lý) — xem §8.5.

## 7. `booking-web` — trang bán vé của từng rạp

Thiết kế bản **điện thoại (390px)** và **máy tính (1440px)** cho mọi màn.

1. **Trang chủ rạp:** logo rạp; chọn cụm rạp (nếu rạp có nhiều cụm); dải chip **7 ngày tới**; danh sách **Đang chiếu / Sắp chiếu**; mỗi phim: poster, tên, phân loại tuổi, thời lượng, các giờ chiếu trong ngày (chip giờ kèm tình trạng còn ghế).
2. **Chi tiết phim:** poster lớn, thông tin (thể loại, thời lượng, phân loại tuổi, khởi chiếu, mô tả, đạo diễn/diễn viên), lịch chiếu theo **cụm rạp × ngày**, chip giờ chiếu kèm định dạng (2D/3D, phụ đề/lồng tiếng).
3. **Chọn ghế:** tiêu đề (phim, cụm, phòng, giờ, ngày) + sơ đồ ghế §6 + thanh tóm tắt.
4. **Thông tin & thanh toán:** tóm tắt đơn (phim, suất, phòng, ghế, giá từng ghế, tổng), form **họ tên, số điện thoại, email**, đồng hồ đếm ngược vẫn chạy, ghi chú "vé sẽ hiện ngay sau khi thanh toán", nút **Thanh toán** ⇒ chuyển sang cổng thanh toán thử nghiệm (§9.2).
5. **Đang xác nhận thanh toán:** sau khi quay về từ cổng — *"Đang xác nhận thanh toán…"*. Nếu quá ~30 giây: *"Thanh toán đang được xác nhận, vé sẽ hiện ở đây. Bạn cũng có thể tra cứu bằng mã đơn."* (thanh toán có thể về trễ).
6. **Đặt vé thành công / Vé điện tử:** thẻ vé có **QR lớn**, mã đơn, phim, phân loại tuổi, cụm, phòng, ghế, giờ, tổng tiền; nút **Lưu vé** (tải ảnh). Nhiều ghế ⇒ một QR cho cả đơn hoặc lướt từng vé (đề xuất cách tốt hơn).
7. **Thanh toán thất bại / Đã hủy:** báo rõ; nếu còn thời gian giữ ghế thì nút **Thử thanh toán lại** (ghế vẫn được giữ), nếu hết thì **Chọn lại ghế**.
8. **Không giữ được ghế dù đã trả tiền** (hiếm): lời xin lỗi rõ ràng + *"Chúng tôi đã hoàn tiền tự động"* + số tiền + mã đơn.
9. **Tra cứu vé:** nhập mã đơn + số điện thoại ⇒ danh sách vé.
10. **Trạng thái đặc biệt:** suất đã ngừng bán, suất đã hết vé, rạp tạm ngưng bán vé online, không tìm thấy rạp (sai tên miền con), lỗi mạng.

## 8. `cinema-admin` — trang quản trị rạp

Khung chung: **đăng nhập** (dùng chung cho chủ rạp, quản lý, thu ngân, soát vé; sau đăng nhập tự vào màn hình theo vai trò), **thanh bên trái** (Tổng quan, Lịch chiếu, Phim, Cụm rạp & Phòng chiếu, Bảng giá, Đơn hàng, Bán tại quầy, Soát vé, Nhân viên, Cài đặt), **thanh trên** có chọn cụm rạp + tài khoản. Menu ẩn/hiện theo vai trò.

### 8.1 Tổng quan

Thẻ số liệu: doanh thu hôm nay, số vé bán (tách **online / quầy**), tỉ lệ lấp đầy trung bình, số suất đang mở bán. Biểu đồ doanh thu 7 ngày. Bảng **suất chiếu hôm nay** với thanh lấp đầy (đã bán / đang giữ / trống) cập nhật trực tiếp.

### 8.2 Lịch chiếu

- **Dòng thời gian theo ngày:** mỗi hàng là một phòng, trục ngang là giờ (08:00–24:00); mỗi suất là một khối mang màu của phim, dài bằng thời lượng phim + 15 phút dọn phòng.
- Tạo suất bằng cách bấm/kéo vào chỗ trống ⇒ chọn phim, định dạng, giá (lấy từ bảng giá, sửa được).
- **Báo trùng giờ** khi hai suất chồng nhau trong cùng phòng.
- Trạng thái suất: **Nháp / Đang bán / Đã đóng / Đã hủy**; chọn nhiều suất ⇒ **Mở bán** hàng loạt.
- Chuyển ngày/tuần; sao chép lịch từ ngày trước.

### 8.3 Phim

Danh sách (lọc: đang chiếu / sắp chiếu / ngừng) + form: tên, poster (tải ảnh), thời lượng, phân loại tuổi, thể loại, ngôn ngữ, mô tả, đạo diễn/diễn viên, ngày khởi chiếu, trạng thái.

### 8.4 Cụm rạp & Phòng chiếu

Danh sách cụm (tên, địa chỉ, giờ mở cửa) ⇒ danh sách phòng của cụm (tên phòng, số ghế theo loại, sơ đồ thu nhỏ) ⇒ mở **Trình vẽ sơ đồ ghế**.

### 8.5 Trình vẽ sơ đồ ghế

- Lưới ô vuông; chọn **mẫu phòng** để bắt đầu (nhỏ / vừa / lớn) hoặc nhập số hàng × số cột.
- Thanh công cụ: chọn · vẽ ghế Thường · VIP · Đôi (chiếm 2 ô liền) · Lối đi (xóa ô) · Ghế hỏng; **kéo chuột chọn vùng** để gán hàng loạt.
- Nhãn hàng tự động (A, B, C…), **đánh số ghế tự động** (trái → phải hoặc phải → trái), sửa tay được.
- Hoàn tác / làm lại; thống kê số ghế theo loại luôn hiện.
- Nút **Xem như khách thấy**.
- Kiểm lỗi: ghế đôi phải đủ 2 ô liền; hàng không tên.
- Cảnh báo khi phòng đang có suất mở bán: *"Thay đổi chỉ áp dụng cho các suất mở bán sau này."*

### 8.6 Bảng giá

Theo từng cụm rạp: giá mặc định cho **Thường / VIP / Đôi**; khi tạo suất chiếu giá được chép sang và sửa riêng được.

### 8.7 Đơn hàng

Bảng có lọc (ngày, suất, kênh **online / quầy**, trạng thái) + tìm theo mã đơn/SĐT. Trạng thái: Chờ thanh toán, Đã thanh toán, Hết hạn, Đã hủy, Đã hoàn tiền, Không giữ được ghế (đã hoàn). Ngăn kéo chi tiết: thông tin khách, vé (ghế + trạng thái đã soát/chưa), thanh toán, **lịch sử trạng thái** theo thời gian.

### 8.8 Bán tại quầy (thu ngân) — màn hình toàn màn, ngang

- **Trái:** danh sách suất chiếu hôm nay, **suất sắp tới lên đầu**, tìm nhanh theo tên phim; mỗi suất có thanh lấp đầy.
- **Giữa:** sơ đồ ghế chế độ thu ngân (§6.8), thấy trực tiếp ghế online đang giữ.
- **Phải — giỏ:** ghế đã chọn + giá, tổng tiền, đồng hồ giữ ghế, hình thức **Tiền mặt / Thẻ tại quầy**; với tiền mặt: ô "Khách đưa" + nút nhanh (100.000 / 200.000 / 500.000) ⇒ **Tiền thối** tính sẵn; nút lớn **Xác nhận & In vé**.
- **Phím tắt** hiển thị trên nút (ví dụ F2 tìm suất, Enter xác nhận, Esc bỏ chọn).
- Sau xác nhận: xem trước bản in ⇒ nút **Đơn mới**.

### 8.9 Vé in

Khổ giấy in nhiệt **80 mm**: tên rạp + cụm, tên phim, phân loại tuổi, phòng, **ghế (chữ to)**, ngày giờ, giá, QR, mã vé. Đen trắng, không dùng nền màu.

### 8.10 Soát vé — điện thoại, nền tối

- Trên cùng: chọn suất đang soát (hoặc "Tất cả suất hôm nay"); bộ đếm **Đã vào 86 / 120**.
- Giữa: khung camera quét QR, không cần bấm.
- Kết quả phủ toàn màn ~1,5 giây kèm âm thanh/rung:
  - **Hợp lệ:** nền xanh, ✓ thật to, *"Phòng 3 · Ghế F7, F8 · 19:30"*.
  - **Không hợp lệ:** nền đỏ, ✕, lý do: *"Vé đã dùng lúc 19:12"*, *"Sai suất chiếu — vé suất 21:45"*, *"Vé không thuộc rạp này"*, *"Vé đã bị hủy"*.
- Nhập mã vé bằng tay khi QR hỏng; danh sách 10 lượt quét gần nhất.

### 8.11 Nhân viên & Cài đặt

- Nhân viên: danh sách, mời qua email, gán vai trò (Chủ rạp, Quản lý cụm, Thu ngân, Soát vé) và cụm rạp.
- Cài đặt rạp: logo, màu thương hiệu (**xem trước trang bán vé ngay khi đổi**), thời gian giữ ghế, số ghế tối đa mỗi lượt.

## 9. Các trang còn lại

### 9.1 `platform-admin` — chủ nền tảng

- Danh sách rạp: tên, tên miền con, trạng thái (đang hoạt động / đã khóa), số cụm, số vé tháng này.
- **Tạo rạp mới:** tên, tên miền con (kiểm trùng + chặn tên dành riêng như `admin`, `platform`, `pay`; xem trước địa chỉ `<tên>.<tên-miền>`), email chủ rạp, logo, màu.
- Chi tiết rạp: thông tin, **Khóa / Mở** (có hộp thoại xác nhận), cấu hình **merchant thanh toán thử nghiệm** (mã + khóa bí mật ẩn/hiện, tạo lại).
- Lối tắt tới Grafana (tình trạng hệ thống).

### 9.2 Cổng thanh toán thử nghiệm (`pay.<tên-miền>`)

- Thiết kế **trung tính, không giống cổng thật nào**; tiêu đề "Cổng thanh toán thử nghiệm"; dải cảnh báo **"Môi trường thử nghiệm — không trừ tiền thật"**.
- Hiển thị: tên rạp (merchant), mã đơn, số tiền, đồng hồ 15 phút.
- Ba nút: **Thanh toán thành công**, **Thanh toán thất bại**, **Hủy** ⇒ quay về trang của rạp.

### 9.3 Trang nút vặn sự cố (người chạy thí nghiệm)

Phong cách công cụ kỹ thuật. Các điều khiển: độ trễ webhook (thanh kéo, ms), tỉ lệ thất bại (%), số lần gửi trùng, mất webhook (bật/tắt), gửi sai thứ tự, sai chữ ký. Dải cảnh báo nổi bật khi đang bật sự cố. Bảng giao dịch gần đây kèm **các lần gửi webhook** (thời điểm, kết quả).

## 10. Trạng thái chung mọi màn phải có

Đang tải (khung xương) · Trống (lần đầu dùng, có hướng dẫn bước tiếp) · Lỗi (thử lại) · Mất mạng · Không có quyền · Phiên đăng nhập hết hạn · Đang kết nối lại realtime (§6.4).

## 11. Các đợt yêu cầu gửi Claude Design

Thứ tự theo lộ trình code (trang bán vé được code trước).

**Đợt 1 — Hệ thống thiết kế + màn Chọn ghế (2 hướng phong cách)**
> Đọc toàn bộ bản yêu cầu đính kèm. Tạo hệ thống thiết kế theo §5 và màn **Chọn ghế** theo §6 và §7 mục 3, làm **2 hướng phong cách khác nhau** để tôi chọn. Mỗi hướng có bản điện thoại 390px và máy tính 1440px, dùng dữ liệu mẫu §12 với rạp **Mây Xanh**. Thể hiện đủ 5 trạng thái ghế, 3 loại ghế, đồng hồ đếm ngược, thanh tóm tắt, chỉ báo "Trực tiếp" và trạng thái "Đang kết nối lại". Thêm một khung cùng màn đó với thương hiệu rạp **Hải Đăng** để chứng minh đổi màu theo rạp vẫn đẹp.

**Đợt 2 — Toàn luồng đặt vé của khách**
> Theo hướng phong cách đã chọn, thiết kế toàn bộ `booking-web` ở §7 (mục 1–10), bản điện thoại và máy tính, kèm các trạng thái ở §10 áp dụng cho trang khách. Làm thành prototype bấm được cho luồng: Trang chủ → Chi tiết phim → Chọn ghế → Thanh toán → Cổng thử nghiệm (§9.2) → Đang xác nhận → Vé điện tử.

**Đợt 3 — Quầy và cửa phòng chiếu**
> Thiết kế màn **Bán tại quầy** (§8.8, màn ngang 1366×768 và 1920×1080), **Vé in 80 mm** (§8.9) và **Soát vé** (§8.10, điện thoại, nền tối) gồm đủ các kết quả hợp lệ/không hợp lệ. Sơ đồ ghế ở chế độ thu ngân phải phân biệt ghế khách online đang giữ và quầy khác đang giữ.

**Đợt 4 — Quản trị rạp**
> Thiết kế `cinema-admin` ở §8: đăng nhập, khung chung, Tổng quan, Lịch chiếu (dòng thời gian, báo trùng giờ, mở bán hàng loạt), Phim, Cụm rạp & Phòng chiếu, **Trình vẽ sơ đồ ghế** (§8.5, đủ công cụ và trạng thái), Bảng giá, Đơn hàng (bảng + ngăn kéo chi tiết), Nhân viên, Cài đặt rạp (xem trước màu thương hiệu). Màn máy tính 1440px.

**Đợt 5 — Nền tảng và công cụ thử nghiệm**
> Thiết kế `platform-admin` (§9.1), **trang nút vặn sự cố** (§9.3), và rà lại các trạng thái chung §10 cho trang quản trị.

**Đợt cuối — Bàn giao để code**
> Xuất token thiết kế (màu, chữ, khoảng cách, bo góc, đổ bóng, chuyển động) dạng biến CSS, danh sách component kèm các biến thể/trạng thái, và ghi chú tương tác (hiệu ứng realtime, đếm ngược, phóng to sơ đồ ghế) để dựng bằng Angular.

## 12. Dữ liệu mẫu (giả tưởng)

**Rạp**
- **Rạp Mây Xanh** — màu chủ đạo xanh dương; 2 cụm: *Mây Xanh Quận 1*, *Mây Xanh Thủ Đức*.
- **Rạp Hải Đăng** — màu chủ đạo cam đỏ; 1 cụm: *Hải Đăng Nha Trang*.

**Phòng**
- Phòng 1: 8 hàng × 12 ghế (A–H), hàng H là 6 ghế đôi.
- Phòng 3: 12 hàng × 18 ghế (A–L), lối đi giữa sau ghế 4 và ghế 14; hàng E–H khối giữa là VIP; hàng L là ghế đôi.
- Phòng 5 (lớn): 16 hàng × 24 ghế.

**Giá:** Thường 75.000 ₫ · VIP 95.000 ₫ · Đôi 180.000 ₫ (giá theo loại ghế; từng suất chiếu sửa được giá riêng).

**Phim**
| Tên | Thể loại | Thời lượng | Phân loại |
|---|---|---|---|
| Hành Tinh Cuối Cùng | Khoa học viễn tưởng | 128 phút | T13 |
| Mùa Hè Ở Phố Cũ | Tâm lý, gia đình | 105 phút | P |
| Bóng Đêm Thứ Bảy | Kinh dị | 98 phút | T18 |
| Biệt Đội Mèo Mây | Hoạt hình | 92 phút | P |
| Cuộc Đua Cuối Năm | Hành động | 115 phút | T16 |

**Tình huống mẫu cho màn Chọn ghế:** suất 19:30 *Hành Tinh Cuối Cùng*, Phòng 3, đã bán ~55%, có 6 ghế người khác đang giữ, 2 ghế hỏng, khách đang chọn F7 và F8, đồng hồ còn 07:42.

## 13. Ngoài phạm vi thiết kế đợt này

Combo bắp nước, voucher/khuyến mãi, tài khoản và lịch sử của khách, app mobile native, email/SMS gửi vé, trang giới thiệu nền tảng để chào bán cho rạp, tên miền riêng của rạp.
