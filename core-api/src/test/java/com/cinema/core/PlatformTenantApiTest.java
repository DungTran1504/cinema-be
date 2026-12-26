package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.tenant.TenantStatus;
import com.cinema.core.staff.OwnerService;
import com.cinema.core.staff.StaffView;
import com.cinema.core.support.CoreTestBase;
import com.cinema.core.sync.TenantSyncPayload;
import com.cinema.core.tenant.MerchantView;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestJwt;
import com.cinema.testsupport.TestResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class PlatformTenantApiTest extends CoreTestBase {

    private static final String TENANTS = "/api/v1/core/platform/tenants";
    private static final String LOCK_ROW = "select id from core.tenant where id = ? for update";

    @Autowired
    OwnerService ownerService;

    private List<String> listSlugs() {
        var r = http.get("/api/v1/core/platform/tenants", TestHttp.bearer(platform));
        List<String> slugs = new ArrayList<>();
        r.body().forEach(n -> slugs.add(n.path("slug").asString()));
        return slugs;
    }

    @Test
    void createTenantSyncsToBookingAndPaymockAndCreatesOwner() {
        String slug = unique("may-xanh");
        var r = createTenant("Rạp Mây Xanh", slug, slug + "@mayxanh.vn");
        assertThat(r.status()).isEqualTo(201);
        assertThat(bookingSync.tenants()).extracting(TenantSyncPayload::slug).contains(slug);
        TenantSyncPayload p = bookingSync.last();
        assertThat(p.holdMinutes()).isEqualTo(10);
        assertThat(p.maxSeatsPerHold()).isEqualTo(8);
        assertThat(p.merchantCode()).matches("M[A-Z0-9]{8}");
        assertThat(paymockSync.secrets()).containsEntry(p.merchantCode(), p.merchantSecret());
        assertThat(login(slug + "@mayxanh.vn", PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void reservedSlugRejected() {
        assertThat(createTenant("X", "admin", unique("x") + "@x.vn").code()).isEqualTo("SLUG_RESERVED");
    }

    @Test
    void invalidSlugRejected() {
        assertThat(createTenant("X", "Rap_A", unique("x") + "@x.vn").code()).isEqualTo("SLUG_INVALID");
    }

    @Test
    void duplicateSlugIs409() {
        String slug = unique("dup");
        createTenant("A", slug, unique("a") + "@a.vn");
        var r = createTenant("B", slug, unique("b") + "@b.vn");
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("SLUG_TAKEN");
    }

    @Test
    void ownerPasswordRules() {
        String bytes72 = "ạ".repeat(24);
        for (String bad : List.of("1234567", bytes72 + "a")) {
            String slug = unique("mk");
            var r = createTenant(slug, bad);
            assertThat(r.status()).isEqualTo(400);
            assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
            assertThat(r.body().path("details").path("fields").path("ownerPassword").asString("")).isNotBlank();
            assertThat(listSlugs()).doesNotContain(slug);
        }
        String slug = unique("mk");
        assertThat(createTenant(slug, bytes72).status()).isEqualTo(201);
        assertThat(login(slug + "@x.vn", bytes72).status()).isEqualTo(200);
    }

    private TestResponse createTenant(String slug, String ownerPassword) {
        return http.post("/api/v1/core/platform/tenants", Map.of("name", "Rạp " + slug, "slug", slug, "ownerEmail", slug + "@x.vn",
                "ownerName", "Chủ rạp", "ownerPassword", ownerPassword), TestHttp.bearer(platform));
    }

    @Test
    void bookingSyncFailureRollsBackTenant() {
        String slug = unique("hai-dang");
        bookingSync.failNext();
        var r = createTenant("Rạp Hải Đăng", slug, slug + "@x.vn");
        assertThat(r.status()).isEqualTo(502);
        assertThat(r.code()).isEqualTo("SYNC_FAILED");
        assertThat(listSlugs()).doesNotContain(slug);
        assertThat(login(slug + "@x.vn", PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void lockTenantSyncsLockedStatus() {
        var t = newTenant();
        var r = http.patch("/api/v1/core/platform/tenants/" + t.id(), Map.of("status", "LOCKED"), TestHttp.bearer(platform));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("status")).isEqualTo("LOCKED");
        assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.LOCKED);
    }

    @Test
    void regenerateMerchantSecretSyncsNewSecret() {
        var t = newTenant();
        String oldSecret = bookingSync.last().merchantSecret();
        var r = http.put("/api/v1/core/platform/tenants/" + t.id() + "/merchant", Map.of("regenerateSecret", true), TestHttp.bearer(platform));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("secret")).isNotEqualTo(oldSecret);
        assertThat(bookingSync.last().merchantSecret()).isEqualTo(r.text("secret"));
        assertThat(paymockSync.secrets()).containsEntry(r.text("merchantCode"), r.text("secret"));
    }

    @Test
    void nonPlatformAdminForbidden() {
        var t = newTenant();
        assertThat(http.get("/api/v1/core/platform/tenants", TestHttp.bearer(t.ownerToken())).status()).isEqualTo(403);
    }

    @Test
    void listIncludesCreatedTenant() {
        var t = newTenant();
        assertThat(listSlugs()).contains(t.slug());
    }

    private Map<String, Object> newTenantBody(String slug) {
        var body = new HashMap<String, Object>();
        body.put("name", "Rạp " + slug);
        body.put("slug", slug);
        body.put("ownerEmail", slug + "@x.vn");
        body.put("ownerName", "Minh");
        body.put("brandColor", null);
        return body;
    }

    private TestResponse create(Map<String, Object> body) {
        return http.post(TENANTS, body, TestHttp.bearer(platform));
    }

    private TestResponse create(String slug, String key, Object value) {
        var body = newTenantBody(slug);
        body.put(key, value);
        return create(body);
    }

    /** IP riêng: lần đăng nhập sai ở đây không cộng vào hạn mức của các lớp test khác. */
    private TestResponse signIn(String email, String password) {
        return http.post("/api/v1/core/auth/login", Map.of("email", email, "password", password), Map.of("X-Forwarded-For", "192.0.2.20"));
    }

    private static String field(TestResponse r, String name) {
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
        return r.body().path("details").path("fields").path(name).asString("");
    }

    private static UUID ownerId(TenantFixture t) {
        return UUID.fromString(OwnerSql.string("select id from core.user_account where email = ?", t.ownerEmail()));
    }

    private TestResponse reissue(UUID tenantId, UUID userId) {
        return http.post(TENANTS + "/" + tenantId + "/owners/" + userId + "/temp-password", Map.of(), TestHttp.bearer(platform));
    }

    private TestResponse uploadLogo(UUID tenantId, String contentType, byte[] bytes) {
        return http.postMultipart(TENANTS + "/" + tenantId + "/logo", "logo", contentType, bytes, TestHttp.bearer(platform));
    }

    private TestResponse merchant(UUID tenantId, boolean regenerate) {
        return http.put(TENANTS + "/" + tenantId + "/merchant", Map.of("regenerateSecret", regenerate), TestHttp.bearer(platform));
    }

    private TestResponse saveSettings(TenantFixture t) {
        return http.put("/api/v1/core/admin/settings", Map.of("holdMinutes", 12, "maxSeatsPerHold", 6), TestHttp.bearer(t.ownerToken()));
    }

    private static String storedSecret(UUID tenantId) {
        return OwnerSql.string("select secret from core.tenant_merchant where tenant_id = ?", tenantId);
    }

    /** core-api, booking-service và payment-mock cùng giữ khóa này. */
    private void assertSecretEverywhere(UUID tenantId, String secret) {
        assertThat(storedSecret(tenantId)).isEqualTo(secret);
        assertThat(bookingSync.last().id()).isEqualTo(tenantId);
        assertThat(bookingSync.last().merchantSecret()).isEqualTo(secret);
        assertThat(paymockSync.secrets()).containsEntry(bookingSync.last().merchantCode(), secret);
    }

    @Test
    void createWithoutPasswordGivesOwnerTempPassword() {
        String slug = unique("tam");
        var r = create(newTenantBody(slug));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.headers().getCacheControl()).isEqualTo("no-store");
        assertThat(r.text("slug")).isEqualTo(slug);
        assertThat(OwnerSql.string("select slug from core.tenant where id = ?", UUID.fromString(r.text("id")))).isEqualTo(slug);
        var owner = r.body().path("owner");
        assertThat(owner.path("email").asString()).isEqualTo(slug + "@x.vn");
        assertThat(owner.path("name").asString()).isEqualTo("Minh");
        assertThat(owner.path("roles").path(0).asString()).isEqualTo("TENANT_OWNER");
        assertThat(owner.path("active").asBoolean()).isTrue();
        assertThat(owner.path("mustChangePassword").asBoolean()).isTrue();
        assertThat(Instant.parse(owner.path("tempPasswordExpiresAt").asString())).isEqualTo(clock.instant().plus(48, ChronoUnit.HOURS));
        String temp = owner.path("tempPassword").asString();
        assertThat(temp).matches(StaffApiTest.TEMP_PASSWORD);

        var session = signIn(slug + "@x.vn", temp);
        assertThat(session.status()).isEqualTo(200);
        assertThat(session.body().path("user").path("id").asString()).isEqualTo(owner.path("id").asString());
        assertThat(session.body().path("user").path("mustChangePassword").asBoolean()).isTrue();
        assertThat(session.body().path("user").path("roles")).isEmpty();
        assertThat(http.get(TENANTS, TestHttp.bearer(platform)).body().toString()).contains(slug).doesNotContain(temp);
    }

    @Test
    void createWithPasswordStillWorks() {
        String slug = unique("dat");
        var r = create(slug, "ownerPassword", PASSWORD);
        assertThat(r.status()).isEqualTo(201);
        var owner = r.body().path("owner");
        assertThat(owner.path("email").asString()).isEqualTo(slug + "@x.vn");
        assertThat(owner.path("tempPassword").isNull()).isTrue();
        assertThat(owner.path("mustChangePassword").asBoolean(true)).isFalse();
        assertThat(signIn(slug + "@x.vn", PASSWORD).body().path("user").path("roles").path(0).asString()).isEqualTo("TENANT_OWNER");
        assertThat(field(create(unique("dat"), "ownerPassword", ""), "ownerPassword")).isNotBlank();
    }

    @Test
    void namesAreTrimmedAndLimitedTo80() {
        for (String key : List.of("name", "ownerName")) {
            assertThat(field(create(unique("ten"), key, "a".repeat(81)), key)).isEqualTo("tối đa 80 ký tự");
            assertThat(field(create(unique("ten"), key, "   "), key)).isEqualTo("bắt buộc");
        }
        var body = newTenantBody(unique("ten"));
        body.put("name", "  " + "ạ".repeat(80) + " ");
        body.put("ownerName", " Minh  ");
        var r = create(body);
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.text("name")).isEqualTo("ạ".repeat(80));
        assertThat(r.body().path("owner").path("name").asString()).isEqualTo("Minh");
    }

    @Test
    void duplicateOwnerEmailRaceIsValidationError() throws Exception {
        String email = unique("chu") + "@x.vn";
        String slugA = unique("a");
        String slugB = unique("b");
        List<TestResponse> both;
        var pool = Executors.newFixedThreadPool(2);
        // Giữ chỗ email bằng dòng chưa commit: cả hai lời gọi đều kẹt ở lệnh ghi tài khoản rồi mới chạy tiếp.
        try (var holder = ownerTx(); var insert = holder.prepareStatement(
                "insert into core.user_account (id, email, name, password_hash, roles) values (?, ?, 'x', 'x', '{}')")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setString(2, email);
            insert.execute();
            var a = pool.submit(() -> createTenant("Rạp A", slugA, email));
            var b = pool.submit(() -> createTenant("Rạp B", slugB, email));
            awaitLockWaiters(2);
            holder.rollback();
            both = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertThat(both).extracting(TestResponse::status).containsExactlyInAnyOrder(201, 400);
        String lostSlug = both.get(0).status() == 400 ? slugA : slugB;
        assertThat(field(both.get(0).status() == 400 ? both.get(0) : both.get(1), "ownerEmail")).isEqualTo("đã tồn tại");
        assertThat(listSlugs()).doesNotContain(lostSlug);
        assertThat(bookingSync.tenants()).extracting(TenantSyncPayload::slug).doesNotContain(lostSlug);
    }

    @Test
    void wsAndMailAreReserved() {
        for (String slug : List.of("ws", "mail")) {
            assertThat(createTenant("X", slug, unique("x") + "@x.vn").code()).isEqualTo("SLUG_RESERVED");
        }
    }

    /** booking-service còn dòng của lần tạo hỏng; phía đó nhả tên miền con (InternalSyncApiTest). */
    @Test
    void createAgainAfterLostBookingReply() {
        String slug = unique("lai");
        String email = slug + "@x.vn";
        bookingSync.loseNextReply();
        assertThat(createTenant("Rạp", slug, email).code()).isEqualTo("SYNC_FAILED");
        var r = createTenant("Rạp", slug, email);
        assertThat(r.status()).isEqualTo(201);
        assertThat(bookingSync.tenants()).extracting(TenantSyncPayload::slug).containsExactly(slug, slug);
        assertThat(bookingSync.tenants()).extracting(TenantSyncPayload::id).doesNotHaveDuplicates();
        assertThat(bookingSync.tenants()).extracting(TenantSyncPayload::merchantCode).doesNotHaveDuplicates();
        assertThat(bookingSync.last().id()).isEqualTo(UUID.fromString(r.text("id")));
        assertThat(paymockSync.secrets()).containsEntry(bookingSync.last().merchantCode(), bookingSync.last().merchantSecret());
        assertThat(signIn(email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void reissueOwnerPasswordKillsOldSessions() {
        var t = newTenant();
        var old = signIn(t.ownerEmail(), PASSWORD);
        for (int i = 0; i < 5; i++) {
            assertThat(signIn(t.ownerEmail(), "sai-mat-khau").status()).isEqualTo(401);
        }
        assertThat(signIn(t.ownerEmail(), PASSWORD).status()).isEqualTo(429);

        var r = reissue(t.id(), ownerId(t));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.headers().getCacheControl()).isEqualTo("no-store");
        assertThat(r.text("email")).isEqualTo(t.ownerEmail());
        assertThat(r.body().path("mustChangePassword").asBoolean()).isTrue();
        assertThat(http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", old.text("refreshToken")), Map.of()).code())
                .isEqualTo("REFRESH_INVALID");
        // Các lần gõ sai trước đó cũng được xóa: đăng nhập được ngay, không còn 429.
        var session = signIn(t.ownerEmail(), r.text("tempPassword"));
        assertThat(session.status()).isEqualTo(200);
        assertThat(session.body().path("user").path("mustChangePassword").asBoolean()).isTrue();
        assertThat(signIn(t.ownerEmail(), PASSWORD).code()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void cannotReissueForStaffOrOtherTenantOwner() {
        var t = newTenant();
        var other = newTenant();
        String staffEmail = unique("nv") + "@x.vn";
        var staff = http.post(StaffApiTest.STAFF, Map.of("email", staffEmail, "name", "Lâm Hà", "password", PASSWORD,
                "roles", List.of("CASHIER"), "cinemaIds", List.of()), TestHttp.bearer(t.ownerToken()));
        for (UUID user : List.of(UUID.fromString(staff.text("id")), ownerId(other), UUID.randomUUID())) {
            var r = reissue(t.id(), user);
            assertThat(r.status()).isEqualTo(404);
            assertThat(r.code()).isEqualTo("NOT_FOUND");
        }
        assertThat(reissue(UUID.randomUUID(), ownerId(t)).status()).isEqualTo(404);
        assertThat(signIn(staffEmail, PASSWORD).status()).isEqualTo(200);
        assertThat(signIn(other.ownerEmail(), PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void cannotReissueForLockedOwner() {
        var t = newTenant();
        OwnerSql.update("update core.user_account set active = false where id = ?", ownerId(t));
        var r = reissue(t.id(), ownerId(t));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("STAFF_LOCKED");
    }

    @Test
    void ownersListsOnlyOwnersOfThatTenant() {
        var t = newTenant();
        newTenant();
        http.post(StaffApiTest.STAFF, Map.of("email", unique("nv") + "@x.vn", "name", "Lâm Hà", "roles", List.of("CASHIER"),
                "cinemaIds", List.of()), TestHttp.bearer(t.ownerToken()));
        assertThat(ownerService.owners(t.id())).extracting(StaffView::email).containsExactly(t.ownerEmail());
    }

    @Test
    void platformUploadsLogoForTenant() {
        var t = newTenant();
        var r = uploadLogo(t.id(), "image/png", new byte[300_000]);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("slug")).isEqualTo(t.slug());
        String url = r.text("logoUrl");
        assertThat(url).startsWith("/api/v1/core/public/media/");
        var image = http.get(url, Map.of());
        assertThat(image.status()).isEqualTo(200);
        assertThat(image.headers().getContentType().toString()).isEqualTo("image/png");
        assertThat(http.getBytes(url)).hasSize(300_000);
        assertThat(http.get("/api/v1/core/public/tenant", Map.of("X-Tenant", t.slug())).text("logoUrl")).isEqualTo(url);

        byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8);
        assertThat(field(uploadLogo(t.id(), "image/svg+xml", svg), "file")).isNotBlank();
        assertThat(field(uploadLogo(t.id(), "image/png", new byte[2 * 1024 * 1024 + 1]), "file")).isNotBlank();
        assertThat(OwnerSql.string("select logo_url from core.tenant where id = ?", t.id())).isEqualTo(url);

        UUID unknown = UUID.randomUUID();
        assertThat(uploadLogo(unknown, "image/png", new byte[100]).code()).isEqualTo("NOT_FOUND");
        assertThat(OwnerSql.count("select count(*) from core.media where tenant_id = ?", unknown)).isZero();
    }

    @Test
    void resyncDoesNotReturnSecret() {
        var t = newTenant();
        String secret = storedSecret(t.id());
        bookingSync.reset();
        paymockSync.reset();
        var r = merchant(t.id(), false);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("secret").isNull()).isTrue();
        assertThat(r.body().toString()).doesNotContain(secret);
        assertThat(r.headers().getCacheControl()).isEqualTo("no-store");
        assertThat(r.text("merchantCode")).isEqualTo(bookingSync.last().merchantCode());
        assertSecretEverywhere(t.id(), secret);

        var regenerated = merchant(t.id(), true);
        assertThat(regenerated.headers().getCacheControl()).isEqualTo("no-store");
        assertThat(regenerated.text("secret")).isNotBlank().isNotEqualTo(secret);
        assertSecretEverywhere(t.id(), regenerated.text("secret"));
    }

    enum Broken { BOOKING_DOWN, BOOKING_REPLY_LOST, PAYMOCK_DOWN, PAYMOCK_REPLY_LOST }

    private void breakNext(Broken b) {
        switch (b) {
            case BOOKING_DOWN -> bookingSync.failNext();
            case BOOKING_REPLY_LOST -> bookingSync.loseNextReply();
            case PAYMOCK_DOWN -> paymockSync.failAt(1);
            case PAYMOCK_REPLY_LOST -> paymockSync.loseNextReply();
        }
    }

    @ParameterizedTest
    @EnumSource(Broken.class)
    void failedRegenerateRestoresOldSecretOnBothSides(Broken broken) {
        var t = newTenant();
        String old = storedSecret(t.id());
        breakNext(broken);
        var r = merchant(t.id(), true);
        assertThat(r.status()).isEqualTo(502);
        assertThat(r.code()).isEqualTo("SYNC_FAILED");
        assertSecretEverywhere(t.id(), old);
    }

    /** payment-mock chết giữa chừng nên không nhận lại được khóa cũ: booking-service vẫn phải nhận, và Đồng bộ lại thì hết lệch. */
    @Test
    void failedRestoreIsIgnored() {
        var t = newTenant();
        String old = storedSecret(t.id());
        bookingSync.loseNextReply();
        paymockSync.failAt(2);
        var r = merchant(t.id(), true);
        assertThat(r.status()).isEqualTo(502);
        assertThat(r.code()).isEqualTo("SYNC_FAILED");
        assertThat(storedSecret(t.id())).isEqualTo(old);
        assertThat(bookingSync.last().merchantSecret()).isEqualTo(old);

        assertThat(merchant(t.id(), false).status()).isEqualTo(200);
        assertSecretEverywhere(t.id(), old);
    }

    @Test
    void regenerateDoesNotInterleaveWithSettings() throws Exception {
        var t = newTenant();
        var settingsFirst = inOrder(LOCK_ROW, t.id(), () -> saveSettings(t), () -> merchant(t.id(), true));
        assertThat(settingsFirst).extracting(TestResponse::status).containsExactly(200, 200);
        assertSecretEverywhere(t.id(), settingsFirst.get(1).text("secret"));

        var regenerateFirst = inOrder(LOCK_ROW, t.id(), () -> merchant(t.id(), true), () -> saveSettings(t));
        assertThat(regenerateFirst).extracting(TestResponse::status).containsExactly(200, 200);
        assertSecretEverywhere(t.id(), regenerateFirst.get(0).text("secret"));
        assertThat(bookingSync.last().holdMinutes()).isEqualTo(12);
    }

    @Test
    void merchantOfUnknownTenantIs404() {
        assertThat(merchant(UUID.randomUUID(), true).code()).isEqualTo("NOT_FOUND");
        assertThat(http.patch(TENANTS + "/" + UUID.randomUUID(), Map.of(), TestHttp.bearer(platform)).code()).isEqualTo("NOT_FOUND");
    }

    @Test
    void tenantOwnerCannotCallPlatform() {
        var t = newTenant();
        var other = newTenant();
        var owner = TestHttp.bearer(t.ownerToken());
        for (var target : List.of(t, other)) {
            String base = TENANTS + "/" + target.id();
            assertThat(http.post(base + "/owners/" + ownerId(target) + "/temp-password", Map.of(), owner).status()).isEqualTo(403);
            assertThat(http.postMultipart(base + "/logo", "logo.png", "image/png", new byte[100], owner).status()).isEqualTo(403);
            assertThat(http.put(base + "/merchant", Map.of("regenerateSecret", true), owner).status()).isEqualTo(403);
        }
        assertThat(http.post(TENANTS, newTenantBody(unique("x")), owner).status()).isEqualTo(403);
        assertThat(signIn(other.ownerEmail(), PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void lockingIsLoggedWithWhoDidIt(CapturedOutput output) {
        var t = newTenant();
        UUID admin = UUID.randomUUID();
        var auth = TestHttp.bearer(TestJwt.issue(admin, null, List.of("PLATFORM_ADMIN"), List.of()));
        for (String status : List.of("LOCKED", "ACTIVE")) {
            assertThat(http.patch(TENANTS + "/" + t.id(), Map.of("status", status), auth).status()).isEqualTo(200);
            assertThat(output.getOut().lines().filter(l -> l.contains(admin.toString()) && l.contains(t.id().toString()) && l.contains(status)))
                    .hasSize(1);
        }
        http.patch(TENANTS + "/" + t.id(), Map.of("brandColor", "#112233"), auth);
        assertThat(output.getOut().lines().filter(l -> l.contains(admin.toString()))).hasSize(2);
    }

    @Test
    void merchantViewToStringHidesSecret() {
        assertThat(new MerchantView("M12345678", "khoa-bi-mat").toString()).contains("M12345678").doesNotContain("khoa-bi-mat");
    }
}
