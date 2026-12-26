package com.cinema.core.auth;

import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.web.ClientIp;
import com.cinema.common.web.IpRanges;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Việc của chính người đang đăng nhập, mọi vai trò, kể cả lúc chưa đổi mật khẩu tạm. */
@RestController
@RequestMapping("/api/v1/core/me")
class MeController {

    record ChangePasswordRequest(String currentPassword, String newPassword) {
    }

    private final AuthService auth;
    private final IpRanges trustedProxies;

    MeController(AuthService auth, IpRanges trustedProxies) {
        this.auth = auth;
        this.trustedProxies = trustedProxies;
    }

    @PostMapping("/password")
    ResponseEntity<TokenResponse> changePassword(@RequestBody ChangePasswordRequest r, HttpServletRequest request) {
        String ip = ClientIp.from(request::getHeader, request.getRemoteAddr(), trustedProxies);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(auth.changePassword(CinemaPrincipal.current().userId(), r.currentPassword(), r.newPassword(), ip));
    }
}
