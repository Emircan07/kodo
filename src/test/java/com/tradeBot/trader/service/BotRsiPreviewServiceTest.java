package com.tradeBot.trader.service;

import com.tradeBot.trader.service.MarketDataService.MarketCandle;
import com.tradeBot.trader.strategy.RsiStrategyService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class BotRsiPreviewServiceTest {

    private final BotRsiPreviewService service = new BotRsiPreviewService(
            mock(MarketDataService.class), mock(AlpacaPaperService.class), new RsiStrategyService(null, null, null, null, null, null));

    private static List<MarketCandle> candles(int count) {
        List<MarketCandle> list = new ArrayList<>();
        long start = 1_700_000_000L;
        for (int i = 0; i < count; i++) {
            double close = 100 + Math.sin(i / 3.0) * 2 + i * 0.01;
            list.add(new MarketCandle(start + i * 60L, close, close + 0.5, close - 0.5, close, 10));
        }
        return list;
    }

    @Test
    void tooFewCandlesGiveNoRsi() {
        assertNull(service.rsiOf("AAPL", candles(BotRsiPreviewService.MIN_CANDLES - 1)));
    }

    @Test
    void enoughCandlesGiveAnRsiBetweenZeroAndHundred() {
        var rsi = service.rsiOf("AAPL", candles(120));
        assertNotNull(rsi);
        assertTrue(rsi.doubleValue() > 0 && rsi.doubleValue() < 100, rsi.toString());
    }
}
