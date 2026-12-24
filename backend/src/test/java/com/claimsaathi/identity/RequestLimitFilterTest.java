package com.claimsaathi.identity;

import com.claimsaathi.shared.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class RequestLimitFilterTest {
    private final RequestLimitFilter filter = new RequestLimitFilter(new AppProperties(Path.of("."), true, "", true, false, false, "", 2, 5, "", ""));

    private int send(String path, String address, byte[] content) throws Exception {
        var request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr(address);
        request.setContentType("application/json");
        request.setContent(content);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void limitsSignInPerAddressUntilTheNextWindow() throws Exception {
        assertThat(send("/api/auth/login", "1.1.1.1", new byte[0])).isEqualTo(200);
        assertThat(send("/api/demo", "1.1.1.1", new byte[0])).isEqualTo(200);
        assertThat(send("/api/auth/login", "1.1.1.1", new byte[0])).isEqualTo(429);
        assertThat(send("/api/auth/login", "2.2.2.2", new byte[0])).isEqualTo(200);
        assertThat(send("/api/audit", "1.1.1.1", new byte[0])).isEqualTo(200);
        filter.startNewWindow();
        assertThat(send("/api/auth/login", "1.1.1.1", new byte[0])).isEqualTo(200);
    }

    @Test
    void limitsAllApiRequestsButNotTheWebsite() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(send("/api/cases/1/policy/search", "4.4.4.4", new byte[0])).isEqualTo(200);
        }
        assertThat(send("/api/cases/1/policy/search", "4.4.4.4", new byte[0])).isEqualTo(429);
        assertThat(send("/", "4.4.4.4", new byte[0])).isEqualTo(200);
    }

    @Test
    void refusesHugeJson() throws Exception {
        assertThat(send("/api/audit", "3.3.3.3", new byte[1_000_001])).isEqualTo(413);
    }
}
