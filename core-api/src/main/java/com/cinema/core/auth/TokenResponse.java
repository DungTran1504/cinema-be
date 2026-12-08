package com.cinema.core.auth;

public record TokenResponse(String accessToken, String refreshToken, long expiresIn, UserView user) {
}
