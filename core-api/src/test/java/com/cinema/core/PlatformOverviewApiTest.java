package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.core.sync.PaymockStats;
import com.cinema.core.sync.PlatformStats;
import com.cinema.core.tenant.PlatformOverviewService;
import com.cinema.core.tenant.TenantService;
import com.cinema.core.tenant.TenantView;
import com.cinema.testsupport.CinemaContainers;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class PlatformOverviewApiTest extends CoreTestBase {

    private static final String PLATFORM = "/api/v1/core/platform";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    PlatformOverviewService overview;

    @Autowired
    TenantService tenants;

    private TestResponse getOverview() {
        return http.get(PLATFORM + "/overview", TestHttp.bearer(platform));
    }

    private TestResponse detail(UUID id) {
        return http.get(PLATFORM + "/tenants/" + id, TestHttp.bearer(platform));
    }

    private static JsonNode row(TestResponse r, UUID id) {
        for (JsonNode t : r.body().path("tenants")) {
            if (t.path("id").asString().equals(id.toString())) {
                return t;
            }
        }
        throw new AssertionError("không thấy rạp " + id);
    }

    private static JsonNode withoutTenants(TestResponse r) {
        ObjectNode copy = (ObjectNode) r.body().deepCopy();
        copy.remove("tenants");
        return copy;
    }

    private static String merchantCode(UUID tenantId) {
        return OwnerSql.string("select merchant_code from core.tenant_merchant where tenant_id = ?", tenantId);
    }

    private void bookingSold(UUID tenantId, long tickets, long revenue) {
        bookingSync.stats(new PlatformStats(List.of(new PlatformStats.TenantStats(tenantId, tickets, revenue)), 9,
                new PlatformStats.Payments(3, 40), new PlatformStats.Stuck(1, 2, 0, 4)));
    }

    @Test
    void overviewListsTenantsWithNumbers() {
        var a = newTenant();
        var b = newTenant();
        createCinema(a.ownerToken(), "Cụm 1");
        bookingSold(a.id(), 12, 1_500_000);
        paymockSync.stats(new PaymockStats("http://pay.test/admin/chaos", true, Map.of()));

        var r = getOverview();
        assertThat(r.status()).isEqualTo(200);
        assertThat(withoutTenants(r)).isEqualTo(JSON.readTree("""
                {"previousTickets":9,"payments":{"failed":3,"total":40},"services":{"booking":true,"payments":true},
                 "stuck":{"refunds":1,"pendingOrders":2,"doubleSold":0,"missingTickets":4},
                 "chaos":{"url":"http://pay.test/admin/chaos","on":true},"asOf":"%s"}""".formatted(clock.instant())));
        assertThat(row(r, a.id()).path("slug").asString()).isEqualTo(a.slug());
        assertThat(row(r, a.id()).path("cinemaCount").asLong()).isEqualTo(1);
        assertThat(row(r, a.id()).path("ticketsThisMonth").asLong()).isEqualTo(12);
        assertThat(OwnerSql.count("select count(*) from core.tenant where id = ? and created_at = ?", a.id(),
                Instant.parse(row(r, a.id()).path("createdAt").asString()))).isEqualTo(1);
        // Booking không trả dòng cho rạp chưa bán vé: là 0, không phải "không có số".
        assertThat(row(r, b.id()).path("ticketsThisMonth").isNumber()).isTrue();
        assertThat(row(r, b.id()).path("ticketsThisMonth").asLong(-1)).isZero();
    }

    @Test
    void notMeasuredYetAndChaosSwitchedOffAreNull() {
        var r = getOverview();
        assertThat(r.body().path("services")).isEqualTo(JSON.readTree("{\"booking\":true,\"payments\":true}"));
        assertThat(r.body().path("stuck").isNull()).isTrue();
        assertThat(r.body().path("chaos").isNull()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true", "true,true"})
    void overviewSurvivesBookingAndPaymockDown(boolean bookingDown, boolean paymockDown) {
        var a = newTenant();
        var b = newTenant();
        bookingSold(a.id(), 12, 1_500_000);
        paymockSync.stats(new PaymockStats("http://pay.test/admin/chaos", false,
                Map.of(merchantCode(a.id()), new PaymockStats.Webhooks(5, 6))));
        if (bookingDown) {
            bookingSync.statsDown();
        }
        if (paymockDown) {
            paymockSync.statsDown();
        }

        var r = getOverview();
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("services").path("booking").asBoolean(bookingDown)).isEqualTo(!bookingDown);
        assertThat(r.body().path("services").path("payments").asBoolean(paymockDown)).isEqualTo(!paymockDown);
        for (String field : List.of("previousTickets", "payments", "stuck")) {
            assertThat(r.body().path(field).isNull()).as(field).isEqualTo(bookingDown);
        }
        assertThat(r.body().path("chaos").isNull()).isEqualTo(paymockDown);
        for (var t : List.of(a, b)) {
            assertThat(row(r, t.id()).path("ticketsThisMonth").isNull()).isEqualTo(bookingDown);
        }

        var d = detail(a.id());
        assertThat(d.status()).isEqualTo(200);
        assertThat(d.body().path("tenant").path("ticketsThisMonth").isNull()).isEqualTo(bookingDown);
        assertThat(d.body().path("revenueThisMonth").isNull()).isEqualTo(bookingDown);
        assertThat(d.body().path("webhooks").isNull()).isEqualTo(paymockDown);
        assertThat(d.body().path("owners")).hasSize(1);
    }

    @Test
    void detailCountsOnlyThatTenant() {
        var a = newTenant();
        var b = newTenant();
        UUID first = createCinema(a.ownerToken(), "Cụm B");
        createCinema(a.ownerToken(), "Cụm A");
        var broken = new HashMap<>(Layouts.seat(0, 1, 1, "NORMAL", "A2"));
        broken.put("broken", true);
        createRoom(a.ownerToken(), first, Layouts.layout(2, 2, List.of("A", "B"),
                List.of(Layouts.seat(0, 0, 1, "NORMAL", "A1"), broken, Layouts.seat(1, 0, 2, "COUPLE", "B1"))));
        createRoom(b.ownerToken(), createCinema(b.ownerToken(), "Cụm khác"), Layouts.layout(1, 1, List.of("A"),
                List.of(Layouts.seat(0, 0, 1, "NORMAL", "A1"))));
        for (var t : List.of(a, b)) {
            for (String name : List.of("Đang làm", "Đã nghỉ")) {
                http.post(StaffApiTest.STAFF, Map.of("email", unique("nv") + "@x.vn", "name", name, "roles", List.of("CASHIER"),
                        "cinemaIds", List.of()), TestHttp.bearer(t.ownerToken()));
            }
            OwnerSql.update("update core.user_account set active = false where tenant_id = ? and name = 'Đã nghỉ'", t.id());
        }
        bookingSold(a.id(), 12, 1_500_000);
        paymockSync.stats(new PaymockStats(null, false, Map.of(merchantCode(a.id()), new PaymockStats.Webhooks(5, 6))));

        var d = detail(a.id());
        assertThat(d.status()).isEqualTo(200);
        assertThat(d.body().propertyNames()).containsExactlyInAnyOrder("tenant", "owners", "cinemas", "rooms", "seats", "accounts",
                "revenueThisMonth", "merchantCode", "webhooks");
        assertThat(d.body().path("tenant").path("slug").asString()).isEqualTo(a.slug());
        assertThat(d.body().path("tenant").path("ticketsThisMonth").asLong()).isEqualTo(12);
        assertThat(d.body().path("tenant").path("cinemaCount").asLong()).isEqualTo(2);
        assertThat(d.body().path("owners")).hasSize(1);
        assertThat(d.body().path("owners").path(0).path("email").asString()).isEqualTo(a.ownerEmail());
        assertThat(d.body().path("cinemas")).isEqualTo(JSON.readTree("[\"Cụm B\",\"Cụm A\"]"));
        assertThat(d.body().path("rooms").asLong()).isEqualTo(1);
        assertThat(d.body().path("seats").asLong()).isEqualTo(2);
        assertThat(d.body().path("accounts").asLong()).isEqualTo(2);
        assertThat(d.body().path("revenueThisMonth").asLong()).isEqualTo(1_500_000);
        assertThat(d.body().path("merchantCode").asString()).isEqualTo(merchantCode(a.id()));
        assertThat(d.body().path("webhooks")).isEqualTo(JSON.readTree("{\"sent\":5,\"total\":6}"));

        // Dịch vụ có trả lời mà rạp chưa có gì: số 0, không phải null.
        var other = detail(b.id());
        assertThat(other.body().path("rooms").asLong()).isEqualTo(1);
        assertThat(other.body().path("seats").asLong()).isEqualTo(1);
        assertThat(other.body().path("revenueThisMonth").isNumber()).isTrue();
        assertThat(other.body().path("revenueThisMonth").asLong(-1)).isZero();
        assertThat(other.body().path("webhooks")).isEqualTo(JSON.readTree("{\"sent\":0,\"total\":0}"));
    }

    @Test
    void detailNeverContainsSecret() {
        var t = newTenant();
        String secret = OwnerSql.string("select secret from core.tenant_merchant where tenant_id = ?", t.id());
        String hash = OwnerSql.string("select password_hash from core.user_account where email = ?", t.ownerEmail());
        for (var r : List.of(detail(t.id()), getOverview())) {
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.body().toString()).contains(t.slug()).doesNotContain(secret).doesNotContain(hash);
        }
    }

    @Test
    void detailUnknownIs404() {
        var r = detail(UUID.randomUUID());
        assertThat(r.status()).isEqualTo(404);
        assertThat(r.code()).isEqualTo("NOT_FOUND");
    }

    @Test
    void overviewAndDetailArePlatformOnly() {
        var t = newTenant();
        var other = newTenant();
        for (String path : List.of("/overview", "/tenants/" + t.id(), "/tenants/" + other.id())) {
            assertThat(http.get(PLATFORM + path, TestHttp.bearer(t.ownerToken())).status()).isEqualTo(403);
            assertThat(http.get(PLATFORM + path, Map.of()).status()).isEqualTo(401);
            assertThat(http.get(PLATFORM + path, TestHttp.bearer(platform)).status()).isEqualTo(200);
        }
    }

    @Test
    void tenantContextIsClearedAfterDetail() {
        var a = newTenant();
        var b = newTenant();
        createCinema(a.ownerToken(), "Cụm 1");
        createCinema(b.ownerToken(), "Cụm 1");
        createCinema(b.ownerToken(), "Cụm 2");

        assertThat(overview.detail(a.id()).cinemas()).hasSize(1);
        assertThat(TenantContext.current()).isEmpty();
        assertThat(tenants.list()).filteredOn(v -> v.id().equals(b.id())).extracting(TenantView::cinemaCount).containsExactly(2L);
        assertThat(overview.detail(b.id()).cinemas()).hasSize(2);
        catchThrowableOfType(ApiException.class, () -> overview.detail(UUID.randomUUID()));
        assertThat(TenantContext.current()).isEmpty();
    }

    /** Hỏi lần lượt thì hai dịch vụ cùng treo là vượt hạn chờ của giao diện. */
    @Test
    void bothServicesAreAskedAtTheSameTime() {
        var t = newTenant();
        for (Runnable call : List.<Runnable>of(this::getOverview, () -> detail(t.id()))) {
            var barrier = new CyclicBarrier(2);
            var met = new AtomicLong();
            Runnable meet = () -> {
                try {
                    barrier.await(3, TimeUnit.SECONDS);
                    met.incrementAndGet();
                } catch (InterruptedException | BrokenBarrierException | TimeoutException e) {
                    throw new IllegalStateException(e);
                }
            };
            bookingSync.beforeStats(meet);
            paymockSync.beforeStats(meet);
            call.run();
            assertThat(met).hasValue(2);
        }
    }

    /** Dịch vụ kia treo thì mỗi lần mở trang không được giữ một kết nối DB chờ theo. */
    @Test
    void noTransactionIsOpenWhileWaitingForOtherServices() {
        var t = newTenant();
        for (Runnable call : List.<Runnable>of(this::getOverview, () -> detail(t.id()),
                () -> http.get(PLATFORM + "/tenants", TestHttp.bearer(platform)),
                () -> http.patch(PLATFORM + "/tenants/" + t.id(), Map.of("brandColor", "#112233"), TestHttp.bearer(platform)))) {
            var open = new AtomicLong(-1);
            bookingSync.beforeStats(() -> open.set(openTransactions()));
            call.run();
            assertThat(open).hasValue(0);
        }
    }

    private static long openTransactions() {
        var pg = CinemaContainers.POSTGRES;
        try (var c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
             var rs = c.createStatement().executeQuery(
                     "select count(*) from pg_stat_activity where usename = 'core_app' and state like 'idle in transaction%'")) {
            rs.next();
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
