package com.tradeBot.trader.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.net.http.HttpTimeoutException;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketBotFailureMessageTest {

    @Test
    void timeoutBecomesAReadableMessageNamingTheVenue() {
        var timeout = new ResourceAccessException("I/O error on GET request", new HttpTimeoutException("Request cancelled"));
        String reason = MarketBotRunner.describeFailure("US_STOCKS", timeout);
        assertTrue(reason.startsWith("Alpaca zamanında yanıt vermedi"), reason);
    }

    @Test
    void connectionFailureOnBinanceIsDescribed() {
        var refused = new ResourceAccessException("I/O error", new java.net.ConnectException("refused"));
        assertTrue(MarketBotRunner.describeFailure("BINANCE_SPOT", refused).startsWith("Binance sunucusuna bağlanılamadı"));
    }

    @Test
    void unexpectedErrorsAreLeftForTheFullLog() {
        assertNull(MarketBotRunner.describeFailure("US_STOCKS", new IllegalStateException("bug")));
    }
}
