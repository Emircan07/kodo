package com.tradeBot.trader.service;

import com.tradeBot.trader.service.AlpacaPaperService.MarketCandle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AlpacaCandleGapFillTest {

    private static MarketCandle bar(long time, double close) {
        return new MarketCandle(time, close, close + 1, close - 1, close, 100);
    }

    @Test
    void minutesWithoutTradesInsideASessionBecomeFlatBars() {
        List<MarketCandle> filled = AlpacaPaperService.fillGaps(List.of(bar(0, 10), bar(240, 12)), 240);
        assertEquals(List.of(0L, 60L, 120L, 180L, 240L), filled.stream().map(MarketCandle::time).toList());
        MarketCandle flat = filled.get(1);
        assertEquals(10, flat.open()); assertEquals(10, flat.high()); assertEquals(10, flat.close()); assertEquals(0, flat.volume());
    }

    @Test
    void overnightGapsAreLeftAlone() {
        List<MarketCandle> filled = AlpacaPaperService.fillGaps(List.of(bar(0, 10), bar(17 * 3600, 12)), 17 * 3600);
        assertEquals(2, filled.size());
    }

    @Test
    void aShortQuietSpellUpToNowIsFilled() {
        // last bar at 0, now is 5:30 later: the closed minutes 1..4 are filled, the forming minute is not.
        List<MarketCandle> filled = AlpacaPaperService.fillGaps(List.of(bar(0, 10)), 330);
        assertEquals(List.of(0L, 60L, 120L, 180L, 240L), filled.stream().map(MarketCandle::time).toList());
    }
}
