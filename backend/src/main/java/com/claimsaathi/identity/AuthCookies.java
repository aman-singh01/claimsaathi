package com.claimsaathi.identity;

import com.claimsaathi.shared.AppProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Keeps the refresh token out of reach of page scripts. */
@Component
public class AuthCookies {
    static final String NAME = "refresh_token";
    private final boolean secure;

    AuthCookies(AppProperties properties) {
        this.secure = properties.secureCookies();
    }

    public String issue(AuthService.Tokens tokens) {
        return cookie(tokens.refreshToken(), AuthService.REFRESH_LIFETIME);
    }

    String clear() {
        return cookie("", Duration.ZERO);
    }

    private String cookie(String value, Duration age) {
        return ResponseCookie.from(NAME, value).httpOnly(true).secure(secure).sameSite("Strict")
                .path("/api/auth").maxAge(age).build().toString();
    }
}
