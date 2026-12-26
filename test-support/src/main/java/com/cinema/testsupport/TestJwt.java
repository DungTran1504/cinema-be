package com.cinema.testsupport;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Ký JWT bằng khóa dev (config/dev-jwt/private.pem), giống core-api phát. */
public final class TestJwt {

    private TestJwt() {
    }

    public static String issue(UUID userId, UUID tenantId, Collection<String> roles, Collection<UUID> cinemaIds) {
        return issue(userId, tenantId, roles, cinemaIds, null);
    }

    /** {@code name} null thì token không có claim này, như bản core-api cũ phát. */
    public static String issue(UUID userId, UUID tenantId, Collection<String> roles, Collection<UUID> cinemaIds, String name) {
        try {
            var claims = new JWTClaimsSet.Builder()
                    .issuer("cinema-core")
                    .subject(userId.toString())
                    .claim("tid", tenantId == null ? null : tenantId.toString())
                    .claim("roles", List.copyOf(roles))
                    .claim("cinemas", cinemaIds.stream().map(UUID::toString).toList())
                    .claim("name", name)
                    .issueTime(new Date())
                    .expirationTime(Date.from(Instant.now().plusSeconds(900)))
                    .build();
            var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner(privateKey()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String platformAdmin() {
        return issue(UUID.randomUUID(), null, List.of("PLATFORM_ADMIN"), List.of());
    }

    private static RSAPrivateKey privateKey() throws Exception {
        Path p = Path.of("..", "config", "dev-jwt", "private.pem");
        String pem = Files.readString(p.toFile().exists() ? p : Path.of("config", "dev-jwt", "private.pem"))
                .replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
    }
}
