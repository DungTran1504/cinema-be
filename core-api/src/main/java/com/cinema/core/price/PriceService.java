package com.cinema.core.price;

import com.cinema.common.domain.SeatType;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.cinema.CinemaService;
import com.cinema.core.security.Access;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PriceService {

    private final JdbcClient jdbc;
    private final CinemaService cinemas;

    public PriceService(JdbcClient jdbc, CinemaService cinemas) {
        this.jdbc = jdbc;
        this.cinemas = cinemas;
    }

    @Transactional(readOnly = true)
    public Map<String, Long> get(UUID cinemaId) {
        CinemaPrincipal p = Access.requireAny(Access.STAFF);
        cinemas.requireCinemaVisible(cinemaId);
        Access.requireCinema(p, cinemaId);
        return prices(cinemaId);
    }

    /** Giá theo loại ghế (loại chưa đặt = 0). Gọi trong giao dịch có tenant. */
    public Map<String, Long> prices(UUID cinemaId) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (SeatType t : SeatType.values()) {
            result.put(t.name(), 0L);
        }
        jdbc.sql("select seat_type, amount from price where cinema_id = ?").param(cinemaId)
                .query(rs -> {
                    result.put(rs.getString("seat_type"), rs.getLong("amount"));
                });
        return result;
    }

    @Transactional
    public Map<String, Long> put(UUID cinemaId, Map<String, Long> prices) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        cinemas.requireCinemaVisible(cinemaId);
        Access.requireCinema(p, cinemaId);
        prices.forEach((type, amount) -> {
            SeatType t;
            try {
                t = SeatType.valueOf(type);
            } catch (IllegalArgumentException e) {
                throw invalid(type);
            }
            if (amount == null || amount < 0) {
                throw invalid(type);
            }
            jdbc.sql("""
                    insert into price (tenant_id, cinema_id, seat_type, amount) values (?, ?, ?, ?)
                    on conflict (cinema_id, seat_type) do update set amount = excluded.amount""")
                    .params(TenantContext.require(), cinemaId, t.name(), amount).update();
        });
        return prices(cinemaId);
    }

    private static ApiException invalid(String type) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Giá không hợp lệ", Map.of("fields", Map.of(type, "không hợp lệ")));
    }
}
