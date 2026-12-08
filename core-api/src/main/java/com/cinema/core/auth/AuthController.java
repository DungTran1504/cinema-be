package com.cinema.core.auth;

import com.cinema.common.web.ClientIp;
import com.cinema.common.web.IpRanges;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/auth")
class AuthController {

    record LoginRequest(String email, String password) {
    }

    record RefreshRequest(String refreshToken) {
    }

    private final AuthService auth;
    private final IpRanges trustedProxies;

    AuthController(AuthService auth, IpRanges trustedProxies) {
        this.auth = auth;
        this.trustedProxies = trustedProxies;
    }

    @PostMapping("/login")
    TokenResponse login(@RequestBody LoginRequest r, HttpServletRequest request) {
        return auth.login(r.email(), r.password(), ClientIp.from(request::getHeader, request.getRemoteAddr(), trustedProxies));
    }

    @PostMapping("/refresh")
    TokenResponse refresh(@RequestBody RefreshRequest r) {
        return auth.refresh(r.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@RequestBody RefreshRequest r) {
        auth.logout(r.refreshToken());
    }
}
