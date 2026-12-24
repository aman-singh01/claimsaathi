package com.claimsaathi.identity;

import com.claimsaathi.IntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthTest extends IntegrationTest {
    private ResultActions send(String action, String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/" + action).contentType(MediaType.APPLICATION_JSON).content(credentials(email, password)));
    }

    private Cookie refreshCookie(ResultActions result) {
        return result.andReturn().getResponse().getCookie("refresh_token");
    }

    private ResultActions refresh(Cookie cookie) throws Exception {
        return mvc.perform(post("/api/auth/refresh").cookie(cookie));
    }

    @Test
    void registersOnceAndSignsInIgnoringEmailCase() throws Exception {
        String email = UUID.randomUUID() + "@Example.com";
        send("register", email, PASSWORD).andExpect(status().isCreated())
                .andExpect(cookie().httpOnly("refresh_token", true)).andExpect(cookie().secure("refresh_token", true))
                .andExpect(cookie().sameSite("refresh_token", "Strict"));
        send("register", email.toLowerCase(), PASSWORD).andExpect(status().isConflict());
        String token = body(send("login", email.toUpperCase(), PASSWORD).andExpect(status().isOk())).get("accessToken").asString();
        as(token, get("/api/cases")).andExpect(status().isOk());
        send("login", email, "wrong password here").andExpect(status().isUnauthorized());
        send("login", "nobody@example.com", PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsWeakDetails() throws Exception {
        send("register", "not-an-email", PASSWORD).andExpect(status().isBadRequest());
        send("register", "a@example.com", "short").andExpect(status().isBadRequest());
        send("register", "a@example.com", "x".repeat(73)).andExpect(status().isBadRequest());
        send("login", "a@example.com", "x".repeat(500)).andExpect(status().isUnauthorized());
    }

    @Test
    void protectedRoutesNeedAValidToken() throws Exception {
        mvc.perform(get("/api/cases")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/audit")).andExpect(status().isUnauthorized());
        String token = signUp();
        as(token.substring(0, token.lastIndexOf('.') + 1) + "A".repeat(43), get("/api/cases")).andExpect(status().isUnauthorized());
    }

    @Test
    void reusingAnOldRefreshTokenEndsTheWholeSignIn() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        Cookie first = refreshCookie(send("register", email, PASSWORD));
        Cookie second = refreshCookie(refresh(first).andExpect(status().isOk()));
        assertThat(second.getValue()).isNotEqualTo(first.getValue());

        refresh(first).andExpect(status().isUnauthorized());
        Cookie third = refreshCookie(refresh(second).andExpect(status().isOk()));

        jdbc.sql("UPDATE refresh_tokens SET used_at = used_at - interval '1 minute' WHERE used_at IS NOT NULL").update();
        refresh(first).andExpect(status().isUnauthorized());
        refresh(third).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutEndsTheSignIn() throws Exception {
        Cookie cookie = refreshCookie(send("register", UUID.randomUUID() + "@example.com", PASSWORD));
        mvc.perform(post("/api/auth/logout").cookie(cookie)).andExpect(status().isNoContent());
        refresh(cookie).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh")).andExpect(status().isUnauthorized());
    }
}
