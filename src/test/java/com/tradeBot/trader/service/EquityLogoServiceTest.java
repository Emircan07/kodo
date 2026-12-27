package com.tradeBot.trader.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EquityLogoServiceTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 1, 2, 3};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2};

    private final List<String> requested = new ArrayList<>();
    private final MutableClock clock = new MutableClock();

    private EquityLogoService service(Function<String, Optional<byte[]>> fetcher) {
        return new EquityLogoService(symbol -> { requested.add(symbol); return fetcher.apply(symbol); }, clock);
    }

    @Test
    void servesAPngLogoAndCachesIt() {
        EquityLogoService service = service(symbol -> Optional.of(PNG));

        EquityLogoService.Logo logo = service.logo("aapl").orElseThrow();
        service.logo("AAPL");

        assertArrayEquals(PNG, logo.bytes());
        assertEquals("image/png", logo.contentType());
        assertEquals(List.of("AAPL"), requested);
    }

    @Test
    void detectsJpegLogos() {
        assertEquals("image/jpeg", service(symbol -> Optional.of(JPEG)).logo("KO").orElseThrow().contentType());
    }

    @Test
    void usesTheProviderTickerFormatForShareClasses() {
        service(symbol -> Optional.of(PNG)).logo("BRK.B");
        assertEquals(List.of("BRK-B"), requested);
    }

    @Test
    void rejectsInvalidSymbolsWithoutCallingTheProvider() {
        EquityLogoService service = service(symbol -> Optional.of(PNG));
        for (String symbol : new String[]{"", "../etc/passwd", "AAPL/x", "TOOLONGSYMBOL", "A B", null}) {
            assertTrue(service.logo(symbol).isEmpty(), String.valueOf(symbol));
        }
        assertTrue(requested.isEmpty());
    }

    @Test
    void rejectsResponsesThatAreNotImagesOrAreTooLarge() {
        assertTrue(service(symbol -> Optional.of("<html>".getBytes())).logo("AAPL").isEmpty());
        byte[] huge = new byte[EquityLogoService.MAX_LOGO_BYTES + 1];
        System.arraycopy(PNG, 0, huge, 0, PNG.length);
        assertTrue(service(symbol -> Optional.of(huge)).logo("MSFT").isEmpty());
    }

    @Test
    void remembersMissingLogosUntilTheNegativeCacheExpires() {
        EquityLogoService service = service(symbol -> Optional.empty());

        assertTrue(service.logo("ZZZZ").isEmpty());
        assertTrue(service.logo("ZZZZ").isEmpty());
        assertEquals(1, requested.size());

        clock.advance(EquityLogoService.MISSING_TTL.plusSeconds(1));
        service.logo("ZZZZ");
        assertEquals(2, requested.size());
    }

    @Test
    void doesNotCacheProviderFailures() {
        EquityLogoService service = service(symbol -> { throw new IllegalStateException("provider down"); });

        assertTrue(service.logo("AAPL").isEmpty());
        assertTrue(service.logo("AAPL").isEmpty());
        assertEquals(2, requested.size());
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-10T00:00:00Z");

        void advance(Duration duration) { now = now.plus(duration); }

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
