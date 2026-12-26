package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.staff.IssuedStaff;
import com.cinema.core.staff.StaffView;
import com.cinema.core.support.CoreTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class StaffApiTest extends CoreTestBase {

    static final String STAFF = "/api/v1/core/admin/staff";
    static final String TEMP_PASSWORD = "[A-HJ-NP-Za-km-z2-9]{10}";
    static final String NEW_PASSWORD = "mat-khau-moi-1";

    TenantFixture tenant;
    UUID cinema1;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        cinema1 = createCinema(tenant.ownerToken(), "Cụm 1");
    }

    private TestResponse createStaff(String email, List<String> roles, List<UUID> cinemas) {
        return http.post("/api/v1/core/admin/staff", Map.of("email", email, "name", "Nhân viên", "password", PASSWORD,
                "roles", roles, "cinemaIds", cinemas), TestHttp.bearer(tenant.ownerToken()));
    }

    private TestResponse invite(String email) {
        return http.post(STAFF, Map.of("email", email, "name", "Lâm Hà", "roles", List.of("CASHIER"), "cinemaIds", List.of(cinema1)),
                TestHttp.bearer(tenant.ownerToken()));
    }

    private UUID cashier(String email) {
        return UUID.fromString(createStaff(email, List.of("CASHIER"), List.of(cinema1)).text("id"));
    }

    private TestResponse reissue(String token, UUID id) {
        return http.post(STAFF + "/" + id + "/temp-password", null, TestHttp.bearer(token));
    }

    private TestResponse reissue(UUID id) {
        return reissue(tenant.ownerToken(), id);
    }

    private TestResponse patch(UUID id, Map<String, Object> body) {
        return http.patch(STAFF + "/" + id, body, TestHttp.bearer(tenant.ownerToken()));
    }

    /** IP riêng: lần đăng nhập sai ở đây không cộng vào hạn mức 30 lần của các lớp test khác. */
    private TestResponse signIn(String email, String password) {
        return http.post("/api/v1/core/auth/login", Map.of("email", email, "password", password), Map.of("X-Forwarded-For", "192.0.2.10"));
    }

    private TestResponse refresh(TestResponse session) {
        return http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", session.text("refreshToken")), Map.of());
    }

    private TestResponse changePassword(String token, String current, String next) {
        var headers = new HashMap<>(TestHttp.bearer(token));
        headers.put("X-Forwarded-For", "192.0.2.10");
        return http.post("/api/v1/core/me/password", Map.of("currentPassword", current, "newPassword", next), headers);
    }

    private JsonNode listed(UUID id) {
        for (var n : http.get(STAFF, TestHttp.bearer(tenant.ownerToken())).body()) {
            if (n.path("id").asString().equals(id.toString())) {
                return n;
            }
        }
        throw new AssertionError("không thấy nhân viên trong danh sách");
    }

    private static String field(TestResponse r, String name) {
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
        return r.body().path("details").path("fields").path(name).asString("");
    }

    private static long liveSessions(UUID userId) {
        return OwnerSql.count("select count(*) from core.refresh_token where user_id = ? and revoked_at is null", userId);
    }

    /** Như race, nhưng `first` chắc chắn giành được khóa trước `second`. */
    private static List<TestResponse> inOrder(UUID userId, Callable<TestResponse> first, Callable<TestResponse> second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try (var holder = ownerTx(); var lock = holder.prepareStatement("select id from core.user_account where id = ? for update")) {
            lock.setObject(1, userId);
            lock.execute();
            var a = pool.submit(first);
            awaitLockWaiters(1);
            var b = pool.submit(second);
            awaitLockWaiters(2);
            holder.commit();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void ownerCreatesCashierWhoCanLogin() {
        String email = unique("thu-ngan") + "@mayxanh.vn";
        assertThat(createStaff(email, List.of("CASHIER"), List.of(cinema1)).status()).isEqualTo(201);
        var login = login(email, PASSWORD);
        assertThat(login.body().path("user").path("cinemaIds").get(0).asString()).isEqualTo(cinema1.toString());
        assertThat(login.body().path("user").path("roles").get(0).asString()).isEqualTo("CASHIER");
    }

    @Test
    void cannotGrantOwnerRole() {
        assertThat(createStaff(unique("x") + "@x.vn", List.of("TENANT_OWNER"), List.of()).code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void cinemaOfOtherTenantRejected() {
        var other = newTenant();
        UUID foreign = createCinema(other.ownerToken(), "Cụm lạ");
        assertThat(createStaff(unique("x") + "@x.vn", List.of("CASHIER"), List.of(foreign)).code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void cashierCannotManageStaff() {
        assertThat(http.get("/api/v1/core/admin/staff", TestHttp.bearer(jwt(tenant, "CASHIER"))).status()).isEqualTo(403);
    }

    @Test
    void listShowsCreatedStaff() {
        String email = unique("soat-ve") + "@mayxanh.vn";
        createStaff(email, List.of("TICKET_CHECKER"), List.of(cinema1));
        var list = http.get("/api/v1/core/admin/staff", TestHttp.bearer(tenant.ownerToken()));
        boolean found = false;
        for (var n : list.body()) {
            found |= n.path("email").asString().equals(email);
        }
        assertThat(found).isTrue();
    }

    @Test
    void deactivatedUserRefreshFailsAndLoginFails() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = UUID.fromString(createStaff(email, List.of("CASHIER"), List.of(cinema1)).text("id"));
        var t = login(email, PASSWORD);
        var r = http.patch("/api/v1/core/admin/staff/" + id, Map.of("active", false), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", t.text("refreshToken")), Map.of()).status()).isEqualTo(401);
        assertThat(login(email, PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void patchRolesAndCinemas() {
        UUID id = UUID.fromString(createStaff(unique("nv") + "@x.vn", List.of("CASHIER"), List.of()).text("id"));
        var r = http.patch("/api/v1/core/admin/staff/" + id, Map.of("roles", List.of("CINEMA_MANAGER"), "cinemaIds", List.of(cinema1)),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.body().path("roles").get(0).asString()).isEqualTo("CINEMA_MANAGER");
        assertThat(r.body().path("cinemaIds").get(0).asString()).isEqualTo(cinema1.toString());
    }

    @Test
    void createWithoutPasswordReturnsTempPasswordOnce() {
        var created = invite(unique("nv") + "@mayxanh.vn");
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.headers().getCacheControl()).isEqualTo("no-store");
        assertThat(created.text("tempPassword")).matches(TEMP_PASSWORD);
        assertThat(created.text("name")).isEqualTo("Lâm Hà");
        assertThat(created.body().path("roles").path(0).asString()).isEqualTo("CASHIER");
        assertThat(created.body().path("mustChangePassword").asBoolean()).isTrue();
        assertThat(invite(unique("nv") + "@mayxanh.vn").text("tempPassword")).matches(TEMP_PASSWORD).isNotEqualTo(created.text("tempPassword"));

        var list = http.get(STAFF, TestHttp.bearer(tenant.ownerToken()));
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body().toString()).contains(created.text("id")).doesNotContain(created.text("tempPassword"), "tempPassword\"");
    }

    @Test
    void createWithOwnPasswordIssuesNoTempPassword() {
        var created = createStaff(unique("nv") + "@mayxanh.vn", List.of("CASHIER"), List.of(cinema1));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.headers().getCacheControl()).isEqualTo("no-store");
        assertThat(created.body().path("tempPassword").isNull()).isTrue();
        assertThat(created.body().path("tempPasswordExpiresAt").isNull()).isTrue();
        assertThat(created.body().path("mustChangePassword").asBoolean(true)).isFalse();
    }

    @Test
    void tempPasswordStaffMustChange() {
        String email = unique("nv") + "@mayxanh.vn";
        String temp = invite(email).text("tempPassword");
        clock.advance(48 * 3600 - 1, ChronoUnit.SECONDS);
        var session = signIn(email, temp);
        assertThat(session.status()).isEqualTo(200);
        assertThat(session.body().path("user").path("mustChangePassword").asBoolean()).isTrue();
        assertThat(session.body().path("user").path("roles")).isEmpty();
        clock.advance(1, ChronoUnit.SECONDS);
        assertThat(signIn(email, temp).code()).isEqualTo("TEMP_PASSWORD_EXPIRED");
    }

    @Test
    void createPasswordRules() {
        String bytes72 = "ạ".repeat(24);
        for (String bad : List.of("", "1234567", bytes72 + "a")) {
            var r = http.post(STAFF, Map.of("email", unique("nv") + "@x.vn", "name", "A", "password", bad, "roles", List.of("CASHIER")),
                    TestHttp.bearer(tenant.ownerToken()));
            assertThat(field(r, "password")).isNotBlank();
        }
        String email = unique("nv") + "@x.vn";
        assertThat(http.post(STAFF, Map.of("email", email, "name", "A", "password", bytes72, "roles", List.of("CASHIER"), "cinemaIds", List.of()),
                TestHttp.bearer(tenant.ownerToken())).status()).isEqualTo(201);
        assertThat(signIn(email, bytes72).status()).isEqualTo(200);
    }

    /** Danh sách trống là mọi cụm, nên quên gửi thì không được hiểu thành mọi cụm. */
    @Test
    void createWithoutCinemasIsRejected() {
        String email = unique("nv") + "@mayxanh.vn";
        var missing = http.post(STAFF, Map.of("email", email, "name", "Lâm Hà", "roles", List.of("CASHIER")), TestHttp.bearer(tenant.ownerToken()));
        assertThat(missing.status()).isEqualTo(400);
        assertThat(field(missing, "cinemaIds")).isEqualTo("bắt buộc");
        assertThat(createStaff(email, List.of("CASHIER"), List.of()).body().path("cinemaIds").size()).isZero();
    }

    /** Quên mật khẩu, gõ sai tới lúc bị chặn rồi mới nhờ chủ rạp: mật khẩu mới phải dùng được ngay. */
    @Test
    void reissueUnblocksStaffWhoTypedWrongTooOften() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        for (int i = 0; i < 5; i++) {
            assertThat(signIn(email, "sai-mat-khau").status()).isEqualTo(401);
        }
        assertThat(signIn(email, PASSWORD).status()).isEqualTo(429);
        assertThat(signIn(email, reissue(id).text("tempPassword")).status()).isEqualTo(200);
    }

    @Test
    void reissueKillsOldPasswordAndSessions() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        var session = signIn(email, PASSWORD);
        var issued = reissue(id);
        assertThat(issued.status()).isEqualTo(200);
        assertThat(issued.headers().getCacheControl()).isEqualTo("no-store");
        String temp = issued.text("tempPassword");
        assertThat(temp).matches(TEMP_PASSWORD);
        assertThat(issued.body().path("roles").path(0).asString()).isEqualTo("CASHIER");
        assertThat(issued.body().path("mustChangePassword").asBoolean()).isTrue();

        assertThat(refresh(session).code()).isEqualTo("REFRESH_INVALID");
        assertThat(signIn(email, PASSWORD).code()).isEqualTo("INVALID_CREDENTIALS");
        var again = signIn(email, temp);
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.body().path("user").path("mustChangePassword").asBoolean()).isTrue();

        // Mật khẩu tạm hết hạn thì cấp lại là dùng được ngay, đủ 48 giờ mới.
        clock.advance(49, ChronoUnit.HOURS);
        assertThat(signIn(email, temp).code()).isEqualTo("TEMP_PASSWORD_EXPIRED");
        var second = reissue(id);
        assertThat(Instant.parse(second.text("tempPasswordExpiresAt"))).isEqualTo(clock.instant().plus(48, ChronoUnit.HOURS));
        assertThat(signIn(email, second.text("tempPassword")).status()).isEqualTo(200);
        assertThat(signIn(email, temp).code()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void cannotReissueForOwnerOrOtherTenant() {
        UUID owner = UUID.fromString(signIn(tenant.ownerEmail(), PASSWORD).body().path("user").path("id").asString());
        assertThat(reissue(owner).status()).isEqualTo(403);
        assertThat(signIn(tenant.ownerEmail(), PASSWORD).status()).isEqualTo(200);

        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        var other = newTenant();
        assertThat(reissue(other.ownerToken(), id).code()).isEqualTo("NOT_FOUND");
        assertThat(http.patch(STAFF + "/" + id, Map.of("active", false), TestHttp.bearer(other.ownerToken())).status()).isEqualTo(404);
        assertThat(signIn(email, PASSWORD).status()).isEqualTo(200);
        assertThat(reissue(UUID.randomUUID()).status()).isEqualTo(404);
    }

    @Test
    void managerCannotReissue() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        for (String role : List.of("CINEMA_MANAGER", "CASHIER", "TICKET_CHECKER")) {
            assertThat(reissue(jwt(tenant, role), id).status()).isEqualTo(403);
        }
        assertThat(signIn(email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void reissueForLockedStaffIs409() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        patch(id, Map.of("active", false));
        var r = reissue(id);
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("STAFF_LOCKED");
        assertThat(r.text("message")).isEqualTo("Tài khoản đang khóa. Mở khóa trước rồi cấp mật khẩu nhé.");
        patch(id, Map.of("active", true));
        assertThat(signIn(email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void unlockDoesNotReviveOldSessions() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        var session = signIn(email, PASSWORD);
        patch(id, Map.of("active", false));
        patch(id, Map.of("active", true));
        assertThat(refresh(session).code()).isEqualTo("REFRESH_INVALID");
        assertThat(signIn(email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void lockAndReissueAtTheSameTime() throws Exception {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        var lockFirst = inOrder(id, () -> patch(id, Map.of("active", false)), () -> reissue(id));
        assertThat(lockFirst).extracting(TestResponse::status).containsExactly(200, 409);

        patch(id, Map.of("active", true));
        var reissueFirst = inOrder(id, () -> reissue(id), () -> patch(id, Map.of("active", false)));
        assertThat(reissueFirst).extracting(TestResponse::status).containsExactly(200, 200);
        assertThat(signIn(email, reissueFirst.get(0).text("tempPassword")).status()).isEqualTo(401);
        assertThat(liveSessions(id)).isZero();
    }

    @Test
    void reissueWinsOverConcurrentPasswordChange() throws Exception {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        String token = signIn(email, PASSWORD).text("accessToken");
        var reissueFirst = inOrder(id, () -> reissue(id), () -> changePassword(token, PASSWORD, NEW_PASSWORD));
        assertThat(reissueFirst.get(0).status()).isEqualTo(200);
        assertThat(reissueFirst.get(1).code()).isEqualTo("WRONG_PASSWORD");

        String temp = reissueFirst.get(0).text("tempPassword");
        String tempToken = signIn(email, temp).text("accessToken");
        var changeFirst = inOrder(id, () -> changePassword(tempToken, temp, NEW_PASSWORD), () -> reissue(id));
        assertThat(changeFirst).extracting(TestResponse::status).containsExactly(200, 200);
        assertThat(liveSessions(id)).isZero();
        assertThat(signIn(email, NEW_PASSWORD).code()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(signIn(email, changeFirst.get(1).text("tempPassword")).status()).isEqualTo(200);
    }

    @Test
    void reissueWinsOverConcurrentLogin() throws Exception {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        var loginFirst = inOrder(id, () -> signIn(email, PASSWORD), () -> reissue(id));
        assertThat(loginFirst).extracting(TestResponse::status).containsExactly(200, 200);
        assertThat(liveSessions(id)).isZero();

        String temp = loginFirst.get(1).text("tempPassword");
        var reissueFirst = inOrder(id, () -> reissue(id), () -> signIn(email, temp));
        assertThat(reissueFirst).extracting(TestResponse::status).containsExactly(200, 401);
        assertThat(liveSessions(id)).isZero();
    }

    @Test
    void renameStaffKeepsRoles() {
        UUID id = cashier(unique("nv") + "@mayxanh.vn");
        var renamed = patch(id, Map.of("name", "Trần Thu Hà"));
        assertThat(renamed.status()).isEqualTo(200);
        assertThat(renamed.text("name")).isEqualTo("Trần Thu Hà");
        assertThat(renamed.body().path("roles").path(0).asString()).isEqualTo("CASHIER");
        assertThat(renamed.body().path("cinemaIds").path(0).asString()).isEqualTo(cinema1.toString());
        assertThat(renamed.body().path("active").asBoolean()).isTrue();

        assertThat(patch(id, Map.of("roles", List.of("TICKET_CHECKER"))).text("name")).isEqualTo("Trần Thu Hà");
        for (String bad : List.of("", "   ", "a".repeat(81))) {
            assertThat(field(patch(id, Map.of("name", bad)), "name")).isNotBlank();
        }
        assertThat(patch(id, Map.of("name", "ạ".repeat(80))).status()).isEqualTo(200);
    }

    @Test
    void createRejectsLongName() {
        var r = http.post(STAFF, Map.of("email", unique("nv") + "@x.vn", "name", "a".repeat(81), "roles", List.of("CASHIER")),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(field(r, "name")).isNotBlank();
    }

    @Test
    void concurrentPatchesKeepBothChanges() throws Exception {
        UUID id = cashier(unique("nv") + "@mayxanh.vn");
        var both = inOrder(id, () -> patch(id, Map.of("roles", List.of("CINEMA_MANAGER"))), () -> patch(id, Map.of("cinemaIds", List.of())));
        assertThat(both).extracting(TestResponse::status).containsExactly(200, 200);
        assertThat(listed(id).path("roles").path(0).asString()).isEqualTo("CINEMA_MANAGER");
        assertThat(listed(id).path("cinemaIds")).isEmpty();
    }

    @Test
    void duplicateEmailRaceIsValidationError() throws Exception {
        String email = unique("nv") + "@mayxanh.vn";
        List<TestResponse> both;
        var pool = Executors.newFixedThreadPool(2);
        // Giữ chỗ email bằng dòng chưa commit: cả hai lời gọi đều đã qua bước kiểm trùng rồi mới kẹt ở lệnh ghi.
        try (var holder = ownerTx(); var insert = holder.prepareStatement(
                "insert into core.user_account (id, email, name, password_hash, roles) values (?, ?, 'x', 'x', '{}')")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setString(2, email);
            insert.execute();
            var a = pool.submit(() -> invite(email));
            var b = pool.submit(() -> createStaff(email, List.of("CASHIER"), List.of(cinema1)));
            awaitLockWaiters(2);
            holder.rollback();
            both = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertThat(both).extracting(TestResponse::status).containsExactlyInAnyOrder(201, 400);
        var lost = both.stream().filter(r -> r.status() == 400).findFirst().orElseThrow();
        assertThat(field(lost, "email")).isEqualTo("đã tồn tại");
        assertThat(lost.body().path("details").path("fields")).hasSize(1);
    }

    @Test
    void duplicateEmailDoesNotTellWhichTenant() {
        String mine = unique("nv") + "@mayxanh.vn";
        cashier(mine);
        var same = invite(mine);
        assertThat(field(same, "email")).isEqualTo("đã tồn tại");
        assertThat(invite(newTenant().ownerEmail()).body()).isEqualTo(same.body());
    }

    @Test
    void listShowsInviteStateAndLastSeen() {
        String email = unique("nv") + "@mayxanh.vn";
        var created = invite(email);
        UUID id = UUID.fromString(created.text("id"));
        var invited = listed(id);
        assertThat(invited.path("mustChangePassword").asBoolean()).isTrue();
        assertThat(Instant.parse(invited.path("tempPasswordExpiresAt").asString())).isEqualTo(clock.instant().plus(48, ChronoUnit.HOURS));
        assertThat(invited.path("lastSeenAt").isNull()).isTrue();

        clock.advance(1, ChronoUnit.HOURS);
        var session = signIn(email, created.text("tempPassword"));
        var seen = listed(id);
        assertThat(Instant.parse(seen.path("lastSeenAt").asString())).isEqualTo(clock.instant());
        // Vai trò thật, dù phiên của người này còn rỗng.
        assertThat(seen.path("roles").path(0).asString()).isEqualTo("CASHIER");

        assertThat(changePassword(session.text("accessToken"), created.text("tempPassword"), NEW_PASSWORD).status()).isEqualTo(200);
        var active = listed(id);
        assertThat(active.path("mustChangePassword").asBoolean(true)).isFalse();
        assertThat(active.path("tempPasswordExpiresAt").isNull()).isTrue();
        assertThat(active.path("lastSeenAt").isNull()).isFalse();
    }

    @Test
    void patchRejectsOwnerRoleForeignCinemaAndSelf() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = cashier(email);
        for (String role : List.of("TENANT_OWNER", "PLATFORM_ADMIN")) {
            assertThat(field(patch(id, Map.of("roles", List.of("CASHIER", role))), "roles")).isNotBlank();
        }
        UUID foreign = createCinema(newTenant().ownerToken(), "Cụm lạ");
        for (UUID bad : List.of(foreign, UUID.randomUUID())) {
            assertThat(field(patch(id, Map.of("cinemaIds", List.of(cinema1, bad))), "cinemaIds")).isNotBlank();
        }
        assertThat(patch(id, Map.of("cinemaIds", List.of())).body().path("cinemaIds")).isEmpty();

        UUID owner = UUID.fromString(signIn(tenant.ownerEmail(), PASSWORD).body().path("user").path("id").asString());
        assertThat(patch(owner, Map.of("active", false)).status()).isEqualTo(403);
        assertThat(signIn(tenant.ownerEmail(), PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void issuedStaffToStringHidesTempPassword() {
        var view = new StaffView(UUID.randomUUID(), "nv@x.vn", "Lâm Hà", List.of("CASHIER"), List.of(), true, true, null, null);
        assertThat(new IssuedStaff(view, "mk-tam-bi-mat").toString()).contains("nv@x.vn").doesNotContain("mk-tam-bi-mat");
    }
}
