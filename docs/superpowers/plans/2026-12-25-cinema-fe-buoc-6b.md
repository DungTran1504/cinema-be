# cinema-fe bước 6b (Phim, Cụm rạp & Phòng chiếu, Trình vẽ sơ đồ ghế) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Chủ rạp tự thêm phim kèm poster, thêm cụm và phòng, vẽ sơ đồ ghế bằng chuột hoặc bàn phím, rồi xếp lịch trên phòng vừa vẽ; không cần chạy seed hay gọi API bằng tay.

**Architecture:**
- `cinema-be` (1 PR, merge và triển khai trước PR FE): phòng và phim có số phiên bản để hai người cùng sửa không đè nhau; đếm suất đang bán theo phòng, suất theo phim; mở bán không đọc nửa sơ đồ cũ nửa sơ đồ mới.
- `cinema-admin`: ba nhóm trang trong `AdminShell`: `pages/movies` (danh sách, form), `pages/rooms` (cụm và phòng), `pages/editor` (trình vẽ). Trình vẽ tách hẳn phần tính toán (`editor.model.ts`, hàm thuần, bất biến) khỏi component; vẽ bằng `cb-seat-map mode="editor"` có sẵn. `UnsavedChanges` dùng chung cho form phim và trình vẽ.
- Lib: `seat-map` thêm đi bằng bàn phím qua cả ô trống ở chế độ trình vẽ; `api-client` thêm API ghi của phim, ảnh, cụm, phòng; `ui` thêm cột có tiêu đề ẩn ở `cb-data-table`.

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom + `HttpTestingController`; Java 21 + Spring Boot + JdbcClient + Flyway + Testcontainers; Docker Compose (Jib); `playwright-core` + Chrome headless. Không gói mới.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.9–5.10, §6; nghiệp vụ `2026-12-07-cinema-booking-ui-ux-brief.md` §8.3–8.5, §12. Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/source/{d4-Movies,d4-MovieForm,d4-Rooms,d4-Editor,d4-Editor-new}.dc.html`, `admin.css`.
- Ảnh `screens/cinema-admin/`: `phim.png`, `phim.sua.png`, `cum-rap-phong-chieu.png`, `trinh-ve-so-do.png`, `trinh-ve-so-do.phong-moi.png`.
- `components/{SeatMap,DataTable,Tabs,Poster}.md`, `reference/react/seat.jsx`.

**Phạm vi:** PR thứ hai trong 3 PR của bước 6. Để lại: Bảng giá, Đơn hàng, Nhân viên, Cài đặt ⇒ **6c**; platform-admin ⇒ **bước 7**. 10 task.

## So màn với API (§5.10)

Đã so 25/12 với `cinema-be` main `a555cf0`, `cinema-fe` main `0fb8735`.

| Màn | Hiển thị | Nguồn | Kết quả |
|---|---|---|---|
| Phim | Tên, thể loại, ngôn ngữ, phân loại, thời lượng, khởi chiếu, trạng thái, poster | `GET /core/admin/movies` | OK |
| Phim | `Suất tuần này` | không có | **Thiếu nhỏ** ⇒ Task 2 |
| Form phim | Mọi ô | `POST`, `PUT /core/admin/movies` | OK. `PUT` ghi cả bản, không kiểm ai vừa sửa ⇒ **thiếu nhỏ**, Task 2 (câu 1) |
| Form phim | Tải ảnh, `tối đa 5 MB` | `POST /core/admin/media` nhận JPEG, PNG, WebP tới **2 MB** | Đổi chữ (câu 2) |
| Cụm | Tên, địa chỉ, giờ mở cửa; thêm, sửa | `GET/POST/PUT /core/admin/cinemas`; thêm cụm chỉ `TENANT_OWNER` | OK; quản lý cụm không thấy nút thêm |
| Cụm | `5 phòng` ở mọi cụm | phải tải sơ đồ của từng cụm | **Thiếu nhỏ** ⇒ Task 1 `roomCount` |
| Phòng | Tên, sơ đồ nhỏ, số ghế theo loại | `GET /cinemas/{id}/rooms` | OK |
| Phòng | `14 suất đang bán` (cũng là số ở dải cảnh báo của trình vẽ) | không có | **Thiếu nhỏ** ⇒ Task 1 `onSaleShows` |
| Phòng | `2D`, `2D · 3D` | phòng không có thuộc tính này | Bỏ, như 6a |
| Trình vẽ | Lưu sơ đồ | `POST /cinemas/{id}/rooms`, `PUT /rooms/{id}` (xóa hết ghế rồi ghi lại) | OK. Người lưu sau đè mất bản vẽ của người trước ⇒ **thiếu nhỏ**, Task 1 (câu 1) |
| Trình vẽ | `Thay đổi chỉ áp dụng cho các suất mở bán sau này` | booking giữ bản chụp lúc mở bán | Đúng. Riêng lúc đang mở bán mà phòng vừa đổi, `openOne` đọc ghế và khung lưới ở hai câu lệnh ⇒ có thể lệch: **thiếu nhỏ**, Task 1 |
| Trình vẽ | Tên phòng | API có, thiết kế **không vẽ chỗ nhập** | Thêm ô (câu 3) |
| Trình vẽ | Đổi số hàng, số cột của phòng đã có | API có, thiết kế **không vẽ** | Thêm nút (câu 3) |
| Trình vẽ | `Tối đa 26 hàng × 40 cột` | API cho 30 × 40 | FE giữ 26 (A–Z) |
| — | Xóa phim, phòng, cụm | không có API, thiết kế không vẽ | Không làm |

## Đã chốt với người dùng 25/12: cả 6 câu theo đề xuất

Các task đã viết theo đề xuất. Phần "Không đồng ý ⇒" giữ lại để tham khảo.

1. **Hai người cùng sửa một phòng hoặc một phim (Task 1, 2, 6, 9).** Hiện người lưu sau đè mất bản của người trước, không ai biết; với trình vẽ có thể mất nửa tiếng vẽ. Đề xuất **thêm số phiên bản**: lưu trên bản cũ ⇒ server từ chối 409, màn hình báo và cho chọn lấy bản mới hoặc lưu đè. Thông tin cụm (3 ô chữ) thì không cần. Không đồng ý ⇒ bỏ cột `version`, giữ cách người sau thắng.
2. **Dung lượng poster (Task 6).** Thiết kế ghi 5 MB, server nhận 2 MB. Đề xuất **giữ 2 MB và đổi chữ**: poster 600 × 900 thường dưới 500 KB, ảnh nằm trong Postgres và khách tải bằng điện thoại. Không đồng ý ⇒ đổi `MediaService.MAX_BYTES`, trang khách nặng hơn.
3. **Ba chỗ thiết kế trình vẽ còn thiếu (Task 8, 9).** Đề xuất:
   - Ô `Tên phòng` ở đầu cột phải. Phòng mới tự điền `Phòng 6` (số kế tiếp).
   - Nút `Đổi kích thước` cạnh dòng `12 hàng × 20 cột`, thêm hoặc bớt ở mép phải và mép dưới; bớt mà mất ghế thì hỏi lại.
   - **Không làm sửa tay** tên hàng và số ghế. Brief có nhắc, nhưng thiết kế ghi `Số ghế tự đánh lại sau mỗi lần sửa`.

   Không đồng ý phần sửa tay ⇒ thêm khoảng 1 task (ô sửa nhãn, kiểm trùng nhãn, giữ nhãn tay khi đánh lại).
4. **Tự nhập số hàng × số cột thì bắt đầu bằng gì (Task 8).** Thiết kế ra lưới trống. Đề xuất **điền sẵn ghế thường**, rồi khoét lối đi: ít thao tác hơn tô cả phòng. Không đồng ý ⇒ đổi một hàm.
5. **`Suất tuần này` (Task 2, 5).** Đề xuất đếm từ thứ Hai tới Chủ Nhật tuần này, mọi cụm của rạp, **gồm suất nháp, không gồm suất hủy**: cột này trả lời "đã xếp bao nhiêu suất". Không đồng ý ⇒ đổi điều kiện truy vấn.
6. **Chuyển phim sang Ngừng chiếu khi còn suất đang bán (Task 6).** Khách không còn thấy phim, nhưng suất vẫn mở và vé đã bán vẫn dùng được. Đề xuất **hỏi lại, nói rõ còn bao nhiêu suất, không chặn**, không tự hủy suất. Không đồng ý ⇒ chặn ở server bằng 409.

Quyết định kỹ thuật tự chọn:
- Đổi thời lượng phim **không** đổi giờ kết thúc của suất đã xếp (server tính lúc tạo suất). Form nhắc khi phim còn suất sắp chiếu.
- Hàng không có ghế nào (lối đi ngang) vẫn chiếm một chữ cái, theo thiết kế.
- Ghế đôi là một vật: xóa hoặc đè một nửa thì không để lại nửa ghế đôi (quy tắc ở Task 8). Nguồn để trống nửa còn lại trong một trường hợp; ở đây thành ghế thường.
- Công cụ `Ghế hỏng` kéo qua vùng lẫn lộn ⇒ tất cả thành hỏng; vùng đã hỏng hết ⇒ bỏ hỏng. Nguồn đảo từng ghế, vùng lẫn lộn sẽ rối.
- Quản lý cụm được sửa phim dùng chung cả rạp: API đang cho, giữ nguyên.
- Danh sách phim và phòng dùng `LiveData` 60 giây như Lịch chiếu. **Trang form và trình vẽ không tự hỏi lại**: chỉ so phiên bản lúc lưu.

## Global Constraints

- **Đã duyệt 25/12:** kế hoạch (cinema-be#29) và 6 câu trên.
- **Nhánh:** `feat/buoc-6b-phim-phong-trinh-ve` ở cả hai repo: `git fetch origin && git switch -c feat/buoc-6b-phim-phong-trinh-ve --no-track origin/main`. Không worktree. `cinema-be` = Task 1–2 (1 PR), `cinema-fe` = Task 3–10 (1 PR, dựng trên backend local chạy từ nhánh vá). PR FE ghi `Phụ thuộc DungTran1504/cinema-be#<số> (merge và triển khai trước)`. File chưa theo dõi trong `cinema-be` (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file.
- **Node 20.19.0:** đầu mỗi lệnh `export PATH="$HOME/.nvm/versions/node/v20.19.0/bin:$PATH"`, dùng `npx ng`. Java: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`.
- **Git:** commit tiếng Việt, kết thúc `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, kết thúc `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Không merge** khi người dùng chưa nói "duyệt"/"merge".
- Comment code tiếng Việt, ít, ngắn. TDD: thấy từng test đỏ đúng lý do rồi mới viết. **Không thêm thư viện.**
- Kiểm trước mỗi commit: FE `~/Workspace/cinema-booking/tools/check-fe.sh` ⇒ `KIỂM ĐỦ: XANH` (~25 giây); backend `./mvnw -q -T 4 test` (~50 giây). Agent đọc thêm `tools/quy-tac-agent-fe.md` (chỗ ghi 6a hiểu là 6b, ảnh `6b-tN-*.png`).
- Màu, chữ, khoảng cách: chỉ token `var(--…)`. `admin.css` đã khai toàn cục (`ad-mini`, `ad-pick`, `ad-split--l`, `ad-swatch`, `ad-list`, `ad-iconbtn`, `ad-seg`, `ad-banner`). Giữ DOM, class và chữ của nguồn, trừ chỗ kế hoạch ghi khác. **Không đặt `data-theme` trên `.ad`.**
- **Route** (trong khung, vai trò `TENANT_OWNER, CINEMA_MANAGER`): `/phim`, `/phim/moi`, `/phim/:id`, `/cum-rap`, `/cum-rap/:cinemaId/phong-moi`, `/cum-rap/phong/:roomId`. Menu thêm sau `Lịch chiếu`: `Phim` (`film`, `/phim`), `Cụm rạp & Phòng chiếu` (`building-2`, `/cum-rap`); mục sáng cả ở trang con.
- **Giới hạn:** sơ đồ 1–26 hàng × 1–40 cột (phòng cũ nhiều hàng hơn thì giữ, không cho thêm); phim 1–400 phút; poster JPEG/PNG/WebP, tối thiểu 600 × 900 px, tối đa 2 MB; tên phim ≤ 120, tên phòng ≤ 40, tên cụm ≤ 80 ký tự (`maxlength`, chỉ FE); lời gọi ghi quá 15 giây, tải ảnh quá 60 giây ⇒ `NETWORK`; hoàn tác giữ 100 bước.
- **Chép đúng từng ký tự:**
  - Phim (`d4-Movies`): `Danh sách phim dùng chung cho mọi cụm của ${rạp}.`, `Thêm phim`, `Tất cả`, `Đang chiếu`, `Sắp chiếu`, `Ngừng chiếu`, `Tìm theo tên phim`, `Mọi phân loại`, cột `Phim`, `Phân loại`, `Thời lượng`, `Khởi chiếu`, `Suất tuần này`, `Trạng thái`, `Sửa`; `Không có phim nào ở mục này`.
  - Form (`d4-MovieForm`): `Hủy`, `Lưu thay đổi`, `Poster`, `Tải ảnh khác`, `Xóa`, `Tên phim`, `Trạng thái`, `Thời lượng`, `phút`, `Ngày khởi chiếu`, `Ngôn ngữ`, `Phân loại tuổi`, `Thể loại`, `Cách nhau bằng dấu phẩy`, `Đạo diễn`, `Diễn viên`, `Mô tả`, `Hiện trên trang chi tiết phim, nên dưới 400 ký tự`.
  - Cụm (`d4-Rooms`): `Chọn một cụm để xem phòng, rồi mở trình vẽ để sửa sơ đồ ghế.`, `Thêm cụm rạp`, `Sửa thông tin cụm`, `Thêm phòng`, `Mở trình vẽ`, `${n} phòng`, `mở cửa ${giờ}`, `${n} suất đang bán`, `${n} ghế`, `${n} thường`, `${n} VIP`, `${n} đôi`.
  - Trình vẽ (`d4-Editor`): `Trình vẽ sơ đồ ghế · ${phòng}`, `Xem như khách thấy`, `Lưu sơ đồ`, `${phòng} đang có ${n} suất mở bán.` + `Thay đổi chỉ áp dụng cho các suất mở bán sau này; vé đã bán giữ nguyên ghế.`, `Chọn`, `Thường`, `VIP`, `Đôi`, `Lối đi`, `Ghế hỏng`, `Hoàn tác`, `Làm lại`, `Đánh số`, `Trái → phải`, `Phải → trái`, `${a} hàng × ${b} cột`, `Kéo chuột qua nhiều ô để tô cả vùng bằng công cụ đang chọn`, `Thống kê`, `Ghế thường`, `Ghế VIP`, `Ghế đôi`, `${n} (${2n} chỗ)`, `Ghế hỏng, không bán`, `Ghế bán được`, `Kiểm lỗi`, `Hàng ${h}, ghế ${g}: ghế đôi chỉ có 1 ô. Vẽ thêm ô liền bên cạnh hoặc đổi thành ghế thường.`, `Mọi hàng đều có tên (A–${z})`, `Số ghế tự đánh lại sau mỗi lần sửa`, `Bắt đầu sơ đồ ${phòng}`, `Chọn một mẫu gần giống rồi sửa tiếp, hoặc tự nhập số hàng và số cột.`, `Nhỏ` `8 hàng × 12 ghế`, `Vừa` `12 hàng × 18 ghế`, `Lớn` `16 hàng × 24 ghế`, `Số hàng`, `Số cột`, `Tối đa 26 hàng × 40 cột`, `Để sau`, `Tạo sơ đồ`.
  - Tự đặt: `Thêm phim` (tiêu đề form mới), `JPG, PNG hoặc WebP, tỉ lệ 2:3, tối thiểu 600 × 900 px, tối đa 2 MB.`, `Ảnh lệch tỉ lệ 2:3 nên sẽ bị cắt mép.`, `Chưa mở bán suất nào`, `${n} hỏng`, `Tên phòng`, `Đổi kích thước`, `Bỏ ${n} ghế nằm ngoài khung mới?`, `Phòng chưa có ghế nào.`, `Phòng này đang đánh số riêng. Lưu lại thì số ghế đánh theo chiều đã chọn.`, `Quay lại trình vẽ`, `Phòng này vừa được người khác sửa.`, `Phim này vừa được người khác sửa.`, `Lấy bản mới`, `Lưu đè bản đó`, `Bạn có thay đổi chưa lưu` / `Rời trang này thì mất các thay đổi vừa làm.` / `Ở lại` / `Rời trang`.
- **Docker:** Testcontainers (Task 1–2) và Compose cần Docker. `docker info` lỗi ⇒ hỏi trước khi mở Docker Desktop. **Ổ dưới 8 GB (`df -k /`) ⇒ dừng, hỏi.** Không xóa container, image, cache; không đụng container công việc. Backend local: `docker compose --profile apps start`; sau Task 2 build lại image `core-api` từ nhánh vá (`docker-credential-desktop` treo thì thêm `-Djib.from.image=docker://eclipse-temurin:21-jre`). Cuối kế hoạch `stop`, không `down`.
- **Mật khẩu, token:** đọc từ `cinema-fe/scripts/seed-dev.example.env`; không in ra chat, log, ảnh, PR. Sai 5 lần/15 phút là bị khóa.
- **Dữ liệu thử:** thử phòng và phim mới ở rạp Hải Đăng hoặc cụm mới, tên bắt đầu `Thử 6b`, vì không có API xóa. Không sửa sơ đồ Phòng 1, 3, 5 của Mây Xanh Quận 1 trừ khi trả lại nguyên trạng: seed và vòng demo dùng các phòng này.
- **Kiểm trình duyệt:** `playwright-core` theo mục "Kiểm trên trình duyệt" ở `cinema-fe/CLAUDE.md`. Ảnh lưu `/Users/dungtran/Workspace/cdp-frontend/.playwright-mcp/6b-tN-*.png` (không xóa thư mục đó).
- Sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md`.

## Review Focus

1. **Rời trang khi chưa lưu:** bấm menu, nút Back, F5, đăng xuất, đổi cụm ở thanh trên lúc đang vẽ. Phải hỏi lại, không mất bản vẽ. Pin ở Task 4 (`'đang có thay đổi thì hỏi trước khi rời'`, `'đăng xuất cũng hỏi'`), Task 9 (`'đổi cụm ở thanh trên không đổi phòng đang vẽ'`).
2. **Mất phản hồi khi lưu:** server có thể đã lưu rồi. Không ra hai phòng, hai phim, hai cụm; bấm lưu lại không bị báo "người khác sửa" vì chính bản mình vừa lưu. Pin ở Task 6 (`'mất phản hồi khi sửa rồi bấm lại: 409 mà server đã mang đúng bản của mình thì coi là đã lưu'`), Task 7 (`'thêm cụm mất phản hồi'`), Task 9 (`'thêm phòng mất phản hồi: không tạo phòng thứ hai'`).
3. **Hai người cùng vẽ một phòng:** người sau bị báo, bản vẽ của mình còn nguyên trên màn để chọn. Pin ở Task 1 (`staleRoomVersionIsRejected`), Task 9 (`'409 thì giữ bản vẽ, cho lấy bản mới hoặc lưu đè'`).
4. **Tô ở mép và đè lên ghế đôi:** cột cuối, vùng lẻ ô, đè nửa ghế đôi, xóa nửa ghế đôi; mỗi lần đều hoàn tác được và không sinh nửa ghế đôi. Pin ở Task 8 (bảng ca của `paint`).
5. **Dữ liệu không đẹp như seed:** phòng đánh số riêng, hàng không có ghế, phim thiếu poster, ngày, thể loại, ngôn ngữ ngoài danh sách; rạp chưa có cụm, cụm chưa có phòng. Không mất dữ liệu cũ khi chỉ sửa một ô khác. Pin ở Task 6 (`'ngôn ngữ lạ được giữ nguyên'`), Task 7 (`'cụm chưa có phòng'`), Task 8 (`'đánh số riêng'`, `'hàng trống giữ nguyên'`).

---

### Task 1: cinema-be — phòng có phiên bản, đếm suất đang bán, mở bán đọc một sơ đồ — *câu 1*

**Files:**
- Create `core-api/src/main/resources/db/migration/V8__room_movie_version.sql`, `core-api/src/main/java/com/cinema/core/cinema/AdminCinemaView.java`
- Modify `core-api/src/main/java/com/cinema/core/cinema/{CinemaService,CinemaController,RoomView}.java`, `showtime/ShowtimeService.java` (`openOne`)
- Test `core-api/src/test/java/com/cinema/core/{CinemaRoomApiTest,ShowtimeApiTest}.java`

**Interfaces:**
- V8: `room.version int not null default 0`, `movie.version int not null default 0`, index `showtime_tenant_start_idx on showtime (tenant_id, starts_at)`. Bản cũ của service chạy được trên lược đồ này.
- `RoomRequest(String name, RoomLayout layout, Integer version)`; `version` null ⇒ không kiểm (seed, FE cũ).
- `RoomView(UUID id, UUID cinemaId, String name, RoomLayout layout, Map<String, Long> seatCounts, int version, long onSaleShows)`. `onSaleShows` = suất `ON_SALE` có `sales_close_at` sau `clock.instant()`. `rooms(cinemaId)` đếm bằng **một** truy vấn `group by room_id`.
- `updateRoom`: `update room … set version = version + 1 where id = ? and (cast(? as int) is null or version = ?)`; 0 dòng ⇒ 409 `ROOM_CHANGED` `Phòng này vừa được người khác sửa`, ghế giữ nguyên.
- `AdminCinemaView(UUID id, String name, String address, String openingHours, long roomCount)` cho `GET/POST/PUT /admin/cinemas`. `CinemaView` của API công khai không đổi.
- `openOne`: khóa `select id from room where id = ? for share` trước khi đọc ghế và khung lưới.

- [ ] **Step 1: Test đỏ.**
  - `CinemaRoomApiTest`: `staleRoomVersionIsRejected` (hai người cùng đọc version 0; người một lưu ⇒ 200, `version` 1; người hai lưu với 0 ⇒ 409 `ROOM_CHANGED`, `GET` vẫn là sơ đồ của người một); `roomUpdateWithoutVersionStillWorks`; `roomsReportOnSaleShows` (1 suất đang bán, 1 nháp, 1 hủy, 1 đã quá giờ đóng bán ⇒ `1`; phòng khác ⇒ `0`); `cinemasReportRoomCount` (cụm 2 phòng và cụm mới ⇒ `2`, `0`; quản lý chỉ thấy cụm của mình).
  - `ShowtimeApiTest.openWaitsForRoomBeingEdited`: `ownerTx()` khóa dòng phòng, đổi `rows/cols/row_labels` và ghế; gọi mở bán ở luồng khác, `awaitLockWaiters(1)`, commit ⇒ payload gửi booking có khung lưới và ghế **cùng** bản mới.
- [ ] **Step 2:** `./mvnw -q -pl core-api -am test -Dtest='CinemaRoomApiTest,ShowtimeApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Commit `core-api: phòng có số phiên bản, đếm suất đang bán; mở bán đọc trọn một sơ đồ`.

### Task 2: cinema-be — phim có phiên bản, đếm suất theo phim; PR — *câu 1, 5, 6*

**Files:**
- Create `core-api/src/main/java/com/cinema/core/movie/MovieStats.java`
- Modify `movie/{MovieController,MovieService,MovieRequest,MovieView}.java`
- Test `MovieApiTest.java`, `TenantIsolationCoreTest.java`

**Interfaces:**
- `MovieRequest(…, String status, Integer version)`, `MovieView(…, String status, int version)`; cách kiểm như Task 1, lỗi 409 `MOVIE_CHANGED` `Phim này vừa được người khác sửa`.
- `GET /api/v1/core/admin/movies/stats` (chỉ `MANAGERS`) ⇒ `List<MovieStats(UUID movieId, long weekShows, long upcomingShows, long onSaleShows)>`, mọi cụm của rạp, phim không có suất thì không có dòng.
  - `weekShows`: không hủy, `starts_at` trong [00:00 thứ Hai, 00:00 thứ Hai sau) giờ VN (`CinemaTime`).
  - `upcomingShows`: không hủy, `starts_at` sau bây giờ. `onSaleShows`: `ON_SALE`, `sales_close_at` sau bây giờ.

- [ ] **Step 1: Test đỏ.** `staleMovieVersionIsRejected`, `movieUpdateWithoutVersionStillWorks`; `statsCountThisWeekOnly` (đồng hồ ghim thứ Tư: suất Chủ Nhật tuần trước 23:30, thứ Hai 00:00, Chủ Nhật 23:30, thứ Hai sau 00:00, một suất hủy ⇒ `weekShows` 2); `statsSplitUpcomingAndOnSale`; `cashierCannotReadStats` ⇒ 403; `TenantIsolationCoreTest`: số suất của rạp khác không lọt vào.
- [ ] **Step 2:** `./mvnw -q -pl core-api -am test -Dtest='MovieApiTest,TenantIsolationCoreTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh. Build lại image `core-api`, `docker compose --profile apps up -d core-api`, `smoke.sh` ⇒ PASS.
- [ ] **Step 5:** Commit `core-api: phim có số phiên bản, đếm suất theo phim`. Review độc lập nhánh backend, sửa một lượt. Push, mở PR `Bước 6b: phiên bản phòng và phim, đếm suất cho màn Phim và Phòng`. Ghi rõ: chỉ thêm cột và trường, FE hiện tại chạy tiếp được. Không merge, không chờ duyệt mới làm Task 3.

### Task 3: seat-map — vẽ được bằng bàn phím

Hiện ô trống có `tabindex="-1"` và phím mũi tên bỏ qua ô trống: phòng toàn ô trống thì không vào được bằng bàn phím, và ghế vừa xóa thì mất luôn chỗ đang đứng.

**Files:** Modify `projects/seat-map/src/lib/{nav,seat-map}.ts`, `seat-map.html`; test `nav.spec.ts`, `seat-map.spec.ts`

**Interfaces:**
- `nav.ts`: `interface GridPos { row: string; col: number }`; `moveCell(room: Room, from: GridPos, key: NavKey): GridPos` — đi từng ô trong lưới `rows × cols`, tới mép thì đứng yên; gặp ghế đôi thì về cột đầu của ghế, rời ghế đôi sang phải thì nhảy 2 cột; `Home`/`End` về ô đầu/cuối hàng.
- `cb-seat-map` ở `mode="editor"`: cả lưới có đúng **một** điểm dừng Tab (đầu tiên là ô đầu của hàng đầu); Enter và Space phát `paint` như bấm chuột; `room` đổi sau khi tô thì focus ở lại đúng ô đó, dù ô vừa đổi từ `cb-cell-empty` thành ghế hoặc ngược lại. Focus đang ở ngoài sơ đồ thì không kéo vào.
- `customer`, `cashier`: không đổi gì.

- [ ] **Step 1: Test đỏ.** `nav.spec.ts`: 4 hướng, mép, vào và ra ghế đôi từ hai phía, lên/xuống giữa ghế đôi và ghế đơn, `Home`/`End`. `seat-map.spec.ts`: `'phòng toàn ô trống vẫn vào được bằng Tab'`; `'Enter trên ô trống phát paint, xóa rồi thì focus ở lại ô đó'`; `'một điểm dừng Tab'`; `'room đổi lúc focus ở ngoài thì không cướp focus'`; test cũ của khách và quầy giữ nguyên, vẫn xanh.
- [ ] **Step 2:** `npx ng test seat-map --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `npx ng test booking-web --watch=false` ⇒ xanh.
- [ ] **Step 5:** `check-fe.sh`. Commit `seat-map: trình vẽ đi được từng ô bằng bàn phím, tô xong giữ nguyên chỗ`.

### Task 4: API ghi, hỏi trước khi rời trang — *Review Focus 1*

**Files:**
- Modify `projects/api-client/src/lib/{models,staff.api,staff.spec}.ts`, `projects/ui/src/lib/data/data-table.{ts,spec.ts}`, `projects/cinema-admin/src/app/core/rap.store.{ts,spec.ts}`, `shell/admin-shell.{ts,html,spec.ts}`, `app.config.ts`
- Create `projects/cinema-admin/src/app/shared/{unsaved-changes.ts,unsaved-changes.spec.ts,fold.ts}`

**Interfaces:**
- `models.ts`: `RoomLayout` (tách từ `RoomView.layout`); `RoomView` thêm `version: number; onSaleShows: number`; `MovieView` thêm `version: number`; `AdminCinemaView extends CinemaView { roomCount: number }`; `MovieStats { movieId; weekShows; upcomingShows; onSaleShows }`; `MovieInput` (mọi trường của `MovieView` trừ `id`, `version?: number`); `RoomInput { name: string; layout: RoomLayout; version?: number }`; `CinemaInput { name: string; address: string | null; openingHours: string | null }`.
- `StaffApi`: `cinemas(): Observable<AdminCinemaView[]>`, `createCinema(r)`, `updateCinema(id, r)`, `room(id)`, `createRoom(cinemaId, r)`, `updateRoom(id, r)`, `movieStats()`, `createMovie(r)`, `updateMovie(id, r)`, `uploadMedia(file: Blob): Observable<{ id: string; url: string }>` (`FormData` trường `file`).
- `RapStore.refreshCinemas(): Promise<AdminCinemaView[]>` — tải lại danh sách cụm, giữ cụm đang chọn.
- `cb-data-table`: `TableColumn.srHeader?: boolean` ⇒ tiêu đề chỉ cho trình đọc màn hình.
- `fold(s: string): string` — bỏ dấu, chữ thường; chuyển từ `pos.model.ts`, quầy dùng chung.
- `UnsavedChanges` (root): `track(dirty: Signal<boolean>, destroyRef: DestroyRef): void`; `confirm(): Promise<boolean>` (không có gì chưa lưu ⇒ `true` ngay); `asking: Signal<boolean>`; `answer(leave: boolean): void`. Có `beforeunload` khi đang có thay đổi.
- `unsavedGuard: CanDeactivateFn<unknown>` ⇒ `confirm()`; phiên đã hết (`session.state() !== 'in'`) ⇒ cho đi. `app.config.ts` thêm `withRouterConfig({ canceledNavigationResolution: 'computed' })`: mặc định của Angular làm lệch lịch sử trình duyệt khi người dùng bấm Back rồi chọn Ở lại.
- `AdminShell`: vẽ hộp hỏi một lần cho cả khung; `logout()` gọi `confirm()` **trước** khi xóa phiên.

- [ ] **Step 1: Test đỏ.** `staff.spec.ts`: phương thức, đường dẫn, thân của 9 lời gọi; tải ảnh không tự đặt `Content-Type`; quá giờ ⇒ `NETWORK`. `unsaved-changes.spec.ts`: `'đang có thay đổi thì hỏi trước khi rời'` (Ở lại ⇒ địa chỉ và trang giữ nguyên; Rời trang ⇒ đi); `'bấm Back rồi Ở lại: bấm Back lần nữa vẫn về đúng trang trước'`; `'không có gì thì đi ngay'`; `'F5 thì trình duyệt hỏi'` (`beforeunload` bị `preventDefault`); `'trang đóng rồi thì thôi theo dõi'`. `admin-shell.spec.ts`: `'đăng xuất cũng hỏi'` (Ở lại ⇒ phiên còn). `rap.store.spec.ts`: `refreshCinemas` giữ cụm đang chọn.
- [ ] **Step 2:** `npx ng test api-client --watch=false; npx ng test ui --watch=false; npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5:** `check-fe.sh`. Commit `cinema-admin: API ghi phim, cụm, phòng, ảnh; hỏi trước khi rời trang chưa lưu`.

### Task 5: cinema-admin — danh sách phim — *câu 5*

**Files:** Create `projects/cinema-admin/src/app/pages/movies/{movies.model.ts,movies.model.spec.ts,movies.page.ts,movies.page.html,movies.page.css,movies.page.spec.ts}`; modify `app.routes.ts`, `shell/nav.ts`, `shell/admin-shell.spec.ts`

**Interfaces:**
- `MOVIE_STATUS: Record<MovieStatus, { tone; icon; label }>` — `success film Đang chiếu`, `info calendar Sắp chiếu`, `neutral ban Ngừng chiếu`.
- `filterMovies(list: MovieView[], f: { status: MovieStatus | 'all'; text: string; rating: string }): MovieView[]` — tìm không dấu (`fold`); xếp Đang chiếu, Sắp chiếu, Ngừng chiếu, trong nhóm giữ thứ tự server.
- `movieTabs(list): TabItem[]` — số đếm theo cả danh sách, không theo ô tìm.
- `MoviesPage`: `LiveData` khóa `phim`, 60 giây. `movieStats` lỗi ⇒ cột hiện `—`, danh sách vẫn dùng được. Dòng phụ của phim: thể loại nối `, `, rồi ` · ` và ngôn ngữ, bỏ phần trống. Khởi chiếu trống ⇒ `—`. `Sửa` có `aria-label="Sửa ${tên}"`. Rạp chưa có phim ⇒ `cb-empty-state` `Rạp chưa có phim nào` kèm nút `Thêm phim`.

- [ ] **Step 1: Test đỏ.** Lọc theo tab, tìm `mua he` ra `Mùa Hè Ở Phố Cũ`, lọc `T16`, ba điều kiện cùng lúc; số đếm tab không đổi khi gõ tìm; stats lỗi ⇒ `—`; `0` suất ⇒ `—`; tab trống ⇒ `Không có phim nào ở mục này`; phim thiếu ngày, thể loại, ngôn ngữ, poster không vỡ dòng; menu có `Phim`, sáng ở `/phim/moi`.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. Nút `Thêm phim`, `Sửa` trỏ tới route của Task 6.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `phim.png`; 1024, 1366 không tràn ngang; tab bằng mũi tên.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: danh sách phim — lọc, tìm không dấu, số suất tuần này`.

### Task 6: cinema-admin — thêm, sửa phim, tải poster — *câu 1, 2, 6*

**Files:** Create `projects/cinema-admin/src/app/pages/movies/{movie-form.model.ts,movie-form.model.spec.ts,movie-form.page.ts,movie-form.page.html,movie-form.page.css,movie-form.page.spec.ts,poster-file.ts,poster-file.spec.ts}`; modify `app.routes.ts`

**Interfaces:**
- `interface MovieDraft { title; status: MovieStatus; minutes; release; language; rating: Rating; genres; director; cast; description: string; posterUrl: string | null }` (ô chữ giữ nguyên như gõ).
- `toDraft(m?: MovieView): MovieDraft` — phim mới: `COMING_SOON`, `P`. `toInput(d: MovieDraft, version?: number): MovieInput` — cắt khoảng trắng, chuỗi rỗng ⇒ `null`, thể loại tách dấu phẩy, bỏ trống và trùng.
- `parseViDate(text: string): string | null` — `19/12/2026`, `1/2/2027` ⇒ ISO; `31/02/2026`, `2026` ⇒ `null`.
- `validateMovie(d): Partial<Record<keyof MovieDraft, string>>` — `Bạn nhập tên phim nhé`; `Thời lượng từ 1 đến 400 phút`; `Bạn nhập ngày dạng 19/12/2026 nhé` (để trống được).
- `LANGUAGES`: `Tiếng Việt`, `Tiếng Anh · Phụ đề`, `Tiếng Hàn · Phụ đề`, `Tiếng Nhật · Phụ đề`, `Tiếng Trung · Phụ đề`, `Lồng tiếng Việt`, kèm lựa chọn trống `Chưa chọn`; giá trị khác đang có thì thêm vào danh sách và chọn sẵn.
- `checkPoster(file: File, size: (f: File) => Promise<{ w: number; h: number }>): Promise<{ error?: string; note?: string }>` — sai loại, quá 2 MB, nhỏ hơn 600 × 900, không đọc được ⇒ `error`; lệch 2:3 quá 2% ⇒ `note`. `imageSize` dùng `createImageBitmap`.
- `MovieFormPage`: sửa thì đọc phim từ `movies()` (API không có `GET` một phim), không thấy ⇒ màn lỗi kèm link về danh sách. Tiêu đề là tên đang lưu trên server; huy hiệu `Sắp chiếu · 19/12`. Chọn ảnh là tải lên ngay, đang tải thì khóa nút lưu; tải lỗi thì giữ poster cũ. Huy hiệu phân loại đè góc poster như `cb-movie-card`. Gợi ý thời lượng `1 giờ 55 phút`.
  - Lưu xong ⇒ về `/phim`, toast `Đã lưu ${tên}`. Lỗi `VALIDATION_FAILED` ⇒ gắn vào đúng ô theo `details.fields`.
  - Đổi sang Ngừng chiếu mà `onSaleShows > 0` ⇒ hộp hỏi `Phim còn ${n} suất đang bán. Ngừng chiếu thì khách không thấy phim trên trang bán vé nữa; vé đã bán vẫn dùng được.` với `Để sau`, `Vẫn ngừng chiếu`. Đổi thời lượng mà `upcomingShows > 0` ⇒ dòng nhắc `${n} suất đã xếp giữ nguyên giờ kết thúc cũ.` Stats lỗi ⇒ không nhắc, không chặn.
  - Mất phản hồi ⇒ tải lại danh sách: có phim mang đúng nội dung đã gửi (thêm: `id` chưa từng thấy; sửa: đúng `id`) ⇒ coi là đã lưu. 409 `MOVIE_CHANGED` ⇒ tải lại: trùng nội dung mình gửi ⇒ đã lưu; khác ⇒ dải đỏ `Phim này vừa được người khác sửa.` + `Lấy bản mới` (ô mình đã đổi thì giữ, ô khác theo bản mới).

- [ ] **Step 1: Test đỏ.**
  - Model: đi về `toDraft` ⇒ `toInput` không đổi dữ liệu; `'ngôn ngữ lạ được giữ nguyên'`; thể loại `"Hành động, , hành động ,Tâm lý"` ⇒ 2 mục; ngày sai, năm nhuận; 0, 401, `abc` phút; `checkPoster` từng nhánh.
  - Page: thêm phim đủ ô ⇒ thân POST đúng; tên trống ⇒ không gửi, focus vào ô lỗi đầu tiên; bấm Lưu hai lần ⇒ một POST; ảnh đang tải ⇒ khóa lưu, xong ⇒ `posterUrl` là `url` trả về; `Xóa` ⇒ `posterUrl: null`; ngừng chiếu còn 14 suất ⇒ hỏi, `Để sau` ⇒ không gửi; `'thêm phim mất phản hồi mà đã có thì coi là đã lưu'`; `'mất phản hồi khi sửa rồi bấm lại: 409 mà server đã mang đúng bản của mình thì coi là đã lưu'`; `'người khác sửa: lấy bản mới, giữ ô mình đã đổi'`; chưa lưu mà bấm `Hủy` ⇒ hỏi.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×960: so `phim.sua.png`; thêm một phim thật kèm ảnh 800 × 1200 (tự vẽ bằng canvas, không dùng poster phim có thật) ⇒ trang khách thấy phim và poster ở Sắp chiếu; ảnh 300 × 400, ảnh 3 MB, file `.gif` ⇒ báo đúng; hai cửa sổ cùng sửa một phim; làm hết bằng bàn phím.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: thêm và sửa phim, tải poster, báo khi người khác vừa sửa`.

### Task 7: cinema-admin — Cụm rạp & Phòng chiếu, nối các lối vào — *Review Focus 5*

**Files:**
- Create `projects/cinema-admin/src/app/pages/rooms/{rooms.model.ts,rooms.model.spec.ts,rooms.page.ts,rooms.page.html,rooms.page.css,rooms.page.spec.ts,room-mini.ts,cinema-form.ts,cinema-form.spec.ts}`
- Modify `app.routes.ts`, `shell/nav.ts`, `pages/overview/{overview.model,overview.page}.*`, `pages/schedule/{schedule.page.html,showtime-form.html}` + spec

**Interfaces:**
- `roomMix(r: RoomView): { total: string; mix: string }` — `207 ghế`, `158 thường · 40 VIP · 9 đôi`, có ghế hỏng thì thêm ` · 2 hỏng`; tổng gồm cả ghế hỏng.
- `app-room-mini` (`input layout: RoomLayout`) — lưới `.ad-mini`, `aria-hidden`; class `is-vip`, `is-couple`, `is-blocked`.
- `RoomsPage`: cụm đang xem **là** `rap.cinema()`; chọn ở cột trái và ở thanh trên là một. `LiveData` khóa `cinemaId`, 60 giây. Huy hiệu `${n} suất đang bán` hoặc `Chưa mở bán suất nào`. `Thêm cụm rạp` chỉ hiện với `TENANT_OWNER`.
- `app-cinema-form`: input `edit?: AdminCinemaView`, `names: string[]`; output `saved: AdminCinemaView`, `dismiss`. Ô `Tên cụm rạp` (bắt buộc, trùng ⇒ `Rạp đã có cụm tên này`), `Địa chỉ`, `Giờ mở cửa` (gợi ý `Ví dụ 08:00 – 24:00`). `[backdropDismiss]="false"`. Thêm xong ⇒ `refreshCinemas()` và chọn cụm mới. Mất phản hồi khi thêm ⇒ `refreshCinemas()`: có cụm mới đúng tên đã gửi ⇒ coi là đã lưu.
- Lối vào:
  - Tổng quan: `Phòng 3 có 2 ghế hỏng` có link `Sửa` ⇒ `/cum-rap/phong/${id}` (`Attention.link.query` thành tùy chọn).
  - Tổng quan, Lịch chiếu khi rạp chưa có cụm: nút `Thêm cụm rạp` ⇒ `/cum-rap`, chỉ với chủ rạp. Lịch chiếu khi cụm chưa có phòng: nút `Thêm phòng` ⇒ `/cum-rap/${cinemaId}/phong-moi`.
  - Hộp tạo suất: phòng không có ghế bán được ⇒ `Phòng này chưa có ghế bán được.`

- [ ] **Step 1: Test đỏ.** `roomMix` đủ loại, chỉ một loại, có ghế hỏng; `'cụm chưa có phòng'` ⇒ `cb-empty-state` kèm `Thêm phòng`; đổi cụm ở cột trái ⇒ thanh trên đổi theo, phản hồi cụm cũ về muộn không đè; quản lý cụm không thấy `Thêm cụm rạp`; `'thêm cụm mất phản hồi'` ⇒ một cụm; tên trùng ⇒ khóa lưu; sửa cụm ⇒ thanh trên đổi tên ngay; 4 lối vào ở trên.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×960: so `cum-rap-phong-chieu.png` (khác: không có `2D`, `3D`; seed có 3 phòng); Hải Đăng một cụm; thêm cụm `Thử 6b`; dưới 1200px một cột.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: Cụm rạp & Phòng chiếu — thêm, sửa cụm, sơ đồ thu nhỏ, số suất đang bán`.

### Task 8: Trình vẽ — phần tính toán — *câu 3, 4; Review Focus 4, 5*

**Files:** Create `projects/cinema-admin/src/app/pages/editor/{editor.model.ts,editor.model.spec.ts}`

**Interfaces** (hàm thuần, không sửa tham số; không có gì đổi thì trả lại đúng đối tượng cũ):
```ts
export type Tool = 'select' | 'standard' | 'vip' | 'couple' | 'aisle' | 'blocked';
export type Direction = 'ltr' | 'rtl';
/** 'tail' là ô thứ hai của ghế đôi. */
export type Cell = { type: SeatType | 'tail'; broken: boolean } | null;
export interface Sketch { labels: string[]; cells: Cell[][] }
export function fromLayout(l: RoomLayout): { sketch: Sketch; dir: Direction; custom: boolean };
export function toLayout(s: Sketch, dir: Direction): RoomLayout;
export function toRoom(name: string, s: Sketch, dir: Direction): Room; // id ghế = `${hàng}:${cột}`, ổn định khi đánh số lại
export function paint(s: Sketch, tool: Tool, at: PaintCell[]): Sketch;
export function filled(rows: number, cols: number): Sketch; // toàn ghế thường
export function template(id: 'small' | 'medium' | 'large'): Sketch; // ROOMS.p1, p3, p5 của lib seat-map
export function resize(s: Sketch, rows: number, cols: number): Sketch; // thêm bớt ở mép phải, mép dưới; ô thêm là ô trống
export function seatsLost(s: Sketch, rows: number, cols: number): number;
export function stats(s: Sketch): { standard: number; vip: number; couple: number; broken: number; sellable: number };
export function problems(s: Sketch): { text: string; ids: string[] }[];
export class History<T> { constructor(value: T); readonly value: T; readonly canUndo: boolean; readonly canRedo: boolean; push(v: T): History<T>; undo(): History<T>; redo(): History<T> }
```
- Đánh số: theo hàng, từ 1, bỏ qua ô trống, ghế đôi tính một số, ghế hỏng vẫn có số; nhãn = chữ hàng + số. `fromLayout` đoán chiều; không khớp chiều nào ⇒ `custom: true`, `dir: 'ltr'`.
- `paint`, xét từng hàng từ trái sang:

| Công cụ | Ô đang là | Kết quả |
|---|---|---|
| `standard`, `vip` | trống, ghế đơn | ghế loại đó, giữ dấu hỏng |
| `standard`, `vip` | ghế đôi | cả hai ô thành loại đó |
| `couple` | ô `c` và `c+1` | một ghế đôi; vùng nhiều ô thì ghép từng cặp; lẻ một ô thì lấy thêm ô bên phải |
| `couple` | cột cuối, không còn ô bên phải | không đổi |
| `couple` | đè một nửa ghế đôi khác | nửa còn lại thành ghế thường |
| `aisle` | ghế đơn, ghế đôi | trống (ghế đôi: cả hai ô) |
| `blocked` | vùng còn ghế chưa hỏng | mọi ghế trong vùng thành hỏng; ô trống bỏ qua |
| `blocked` | mọi ghế trong vùng đã hỏng | bỏ hỏng hết |
| `select` | bất kỳ | không đổi |

- `resize` cắt ngang ghế đôi ở cột cuối ⇒ nửa còn lại thành ghế thường, và ghế đôi đó tính là một ghế mất.
- `problems`: `Phòng chưa có ghế nào.`; ghế đôi thiếu ô (chỉ gặp ở dữ liệu cũ) theo câu của thiết kế.

- [ ] **Step 1: Test đỏ.** Mỗi dòng của bảng trên một test; `fromLayout` rồi `toLayout` không đổi với sơ đồ seed Phòng 1, 3, 5 (chép vào fixture) và bản đánh số phải sang trái; `'đánh số riêng'`; `'hàng trống giữ nguyên'` (nhãn hàng và số hàng không đổi); số liệu Phòng 3 của ảnh (158, 40, 9 đôi, 2 hỏng ⇒ bán được 205); `resize` lên, xuống, qua ghế đôi, quá Z; `History` 101 bước, làm lại mất khi vẽ tiếp; `paint` không sửa tham số (`Object.freeze` sâu); 26 × 40 tô cả phòng dưới 50 ms.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS. Phá thử 3 dòng của bảng, mỗi lần phải có test đỏ, rồi trả lại.
- [ ] **Step 5:** `check-fe.sh`. Commit `cinema-admin: phần tính toán của trình vẽ — tô, đánh số, đổi kích thước, hoàn tác`.

### Task 9: Trình vẽ — màn hình, lưu — *câu 1, 3, 4; Review Focus 1, 2, 3*

**Files:** Create `projects/cinema-admin/src/app/pages/editor/{editor.page.ts,editor.page.html,editor.page.css,editor.page.spec.ts,size-dialog.ts,size-dialog.spec.ts}`; modify `app.routes.ts`

**Interfaces:**
- Consumes: Task 3, 4, 8; `StaffApi.{room,rooms,createRoom,updateRoom,prices}`.
- `app-size-dialog`: input `mode: 'start' | 'resize'`, `name: string`, `sketch?: Sketch`; output `picked: Sketch`, `dismiss`. `start`: 3 mẫu (`role="radio"`, đi bằng mũi tên) và hai ô số; gõ vào ô số thì bỏ chọn mẫu, dùng `filled`. `resize`: hai ô số điền sẵn; `seatsLost > 0` ⇒ hiện `Bỏ ${n} ghế nằm ngoài khung mới?` và nút thành `Vẫn đổi`. Ngoài 1–26, 1–40 ⇒ báo lỗi, khóa nút.
- `EditorPage`:
  - Phòng mới: tên = `Phòng ${số lớn nhất + 1}`, mở hộp `start`; `Để sau` ⇒ về `/cum-rap`. Phòng cũ: `room(id)`, đường dẫn trên đầu ghi cụm **của phòng**, không theo ô chọn cụm ở thanh trên.
  - `Ctrl/⌘ + Z`, `Ctrl/⌘ + Shift + Z`; đang gõ trong ô chữ thì để trình duyệt lo. Đổi chiều đánh số, đổi kích thước cũng là một bước hoàn tác.
  - `Chọn`: bấm hoặc kéo chỉ tô viền; dòng dưới sơ đồ ghi `Đang chọn F7 · VIP` hoặc `Đang chọn ${n} ô`. Bấm một lỗi ⇒ chọn đúng ghế lỗi.
  - Tô xong đọc cho trình đọc màn hình: `Đã tô ${n} ô: ${công cụ}`.
  - `Lưu sơ đồ` khóa khi: chưa đổi gì, có lỗi, tên trống hoặc trùng phòng khác trong cụm (`Cụm này đã có ${tên}`), mất mạng, đang lưu.
  - `Xem như khách thấy`: thay vùng vẽ bằng `cb-seat-map mode="customer"` nền tối (`data-theme="dark"` và `cbBrandScope` trên đúng vùng đó) với giá của cụm; không tải được giá thì bỏ chú thích giá. Nút thành `Quay lại trình vẽ`; bản vẽ và lịch sử hoàn tác còn nguyên.
  - Dải cảnh báo khi `onSaleShows > 0`.
  - Lưu xong ⇒ về `/cum-rap`, toast `Đã lưu ${tên}`.
  - Mất phản hồi: sửa ⇒ `room(id)`: đúng tên và sơ đồ đã gửi ⇒ đã lưu. Thêm ⇒ `rooms(cinemaId)`: có phòng `id` chưa từng thấy, đúng tên và sơ đồ ⇒ đã lưu. Không xem được ⇒ `Chưa rõ đã lưu chưa. Có mạng lại thì bạn bấm lưu lần nữa, không sợ tạo hai phòng.`; bấm lưu lần nữa thì xem lại trước rồi mới gửi.
  - 409 `ROOM_CHANGED` ⇒ `room(id)`: trùng bản mình đã gửi ⇒ đã lưu; khác ⇒ dải đỏ `Phòng này vừa được người khác sửa.` với `Lấy bản mới` (hỏi lại vì mất bản đang vẽ) và `Lưu đè bản đó` (gửi lại với `version` mới). Bản đang vẽ giữ nguyên trên màn.

- [ ] **Step 1: Test đỏ.**
  - `size-dialog.spec.ts`: chọn mẫu; gõ 10 × 14 ⇒ 140 ghế thường; 27 hàng, 41 cột, `0`, chữ ⇒ khóa; bớt cột mất 12 ghế ⇒ phải bấm `Vẫn đổi`.
  - `editor.page.spec.ts`: mở phòng cũ ⇒ chưa đổi thì khóa lưu; tô VIP một ô ⇒ thống kê đổi, lưu gửi `version` và sơ đồ đúng; hoàn tác về đầu ⇒ khóa lưu lại; `Ctrl Z` trong ô tên không hoàn tác bản vẽ; tên trùng; `'đánh số riêng'` ⇒ hiện câu nhắc; `'đổi cụm ở thanh trên không đổi phòng đang vẽ'`; `'thêm phòng mất phản hồi: không tạo phòng thứ hai'`; `'409 thì giữ bản vẽ, cho lấy bản mới hoặc lưu đè'`; `'409 vì chính lần lưu trước của mình thì coi là đã lưu'`; bấm Lưu hai lần ⇒ một lời gọi; xem như khách rồi quay lại ⇒ còn hoàn tác được; rời trang khi chưa lưu ⇒ hỏi; lưu xong ⇒ không hỏi; 404, 403 ⇒ màn lỗi.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×920: so `trinh-ve-so-do.png`, `trinh-ve-so-do.phong-moi.png` (khác: có `Tên phòng`, `Đổi kích thước`); kéo vùng thật bằng chuột với cả 5 công cụ; phòng 26 × 40 kéo cả phòng không khựng (ghi số đo); chỉ dùng bàn phím vẽ một phòng 3 × 4 rồi lưu; hai cửa sổ cùng sửa một phòng, thử cả hai nút; cắt phản hồi sau khi server đã lưu, cho cả thêm và sửa; Back, F5, đăng xuất khi chưa lưu; 1024, 1366 không tràn ngang.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: Trình vẽ sơ đồ ghế — vẽ, xem như khách, lưu không đè bản người khác`.

### Task 10: Vòng demo, ca biên, kiểm tổng, PR

**Files:** Modify `PROGRESS.md`, `CLAUDE.md` (route mới, dùng `UnsavedChanges` cho trang có form)

- [ ] **Step 1: Vòng demo** (chủ rạp 1440×900, khách 390×844, thu ngân 1366×768; rạp Hải Đăng, backend thật): thêm phim kèm poster ⇒ thêm cụm ⇒ thêm phòng từ mẫu `Vừa`, khoét một lối đi, đánh dấu 1 ghế hỏng, lưu ⇒ đặt giá cụm mới bằng API (màn Bảng giá ở 6c, ghi rõ trong báo cáo) ⇒ xếp một suất, mở bán ⇒ khách thấy phim, poster và sơ đồ **đúng từng ghế** như đã vẽ, mua 1 ghế ⇒ sửa phòng: xóa đúng ghế khách vừa mua, lưu ⇒ suất cũ còn nguyên ghế và vé, quầy vẫn thấy ghế đã bán ⇒ suất mới mở bán theo sơ đồ mới.
- [ ] **Step 2: Ca biên:** quản lý cụm (không có `Thêm cụm rạp`, mở phòng của cụm khác bằng địa chỉ ⇒ `Bạn không có quyền xem trang này`); thu ngân mở `/phim` ⇒ không có quyền; ngừng chiếu phim đang bán ⇒ trang khách mất phim, vé cũ vẫn soát được; hết phiên khi đang vẽ ⇒ hộp hết phiên, không kẹt vì hộp hỏi rời trang; mất mạng rồi mở `/cum-rap` lần đầu ⇒ có thông báo; console không có lỗi ngoài các 4xx cố ý.
- [ ] **Step 3:** `PROGRESS.md`: tích Phim, Cụm rạp & Phòng chiếu, Trình vẽ; ghi khác nguồn, câu đã chốt, phần chưa kiểm, minor để sau.
- [ ] **Step 4:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh, không vượt budget (chia phần chạy song song).
- [ ] **Step 5:** Commit `PROGRESS: bước 6b xong — Phim, Cụm rạp & Phòng chiếu, Trình vẽ trên backend thật`. Review độc lập cả nhánh FE, sửa Critical/Important một lượt theo TDD. Push, mở PR `Bước 6b: Phim, Cụm rạp & Phòng chiếu, Trình vẽ sơ đồ ghế` kèm quyết định và minor trong mục thu gọn. Xem CI một lần. Không merge.
- [ ] **Step 6:** Nhả lượt giữ thử, `docker compose --profile apps stop`, cập nhật HANDOFF (tiếp theo: kế hoạch 6c).
