package com.claimsaathi.identity;

import com.claimsaathi.shared.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AuthService {
    public static final String DEMO = "DEMO";
    static final Duration REFRESH_LIFETIME = Duration.ofDays(14);
    private static final Duration ACCESS_LIFETIME = Duration.ofMinutes(15);
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]+");

    public record Tokens(UUID userId, String accessToken, long expiresInSeconds, String refreshToken) {
    }

    private record Account(UUID id, String passwordHash, String role) {
    }

    private record Session(UUID userId, String role, UUID family, boolean used, boolean justUsed) {
    }

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final SecureRandom random = new SecureRandom();
    private final String unknownUserHash;

    AuthService(JdbcClient jdbc, PasswordEncoder passwords, JwtEncoder jwt) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.jwt = jwt;
        this.unknownUserHash = passwords.encode(newToken());
    }

    @Transactional
    public Tokens register(String email, String password) {
        String address = normalise(email);
        if (address.length() > 254 || !EMAIL.matcher(address).matches()) {
            throw ApiException.badRequest("Enter a valid email address");
        }
        // BCrypt ignores everything after 72 bytes, so longer passwords are refused, not cut
        if (password == null || password.length() < 12 || bytes(password).length > 72) {
            throw ApiException.badRequest("Password must be 12 to 72 characters");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO users (id, email, password_hash, role) VALUES (?, ?, ?, 'USER')")
                    .params(id, address, passwords.encode(password)).update();
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("An account with this email already exists");
        }
        return issue(id, "USER", UUID.randomUUID());
    }

    @Transactional
    public Tokens login(String email, String password) {
        Account account = jdbc.sql("SELECT id, password_hash, role FROM users WHERE email = ?")
                .param(normalise(email)).query(Account.class).optional().orElse(null);
        // Always hash, so response time does not reveal which emails have accounts
        String hash = account == null ? unknownUserHash : account.passwordHash();
        boolean valid = password != null && bytes(password).length <= 72 && passwords.matches(password, hash);
        if (account == null || !valid) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect");
        }
        return issue(account.id(), account.role(), UUID.randomUUID());
    }

    /** A throwaway account for the public demo. It cannot upload files and is deleted after a day. */
    @Transactional
    public Tokens createDemoUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO users (id, role, expires_at) VALUES (?, 'DEMO', now() + interval '1 day')").param(id).update();
        return issue(id, DEMO, UUID.randomUUID());
    }

    /**
     * Each refresh token works once. Seeing one again means it was copied, so the whole sign-in ends.
     * Within ten seconds it is more likely two tabs refreshing together, which only fails that request.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Tokens refresh(String token) {
        Session session = token == null ? null : jdbc.sql("""
                SELECT t.user_id, u.role, t.family, t.used_at IS NOT NULL AS used,
                       coalesce(t.used_at > now() - interval '10 seconds', false) AS just_used
                FROM refresh_tokens t JOIN users u ON u.id = t.user_id
                WHERE t.token_hash = ? AND t.expires_at > now() AND (u.expires_at IS NULL OR u.expires_at > now())
                FOR UPDATE OF t""").param(sha256(token)).query(Session.class).optional().orElse(null);
        if (session == null || session.used()) {
            if (session != null && !session.justUsed()) {
                jdbc.sql("DELETE FROM refresh_tokens WHERE family = ?").param(session.family()).update();
            }
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Sign in again");
        }
        jdbc.sql("UPDATE refresh_tokens SET used_at = now() WHERE token_hash = ?").param(sha256(token)).update();
        return issue(session.userId(), session.role(), session.family());
    }

    public void logout(String token) {
        if (token != null) {
            jdbc.sql("DELETE FROM refresh_tokens WHERE family = (SELECT family FROM refresh_tokens WHERE token_hash = ?)")
                    .param(sha256(token)).update();
        }
    }

    private Tokens issue(UUID userId, String role, UUID family) {
        String refresh = newToken();
        jdbc.sql("INSERT INTO refresh_tokens (token_hash, user_id, family, expires_at) VALUES (?, ?, ?, now() + interval '14 days')")
                .params(sha256(refresh), userId, family).update();
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER).subject(userId.toString())
                .issuedAt(now).expiresAt(now.plus(ACCESS_LIFETIME)).claim("role", role).build();
        String access = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new Tokens(userId, access, ACCESS_LIFETIME.toSeconds(), refresh);
    }

    private String newToken() {
        byte[] value = new byte[32];
        random.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    private static String normalise(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes(token));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
