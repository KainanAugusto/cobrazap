package br.com.cobrazap.tenancy;

import io.smallrye.jwt.build.Jwt;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

/** Emissão do access token JWT (15 min) e do refresh token rotativo (30 d) — doc 06. */
@ApplicationScoped
public class TokenService {

    @ConfigProperty(name = "cobrazap.auth.access-token-minutes")
    int accessTokenMinutes;

    @ConfigProperty(name = "cobrazap.auth.refresh-token-days")
    int refreshTokenDays;

    private final SecureRandom random = new SecureRandom();

    public record TokenPair(String accessToken, String refreshToken, long expiresInSeconds) {
    }

    @Transactional
    public TokenPair issue(AppUser user) {
        String access = Jwt.issuer("cobrazap")
                .subject(user.id.toString())
                .upn(user.email)
                .groups(Set.of(user.role))
                .claim("tenant_id", user.tenantId.toString())
                .claim("name", user.name)
                .expiresIn(Duration.ofMinutes(accessTokenMinutes))
                .sign();

        String refreshRaw = newOpaqueToken();
        RefreshToken rt = new RefreshToken();
        rt.id = UUID.randomUUID();
        rt.userId = user.id;
        rt.tokenHash = sha256(refreshRaw);
        rt.expiresAt = Instant.now().plus(Duration.ofDays(refreshTokenDays));
        rt.persist();

        return new TokenPair(access, refreshRaw, accessTokenMinutes * 60L);
    }

    /** Rotação: valida, revoga o antigo e emite par novo (reuso de token revogado = 401). */
    @Transactional
    public TokenPair rotate(String refreshRaw) {
        RefreshToken current = RefreshToken.findByHash(sha256(refreshRaw));
        if (current == null || !current.isUsable()) {
            throw br.com.cobrazap.shared.ProblemException.unauthorized("Refresh token inválido ou expirado.");
        }
        AppUser user = AppUser.findById(current.userId);
        if (user == null || !user.isActive) {
            throw br.com.cobrazap.shared.ProblemException.unauthorized("Usuário inativo.");
        }
        current.revokedAt = Instant.now();
        return issue(user);
    }

    private String newOpaqueToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
