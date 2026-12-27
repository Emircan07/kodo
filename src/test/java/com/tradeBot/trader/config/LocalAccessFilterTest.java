package com.tradeBot.trader.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LocalAccessFilterTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ownPageActsAsTheLocalUser() throws Exception {
        assertEquals(200, call("127.0.0.1", "/api/bot/instances", "same-origin", "http://127.0.0.1:8322"));
        assertEquals("local", SecurityContextHolder.getContext().getAuthentication().getName());
    }

    @Test
    void foreignHostNameIsRejectedEvenForPages() throws Exception {
        assertEquals(403, call("evil.example", "/", null, null));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void otherSitesCannotCallTheApi() throws Exception {
        assertEquals(403, call("127.0.0.1", "/api/trade", "cross-site", null));
        assertEquals(403, call("127.0.0.1", "/api/trade", "same-site", null));
        assertEquals(403, call("127.0.0.1", "/api/trade", null, "https://evil.example"));
        assertEquals(403, call("127.0.0.1", "/api/trade", null, "http://127.0.0.1:3000"));
        assertEquals(403, call("127.0.0.1", "/api/trade", null, "null"));
    }

    @Test
    void linksFromOtherSitesMayOpenThePage() throws Exception {
        assertEquals(200, call("localhost", "/index.html", "cross-site", null));
    }

    private static int call(String host, String path, String site, String origin) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        request.setServerName(host);
        request.addHeader("Host", host + ":8322");
        if (site != null) request.addHeader("Sec-Fetch-Site", site);
        if (origin != null) request.addHeader("Origin", origin);
        MockHttpServletResponse response = new MockHttpServletResponse();
        new LocalAccessFilter().doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }
}
