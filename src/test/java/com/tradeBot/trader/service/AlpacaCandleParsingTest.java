package com.tradeBot.trader.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlpacaCandleParsingTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void newestFirstBarsAreReturnedOldestFirstWithoutDuplicates() throws Exception {
        var bars = mapper.readTree("""
                [
                  {"t": "2026-11-10T14:32:00Z", "o": "10.3", "h": "10.4", "l": "10.2", "c": "10.35", "v": "120"},
                  {"t": "2026-11-09T20:59:00Z", "o": "10.0", "h": "10.1", "l": "9.9", "c": "10.05", "v": "300"},
                  {"t": "2026-11-09T20:59:00Z", "o": "10.0", "h": "10.1", "l": "9.9", "c": "10.05", "v": "300"},
                  {"t": "2026-11-07T15:00:00Z", "o": "9.5", "h": "9.6", "l": "9.4", "c": "9.55", "v": "50"}
                ]
                """);

        List<AlpacaPaperService.MarketCandle> candles = AlpacaPaperService.parseBars(bars);

        assertEquals(3, candles.size());
        assertTrue(candles.get(0).time() < candles.get(1).time() && candles.get(1).time() < candles.get(2).time());
        assertEquals(10.35, candles.get(2).close());
    }

    @Test
    void missingBarsYieldEmptyList() throws Exception {
        assertEquals(List.of(), AlpacaPaperService.parseBars(mapper.readTree("null")));
        assertEquals(List.of(), AlpacaPaperService.parseBars(null));
    }

    @Test
    void lookBackSpansALongWeekend() {
        assertTrue(AlpacaPaperService.CANDLE_LOOKBACK.toDays() >= 4);
    }
}
