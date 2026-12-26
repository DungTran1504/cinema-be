package com.cinema.core.auth;

import com.cinema.common.security.JwtClaimNames;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.io.IOException;
import java.io.InputStream;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

@Component
public class JwtIssuer {

    public static final Duration ACCESS_TTL = Duration.ofMinutes(15);
    public static final String ISSUER = "cinema-core";

    private final JwtEncoder encoder;
    private final Clock clock;

    JwtIssuer(@Value("${cinema.jwt.private-key-location}") Resource privateKey,
              @Value("${cinema.jwt.public-key-location}") Resource publicKey, Clock clock) throws IOException {
        RSAPrivateKey priv;
        try (InputStream in = privateKey.getInputStream()) {
            priv = RsaKeyConverters.pkcs8().convert(in);
        }
        RSAPublicKey pub;
        try (InputStream in = publicKey.getInputStream()) {
            pub = RsaKeyConverters.x509().convert(in);
        }
        this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(new RSAKey.Builder(pub).privateKey(priv).build())));
        this.clock = clock;
    }

    public String issue(UserView user) {
        Instant now = clock.instant();
        var claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(user.id().toString())
                .issuedAt(now)
                .expiresAt(now.plus(ACCESS_TTL))
                .claim(JwtClaimNames.NAME, user.name())
                .claim(JwtClaimNames.ROLES, user.roles())
                .claim(JwtClaimNames.CINEMAS, user.cinemaIds().stream().map(UUID::toString).toList());
        if (user.tenantId() != null) {
            claims.claim(JwtClaimNames.TID, user.tenantId().toString());
        }
        var header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
