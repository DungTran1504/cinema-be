# Kế hoạch 1/5 — Backend `cinema-be` (4 service chạy local)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dựng repo `cinema-be` gồm `core-api`, `booking-service`, `realtime-gateway`, `payment-mock` chạy được trên máy local bằng Docker Compose, đủ nghiệp vụ cho demo trọn vòng (rạp tạo suất → online + quầy tranh ghế → trả tiền → soát vé), có test chứng minh không bán trùng.

**Architecture:** Maven nhiều module, mỗi service một Spring Boot app, chung một cụm PostgreSQL (mỗi service một schema + role riêng, RLS theo `tenant_id`) và Redis (Pub/Sub + cache, không chứa dữ liệu nghiệp vụ). Giữ ghế bằng câu UPDATE có điều kiện trên `booking.seat_inventory`; mọi thay đổi ghế tăng `version` của suất trong cùng giao dịch và phát lên Redis sau commit.

**Tech Stack:** Java 21, Spring Boot 4.2.0, Maven, PostgreSQL 17, Redis 8, Flyway, Spring JDBC (`JdbcClient`), Spring Security Resource Server (JWT RS256), Spring WebSocket, Thymeleaf (chỉ `payment-mock`), ShedLock 6.6.0, Testcontainers, Jib 3.4.5.

**Spec:** `docs/superpowers/specs/2026-12-06-cinema-booking-design.md` (đọc kèm `2026-12-07-cinema-booking-ui-ux-brief.md` để hiểu màn hình nào cần API nào).

**Các kế hoạch khác (viết sau):** 2 — `booking-web` (chờ thiết kế đợt 1–2) · 3 — `cinema-admin` + quầy + soát vé + `platform-admin` (chờ đợt 3–5) · 4 — CI/CD + GitOps trên k3d + thí nghiệm tính đúng · 5 — cụm GCP + giám sát + thí nghiệm hạ tầng.

## Global Constraints

- Thư mục gốc: `~/Workspace/cinema-booking/cinema-be/` (repo git riêng, nhánh `main`). **Không commit** — người dùng tự commit; bước cuối mỗi task chỉ `git add`.
- `export JAVA_HOME=$(/usr/libexec/java_home -v 21)` trước mọi lệnh Maven (máy mặc định Java 24). Dùng Maven wrapper `./mvnw`.
- Docker Desktop phải đang chạy (Testcontainers + Compose). Kiểm: `docker info` không lỗi.
- Spring Boot 4: Jackson 3 (package `tools.jackson.*`); starter Flyway là `spring-boot-starter-flyway`. Lấy đúng tọa độ dependency bằng start.spring.io (Task 1), không đoán.
- `spring.threads.virtual.enabled=true`; log có cấu trúc `logging.structured.format.console=logstash`.
- Tiền là `long` VND, không số lẻ. Thời gian lưu `timestamptz`; **ngày nghiệp vụ theo `Asia/Ho_Chi_Minh`**.
- ID là `UUID` sinh ở ứng dụng (`UUID.randomUUID()`).
- API công khai/quản trị: `/api/v1/core/**`, `/api/v1/booking/**`; WebSocket `/ws`; nội bộ `/internal/**` (không qua ingress, cần header `X-Internal-Token`).
- Header: `X-Tenant` (slug rạp), `X-Hold-Token`, `X-Internal-Token`, `X-Signature`, `X-Merchant-Code`.
- Lỗi trả về `{"code","message","details"}`; thành công trả thẳng body + mã HTTP. Mã lỗi dùng đúng chuỗi: `VALIDATION_FAILED`, `NOT_FOUND`, `FORBIDDEN`, `INVALID_CREDENTIALS`, `REFRESH_INVALID`, `TENANT_NOT_FOUND`, `TENANT_LOCKED`, `TENANT_MISMATCH`, `SLUG_INVALID`, `SLUG_RESERVED`, `SLUG_TAKEN`, `LAYOUT_INVALID`, `SHOWTIME_OVERLAP`, `SHOWTIME_NOT_DRAFT`, `HAS_TICKETS`, `SALES_CLOSED`, `SEAT_UNAVAILABLE`, `MAX_SEATS_EXCEEDED`, `HOLD_NOT_FOUND`, `HOLD_EXPIRED`, `HOLD_FORBIDDEN`, `RETURN_URL_NOT_ALLOWED`, `PAYMENT_GATEWAY_UNAVAILABLE`, `SYNC_FAILED`, `RATE_LIMITED`.
- Mọi "bây giờ" lấy từ bean `java.time.Clock` (mỗi service khai `Clock.systemUTC()`), truyền vào SQL làm tham số — không dùng `now()` của Postgres trong logic nghiệp vụ; test dùng `MutableClock` của `test-support`.
- Log: MDC `tenant` (Task 2) và thêm `showtimeId`, `holdId`, `orderId` khi xử lý các đối tượng đó.
- Tắt êm: `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase=30s`; Jib `jvmFlags: -XX:MaxRAMPercentage=50` (13/12, xem spec §7.6).
- Giá trị nghiệp vụ (từ spec): giữ ghế mặc định **10 phút** (tenant chỉnh 5–20), tối đa **8 ghế**/lượt (tenant chỉnh 1–10), cửa sổ thanh toán **15 phút**, ân hạn đối soát **2 phút**, đơn treo = quá cửa sổ **+5 phút**, job quét mỗi **15 giây**, dọn phòng **15 phút** sau phim, ngừng bán = `startsAt + 15 phút` *(lựa chọn của kế hoạch)*.
- Slug rạp: `^[a-z0-9](?:[a-z0-9-]{1,30}[a-z0-9])$`; dành riêng: `admin, platform, pay, grafana, www, api`.
- Cổng local: core **18081**, booking **18082**, realtime **18083**, paymock **18084**, Postgres **15432**, Redis **16379**. Trong container mọi app nghe **8080**.
- Comment trong code ít, ngắn (1–2 dòng), chỉ khi lý do không tự đọc ra được.

## Review Focus

1. **Suất chiếu gần nửa đêm** — suất 23:30 ngày 12/12 (giờ VN) phải nằm trong lịch ngày 12/12, không trôi sang 13/12 do lọc theo UTC → test ở Task 5.
2. **SĐT nhiều định dạng khi tra cứu vé** — `0901 234 567`, `+84901234567`, `84-901-234-567` phải khớp cùng một đơn → test ở Task 11.
3. **Bấm "Thanh toán" hai lần / mạng gửi lại** — `POST /orders` lặp cho cùng lượt giữ phải trả lại đúng đơn cũ, không tạo thanh toán thứ hai → test ở Task 9.
4. **Ghế không thuộc suất (hoặc rạp khác) lẫn trong yêu cầu giữ** — phải từ chối cả yêu cầu, không giữ được một phần → test ở Task 8.
5. **`returnUrl` trỏ ra tên miền lạ** — phải từ chối (`RETURN_URL_NOT_ALLOWED`), tránh chuyển hướng khách sang trang giả → test ở Task 9.

---

### Task 1: Khung repo, Compose, test-support

**Files:**
- Create: `cinema-be/pom.xml` (aggregator, parent `org.springframework.boot:spring-boot-starter-parent:4.2.0`, `java.version=21`, modules: `test-support, common, core-api, booking-service, realtime-gateway, payment-mock`)
- Create: `cinema-be/{common,test-support,core-api,booking-service,realtime-gateway,payment-mock}/pom.xml`
- Create: `cinema-be/{core-api,booking-service,realtime-gateway,payment-mock}/src/main/java/com/cinema/<svc>/<Svc>Application.java` — tên lớp: `CoreApiApplication` (`com.cinema.core`), `BookingServiceApplication` (`com.cinema.booking`), `RealtimeGatewayApplication` (`com.cinema.realtime`), `PaymentMockApplication` (`com.cinema.paymock`)
- Create: `cinema-be/<svc>/src/main/resources/application.yml` (+ `application-local.yml`)
- Create: `cinema-be/db/init/00-init.sql`, `cinema-be/docker-compose.yml`, `cinema-be/config/dev-jwt/{private.pem,public.pem}`, `cinema-be/.gitignore`
- Create: `cinema-be/test-support/src/main/java/com/cinema/testsupport/CinemaContainers.java`
- Test: `cinema-be/<svc>/src/test/java/com/cinema/<svc>/ContextLoadsTest.java` (4 file)

**Interfaces:**
- Produces: `CinemaContainers` — `@TestConfiguration` khởi động một lần mỗi JVM Postgres `postgres:17-alpine` (DB `cinema`, chạy `../db/init/00-init.sql`) và Redis `redis:8-alpine`; đăng ký bằng `DynamicPropertyRegistrar`: `spring.datasource.url`, `spring.flyway.url`, `cinema.jobs.datasource.url`, `spring.data.redis.host`, `spring.data.redis.port`. Username/password giữ theo `application.yml` của từng service (role riêng, không dùng superuser — để RLS có hiệu lực trong test).
- Produces: `MutableClock extends Clock` (`advance(long amount, TemporalUnit unit)`, `setInstant(Instant)`) trong `test-support`, khai làm bean `@Primary` trong test cần chỉnh giờ.
- Produces: roles/schema trong `00-init.sql`:

| Role | Mật khẩu (dev) | Quyền |
|---|---|---|
| `cinema_owner` | `owner` | Chủ schema `core`, `booking`, `paymock`; Flyway chạy bằng role này |
| `core_app` | `core` | CRUD bảng schema `core` (default privileges) |
| `booking_app` | `booking` | CRUD bảng schema `booking` |
| `booking_jobs` | `jobs` | `BYPASSRLS`, CRUD bảng schema `booking` |
| `paymock_app` | `paymock` | CRUD bảng schema `paymock` |

  Thêm `CREATE EXTENSION btree_gist;` (chạy bằng superuser trong init).

- [ ] **Step 1: Kiểm môi trường**

Run: `export JAVA_HOME=$(/usr/libexec/java_home -v 21) && java -version && docker info --format '{{.ServerVersion}}'`
Expected: `openjdk version "21…"` và một số phiên bản Docker (không rỗng — nếu rỗng, mở Docker Desktop).

- [ ] **Step 2: Lấy dependency đúng chuẩn Boot 4.2 từ start.spring.io**

Tải 4 project mẫu vào thư mục tạm (`/private/tmp/.../scratchpad/initializr/`), chỉ để chép khối `<dependencies>` sang pom module tương ứng:

| Module | `dependencies=` |
|---|---|
| core-api | `web,jdbc,flyway,postgresql,security,oauth2-resource-server,validation,actuator,prometheus,testcontainers` |
| booking-service | như core-api + `data-redis` |
| realtime-gateway | `websocket,data-redis,security,oauth2-resource-server,actuator,prometheus,testcontainers` |
| payment-mock | `web,jdbc,flyway,postgresql,thymeleaf,validation,actuator,prometheus,testcontainers` |

Run (mỗi module): `curl -s https://start.spring.io/starter.zip -d type=maven-project -d bootVersion=4.2.0 -d javaVersion=21 -d dependencies=<danh sách> -o <svc>.zip`
`common` phụ thuộc: `spring-boot-starter-web`, `spring-boot-starter-jdbc`, `spring-boot-starter-oauth2-resource-server`. `test-support` phụ thuộc Testcontainers PostgreSQL + JUnit + `spring-boot-testcontainers` (scope compile, vì đây là module chỉ dùng cho test). Mỗi service phụ thuộc `common` và `test-support` (scope `test`). Thêm `jib-maven-plugin:3.4.5` vào 4 service (image `cinema/<svc>:dev`, base `eclipse-temurin:21-jre`).

- [ ] **Step 3: Viết `00-init.sql`, `docker-compose.yml`, khóa JWT dev, `application.yml`**

- Compose: `postgres` (`postgres:17-alpine`, `POSTGRES_DB=cinema`, `POSTGRES_PASSWORD=postgres`, `15432:5432`, mount `./db/init`), `redis` (`redis:8-alpine`, `16379:6379`, `command: redis-server --save "" --appendonly no`). App service để Task 14.
- Khóa: `openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out config/dev-jwt/private.pem && openssl rsa -in config/dev-jwt/private.pem -pubout -out config/dev-jwt/public.pem` (chỉ dùng local; ghi rõ trong `config/dev-jwt/README.md`).
- `application.yml` mỗi service: `spring.application.name`, datasource user = role app tương ứng, `spring.flyway.user=cinema_owner`, `spring.flyway.schemas=<schema>`, `spring.flyway.default-schema=<schema>`, `server.port=8080`; `application-local.yml`: url `jdbc:postgresql://localhost:15432/cinema`, Redis `localhost:16379`, `server.port` theo bảng cổng.

- [ ] **Step 4: Viết test khởi động context cho 4 service**

```java
@SpringBootTest @Import(CinemaContainers.class)
class ContextLoadsTest {
  @Test void contextLoads() {}
}
```

- [ ] **Step 5: Chạy toàn bộ**

Run: `./mvnw -q verify`
Expected: BUILD SUCCESS, 4 test `contextLoads` PASS.

- [ ] **Step 6: Stage**

Run: `git init -b main && git add -A`

---

### Task 2: `common` — tenant, lỗi, bảo mật dùng chung

**Files:**
- Create: `common/src/main/java/com/cinema/common/tenant/{TenantContext,TenantStatus,ResolvedTenant,TenantResolver,TenantAwareTransactionManager,TenantFilter}.java`
- Create: `common/src/main/java/com/cinema/common/web/{ApiException,ApiError,GlobalErrorHandler,InternalTokenFilter}.java`
- Create: `common/src/main/java/com/cinema/common/security/{Role,JwtClaimNames,CinemaPrincipal,CinemaSecurity}.java`
- Create: `common/src/main/java/com/cinema/common/{time/CinemaTime,text/PhoneNumbers,crypto/Hmac,web/ClientIp,domain/SeatType}.java`
- Test: `common/src/test/java/com/cinema/common/{TenantTxIT,TenantFilterTest,PhoneNumbersTest,HmacTest,CinemaTimeTest,ClientIpTest}.java` + `common/src/test/java/com/cinema/common/TestApp.java` (app tối thiểu cho test)

**Interfaces:**
- Produces:
  - `TenantContext`: `static void set(UUID)`, `static Optional<UUID> current()`, `static UUID require()` (ném `ApiException(403,"TENANT_NOT_FOUND")`), `static void clear()`.
  - `enum TenantStatus { ACTIVE, LOCKED }`; `record ResolvedTenant(UUID id, String slug, TenantStatus status)`; `interface TenantResolver { Optional<ResolvedTenant> bySlug(String slug); }`.
  - `TenantAwareTransactionManager extends JdbcTransactionManager` — ghi đè `prepareTransactionalConnection` chạy `select set_config('app.tenant_id', ?, true)` khi `TenantContext` có giá trị.
  - `TenantFilter(TenantResolver)` — đặt sau `BearerTokenAuthenticationFilter`: JWT có claim `tid` → dùng; không thì header `X-Tenant` → resolver; cả hai mà khác nhau → 403 `TENANT_MISMATCH`; slug không có → 404 `TENANT_NOT_FOUND`; tenant `LOCKED` và request không có JWT → 403 `TENANT_LOCKED`. Đặt MDC `tenant`. Luôn `clear()` ở `finally`.
  - `ApiException(HttpStatus status, String code, String message, Map<String,Object> details)`; `record ApiError(String code, String message, Map<String,Object> details)`; `GlobalErrorHandler` (`@RestControllerAdvice`) map `ApiException`, lỗi validation → 400 `VALIDATION_FAILED`.
  - `InternalTokenFilter(String token)` — áp cho `/internal/**`, sai/thiếu `X-Internal-Token` → 401.
  - `enum Role { PLATFORM_ADMIN, TENANT_OWNER, CINEMA_MANAGER, CASHIER, TICKET_CHECKER }`; `JwtClaimNames.TID="tid"`, `ROLES="roles"`, `CINEMAS="cinemas"`.
  - `record CinemaPrincipal(UUID userId, UUID tenantId, Set<Role> roles, Set<UUID> cinemaIds)` + `static CinemaPrincipal from(Jwt)`; `boolean canAccessCinema(UUID)` (rỗng = mọi cụm).
  - `CinemaSecurity.jwtAuthenticationConverter()` — claim `roles` → authority `ROLE_<role>`.
  - `CinemaTime.ZONE = ZoneId.of("Asia/Ho_Chi_Minh")`, `LocalDate businessDate(Instant)`, `Instant startOfDay(LocalDate)`.
  - `PhoneNumbers.normalize(String) -> String` (chỉ giữ chữ số; đầu `84` → `0`).
  - `Hmac.sign(String secret, String data) -> String` (HMAC-SHA256, base64url không padding), `Hmac.verify(String secret, String data, String sig) -> boolean` (so sánh hằng thời gian).
  - `ClientIp.from(Function<String,String> header, String remoteAddr) -> String` — ưu tiên `CF-Connecting-IP`, rồi phần tử đầu của `X-Forwarded-For`, cuối cùng `remoteAddr`.
  - `enum SeatType { NORMAL, VIP, COUPLE }` (dùng chung core + booking).

- [ ] **Step 1: Viết test**

```java
// TenantTxIT — bảng thử t(tenant_id uuid, v text) bật RLS policy tenant_id = current_setting('app.tenant_id', true)::uuid
@Test void rowsOfOtherTenantInvisibleInsideTransaction() {
  TenantContext.set(A); tx.execute(s -> jdbc.sql("insert into t values (?, 'a')").param(A).update());
  TenantContext.set(B);
  assertThat(tx.execute(s -> jdbc.sql("select count(*) from t").query(Long.class).single())).isZero();
}
// TenantFilterTest
@Test void headerAndJwtTenantMismatchIs403() { /* jwt tid=A, X-Tenant slug→B */ assertThat(status).isEqualTo(403); assertThat(code).isEqualTo("TENANT_MISMATCH"); }
@Test void lockedTenantBlocksPublicRequest() { assertThat(code).isEqualTo("TENANT_LOCKED"); }
@Test void contextClearedAfterRequest() { assertThat(TenantContext.current()).isEmpty(); }
// PhoneNumbersTest
@ParameterizedTest @ValueSource(strings={"0901 234 567","+84901234567","84-901-234-567","0901.234.567"})
void normalizesVietnamesePhone(String in) { assertThat(PhoneNumbers.normalize(in)).isEqualTo("0901234567"); }
// HmacTest
@Test void verifyRejectsTamperedData() { var s = Hmac.sign("k","O.a"); assertThat(Hmac.verify("k","O.b",s)).isFalse(); }
// CinemaTimeTest
@Test void lateNightUtcIsNextDayInVietnam() { assertThat(CinemaTime.businessDate(Instant.parse("2026-12-12T17:30:00Z"))).isEqualTo(LocalDate.of(2026,12,13)); }
// ClientIpTest
@Test void prefersCfConnectingIp() { assertThat(ClientIp.from(Map.of("CF-Connecting-IP","1.2.3.4","X-Forwarded-For","5.6.7.8, 9.9.9.9")::get, "10.0.0.1")).isEqualTo("1.2.3.4"); }
@Test void fallsBackToFirstForwardedFor() { assertThat(ClientIp.from(Map.of("X-Forwarded-For","5.6.7.8, 9.9.9.9")::get, "10.0.0.1")).isEqualTo("5.6.7.8"); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL**

Run: `./mvnw -q -pl common -am test`
Expected: FAIL (lớp chưa tồn tại).

- [ ] **Step 3: Cài đặt các lớp ở khối Interfaces**

- [ ] **Step 4: Chạy lại**

Run: `./mvnw -q -pl common -am test` → PASS.

- [ ] **Step 5: Stage** — `git add -A`

---

### Task 3: `core-api` — rạp (tenant), đăng nhập, quản trị nền tảng, đồng bộ sang booking/paymock

**Files:**
- Create: `core-api/src/main/resources/db/migration/V1__tenant_auth.sql` — bảng `tenant(id, name, slug unique, status, logo_url, brand_color, hold_minutes default 10, max_seats_per_hold default 8, created_at)`, `tenant_merchant(tenant_id pk, merchant_code unique, secret)`, `user_account(id, tenant_id null, email unique, name, password_hash, roles text[], cinema_ids uuid[], active)`, `refresh_token(id, user_id, token_hash unique, expires_at, revoked_at)`. **Không bật RLS** cho 4 bảng này (đăng nhập xảy ra trước khi biết tenant); mọi truy vấn theo tenant lọc tường minh.
- Create: `core-api/src/main/java/com/cinema/core/auth/{AuthController,AuthService,JwtIssuer,TokenResponse,UserView,PlatformAdminBootstrap}.java`
- Create: `core-api/src/main/java/com/cinema/core/tenant/{PlatformTenantController,TenantService,SlugRules,CoreTenantResolver,TenantView,CreateTenantRequest,UpdateTenantRequest,MerchantView}.java`
- Create: `core-api/src/main/java/com/cinema/core/sync/{BookingSync,PaymockSync,HttpBookingSync,HttpPaymockSync,TenantSyncPayload,InventoryPayload}.java`
- Create: `core-api/src/main/java/com/cinema/core/config/SecurityConfig.java`
- Test: `core-api/src/test/java/com/cinema/core/{AuthApiTest,PlatformTenantApiTest,SlugRulesTest}.java`, `core-api/src/test/java/com/cinema/core/support/{RecordingBookingSync,RecordingPaymockSync,CoreTestConfig}.java`

**Interfaces:**
- Consumes: Task 2 (`TenantResolver`, `CinemaSecurity`, `ApiException`, `Role`).
- Produces (HTTP, prefix `/api/v1/core`):
  - `POST /auth/login` `{email,password}` → 200 `TokenResponse{accessToken, refreshToken, expiresIn, user: UserView{id,email,name,roles,tenantId,cinemaIds}}`; sai → 401 `INVALID_CREDENTIALS`.
  - `POST /auth/refresh` `{refreshToken}` → `TokenResponse` (xoay vòng: token cũ bị thu hồi; dùng lại token cũ → 401 `REFRESH_INVALID`). `POST /auth/logout` → 204.
  - `GET /platform/tenants` → `[TenantView{id,name,slug,status,logoUrl,brandColor,cinemaCount,ticketsThisMonth}]`; `POST /platform/tenants` `CreateTenantRequest{name,slug,ownerEmail,ownerName,ownerPassword,brandColor,logoUrl}` → 201 (tạo luôn user `TENANT_OWNER`); `PATCH /platform/tenants/{id}` `UpdateTenantRequest{name?,status?,brandColor?,logoUrl?}`; `PUT /platform/tenants/{id}/merchant` `{regenerateSecret}` → `MerchantView{merchantCode,secret}`. Cả nhóm chỉ `PLATFORM_ADMIN`.
- Produces (Java):
  - `JwtIssuer.issue(UserView u) -> String` — RS256, `iss=cinema-core`, sống **15 phút**, claim `tid`, `roles`, `cinemas`; khóa từ `cinema.jwt.private-key-location`. Refresh sống **7 ngày**, lưu băm SHA-256.
  - `interface BookingSync { void upsertTenant(TenantSyncPayload p); void openInventory(UUID showtimeId, InventoryPayload p); void cancelShowtime(UUID showtimeId); Map<UUID,Long> ticketsThisMonth(); }`
  - `record TenantSyncPayload(UUID id, String slug, String name, TenantStatus status, int holdMinutes, int maxSeatsPerHold, String merchantCode, String merchantSecret)`
  - `record InventoryPayload(UUID tenantId, UUID cinemaId, String cinemaName, String roomName, String movieTitle, Instant startsAt, Instant salesCloseAt, List<InventorySeat> seats)`, `record InventorySeat(UUID seatId, String label, SeatType type, long price, boolean blocked)`
  - `interface PaymockSync { void upsertMerchant(String code, String name, String secret); }`
  - `HttpBookingSync`/`HttpPaymockSync` dùng `RestClient` tới `cinema.booking.base-url` / `cinema.paymock.base-url`, gửi `X-Internal-Token` (`cinema.internal-token`); lỗi mạng/5xx → `ApiException(502,"SYNC_FAILED")`; 4xx có body lỗi → ném lại `ApiException` cùng status + `code` (ví dụ 409 `HAS_TICKETS`).
  - Khóa công khai JWT phát cho các service dạng file PEM (`spring.security.oauth2.resourceserver.jwt.public-key-location`) thay cho endpoint JWKS — cùng tác dụng, không phụ thuộc core-api lúc chạy.
  - `SlugRules.validate(String slug)` ném `SLUG_INVALID` / `SLUG_RESERVED`; trùng → 409 `SLUG_TAKEN`.
  - Mọi thay đổi tenant/merchant gọi `BookingSync.upsertTenant` (và `PaymockSync.upsertMerchant` khi đổi merchant) **trong** giao dịch của core: gọi lỗi → rollback, trả 502.
  - `PlatformAdminBootstrap` — khi khởi động, nếu chưa có user `PLATFORM_ADMIN` thì tạo từ `cinema.bootstrap.platform-admin.{email,password}` (local: `admin@cinema.local` / `admin12345`).
  - `CoreTenantResolver implements TenantResolver` (đọc bảng `tenant`, cache 30 giây).
- Ghi chú: `merchant_code` sinh dạng `M` + 8 ký tự in hoa; `secret` 32 byte base64url. `cinemaCount` đếm từ bảng `cinema` (Task 4 tạo — trước đó trả 0); `ticketsThisMonth` lấy từ `BookingSync.ticketsThisMonth()` (lỗi → trả `null`, không làm hỏng danh sách).

- [ ] **Step 1: Viết test**

```java
// AuthApiTest
@Test void loginReturnsJwtWithTenantAndRoles() { var t = login("owner@mayxanh.vn","pw123456");
  assertThat(decode(t.accessToken()).getClaimAsString("tid")).isEqualTo(tenantId.toString());
  assertThat(decode(t.accessToken()).getClaimAsStringList("roles")).containsExactly("TENANT_OWNER"); }
@Test void wrongPasswordIs401() { assertThat(loginStatus("owner@mayxanh.vn","x")).isEqualTo(401); }
@Test void refreshRotatesAndOldTokenRejected() { var t1 = login(..); var t2 = refresh(t1.refreshToken());
  assertThat(t2.refreshToken()).isNotEqualTo(t1.refreshToken()); assertThat(refreshStatus(t1.refreshToken())).isEqualTo(401); }
// PlatformTenantApiTest (RecordingBookingSync/RecordingPaymockSync thay bean HTTP)
@Test void createTenantSyncsToBookingAndCreatesOwner() { create("Rạp Mây Xanh","may-xanh");
  assertThat(bookingSync.tenants()).extracting(TenantSyncPayload::slug).contains("may-xanh");
  assertThat(loginStatus("owner@mayxanh.vn","pw123456")).isEqualTo(200); }
@Test void reservedSlugRejected() { assertThat(createError("admin").code()).isEqualTo("SLUG_RESERVED"); }
@Test void duplicateSlugIs409() { create(.., "may-xanh"); assertThat(createError("may-xanh").code()).isEqualTo("SLUG_TAKEN"); }
@Test void bookingSyncFailureRollsBackTenant() { bookingSync.failNext(); assertThat(createStatus("hai-dang")).isEqualTo(502);
  assertThat(listSlugs()).doesNotContain("hai-dang"); }
@Test void lockTenantSyncsLockedStatus() { patch(id, "LOCKED"); assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.LOCKED); }
@Test void nonPlatformAdminForbidden() { assertThat(listStatusAs(ownerJwt)).isEqualTo(403); }
// SlugRulesTest
@ParameterizedTest @ValueSource(strings={"A-b","-abc","ab","a_b","abc-"}) void invalidSlugs(String s) { assertThatThrownBy(() -> SlugRules.validate(s)).hasFieldOrPropertyWithValue("code","SLUG_INVALID"); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl core-api -am test -Dtest='AuthApiTest,PlatformTenantApiTest,SlugRulesTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt** migration, lớp và endpoint ở khối Interfaces; `SecurityConfig`: `/api/v1/core/auth/**` và `/api/v1/core/public/**` mở; còn lại cần JWT; thêm `TenantFilter` sau `BearerTokenAuthenticationFilter`; transaction manager là `TenantAwareTransactionManager`.
- [ ] **Step 4: Chạy lại** cùng lệnh → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 4: `core-api` — cụm rạp, phòng chiếu, sơ đồ ghế, bảng giá

**Files:**
- Create: `core-api/src/main/resources/db/migration/V2__cinema_room_seat_price.sql` — `cinema(id, tenant_id, name, address, opening_hours)`, `room(id, tenant_id, cinema_id, name, rows, cols, row_labels text[])`, `seat(id, tenant_id, room_id, row_idx, col_idx, col_span, seat_type, label, broken)`, `price(tenant_id, cinema_id, seat_type, amount, pk(cinema_id, seat_type))`. **Bật RLS** (không FORCE) cả 4 bảng với policy `tenant_id = current_setting('app.tenant_id', true)::uuid`.
- Create: `core-api/src/main/java/com/cinema/core/cinema/{CinemaController,CinemaService,RoomLayout,LayoutSeat,RoomLayoutValidator,RoomView}.java` (`SeatType` lấy từ `common`)
- Create: `core-api/src/main/java/com/cinema/core/price/{PriceController,PriceService}.java`
- Test: `core-api/src/test/java/com/cinema/core/{CinemaRoomApiTest,RoomLayoutValidatorTest,TenantIsolationCoreTest}.java`

**Interfaces:**
- Produces (HTTP, cần JWT `TENANT_OWNER` hoặc `CINEMA_MANAGER` trong phạm vi cụm):
  - `GET|POST /admin/cinemas`, `PUT /admin/cinemas/{id}` — `{name,address,openingHours}`.
  - `GET|POST /admin/cinemas/{cinemaId}/rooms`, `GET|PUT /admin/rooms/{id}` — body `{name, layout: RoomLayout}`; `RoomView{id,cinemaId,name,layout,seatCounts{NORMAL,VIP,COUPLE}}`.
  - `GET|PUT /admin/cinemas/{cinemaId}/prices` — `{"NORMAL":75000,"VIP":95000,"COUPLE":180000}`.
- Produces (Java):
  - `record LayoutSeat(int row, int col, int span, SeatType type, String label, boolean broken)`; `record RoomLayout(int rows, int cols, List<String> rowLabels, List<LayoutSeat> seats)`.
  - `RoomLayoutValidator.validate(RoomLayout) -> List<String>` — lỗi khi: ngoài lưới; `COUPLE` phải `span=2`, loại khác `span=1`; ô chồng nhau; nhãn ghế trùng trong phòng; `rowLabels.size() != rows`; không có ghế nào; `rows` 1–30, `cols` 1–40. Có lỗi → 400 `LAYOUT_INVALID` với `details.errors`.
  - `PUT /admin/rooms/{id}` thay toàn bộ ghế của phòng (ID ghế mới) — suất đã mở bán không bị ảnh hưởng vì đã chụp lại.
  - `CinemaService.seatsOf(UUID roomId) -> List<SeatRow>` dùng cho Task 5 (`record SeatRow(UUID id, String label, SeatType type, boolean broken)`).

- [ ] **Step 1: Viết test**

```java
// RoomLayoutValidatorTest
@Test void coupleSeatMustSpanTwo() { assertThat(validate(layoutWith(seat(0,0,1,COUPLE,"H1")))).anyMatch(e -> e.contains("COUPLE")); }
@Test void overlappingSeatsRejected() { assertThat(validate(layoutWith(seat(0,0,2,COUPLE,"H1"), seat(0,1,1,NORMAL,"H2")))).isNotEmpty(); }
@Test void duplicateLabelRejected() { assertThat(validate(layoutWith(seat(0,0,1,NORMAL,"A1"), seat(0,2,1,NORMAL,"A1")))).isNotEmpty(); }
@Test void validTwelveByEighteenRoomPasses() { assertThat(validate(sampleRoom3())).isEmpty(); } // Phòng 3 theo brief §12
// CinemaRoomApiTest
@Test void createRoomReturnsSeatCounts() { var r = createRoom(cinemaId, twoBySix()); // hàng A 6 ghế thường, hàng B 3 ghế đôi
  assertThat(r.seatCounts()).containsEntry("NORMAL", 6L).containsEntry("COUPLE", 3L); }
@Test void invalidLayoutIs400() { assertThat(putRoomError(roomId, badLayout()).code()).isEqualTo("LAYOUT_INVALID"); }
@Test void managerOfOtherCinemaForbidden() { assertThat(getRoomStatusAs(managerOf(otherCinema), roomId)).isEqualTo(403); }
// TenantIsolationCoreTest
@Test void ownerOfTenantBCannotSeeTenantACinema() { assertThat(getStatusAs(ownerB, "/admin/cinemas/" + cinemaOfA)).isEqualTo(404); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl core-api -am test -Dtest='CinemaRoomApiTest,RoomLayoutValidatorTest,TenantIsolationCoreTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt** theo khối Interfaces. Kiểm phạm vi cụm bằng `CinemaPrincipal.canAccessCinema`.
- [ ] **Step 4: Chạy lại** → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 5: `core-api` — phim, suất chiếu, mở bán, danh mục công khai

**Files:**
- Create: `core-api/src/main/resources/db/migration/V3__movie_showtime.sql` — `movie(id, tenant_id, title, duration_minutes, age_rating, genres text[], language, description, director, cast_names, poster_url, release_date, status)`; `showtime(id, tenant_id, cinema_id, room_id, movie_id, starts_at, ends_at, format, language, status, price_normal, price_vip, price_couple, sales_close_at)` + `EXCLUDE USING gist (room_id WITH =, tstzrange(starts_at, ends_at) WITH &&) WHERE (status <> 'CANCELLED')`. RLS như Task 4.
- Create: `core-api/src/main/java/com/cinema/core/movie/{MovieController,MovieService,MovieView,AgeRating,MovieStatus}.java`
- Create: `core-api/src/main/java/com/cinema/core/showtime/{ShowtimeController,ShowtimeService,ShowtimeView,CreateShowtimeRequest,OpenResult,ShowtimeStatus}.java`
- Create: `core-api/src/main/java/com/cinema/core/publicapi/PublicCatalogController.java`
- Create: `core-api/src/main/resources/db/migration/V4__media.sql` — `media(id, tenant_id, content_type, bytes bytea, created_at)` (không RLS; chỉ tra theo id)
- Create: `core-api/src/main/java/com/cinema/core/media/{MediaController,MediaService}.java`
- Test: `core-api/src/test/java/com/cinema/core/{MovieApiTest,ShowtimeApiTest,PublicCatalogApiTest,MediaApiTest}.java`

**Interfaces:**
- Consumes: Task 3 `BookingSync.openInventory/cancelShowtime`, `InventoryPayload`; Task 4 `CinemaService.seatsOf`, bảng `price`.
- Produces (HTTP admin):
  - `GET|POST /admin/movies`, `PUT /admin/movies/{id}` — `AgeRating { P, K, T13, T16, T18 }`, `MovieStatus { NOW_SHOWING, COMING_SOON, STOPPED }`.
  - `GET /admin/showtimes?cinemaId=&date=YYYY-MM-DD` ; `POST /admin/showtimes` `CreateShowtimeRequest{roomId, movieId, startsAt, format("2D"|"3D"), language("SUB"|"DUB"), prices?{NORMAL,VIP,COUPLE}}` → 201 `ShowtimeView` (giá mặc định chép từ bảng `price`); `PUT /admin/showtimes/{id}` (chỉ `DRAFT`, khác → 409 `SHOWTIME_NOT_DRAFT`); `POST /admin/showtimes/open` `{ids:[…]}` → `[OpenResult{id, ok, code?}]`; `POST /admin/showtimes/{id}/cancel`.
  - `ends_at = starts_at + duration + 15 phút`; chồng giờ (SQLSTATE `23P01`) → 409 `SHOWTIME_OVERLAP`.
  - Mở bán: gọi `BookingSync.openInventory` với ghế của phòng (`broken` → `blocked=true`), giá theo loại, `salesCloseAt = startsAt + 15 phút`; thành công mới chuyển `ON_SALE`. Gọi lại suất đã `ON_SALE` vẫn `ok=true` (idempotent).
  - Hủy: gọi `BookingSync.cancelShowtime` — booking trả 409 `HAS_TICKETS` thì truyền nguyên mã lỗi; `DRAFT` hủy thẳng không gọi booking.
  - Trạng thái hiển thị: `DRAFT | ON_SALE | CLOSED | CANCELLED` — `CLOSED` suy ra khi `now > sales_close_at` (không lưu).
  - `POST /admin/showtimes/copy` `{cinemaId, fromDate, toDate}` → tạo bản `DRAFT` của mọi suất không hủy ở `fromDate` sang `toDate` (giữ giờ, phòng, phim, giá); suất chồng giờ thì bỏ qua → `[{sourceId, newId?, code?}]`.
  - Ảnh (poster, logo): `POST /admin/media` multipart, chỉ `image/jpeg|png|webp`, tối đa **2 MB** → 201 `{id, url}`; `GET /api/v1/core/public/media/{id}` trả ảnh, `Cache-Control: public, max-age=31536000, immutable` (không cần `X-Tenant`).
- Produces (HTTP công khai, cần `X-Tenant`, prefix `/api/v1/core/public`):
  - `GET /tenant` → `{name, slug, logoUrl, brandColor}`
  - `GET /cinemas` → `[{id,name,address}]`
  - `GET /movies?status=NOW_SHOWING|COMING_SOON` ; `GET /movies/{id}`
  - `GET /showtimes?cinemaId=&date=&movieId=` → suất `ON_SALE`/`CLOSED` có `startsAt` thuộc **ngày nghiệp vụ** `date` (dùng `CinemaTime.startOfDay`), sắp theo giờ; mỗi phần tử `{id, movieId, cinemaId, roomName, startsAt, endsAt, format, language, status}`.
  - `GET /showtimes/{id}` → chi tiết kèm phim, tên cụm, tên phòng, giá theo loại.

- [ ] **Step 1: Viết test**

```java
// ShowtimeApiTest
@Test void overlappingShowtimeInSameRoomIs409() { create(room1, movie128, "2026-12-12T19:30:00+07:00");
  assertThat(createError(room1, movie98, "2026-12-12T21:30:00+07:00").code()).isEqualTo("SHOWTIME_OVERLAP"); } // 19:30+128'+15' = 21:53
@Test void openSendsInventoryWithBlockedBrokenSeatsAndPrices() { open(id);
  var p = bookingSync.inventory(id); assertThat(p.seats()).anyMatch(InventorySeat::blocked);
  assertThat(p.salesCloseAt()).isEqualTo(p.startsAt().plus(15, MINUTES)); assertThat(status(id)).isEqualTo("ON_SALE"); }
@Test void openTwiceIsIdempotent() { open(id); assertThat(open(id).get(0).ok()).isTrue(); }
@Test void bookingFailureKeepsDraft() { bookingSync.failNext(); assertThat(open(id).get(0).ok()).isFalse(); assertThat(status(id)).isEqualTo("DRAFT"); }
@Test void cancelWithTicketsPropagates409() { bookingSync.cancelReturns("HAS_TICKETS"); assertThat(cancelError(id).code()).isEqualTo("HAS_TICKETS"); }
// PublicCatalogApiTest
@Test void showtimesNearMidnightBelongToVietnamDate() { // Review Focus 1
  openAt("2026-12-12T23:30:00+07:00"); openAt("2026-12-13T00:15:00+07:00");
  assertThat(publicShowtimes("may-xanh", "2026-12-12")).extracting("startsAt").containsExactly(Instant.parse("2026-12-12T16:30:00Z")); }
@Test void draftShowtimeHiddenFromPublic() { assertThat(publicShowtimes("may-xanh","2026-12-12")).noneMatch(s -> s.id().equals(draftId)); }
@Test void unknownSlugIs404() { assertThat(publicStatus("khong-co")).isEqualTo(404); }
@Test void copyDaySkipsOverlaps() { var r = copy(cinema1, "2026-12-12", "2026-12-13"); // 13/12 đã có 1 suất chồng giờ
  assertThat(r).filteredOn(x -> x.code() != null).extracting("code").containsOnly("SHOWTIME_OVERLAP"); }
// MediaApiTest
@Test void uploadThenServePublicly() { var m = upload("poster.png", 300_000); assertThat(getPublic(m.url()).getHeaders().getCacheControl()).contains("immutable"); }
@Test void tooLargeOrWrongTypeRejected() { assertThat(uploadStatus("big.png", 3_000_000)).isEqualTo(400); assertThat(uploadStatus("x.gif", 1000)).isEqualTo(400); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl core-api -am test -Dtest='MovieApiTest,ShowtimeApiTest,PublicCatalogApiTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt** theo khối Interfaces.
- [ ] **Step 4: Chạy lại** → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 6: `core-api` — nhân viên và cài đặt rạp

**Files:**
- Create: `core-api/src/main/java/com/cinema/core/staff/{StaffController,StaffService,StaffView,CreateStaffRequest}.java`
- Create: `core-api/src/main/java/com/cinema/core/settings/{SettingsController,SettingsView}.java`
- Test: `core-api/src/test/java/com/cinema/core/{StaffApiTest,SettingsApiTest}.java`

**Interfaces:**
- Consumes: Task 3 `BookingSync.upsertTenant`, bảng `user_account`, `tenant`.
- Produces (HTTP admin, chỉ `TENANT_OWNER`):
  - `GET|POST /admin/staff` — `CreateStaffRequest{email,name,password,roles,cinemaIds}`; roles hợp lệ: `CINEMA_MANAGER, CASHIER, TICKET_CHECKER` (gán `TENANT_OWNER`/`PLATFORM_ADMIN` → 400 `VALIDATION_FAILED`); `cinemaIds` phải thuộc tenant.
  - `PATCH /admin/staff/{id}` `{roles?,cinemaIds?,active?}` — `active=false` thu hồi mọi refresh token của user.
  - `GET|PUT /admin/settings` — `SettingsView{logoUrl, brandColor ("#RRGGBB"), holdMinutes 5–20, maxSeatsPerHold 1–10}`; PUT gọi `BookingSync.upsertTenant`.
- (Không gửi email mời — ngoài phạm vi v1; chủ rạp đặt mật khẩu ban đầu.)

- [ ] **Step 1: Viết test**

```java
@Test void ownerCreatesCashierWhoCanLogin() { createStaff("thu.ngan@mayxanh.vn", Set.of("CASHIER"), Set.of(cinema1));
  assertThat(login("thu.ngan@mayxanh.vn","pw123456").user().cinemaIds()).containsExactly(cinema1); }
@Test void cannotGrantOwnerRole() { assertThat(createStaffError(Set.of("TENANT_OWNER")).code()).isEqualTo("VALIDATION_FAILED"); }
@Test void cashierCannotManageStaff() { assertThat(listStaffStatusAs(cashierJwt)).isEqualTo(403); }
@Test void deactivatedUserRefreshFails() { deactivate(staffId); assertThat(refreshStatus(staffRefresh)).isEqualTo(401); }
@Test void settingsOutOfRangeRejected() { assertThat(putSettingsError(25, 8).code()).isEqualTo("VALIDATION_FAILED"); }
@Test void settingsSyncHoldMinutesToBooking() { putSettings(12, 6); assertThat(bookingSync.last().holdMinutes()).isEqualTo(12); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl core-api -am test -Dtest='StaffApiTest,SettingsApiTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt.**
- [ ] **Step 4: Chạy lại toàn module** — `./mvnw -q -pl core-api -am test` → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 7: `booking-service` — schema, đồng bộ tenant, mở bán / hủy suất

**Files:**
- Create: `booking-service/src/main/resources/db/migration/V1__booking.sql`:
  - `tenant_ref(id pk, slug unique, name, status, hold_minutes, max_seats_per_hold, merchant_code unique, merchant_secret)` — không RLS.
  - `showtime_state(showtime_id pk, tenant_id, cinema_id, cinema_name, room_name, movie_title, starts_at, sales_close_at, sales_status ON_SALE|CANCELLED, version bigint default 0)`
  - `seat_inventory(tenant_id, showtime_id, seat_id, seat_label, seat_type, price, status, held_by ONLINE|COUNTER null, hold_id null, hold_expires_at null, updated_at, pk(showtime_id, seat_id))`
  - `hold(id, tenant_id, showtime_id, owner_type ONLINE|COUNTER, owner_ref uuid null, token_hash null, status ACTIVE|CONVERTED|EXPIRED|RELEASED, expires_at, created_at)`
  - `orders(id, tenant_id, code, showtime_id, cinema_id, hold_id, channel, status, amount, customer_name, phone, phone_normalized, email, payment_method, payment_expires_at, paid_at, created_by, created_at, updated_at, unique(tenant_id, code))`
  - `order_event(id, tenant_id, order_id, status, note, at)`
  - `payment(id, tenant_id, order_id, provider_payment_id unique, status, amount, pay_url, created_at)`; `payment_event(event_id pk, tenant_id, received_at, result)`
  - `ticket(id, tenant_id, order_id, showtime_id, seat_id, seat_label, status VALID|USED|VOID, used_at)` + `CREATE UNIQUE INDEX ticket_one_per_seat ON ticket(showtime_id, seat_id) WHERE status <> 'VOID'`
  - `shedlock(name pk, lock_until, locked_at, locked_by)`
  - Bật RLS (không FORCE) cho mọi bảng có `tenant_id`.
- Create: `booking-service/src/main/java/com/cinema/booking/tenant/{InternalTenantController,TenantRefRepository,BookingTenantResolver,TenantRef}.java`
- Create: `booking-service/src/main/java/com/cinema/booking/inventory/{InternalShowtimeController,InventoryService,SeatStatus,HeldBy}.java`
- Create: `booking-service/src/main/java/com/cinema/booking/config/{SecurityConfig,DataConfig}.java`
- Test: `booking-service/src/test/java/com/cinema/booking/{InternalSyncApiTest,TenantIsolationBookingTest}.java`, `booking-service/src/test/java/com/cinema/booking/support/BookingFixtures.java`

**Interfaces:**
- Consumes: payload giống hệt `TenantSyncPayload`, `InventoryPayload` của Task 3 (khai báo lại record cùng tên trong `com.cinema.booking.inventory` / `.tenant` — hai service không chia sẻ module DTO).
- Produces (HTTP nội bộ):
  - `PUT /internal/tenants/{id}` → 204 (upsert).
  - `PUT /internal/showtimes/{id}/inventory` → 204; đã có thì không đổi gì (idempotent). Ghế `blocked` → `status=BLOCKED`, còn lại `AVAILABLE`.
  - `POST /internal/showtimes/{id}/cancel` → 204, hoặc 409 `HAS_TICKETS` nếu có ghế `SOLD`/`PENDING_PAYMENT`.
- Produces (Java):
  - `enum SeatStatus { AVAILABLE, HELD, PENDING_PAYMENT, SOLD, BLOCKED }`, `enum HeldBy { ONLINE, COUNTER }`.
  - `BookingFixtures` (test): `tenant(String slug) -> UUID`, `openShowtime(UUID tenantId, int seats, Instant startsAt) -> OpenedShowtime(UUID showtimeId, List<UUID> seatIds)` — dùng lại ở Task 8–11.
  - `TenantRefRepository.get(UUID) -> TenantRef`, `byMerchantCode(String) -> Optional<TenantRef>`.

- [ ] **Step 1: Viết test**

```java
@Test void inventoryPutIsIdempotent() { putInventory(st, 20 seats); putInventory(st, 20 seats);
  assertThat(count("seat_inventory where showtime_id=?", st)).isEqualTo(20); }
@Test void blockedSeatsStoredAsBlocked() { assertThat(statusOf(st, brokenSeat)).isEqualTo("BLOCKED"); }
@Test void cancelWithSoldSeatIs409() { markSold(st, seat1); assertThat(cancelError(st).code()).isEqualTo("HAS_TICKETS"); }
@Test void internalWithoutTokenIs401() { assertThat(putTenantStatusWithoutToken()).isEqualTo(401); }
// TenantIsolationBookingTest
@Test void appRoleSeesOnlyCurrentTenantRows() { TenantContext.set(tenantB);
  assertThat(tx.execute(s -> jdbc.sql("select count(*) from seat_inventory").query(Long.class).single())).isZero(); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl booking-service -am test -Dtest='InternalSyncApiTest,TenantIsolationBookingTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt.** Endpoint nội bộ chạy với `TenantContext` = `tenantId` trong payload (hoặc của suất).
- [ ] **Step 4: Chạy lại** → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 8: `booking-service` — giữ / nhả ghế, sơ đồ ghế, phát realtime

**Files:**
- Create: `booking-service/src/main/java/com/cinema/booking/hold/{HoldController,HoldService,HoldOwner,HoldResult,HoldTokens,HoldRateLimiter}.java`
- Create: `booking-service/src/main/java/com/cinema/booking/seatmap/{SeatMapController,SeatMapQuery,SeatMapSnapshot,SeatState,SeatsChanged,SeatChange,SeatChangePublisher,Availability}.java`
- Test: `booking-service/src/test/java/com/cinema/booking/{HoldApiTest,HoldConcurrencyTest,SeatMapApiTest,SeatChangePublishTest,HoldRateLimitTest}.java`

**Interfaces:**
- Consumes: Task 7 bảng + `BookingFixtures`, `TenantRefRepository`.
- Produces (HTTP, prefix `/api/v1/booking`; khách dùng `X-Tenant` + `X-Hold-Token`, thu ngân dùng JWT `CASHIER|CINEMA_MANAGER|TENANT_OWNER`):
  - `POST /holds` `{showtimeId, seatIds}` → 201 `HoldResult{holdId, holdToken (chỉ khi khách online tạo mới), expiresAt, seatIds, status}`
  - `POST /holds/{holdId}/seats` `{seatIds}` → 200 `HoldResult`
  - `DELETE /holds/{holdId}/seats/{seatId}` → 200 `HoldResult`; `DELETE /holds/{holdId}` → 204
  - `GET /holds/{holdId}` → `HoldResult` (kèm `status`)
  - `GET /showtimes/{id}/seats` → `SeatMapSnapshot{showtimeId, version, salesStatus, salesCloseAt, seats:[SeatState{seatId,label,type,price,status,heldBy}]}` — ra ngoài `PENDING_PAYMENT` hiển thị thành `HELD`.
  - `GET /showtimes/availability?ids=a,b` → `[Availability{showtimeId, available, total}]` (`total` không tính `BLOCKED`).
- Produces (Java):
  - `sealed interface HoldOwner` với `record Online(String token) ` (token null khi tạo mới) và `record Counter(UUID userId)`.
  - `HoldService`: `HoldResult create(UUID showtimeId, List<UUID> seatIds, HoldOwner owner)`, `HoldResult addSeats(UUID holdId, List<UUID> seatIds, HoldOwner owner)`, `HoldResult removeSeat(UUID holdId, UUID seatId, HoldOwner owner)`, `void release(UUID holdId, HoldOwner owner)`, `int releaseExpired(UUID showtimeId)` (dùng ở Task 10).
  - Quy tắc (theo spec §8.3): trong một giao dịch — **khóa `showtime_state` trước** (`UPDATE … SET version = version + 1 … RETURNING version`, thứ tự khóa cố định nên không deadlock), kiểm `sales_status=ON_SALE`, `now < sales_close_at`, tenant `ACTIVE` (sai → 409 `SALES_CLOSED` / 403 `TENANT_LOCKED`), rồi:
    ```sql
    UPDATE seat_inventory SET status='HELD', held_by=:heldBy, hold_id=:holdId, hold_expires_at=:holdExpiresAt, updated_at=now()
     WHERE showtime_id=:sid AND seat_id = ANY(:seatIds)
       AND (status='AVAILABLE' OR (status='HELD' AND hold_expires_at < now()))
    RETURNING seat_id
    ```
    Số dòng ≠ số ghế yêu cầu → rollback, 409 `SEAT_UNAVAILABLE` `details.seatIds` = ghế không lấy được. Tổng ghế của lượt giữ > `max_seats_per_hold` → 422 `MAX_SEATS_EXCEEDED`. Hạn giữ = `created_at + hold_minutes` của lượt giữ, thêm ghế **không gia hạn**. Lượt giữ hết hạn → 410 `HOLD_EXPIRED`. Sai token / không phải chủ → 403 `HOLD_FORBIDDEN`.
  - `HoldTokens.newToken() -> String` (32 byte base64url), `hash(String) -> String` (SHA-256 hex).
  - `record SeatsChanged(UUID showtimeId, long version, List<SeatChange> changes)`, `record SeatChange(UUID seatId, SeatStatus status, HeldBy heldBy)` — phát qua `ApplicationEventPublisher` trong giao dịch.
  - `SeatChangePublisher` — `@TransactionalEventListener(AFTER_COMMIT)`: xóa key Redis `seatmap:{showtimeId}`, `PUBLISH seat:{showtimeId}` JSON `{showtimeId, version, changes}`; lỗi Redis chỉ log + tăng `booking_publish_failures_total`.
  - `SeatMapQuery.snapshot(UUID) -> SeatMapSnapshot` — đọc cache `seatmap:{id}` (TTL **5 giây**), trượt thì đọc DB rồi ghi cache.
  - Metric: `booking_holds_total{result=success|conflict|max_exceeded|closed|rate_limited}`.
  - `HoldRateLimiter` (Redis, cửa sổ cố định 1 phút) áp cho các endpoint `/holds/**` của khách: tối đa **60** yêu cầu/phút mỗi IP (`ClientIp.from`) và **30** yêu cầu/phút mỗi lượt giữ; vượt → 429 `RATE_LIMITED`. Bỏ qua cho dải trong `cinema.ratelimit.exempt-cidrs` (để trống ở local; Kế hoạch 5 thêm dải nội bộ của VM4) và cho thu ngân (JWT). Redis lỗi → cho qua (không chặn bán vé vì Redis).

- [ ] **Step 1: Viết test**

```java
// HoldApiTest
@Test void onlineHoldReturnsTokenAndExpiry() { var h = holdOnline(st, seat(1));
  assertThat(h.holdToken()).isNotBlank(); assertThat(h.expiresAt()).isCloseTo(now().plus(10, MINUTES), within(5, SECONDS)); }
@Test void secondCustomerGetsSeatUnavailable() { holdOnline(st, seat(1)); var e = holdOnlineError(st, seat(1));
  assertThat(e.code()).isEqualTo("SEAT_UNAVAILABLE"); assertThat(e.details().get("seatIds")).asList().containsExactly(seat(1).toString()); }
@Test void holdWithForeignSeatIsRejectedWithoutPartialHold() { // Review Focus 4
  assertThat(holdOnlineError(st, seat(1), seatOfOtherShowtime).code()).isEqualTo("SEAT_UNAVAILABLE");
  assertThat(statusOf(st, seat(1))).isEqualTo("AVAILABLE"); }
@Test void ninthSeatExceedsMax() { var h = holdOnline(st, seats(1..8)); assertThat(addSeatsError(h, seat(9)).code()).isEqualTo("MAX_SEATS_EXCEEDED"); }
@Test void addingSeatDoesNotExtendExpiry() { var h = holdOnline(st, seat(1)); clock.advance(3, MINUTES);
  assertThat(addSeats(h, seat(2)).expiresAt()).isEqualTo(h.expiresAt()); }
@Test void expiredHoldSeatCanBeTakenByOthers() { holdOnline(st, seat(1)); clock.advance(11, MINUTES);
  assertThat(holdOnline(st, seat(1)).seatIds()).containsExactly(seat(1)); }
@Test void wrongTokenIsForbidden() { var h = holdOnline(st, seat(1)); assertThat(addSeatsWithToken(h.holdId(), "x", seat(2)).code()).isEqualTo("HOLD_FORBIDDEN"); }
@Test void onlineCannotTakeSeatHeldByCounter() { holdAsCashier(st, seat(1)); assertThat(holdOnlineError(st, seat(1)).code()).isEqualTo("SEAT_UNAVAILABLE"); }
@Test void closedSalesRejected() { var past = openShowtime(startsAt = now().minus(20, MINUTES)); assertThat(holdOnlineError(past, seat).code()).isEqualTo("SALES_CLOSED"); }
// HoldConcurrencyTest
@Test void fiftyConcurrentHoldsOnSameSeatOnlyOneWins() { // 50 virtual threads cùng gọi HoldService.create cho seat(1)
  assertThat(successes).isEqualTo(1); assertThat(conflicts).isEqualTo(49); }
@Test void concurrentOverlappingMultiSeatHoldsNeverDeadlock() { // 20 luồng, mỗi luồng giữ 2 ghế ngẫu nhiên trong 4 ghế
  assertThat(errorsOtherThanSeatUnavailable).isEmpty(); }
// SeatMapApiTest
@Test void pendingPaymentShownAsHeldPublicly() { markPendingPayment(st, seat(1)); assertThat(publicSeat(st, seat(1)).status()).isEqualTo("HELD"); }
@Test void availabilityExcludesBlocked() { assertThat(availability(st).total()).isEqualTo(19); } // 20 ghế, 1 hỏng
// SeatChangePublishTest (subscribe Redis "seat:*" trong test)
@Test void holdPublishesDeltaWithIncrementedVersion() { var v0 = snapshot(st).version(); holdOnline(st, seat(1));
  var msg = awaitRedisMessage("seat:" + st); assertThat(msg.version()).isEqualTo(v0 + 1);
  assertThat(msg.changes()).containsExactly(new SeatChange(seat(1), HELD, ONLINE)); }
@Test void rolledBackHoldPublishesNothing() { holdOnline(st, seat(1)); holdOnlineError(st, seat(1)); assertThat(redisMessages()).hasSize(1); }
// HoldRateLimitTest
@Test void sixtyFirstRequestFromSameIpIs429() { repeat(60, () -> holdOnlineFromIp("1.2.3.4", st, anySeat()));
  assertThat(holdOnlineErrorFromIp("1.2.3.4", st, anySeat()).code()).isEqualTo("RATE_LIMITED"); }
@Test void exemptCidrNotLimited() { withExempt("10.0.0.0/8"); repeat(80, () -> holdOnlineFromIp("10.1.2.3", st, anySeat())); assertThat(lastStatus()).isNotEqualTo(429); }
@Test void redisDownDoesNotBlockHolds() { redis.stop(); assertThat(holdOnline(st, seat(1)).seatIds()).hasSize(1); }
```
(`clock` là bean `Clock` có thể chỉnh trong test; mọi "now" trong service lấy từ `Clock` và truyền vào SQL làm tham số, không dùng `now()` của Postgres.)

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl booking-service -am test -Dtest='HoldApiTest,HoldConcurrencyTest,SeatMapApiTest,SeatChangePublishTest,HoldRateLimitTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt.** Đổi `now()` trong câu UPDATE thành tham số `:now` lấy từ `Clock`.
- [ ] **Step 4: Chạy lại** → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 9: `booking-service` — đơn hàng, cổng thanh toán, webhook

**Files:**
- Create: `booking-service/src/main/java/com/cinema/booking/order/{OrderController,OrderService,OrderFinalizer,OrderView,OrderStatus,Channel,PaymentMethod,CustomerInfo,ReturnUrlPolicy,OrderCodes}.java`
- Create: `booking-service/src/main/java/com/cinema/booking/payment/{PaymentGateway,PaymockGatewayClient,PaymentRequest,CreatedPayment,GatewayPayment,WebhookController,WebhookPayload,WebhookService}.java`
- Create: `booking-service/src/main/java/com/cinema/booking/ticket/TicketQr.java`
- Test: `booking-service/src/test/java/com/cinema/booking/{OrderApiTest,WebhookApiTest,TicketQrTest}.java`, `booking-service/src/test/java/com/cinema/booking/support/FakePaymentGateway.java`

**Interfaces:**
- Consumes: Task 8 `HoldService`, `SeatsChanged`; Task 7 `TenantRefRepository.byMerchantCode`; `Hmac`, `PhoneNumbers`.
- Produces (HTTP):
  - `POST /api/v1/booking/orders` (khách, `X-Hold-Token`) `{holdId, customerName, phone, email, returnUrl}` → 201 `OrderView{id, code, status, channel, cinemaId, amount, paymentId, payUrl, paymentExpiresAt, showtime{id, movieTitle, cinemaName, roomName, startsAt}, seats:[{seatId,label,price}], tickets:[{id, seatLabel, status, qr}], qr}` — `qr` cấp đơn (dạng `O.`) và `qr` từng vé (dạng `T.`) chỉ có khi `PAID`; gọi lại cho cùng lượt giữ khi đơn còn `PENDING_PAYMENT` → 200 trả **đúng đơn cũ** (không tạo thanh toán mới).
  - `GET /api/v1/booking/orders/{id}` (khách, `X-Hold-Token`) → `OrderView` (`qr` chỉ có khi `PAID`).
  - `POST /api/v1/booking/payments/webhook` (từ payment-mock, header `X-Signature` = `Hmac.sign(merchantSecret, rawBody)`) → 200 cho mọi trường hợp đã xử lý/trùng/cũ/không tìm thấy đơn; sai chữ ký → 400.
- Produces (Java):
  - `enum OrderStatus { PENDING_PAYMENT, PAID, EXPIRED, CANCELLED, PAID_NO_SEAT, REFUNDED }`, `enum Channel { ONLINE, COUNTER }`, `enum PaymentMethod { ONLINE, CASH, CARD }`.
  - `interface PaymentGateway { CreatedPayment create(PaymentRequest r); GatewayPayment get(String merchantCode, String secret, String paymentId); void refund(String merchantCode, String secret, String paymentId); }` — `record PaymentRequest(String merchantCode, String secret, String orderRef, long amount, String returnUrl, String ipnUrl, int expiresInSeconds)`, `record CreatedPayment(String paymentId, String payUrl)`, `record GatewayPayment(String paymentId, String status /*PENDING|SUCCESS|FAILED|CANCELLED|REFUNDED*/, long amount)`.
  - `PaymockGatewayClient` gọi API ở Task 12 (`cinema.paymock.base-url`), `ipnUrl` = `cinema.booking.public-base-url + /api/v1/booking/payments/webhook`.
  - `record WebhookPayload(String eventId, String paymentId, String merchantCode, String orderRef, String status, long amount, Instant occurredAt)` — `orderRef` = `orderId`.
  - `OrderFinalizer.applyPayment(UUID orderId, String status, long amount)` — dùng chung cho webhook (Task 9) và đối soát (Task 10). Quy tắc theo spec §8.3 bước 4:
    - `SUCCESS` + đơn `PENDING_PAYMENT` → ghế `SOLD`, tạo `ticket` mỗi ghế, đơn `PAID`, `paid_at`.
    - `SUCCESS` + đơn `EXPIRED|CANCELLED` → lấy lại đúng các ghế nếu `AVAILABLE`, `HELD` đã hết hạn, hoặc `HELD` bởi chính lượt giữ (all-or-nothing) → `PAID`; không được → `PAID_NO_SEAT`, sau commit gọi `refund` → `REFUNDED` (lỗi thì giữ `PAID_NO_SEAT` cho Task 10 thử lại).
    - `FAILED|CANCELLED` + `PENDING_PAYMENT` → đơn `CANCELLED`; nếu `hold.expires_at > now` → ghế về `HELD` cùng lượt giữ, `hold.status=ACTIVE`; không thì `AVAILABLE`.
    - Đơn ở trạng thái khác → bỏ qua (sự kiện cũ/trùng).
    - `amount` khác `orders.amount` → không đổi trạng thái, ghi `payment_event.result='AMOUNT_MISMATCH'`.
    - Mọi chuyển trạng thái ghi `order_event`; mọi thay đổi ghế phát `SeatsChanged`.
  - Webhook idempotent: `INSERT INTO payment_event(event_id, …) ON CONFLICT DO NOTHING` — không chèn được → trùng, trả 200 ngay.
  - Tạo đơn chia 3 bước (không gọi mạng trong giao dịch giữ khóa): (1) tx: khóa lượt giữ, tạo đơn, ghế → `PENDING_PAYMENT`, `hold_expires_at = now + 15 phút`, `hold.status=CONVERTED`; (2) gọi `PaymentGateway.create`; (3a) tx lưu `payment` + `pay_url`; (3b) gateway lỗi → tx hoàn: đơn `CANCELLED`, ghế về `HELD`, trả 502 `PAYMENT_GATEWAY_UNAVAILABLE`.
  - `ReturnUrlPolicy.check(String url, String tenantSlug)` — chấp nhận nếu bắt đầu bằng một mẫu trong `cinema.booking.allowed-return-url-prefixes` sau khi thay `{slug}` (local: `http://localhost:4200/`, `http://{slug}.localhost:4200/`; app mobile sau này: `cinemaapp://`); sai → 400 `RETURN_URL_NOT_ALLOWED`.
  - `OrderCodes.next() -> String` — 8 ký tự từ bảng `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`, thử lại khi trùng.
  - `TicketQr.forOrder(UUID tenantId, UUID orderId) -> String` = `O.<tenantId>.<orderId>.<sig>`; `forTicket(UUID tenantId, UUID ticketId)` = `T.…`; `sig = Hmac.sign(cinema.ticket.qr-secret, phần trước sig)`; `parse(String) -> Optional<ParsedQr(char kind, UUID tenantId, UUID id)>` (sai chữ ký → empty).
  - Metric: `booking_orders_total{status}`, `booking_webhooks_total{result=applied|duplicate|stale|amount_mismatch|unknown_order|bad_signature}`.

- [ ] **Step 1: Viết test**

```java
// OrderApiTest (FakePaymentGateway: payUrl giả, đếm số lần create, có thể ném lỗi)
@Test void createOrderMovesSeatsToPendingPayment() { var o = createOrder(h); assertThat(o.status()).isEqualTo("PENDING_PAYMENT");
  assertThat(statusOf(st, seat(1))).isEqualTo("PENDING_PAYMENT"); assertThat(o.amount()).isEqualTo(75_000L + 95_000L); }
@Test void createOrderTwiceReturnsSameOrder() { // Review Focus 3
  var a = createOrder(h); var b = createOrder(h); assertThat(b.id()).isEqualTo(a.id()); assertThat(gateway.createCalls()).isEqualTo(1); }
@Test void returnUrlOutsideTenantIsRejected() { // Review Focus 5
  assertThat(createOrderError(h, "https://evil.example/").code()).isEqualTo("RETURN_URL_NOT_ALLOWED"); }
@Test void gatewayDownRevertsSeatsToHeld() { gateway.failNext(); assertThat(createOrderError(h).code()).isEqualTo("PAYMENT_GATEWAY_UNAVAILABLE");
  assertThat(statusOf(st, seat(1))).isEqualTo("HELD"); }
@Test void pendingSeatNotReclaimableEvenAfterHoldTime() { createOrder(h); clock.advance(12, MINUTES);
  assertThat(holdOnlineError(st, seat(1)).code()).isEqualTo("SEAT_UNAVAILABLE"); }
// WebhookApiTest
@Test void successWebhookSellsSeatsAndIssuesTickets() { webhook(o, "SUCCESS"); var v = getOrder(o);
  assertThat(v.status()).isEqualTo("PAID"); assertThat(v.tickets()).hasSize(2); assertThat(v.qr()).startsWith("O."); }
@Test void duplicateWebhookAppliedOnce() { var ev = webhookEvent(o, "SUCCESS"); send(ev); send(ev);
  assertThat(count("ticket where order_id=?", o.id())).isEqualTo(2); }
@Test void failedAfterPaidIsIgnored() { webhook(o, "SUCCESS"); webhook(o, "FAILED"); assertThat(getOrder(o).status()).isEqualTo("PAID"); }
@Test void cancelWithinHoldTimeReturnsSeatsToSameHold() { webhook(o, "CANCELLED");
  assertThat(getOrder(o).status()).isEqualTo("CANCELLED"); assertThat(statusOf(st, seat(1))).isEqualTo("HELD");
  assertThat(createOrder(h).status()).isEqualTo("PENDING_PAYMENT"); }
@Test void lateSuccessWithSeatsTakenBecomesRefunded() { expireOrder(o); holdOnline(st, seat(1)); webhook(o, "SUCCESS");
  assertThat(getOrder(o).status()).isEqualTo("REFUNDED"); assertThat(gateway.refunds()).contains(o.paymentId()); }
@Test void amountMismatchDoesNotMarkPaid() { webhook(o, "SUCCESS", amount = 1L); assertThat(getOrder(o).status()).isEqualTo("PENDING_PAYMENT"); }
@Test void badSignatureIs400() { assertThat(sendWithSignature(webhookEvent(o,"SUCCESS"), "sai")).isEqualTo(400); }
// TicketQrTest
@Test void tamperedQrRejected() { var q = TicketQr.forOrder(t, o); assertThat(TicketQr.parse(q.replace(o.toString(), UUID.randomUUID().toString()))).isEmpty(); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl booking-service -am test -Dtest='OrderApiTest,WebhookApiTest,TicketQrTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt.**
- [ ] **Step 4: Chạy lại** → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 10: `booking-service` — job nền và chỉ số bất biến

**Files:**
- Create: `booking-service/src/main/java/com/cinema/booking/jobs/{JobsDataSourceConfig,HoldExpiryJob,PaymentReconcileJob,InvariantMetrics}.java`
- Test: `booking-service/src/test/java/com/cinema/booking/{HoldExpiryJobTest,PaymentReconcileJobTest,InvariantMetricsTest}.java`

**Interfaces:**
- Consumes: `HoldService.releaseExpired`, `OrderFinalizer.applyPayment`, `PaymentGateway.get/refund`.
- Produces:
  - `JobsDataSourceConfig` — DataSource thứ hai (user `booking_jobs`, `BYPASSRLS`, pool tối đa 2) + bean `JdbcClient jobsJdbcClient`. **Chỉ dùng để quét** tìm việc xuyên rạp; xử lý từng việc thì `TenantContext.set(tenantId)` rồi gọi service bình thường (RLS vẫn áp).
  - `HoldExpiryJob.run()` — `@Scheduled(fixedDelay = 15s)` + `@SchedulerLock(name="hold-expiry")`: tìm các `(tenant_id, showtime_id)` có ghế `HELD` quá hạn → `releaseExpired` từng suất (phát `SeatsChanged`); lượt giữ không còn ghế và quá hạn → `EXPIRED`.
  - `PaymentReconcileJob.run()` — cùng nhịp, lock `payment-reconcile`: (a) đơn `PENDING_PAYMENT` có `payment_expires_at + 2 phút < now` → `gateway.get`: `SUCCESS` → `applyPayment`; còn lại → đơn `EXPIRED`, ghế `AVAILABLE`; (b) đơn `PAID_NO_SEAT` → thử `refund` lại → `REFUNDED`.
  - `InvariantMetrics` — mỗi 30 giây cập nhật gauge: `booking_double_sold_seats` (số cặp suất-ghế có > 1 vé không `VOID`), `booking_paid_orders_missing_tickets`, `booking_stuck_pending_orders` (`PENDING_PAYMENT` quá cửa sổ + 5 phút).
  - ShedLock: `shedlock-spring` + `shedlock-provider-jdbc-template` 6.6.0, bảng `shedlock` ở Task 7.

- [ ] **Step 1: Viết test**

```java
@Test void expiredHoldReleasedAndPublished() { holdOnline(st, seat(1)); clock.advance(11, MINUTES); holdExpiryJob.run();
  assertThat(statusOf(st, seat(1))).isEqualTo("AVAILABLE"); assertThat(awaitRedisMessage("seat:" + st).changes()).hasSize(1); }
@Test void jobReleasesAcrossTenants() { holdIn(tenantA); holdIn(tenantB); clock.advance(11, MINUTES); holdExpiryJob.run();
  assertThat(heldCountAllTenants()).isZero(); }
@Test void reconcilePaidAtGatewayFinalizesOrder() { var o = createOrder(h); gateway.setStatus(o.paymentId(), "SUCCESS");
  clock.advance(18, MINUTES); reconcileJob.run(); assertThat(getOrder(o).status()).isEqualTo("PAID"); }
@Test void reconcileUnpaidExpiresAndFreesSeats() { var o = createOrder(h); clock.advance(18, MINUTES); reconcileJob.run();
  assertThat(getOrder(o).status()).isEqualTo("EXPIRED"); assertThat(statusOf(st, seat(1))).isEqualTo("AVAILABLE"); }
@Test void notReconciledBeforeGrace() { var o = createOrder(h); clock.advance(16, MINUTES); reconcileJob.run(); assertThat(getOrder(o).status()).isEqualTo("PENDING_PAYMENT"); }
@Test void refundRetriedForPaidNoSeat() { makePaidNoSeat(o); gateway.failRefundOnce(); reconcileJob.run(); reconcileJob.run();
  assertThat(getOrder(o).status()).isEqualTo("REFUNDED"); }
@Test void invariantGaugesZeroOnHealthyData() { invariantMetrics.refresh();
  assertThat(gauge("booking_double_sold_seats")).isZero(); assertThat(gauge("booking_stuck_pending_orders")).isZero(); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl booking-service -am test -Dtest='HoldExpiryJobTest,PaymentReconcileJobTest,InvariantMetricsTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt.** Trong test tắt lịch tự chạy (`cinema.jobs.enabled=false`), gọi `run()` trực tiếp.
- [ ] **Step 4: Chạy lại** → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 11: `booking-service` — bán tại quầy, soát vé, tra cứu vé, báo cáo quản trị

**Files:**
- Create: `booking-service/src/main/java/com/cinema/booking/counter/{CounterController,CounterSaleService}.java`
- Create: `booking-service/src/main/java/com/cinema/booking/checkin/{CheckinController,CheckinService,CheckinResult}.java`
- Create: `booking-service/src/main/java/com/cinema/booking/ticket/TicketLookupController.java`
- Create: `booking-service/src/main/java/com/cinema/booking/admin/{AdminOrderController,ReportController,InternalStatsController}.java`
- Test: `booking-service/src/test/java/com/cinema/booking/{CounterSaleApiTest,CheckinApiTest,TicketLookupApiTest,AdminReportApiTest}.java`

**Interfaces:**
- Consumes: Task 8 lượt giữ `Counter`; Task 9 `TicketQr`, `OrderView`, `order_event`; `PhoneNumbers.normalize`.
- Produces (HTTP, prefix `/api/v1/booking`):
  - `POST /counter/orders` (JWT `CASHIER|CINEMA_MANAGER|TENANT_OWNER`) `{holdId, paymentMethod: "CASH"|"CARD"}` → 201 `OrderView` (`status=PAID`, kênh `COUNTER`, mỗi vé có `qr` dạng `T.`) — một giao dịch: ghế `SOLD`, vé, đơn `PAID`. Lượt giữ phải là của chính thu ngân đó.
  - `POST /checkin` (JWT `TICKET_CHECKER|CINEMA_MANAGER|TENANT_OWNER`) `{qr, showtimeId?}` → 200 `CheckinResult{result, seatLabels, roomName, startsAt, usedAt?}` với `result ∈ VALID | ALREADY_USED | WRONG_SHOWTIME | WRONG_TENANT | VOID | INVALID`. QR loại `O.` soát mọi vé `VALID` của đơn; `T.` soát một vé. Đánh dấu bằng `UPDATE ticket SET status='USED', used_at=:now WHERE id=:id AND status='VALID'`. `tenantId` trong QR khác tenant của nhân viên → `WRONG_TENANT` (không cần đọc DB).
  - `POST /tickets/lookup` (khách, `X-Tenant`) `{code, phone}` → `OrderView` (so khớp `phone_normalized`); không khớp → 404 `NOT_FOUND`.
  - `GET /admin/orders?from=&to=&showtimeId=&channel=&status=&q=&page=0&size=20` → `{items:[…], total}`; `GET /admin/orders/{id}` → `OrderView` + `events:[{status,note,at}]`. Giới hạn theo cụm qua `CinemaPrincipal.canAccessCinema`.
  - `GET /admin/reports/summary?cinemaId=&date=` → `{revenue, ticketsOnline, ticketsCounter, showtimes:[{showtimeId, movieTitle, roomName, startsAt, sold, held, available, total}]}`; `GET /admin/reports/revenue-7d?cinemaId=` → `[DayRevenue{date, revenue}]` (7 ngày nghiệp vụ gần nhất, tính theo `paid_at`, đơn `PAID`).
  - `GET /checkin/stats?showtimeId=` → `CheckinStats{checkedIn, sold}` (bộ đếm "Đã vào 86 / 120" của màn soát vé).
  - `GET /internal/stats/tickets?from=` → `{"<tenantId>": count}` (dùng `jobsJdbcClient`) — phục vụ `BookingSync.ticketsThisMonth` của Task 3.

- [ ] **Step 1: Viết test**

```java
// CounterSaleApiTest
@Test void cashierSellsHeldSeatsImmediately() { var h = holdAsCashier(st, seat(1), seat(2)); var o = counterOrder(h, "CASH");
  assertThat(o.status()).isEqualTo("PAID"); assertThat(o.tickets()).allMatch(t -> t.qr().startsWith("T.")); }
@Test void cashierCannotConfirmAnotherCashiersHold() { var h = holdAsCashier(cashier1, st, seat(1)); assertThat(counterOrderStatusAs(cashier2, h)).isEqualTo(403); }
@Test void onlineAndCounterRaceOnlyOneSells() { // 1 luồng online + 1 luồng quầy cùng giữ seat(1) rồi chốt
  assertThat(count("ticket where showtime_id=? and seat_id=?", st, seat(1))).isEqualTo(1); }
// CheckinApiTest
@Test void validThenAlreadyUsed() { assertThat(checkin(qrOf(o)).result()).isEqualTo("VALID");
  assertThat(checkin(qrOf(o)).result()).isEqualTo("ALREADY_USED"); }
@Test void orderQrChecksInAllSeats() { assertThat(checkin(qrOf(o)).seatLabels()).containsExactly("F7","F8"); }
@Test void wrongShowtimeReported() { assertThat(checkin(qrOf(o), otherShowtime).result()).isEqualTo("WRONG_SHOWTIME"); }
@Test void otherTenantTicketReported() { assertThat(checkinAs(checkerOfB, qrOf(orderOfA)).result()).isEqualTo("WRONG_TENANT"); }
@Test void garbageQrIsInvalid() { assertThat(checkin("xin-chao").result()).isEqualTo("INVALID"); }
@Test void concurrentScansAtTwoDoorsOnlyOneValid() { assertThat(validCount).isEqualTo(1); }
@Test void statsCountCheckedInAgainstSold() { checkin(qrOf(o)); assertThat(checkinStats(st)).isEqualTo(new CheckinStats(2, 3)); }
// TicketLookupApiTest
@ParameterizedTest @ValueSource(strings={"0901 234 567","+84901234567","84-901-234-567"})
void lookupMatchesPhoneInAnyFormat(String phone) { // Review Focus 2 — đơn tạo với "0901234567"
  assertThat(lookup(o.code(), phone).id()).isEqualTo(o.id()); }
@Test void wrongPhoneIs404() { assertThat(lookupStatus(o.code(), "0911111111")).isEqualTo(404); }
// AdminReportApiTest
@Test void summarySplitsOnlineAndCounter() { var s = summary(cinema1, today); assertThat(s.ticketsOnline()).isEqualTo(2); assertThat(s.ticketsCounter()).isEqualTo(1); }
@Test void revenueUsesVietnamBusinessDate() { payAt("2026-12-12T17:30:00Z"); assertThat(revenue7d(cinema1)).contains(new DayRevenue(LocalDate.parse("2026-12-13"), 170_000L)); }
@Test void managerScopedToOwnCinema() { assertThat(ordersAs(managerOf(cinema2)).items()).noneMatch(o -> o.cinemaId().equals(cinema1)); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl booking-service -am test -Dtest='CounterSaleApiTest,CheckinApiTest,TicketLookupApiTest,AdminReportApiTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Cài đặt.**
- [ ] **Step 4: Chạy lại toàn module** — `./mvnw -q -pl booking-service -am test` → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 12: `payment-mock` — cổng thanh toán giả lập + nút vặn sự cố

**Files:**
- Create: `payment-mock/src/main/resources/db/migration/V1__paymock.sql` — `merchant(code pk, name, secret)`, `payment(id, merchant_code, order_ref, amount, status, return_url, ipn_url, expires_at, created_at)`, `webhook_delivery(id, payment_id, event_id, payload, signature, attempt, next_attempt_at, status PENDING|SENT|FAILED|DROPPED, last_error)`, `chaos_config(id = 1, webhook_delay_ms, failure_rate_pct, duplicate_count, drop_webhook, out_of_order, bad_signature)`.
- Create: `payment-mock/src/main/java/com/cinema/paymock/{merchant/InternalMerchantController,payment/PaymentApiController,payment/PaymentService,payment/PayPageController,webhook/WebhookDispatcher,chaos/ChaosController,chaos/ChaosConfig}.java`
- Create: `payment-mock/src/main/resources/templates/{pay.html,chaos.html}`
- Test: `payment-mock/src/test/java/com/cinema/paymock/{PaymentFlowTest,WebhookDispatcherTest,ChaosTest}.java`

**Interfaces:**
- Consumes: `Hmac` (Task 2). Định dạng webhook = `WebhookPayload` của Task 9 (JSON `{eventId,paymentId,merchantCode,orderRef,status,amount,occurredAt}`), header `X-Signature = Hmac.sign(secret, rawBody)`.
- Produces (HTTP):
  - `PUT /internal/merchants/{code}` `{name, secret}` → 204.
  - `POST /api/payments` (header `X-Signature` = HMAC body bằng secret merchant) `{merchantCode, orderRef, amount, returnUrl, ipnUrl, expiresInSeconds}` → 201 `{paymentId, payUrl}` (`payUrl = paymock.public-base-url + /pay/{id}`); sai chữ ký → 401.
  - `GET /api/payments/{id}` và `POST /api/payments/{id}/refund` — header `X-Merchant-Code` + `X-Signature = Hmac.sign(secret, paymentId)`; refund chỉ khi `SUCCESS` → `REFUNDED`.
  - `GET /pay/{id}` — trang Thymeleaf trung tính: tiêu đề "Cổng thanh toán thử nghiệm", dải "Môi trường thử nghiệm — không trừ tiền thật", tên merchant, mã đơn, số tiền, đồng hồ hết hạn, 3 nút → `POST /pay/{id}/{success|fail|cancel}` → 303 về `returnUrl?paymentId=…&status=…`.
  - `POST /api/payments/{id}/simulate?result=success|fail|cancel` — chỉ khi `paymock.simulate-enabled=true` (mặc định `false`; Compose local bật).
  - `GET|PUT /admin/api/chaos` `{webhookDelayMs, failureRatePct, duplicateCount, dropWebhook, outOfOrder, badSignature}`, trang `/admin/chaos`; bảo vệ basic auth `paymock.admin.{user,password}`.
- Hành vi:
  - Bấm/giả lập `success`: với xác suất `failureRatePct` đổi thành `FAILED`. Tạo `1 + duplicateCount` bản giao webhook **cùng `eventId`**; `dropWebhook` → `DROPPED`, không gửi; `badSignature` → chữ ký sai; `outOfOrder` (chỉ với `SUCCESS`) → thêm một sự kiện `FAILED` (eventId khác, `occurredAt` sớm hơn) giao **sau** sự kiện `SUCCESS`.
  - `WebhookDispatcher` mỗi 1 giây nhận việc bằng `SELECT … FOR UPDATE SKIP LOCKED` (chạy được nhiều bản), POST tới `ipnUrl`; thất bại thử lại sau **1s, 5s, 30s, 2m, 10m** rồi `FAILED`. `webhookDelayMs` cộng vào `next_attempt_at` lần đầu.

- [ ] **Step 1: Viết test** (merchant test + `MockRestServiceServer` hoặc một HTTP server nhỏ trong test để nhận webhook)

```java
@Test void createRequiresValidSignature() { assertThat(createStatus(body, "sai")).isEqualTo(401); }
@Test void successSendsSignedWebhook() { var p = create(); simulate(p, "success"); var w = awaitWebhook();
  assertThat(w.json().get("status")).isEqualTo("SUCCESS"); assertThat(Hmac.verify(secret, w.rawBody(), w.signature())).isTrue(); }
@Test void returnRedirectCarriesStatus() { assertThat(postPage(p, "cancel").getHeaders().getLocation().toString()).contains("status=CANCELLED"); }
@Test void failingReceiverIsRetriedWithBackoff() { receiver.failTimes(2); simulate(p,"success"); clock.advance(7, SECONDS); dispatcher.tick();
  assertThat(receiver.received()).hasSize(1); assertThat(attemptsOf(p)).isEqualTo(3); }
@Test void duplicatesShareEventId() { chaos(duplicateCount = 2); simulate(p,"success"); assertThat(receiver.eventIds()).hasSize(3).containsOnly(receiver.eventIds().get(0)); }
@Test void dropMeansNoDelivery() { chaos(dropWebhook = true); simulate(p,"success"); assertThat(receiver.received()).isEmpty(); assertThat(status(p)).isEqualTo("SUCCESS"); }
@Test void outOfOrderSendsStaleFailedAfterSuccess() { chaos(outOfOrder = true); simulate(p,"success");
  assertThat(receiver.statuses()).containsExactly("SUCCESS","FAILED"); }
@Test void refundOnlyAfterSuccess() { assertThat(refundStatus(pendingPayment)).isEqualTo(409); }
@Test void simulateDisabledByDefault() { /* profile không bật */ assertThat(simulateStatus(p)).isEqualTo(404); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl payment-mock -am test`
- [ ] **Step 3: Cài đặt.**
- [ ] **Step 4: Chạy lại** → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 13: `realtime-gateway` — WebSocket sơ đồ ghế

**Files:**
- Create: `realtime-gateway/src/main/java/com/cinema/realtime/{WebSocketConfig,SeatSocketHandler,SubscriptionRegistry,RedisSeatListener,SnapshotClient,HttpSnapshotClient,ConnectionLimiter,GracefulReconnect,Messages}.java`
- Modify: `booking-service/src/main/java/com/cinema/booking/inventory/InternalShowtimeController.java` — thêm `GET /internal/showtimes/{id}/snapshot` → `SeatMapSnapshot` (dùng `SeatMapQuery`, đặt `TenantContext` theo suất)
- Test: `realtime-gateway/src/test/java/com/cinema/realtime/{SeatSocketIT,ConnectionLimiterTest}.java`

**Interfaces:**
- Consumes: kênh Redis `seat:{showtimeId}` (JSON của Task 8); `GET /internal/showtimes/{id}/snapshot` của booking.
- Produces (giao thức WebSocket tại `/ws`, JSON):
  - Client → server: `{"type":"subscribe","showtimeId":"…"}`, `{"type":"unsubscribe","showtimeId":"…"}`, `{"type":"ping"}`.
  - Server → client: `{"type":"snapshot","showtimeId","version","salesStatus","seats":[…]}` (ngay sau subscribe), `{"type":"delta","showtimeId","version","changes":[{seatId,status,heldBy}]}`, `{"type":"pong"}`, `{"type":"reconnect"}`, `{"type":"error","code"}` với `code ∈ TOO_MANY_SUBSCRIPTIONS | NOT_FOUND | BAD_MESSAGE`.
- Produces (Java):
  - `interface SnapshotClient { Optional<String> snapshotJson(UUID showtimeId); }` — `HttpSnapshotClient` gọi booking với `X-Internal-Token`.
  - `RedisSeatListener` — một `PatternTopic("seat:*")` mỗi bản gateway; chuyển tin cho `SubscriptionRegistry.sessionsOf(showtimeId)`; gửi qua `ConcurrentWebSocketSessionDecorator` (giới hạn gửi 5 giây, bộ đệm 512 KB).
  - `SubscriptionRegistry` — tối đa **5** suất/phiên (`TOO_MANY_SUBSCRIPTIONS`).
  - `ConnectionLimiter` — `boolean tryAcquire(String ip)`, `void release(String ip)`; tối đa **20** kết nối/IP (cấu hình được), IP lấy bằng `ClientIp.from` (Task 2); vượt → từ chối bắt tay (HTTP 429).
  - Ping khung WebSocket mỗi **25 giây**.
  - `GracefulReconnect implements SmartLifecycle` — khi tắt: gửi `{"type":"reconnect"}` cho mọi phiên, đóng mã **1012**.
  - Metric: `realtime_connections` (gauge), `realtime_messages_sent_total`, `realtime_fanout_seconds` (timer từ lúc nhận tin Redis tới lúc gửi xong).
  - Kênh này công khai (không cần JWT) — `SecurityConfig` mở `/ws` và actuator health.

- [ ] **Step 1: Viết test** (Redis Testcontainer + `SnapshotClient` giả + `StandardWebSocketClient`)

```java
@Test void subscribeReceivesSnapshotFirst() { var c = connect(); c.send(subscribe(st)); assertThat(c.next().get("type")).isEqualTo("snapshot"); }
@Test void redisDeltaReachesOnlySubscribersOfThatShowtime() { var a = connectSubscribed(st1); var b = connectSubscribed(st2);
  redis.convertAndSend("seat:" + st1, deltaJson(st1, 7)); assertThat(a.next().get("version")).isEqualTo(7); assertThat(b.poll(500, MILLISECONDS)).isNull(); }
@Test void sixthSubscriptionRejected() { var c = connect(); subscribeFive(c); c.send(subscribe(UUID.randomUUID()));
  assertThat(lastError(c)).isEqualTo("TOO_MANY_SUBSCRIPTIONS"); }
@Test void unknownShowtimeGivesNotFound() { snapshots.empty(); assertThat(errorAfterSubscribe()).isEqualTo("NOT_FOUND"); }
@Test void shutdownSendsReconnectThenCloses1012() { var c = connectSubscribed(st); gracefulReconnect.stop();
  assertThat(c.next().get("type")).isEqualTo("reconnect"); assertThat(c.closeStatus().getCode()).isEqualTo(1012); }
// ConnectionLimiterTest
@Test void releaseFreesSlot() { repeat(20, () -> limiter.tryAcquire("1.2.3.4")); limiter.release("1.2.3.4"); assertThat(limiter.tryAcquire("1.2.3.4")).isTrue(); }
@Test void twentyFirstConnectionFromSameIpRejected() { assertThat(limiter.tryAcquire("1.2.3.4")).as("21st").isFalse(); }
```

- [ ] **Step 2: Chạy, xác nhận FAIL** — `./mvnw -q -pl realtime-gateway -am test`
- [ ] **Step 3: Cài đặt** (và endpoint snapshot nội bộ bên booking; thêm test `snapshotEndpointRequiresInternalToken` vào `InternalSyncApiTest`).
- [ ] **Step 4: Chạy lại** — `./mvnw -q -pl realtime-gateway,booking-service -am test` → PASS.
- [ ] **Step 5: Stage** — `git add -A`

---

### Task 14: Chạy cả hệ thống bằng Compose + kịch bản khói (smoke)

**Files:**
- Modify: `cinema-be/docker-compose.yml` — thêm 4 app (profile `apps`), image `cinema/<svc>:dev`, cổng `18081..18084:8080`, mount `./config/dev-jwt:/config/dev-jwt:ro`, biến môi trường: `SPRING_PROFILES_ACTIVE=compose`, `CINEMA_INTERNAL_TOKEN=dev-internal-token`, URL nội bộ `http://booking-service:8080`, `http://payment-mock:8080`, `PAYMOCK_SIMULATE_ENABLED=true`, `PAYMOCK_PUBLIC_BASE_URL=http://localhost:18084`, `CINEMA_BOOKING_PUBLIC_BASE_URL=http://booking-service:8080`.
- Create: `<svc>/src/main/resources/application-compose.yml` (4 file) — datasource `jdbc:postgresql://postgres:5432/cinema`, Redis `redis:6379`, khóa JWT `file:/config/dev-jwt/…`.
- Create: `cinema-be/scripts/smoke.sh` (bash + `curl` + `jq`), `cinema-be/README.md` (cách chạy local)

**Interfaces:**
- Consumes: mọi endpoint ở Task 3–13.
- Produces: `scripts/smoke.sh` in `PASS` và thoát 0 khi toàn bộ luồng chạy đúng; lỗi bước nào in tên bước và thoát 1. Kịch bản (đúng thứ tự):
  1. Đăng nhập `admin@cinema.local` → tạo rạp `may-xanh` (chủ `owner@mayxanh.vn` / `pw123456`) → đặt merchant.
  2. Chủ rạp: tạo cụm, phòng 2 hàng × 6 ghế (hàng B là 3 ghế đôi), bảng giá, phim 120 phút, suất ngày mai 19:30 → mở bán.
  3. Khách (`X-Tenant: may-xanh`): xem sơ đồ ghế → giữ A1, A2 → khách thứ hai giữ A1 nhận `SEAT_UNAVAILABLE`.
  4. Tạo đơn (`returnUrl=http://may-xanh.localhost:4200/`) → `simulate?result=success` → chờ tối đa 10 giây đến khi đơn `PAID` → có `qr`.
  5. Tạo thu ngân → thu ngân giữ A3 → bán quầy `CASH` → `PAID`.
  6. Tạo nhân viên soát vé → soát QR đơn online: `VALID` rồi `ALREADY_USED`.
  7. `GET /admin/reports/summary`: `ticketsOnline=2`, `ticketsCounter=1`.
  8. `GET http://localhost:18082/actuator/prometheus` có `booking_double_sold_seats 0.0`.

- [ ] **Step 1: Build image** — `./mvnw -q -DskipTests package jib:dockerBuild -pl core-api,booking-service,realtime-gateway,payment-mock -am`
  Expected: 4 image `cinema/*:dev` trong `docker images`.
- [ ] **Step 2: Chạy smoke trên hệ thống chưa đủ cấu hình để thấy FAIL** — `docker compose --profile apps up -d && ./scripts/smoke.sh`
  Expected: thất bại ở bước đầu tiên còn thiếu cấu hình (ghi lại bước nào).
- [ ] **Step 3: Hoàn thiện `application-compose.yml` / biến môi trường đến khi đủ.**
- [ ] **Step 4: Chạy lại** — `docker compose --profile apps up -d --force-recreate && ./scripts/smoke.sh`
  Expected: dòng cuối `PASS`, mã thoát 0. Thêm: `docker compose logs booking-service | head -5` là log JSON.
- [ ] **Step 5: Kiểm WebSocket bằng tay** — `npx -y wscat -c ws://localhost:18083/ws` → gửi `{"type":"subscribe","showtimeId":"<id từ smoke>"}` → nhận `snapshot`; chạy lại bước giữ ghế bằng `curl` → nhận `delta`.
- [ ] **Step 6: Chạy toàn bộ test lần cuối** — `./mvnw -q verify` → BUILD SUCCESS.
- [ ] **Step 7: Stage** — `git add -A`
