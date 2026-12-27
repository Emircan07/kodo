package com.tradeBot.trader.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.Set;

/**
 * There is no sign-in, so every request acts as the one local user. A website open in the same browser can
 * also reach 127.0.0.1; without these checks it could place orders.
 */
public class LocalAccessFilter extends OncePerRequestFilter {

    static final String USERNAME = "local";
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1");
    private static final UserDetails LOCAL_USER = User.withUsername(USERNAME).password("").authorities("ROLE_USER").build();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // A foreign Host means a DNS name was pointed at this computer (DNS rebinding).
        if (!LOCAL_HOSTS.contains(request.getServerName()) || fromAnotherSite(request)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"message\":\"Kōdo yalnızca bu bilgisayardan ve kendi sayfasından kullanılabilir.\"}");
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(LOCAL_USER, null, LOCAL_USER.getAuthorities()));
        chain.doFilter(request, response);
    }

    private static boolean fromAnotherSite(HttpServletRequest request) {
        if (!request.getServletPath().startsWith("/api/")) return false;
        // "same-site" covers another program's page on a different localhost port.
        String site = request.getHeader("Sec-Fetch-Site");
        if ("cross-site".equals(site) || "same-site".equals(site)) return true;
        String origin = request.getHeader("Origin");
        if (origin == null) return false;
        try {
            return !request.getHeader("Host").equalsIgnoreCase(URI.create(origin).getRawAuthority());
        } catch (IllegalArgumentException | NullPointerException malformed) {
            return true;
        }
    }
}
