package com.tradeBot.trader.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Serves US company logos from our own origin so the page CSP stays {@code img-src 'self'} and
 * browsers never contact the logo provider. Results, including "no logo", are cached in memory.
 */
@Service
@Slf4j
public class EquityLogoService {
    static final int MAX_LOGO_BYTES = 256 * 1024;
    static final Duration FOUND_TTL = Duration.ofDays(7);
    static final Duration MISSING_TTL = Duration.ofHours(12);
    private static final int MAX_CACHE_ENTRIES = 2_000;
    private static final Pattern SYMBOL = Pattern.compile("[A-Z0-9][A-Z0-9.\\-]{0,9}");
    private static final String PROVIDER_URL = "https://financialmodelingprep.com";

    private final Function<String, Optional<byte[]>> fetcher;
    private final Clock clock;
    private final Map<String, CachedLogo> cache = new ConcurrentHashMap<>();

    @Autowired
    public EquityLogoService() {
        this(providerFetcher(), Clock.systemUTC());
    }

    EquityLogoService(Function<String, Optional<byte[]>> fetcher, Clock clock) {
        this.fetcher = fetcher;
        this.clock = clock;
    }

    public Optional<Logo> logo(String rawSymbol) {
        String symbol = rawSymbol == null ? "" : rawSymbol.trim().toUpperCase(Locale.ROOT);
        if (!SYMBOL.matcher(symbol).matches()) return Optional.empty();

        Instant now = clock.instant();
        CachedLogo cached = cache.get(symbol);
        if (cached != null && now.isBefore(cached.expiresAt())) return cached.logo();

        Optional<Logo> logo;
        try {
            logo = fetcher.apply(symbol.replace('.', '-')).flatMap(EquityLogoService::toLogo);
        } catch (RuntimeException exception) {
            log.debug("Logo provider failed for {}: {}", symbol, exception.getMessage());
            return Optional.empty();
        }
        if (cache.size() >= MAX_CACHE_ENTRIES) cache.clear();
        cache.put(symbol, new CachedLogo(logo, now.plus(logo.isPresent() ? FOUND_TTL : MISSING_TTL)));
        return logo;
    }

    private static Optional<Logo> toLogo(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_LOGO_BYTES) return Optional.empty();
        if (startsWith(bytes, 0x89, 'P', 'N', 'G')) return Optional.of(new Logo(bytes, "image/png"));
        if (startsWith(bytes, 0xFF, 0xD8, 0xFF)) return Optional.of(new Logo(bytes, "image/jpeg"));
        return Optional.empty();
    }

    private static boolean startsWith(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if ((bytes[i] & 0xFF) != prefix[i]) return false;
        }
        return true;
    }

    private static Function<String, Optional<byte[]>> providerFetcher() {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(6));
        RestClient client = RestClient.builder().baseUrl(PROVIDER_URL).requestFactory(requestFactory).build();
        return symbol -> {
            try {
                return Optional.ofNullable(client.get().uri("/image-stock/{symbol}.png", symbol).retrieve().body(byte[].class));
            } catch (RestClientResponseException exception) {
                if (exception.getStatusCode().value() == 404) return Optional.empty();
                throw exception;
            }
        };
    }

    public record Logo(byte[] bytes, String contentType) { }
    private record CachedLogo(Optional<Logo> logo, Instant expiresAt) { }
}
