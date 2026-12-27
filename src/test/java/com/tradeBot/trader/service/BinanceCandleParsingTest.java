package com.tradeBot.trader.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BinanceCandleParsingTest {

    @Test
    void candleTimeIsTheOpeningSecondAndTheFormingCandleIsLeftOut() throws Exception {
        var rows = new ObjectMapper().readTree("""
                [[600000,"1","3","0.5","2","10",659999],
                 [660000,"2","4","1.5","3","11",719999]]""");

        List<MarketDataService.MarketCandle> candles = MarketDataService.parseClosedCandles(rows, 660_500);

        assertEquals(List.of(new MarketDataService.MarketCandle(600, 1, 3, 0.5, 2, 10)), candles);
    }
}
