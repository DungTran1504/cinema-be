package com.cinema.booking.hold;

import com.cinema.booking.seatmap.SeatMapQuery;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.common.web.ClientIp;
import com.cinema.common.web.IpRanges;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/booking/holds")
class HoldController {

    /** {@code holdId}: chỉ quầy dùng, để gửi lại khi mất phản hồi; khách online gửi thì bỏ qua. */
    record CreateHoldRequest(UUID showtimeId, List<UUID> seatIds, UUID holdId) {
    }

    record SeatsRequest(List<UUID> seatIds) {
    }

    private final HoldService holds;
    private final HoldRateLimiter limiter;
    private final SeatMapQuery seatMaps;
    private final IpRanges trustedProxies;

    HoldController(HoldService holds, HoldRateLimiter limiter, SeatMapQuery seatMaps, IpRanges trustedProxies) {
        this.holds = holds;
        this.limiter = limiter;
        this.seatMaps = seatMaps;
        this.trustedProxies = trustedProxies;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    HoldResult create(@RequestBody CreateHoldRequest r, HttpServletRequest req) {
        HoldOwner owner = owner(null, req, null);
        UUID clientHoldId = null;
        if (owner instanceof HoldOwner.Counter) {
            requireCinemaScope(r.showtimeId());
            clientHoldId = r.holdId();
        }
        return holds.create(r.showtimeId(), r.seatIds(), owner, clientHoldId);
    }

    @PostMapping("/{holdId}/seats")
    HoldResult add(@PathVariable UUID holdId, @RequestBody SeatsRequest r, HttpServletRequest req,
                   @RequestHeader(value = "X-Hold-Token", required = false) String token) {
        return holds.addSeats(holdId, r.seatIds(), owner(token, req, holdId));
    }

    @DeleteMapping("/{holdId}/seats/{seatId}")
    HoldResult remove(@PathVariable UUID holdId, @PathVariable UUID seatId, HttpServletRequest req,
                      @RequestHeader(value = "X-Hold-Token", required = false) String token) {
        return holds.removeSeat(holdId, seatId, owner(token, req, holdId));
    }

    @DeleteMapping("/{holdId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void release(@PathVariable UUID holdId, HttpServletRequest req, @RequestHeader(value = "X-Hold-Token", required = false) String token) {
        holds.release(holdId, owner(token, req, holdId));
    }

    @GetMapping("/{holdId}")
    HoldResult get(@PathVariable UUID holdId, HttpServletRequest req, @RequestHeader(value = "X-Hold-Token", required = false) String token) {
        return holds.get(holdId, owner(token, req, null));
    }

    private HoldOwner owner(String token, HttpServletRequest req, UUID holdId) {
        TenantContext.require();
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt) {
            CinemaPrincipal p = CinemaPrincipal.from(jwt.getToken());
            if (!(p.has(Role.CASHIER) || p.has(Role.CINEMA_MANAGER) || p.has(Role.TENANT_OWNER))) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền bán vé");
            }
            return new HoldOwner.Counter(p.userId());
        }
        if (!limiter.allow(ClientIp.from(req::getHeader, req.getRemoteAddr(), trustedProxies), holdId)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Bạn thao tác quá nhanh, vui lòng thử lại sau ít phút");
        }
        return new HoldOwner.Online(token);
    }

    private void requireCinemaScope(UUID showtimeId) {
        CinemaPrincipal p = CinemaPrincipal.current();
        if (!p.canAccessCinema(seatMaps.cinemaOf(showtimeId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền ở cụm rạp này");
        }
    }
}
