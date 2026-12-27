package com.tradeBot.trader.config;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JacksonConfigTest {

    @Test
    void serializesJavaTimeValuesUsedByApiResponses() throws Exception {
        String json = new JacksonConfig().objectMapper().writeValueAsString(
                Map.of("createdAt", OffsetDateTime.of(2026, 11, 1, 12, 0, 0, 0, ZoneOffset.UTC)));

        assertTrue(json.contains("2026-11-01T12:00:00Z"));
    }
}
