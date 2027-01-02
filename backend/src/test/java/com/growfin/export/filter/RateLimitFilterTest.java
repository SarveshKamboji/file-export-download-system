package com.growfin.export.filter;

import com.growfin.export.config.RateLimitProperties;
import com.growfin.export.service.RateLimitService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    @Test
    void blocksLoginAfterLimitWith429AndRetryAfterHeader() throws Exception {
        var props = new RateLimitProperties(true, 2, 10, 30, 5, 30);
        var filter = new RateLimitFilter(new RateLimitService(props), JsonMapper.builder().build());

        for (int i = 0; i < 2; i++) {
            var req = new MockHttpServletRequest("POST", "/api/auth/login");
            req.addHeader("X-Forwarded-For", "203.0.113.10, 10.0.0.1");
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        var blockedReq = new MockHttpServletRequest("POST", "/api/auth/login");
        blockedReq.addHeader("X-Forwarded-For", "203.0.113.10, 10.0.0.1");
        var blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, new MockFilterChain());

        assertThat(blockedRes.getStatus()).isEqualTo(429);
        assertThat(blockedRes.getHeader("Retry-After")).isNotBlank();
        assertThat(blockedRes.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
    }

    @Test
    void throttlesExportsPerUserAndAllowsGetPolling() throws Exception {
        var props = new RateLimitProperties(true, 10, 1, 1, 5, 30);
        var filter = new RateLimitFilter(new RateLimitService(props), JsonMapper.builder().build());

        try {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("alice", "n/a", List.of()));

            var firstExport = new MockHttpServletRequest("POST", "/api/exports");
            var firstRes = new MockHttpServletResponse();
            filter.doFilter(firstExport, firstRes, new MockFilterChain());
            assertThat(firstRes.getStatus()).isEqualTo(200);

            var secondExport = new MockHttpServletRequest("POST", "/api/exports");
            var secondRes = new MockHttpServletResponse();
            filter.doFilter(secondExport, secondRes, new MockFilterChain());
            assertThat(secondRes.getStatus()).isEqualTo(429);

            // GET polling is never throttled
            for (int i = 0; i < 10; i++) {
                var getReq = new MockHttpServletRequest("GET", "/api/exports/1");
                var getRes = new MockHttpServletResponse();
                filter.doFilter(getReq, getRes, new MockFilterChain());
                assertThat(getRes.getStatus()).isEqualTo(200);
            }

            // Preview has its own limit
            var preview1 = new MockHttpServletRequest("POST", "/api/export-definitions/1/preview");
            var preview1Res = new MockHttpServletResponse();
            filter.doFilter(preview1, preview1Res, new MockFilterChain());
            assertThat(preview1Res.getStatus()).isEqualTo(200);

            var preview2 = new MockHttpServletRequest("POST", "/api/export-definitions/1/preview");
            var preview2Res = new MockHttpServletResponse();
            filter.doFilter(preview2, preview2Res, new MockFilterChain());
            assertThat(preview2Res.getStatus()).isEqualTo(429);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
