package com.tradeBot.trader.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlpacaPositionsParsingTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsEveryHeldPositionSortedBySymbol() throws Exception {
        var json = mapper.readTree("""
                [
                  {"symbol": "TTWO", "qty": "3", "avg_entry_price": "170.10", "market_value": "513.06"},
                  {"symbol": "AAPL", "qty": "1.5", "avg_entry_price": "220.00", "market_value": "342.62"}
                ]
                """);

        List<AlpacaPaperService.HeldPosition> positions = AlpacaPaperService.parsePositions(json);

        assertEquals(List.of("AAPL", "TTWO"), positions.stream().map(AlpacaPaperService.HeldPosition::symbol).toList());
        assertEquals(new BigDecimal("1.5"), positions.get(0).quantity());
        assertEquals(new BigDecimal("342.62"), positions.get(0).marketValue());
        assertEquals(new BigDecimal("170.10"), positions.get(1).averageEntryPrice());
    }

    @Test
    void skipsClosedPositionsAndToleratesMissingFields() throws Exception {
        var json = mapper.readTree("""
                [
                  {"symbol": "KO", "qty": "0", "market_value": "0"},
                  {"symbol": "MSFT", "qty": "2"}
                ]
                """);

        List<AlpacaPaperService.HeldPosition> positions = AlpacaPaperService.parsePositions(json);

        assertEquals(1, positions.size());
        assertEquals("MSFT", positions.get(0).symbol());
        assertEquals(BigDecimal.ZERO, positions.get(0).marketValue());
    }

    @Test
    void anEmptyOrMissingBodyIsNoPositions() throws Exception {
        assertTrue(AlpacaPaperService.parsePositions(null).isEmpty());
        assertTrue(AlpacaPaperService.parsePositions(mapper.readTree("{}")).isEmpty());
    }

    @Test
    void readsOrderStateBeforeAndAfterTheFirstFill() throws Exception {
        var waiting = AlpacaPaperService.parseOrderState(mapper.readTree(
                "{\"id\": \"o1\", \"status\": \"new\", \"filled_qty\": \"0\", \"filled_avg_price\": null}"));
        var filled = AlpacaPaperService.parseOrderState(mapper.readTree(
                "{\"id\": \"o1\", \"status\": \"filled\", \"filled_qty\": \"2.5\", \"filled_avg_price\": \"101.25\"}"));

        assertEquals(BigDecimal.ZERO, waiting.averageFillPrice());
        assertEquals("filled", filled.status());
        assertEquals(new BigDecimal("2.5"), filled.filledQuantity());
        assertEquals(new BigDecimal("101.25"), filled.averageFillPrice());
    }
}
