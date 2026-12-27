package com.tradeBot.trader.service;

import com.binance.connector.client.WebSocketStreamClient;
import com.binance.connector.client.utils.websocketcallback.WebSocketMessageCallback;
import com.tradeBot.trader.strategy.RsiStrategyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MarketDataStreamTest {

    private final WebSocketStreamClient client = mock(WebSocketStreamClient.class);
    private int historyLoads;
    private final MarketDataService service = new MarketDataService(client, mock(RsiStrategyService.class)) {
        @Override
        void loadHistoricalData() {
            historyLoads++;
        }
    };
    private long start;

    @BeforeEach
    void setUp() {
        when(client.tradeStream(anyString(), any(WebSocketMessageCallback.class))).thenReturn(1, 3);
        when(client.klineStream(anyString(), anyString(), any(WebSocketMessageCallback.class))).thenReturn(2, 4);
        start = System.currentTimeMillis();
        service.init();
    }

    private void verifyStreamsOpened(int times) {
        verify(client, times(times)).tradeStream(anyString(), any(WebSocketMessageCallback.class));
        verify(client, times(times)).klineStream(anyString(), anyString(), any(WebSocketMessageCallback.class));
    }

    private WebSocketMessageCallback tradeCallback() {
        ArgumentCaptor<WebSocketMessageCallback> callback = ArgumentCaptor.forClass(WebSocketMessageCallback.class);
        verify(client, atLeastOnce()).tradeStream(anyString(), callback.capture());
        return callback.getValue();
    }

    @Test
    void silentStreamIsReopened() {
        service.restartStreamIfStale(start + 61_000);

        verify(client).closeConnection(1);
        verify(client).closeConnection(2);
        verifyStreamsOpened(2);
        assertEquals(2, historyLoads);
    }

    @Test
    void healthyStreamIsLeftAlone() {
        service.restartStreamIfStale(start + 59_000);

        verify(client, never()).closeConnection(anyInt());
        verifyStreamsOpened(1);
    }

    @Test
    void silentCandlesAloneTriggerRestart() throws Exception {
        long opened = System.currentTimeMillis();
        Thread.sleep(20);
        tradeCallback().onMessage("{\"p\":\"50000\"}");
        // Candles have been silent for a full minute, trades for less.
        service.restartStreamIfStale(opened + 60_000);

        verifyStreamsOpened(2);
    }

    @Test
    void stalePriceIsNotServed() throws Exception {
        service.getSeries().addBar(ZonedDateTime.now(ZoneOffset.UTC), 100, 101, 99, 100.5, 1);
        tradeCallback().onMessage("{\"p\":\"50000\"}");
        assertEquals(50_000, service.getCurrentPrice());

        service.restartStreamIfStale(start + 120_000);

        assertEquals(100.5, service.getCurrentPrice());
    }

    @Test
    void failedRestartIsRetried() {
        when(client.tradeStream(anyString(), any(WebSocketMessageCallback.class)))
                .thenThrow(new IllegalStateException("offline")).thenReturn(5);

        assertDoesNotThrow(() -> service.restartStreamIfStale(start + 61_000));
        service.restartStreamIfStale(start + 100_000);
        verify(client, times(1)).klineStream(anyString(), anyString(), any(WebSocketMessageCallback.class));

        service.restartStreamIfStale(start + 122_000);
        verify(client, times(2)).klineStream(anyString(), anyString(), any(WebSocketMessageCallback.class));
    }
}
