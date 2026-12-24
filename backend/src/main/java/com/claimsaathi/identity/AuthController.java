package com.claimsaathi.identity;

import com.claimsaathi.shared.ApiException;
import com.claimsaathi.shared.AppProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    record Credentials(String email, String password) {
        @Override
        public String toString() {
            return "Credentials[hidden]";
        }
    }

    record Access(String accessToken, long expiresInSeconds) {
    }

    private final AuthService auth;
    private final AuthCookies cookies;
    private final boolean accountsEnabled;

    AuthController(AuthService auth, AuthCookies cookies, AppProperties properties) {
        this.auth = auth;
        this.cookies = cookies;
        this.accountsEnabled = properties.uploadsEnabled();
    }

    @PostMapping("/register")
    ResponseEntity<Access> register(@RequestBody Credentials body) {
        if (!accountsEnabled) {
            // Never collect emails and passwords that have no use
            throw new ApiException(HttpStatus.FORBIDDEN, "This public demo has no accounts. Open the sample claim instead.");
        }
        return respond(201, auth.register(body.email(), body.password()));
    }

    @PostMapping("/login")
    ResponseEntity<Access> login(@RequestBody Credentials body) {
        return respond(200, auth.login(body.email(), body.password()));
    }

    @PostMapping("/refresh")
    ResponseEntity<Access> refresh(@CookieValue(name = AuthCookies.NAME, required = false) String token) {
        return respond(200, auth.refresh(token));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = AuthCookies.NAME, required = false) String token) {
        auth.logout(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear()).build();
    }

    private ResponseEntity<Access> respond(int status, AuthService.Tokens tokens) {
        return ResponseEntity.status(status).header(HttpHeaders.SET_COOKIE, cookies.issue(tokens))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new Access(tokens.accessToken(), tokens.expiresInSeconds()));
    }
}
