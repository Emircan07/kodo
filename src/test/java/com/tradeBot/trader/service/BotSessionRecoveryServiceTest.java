package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.entity.BotSessionEntity;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.BotSessionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BotSessionRecoveryServiceTest {

    private final BotSessionRepository sessions = mock(BotSessionRepository.class);
    private final BotConfigurationRepository configurations = mock(BotConfigurationRepository.class);
    private final PositionRepository positions = mock(PositionRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final BotSessionRecoveryService service =
            new BotSessionRecoveryService(sessions, configurations, positions, orders);

    private final BotSessionEntity session =
            BotSessionEntity.builder().id(70L).userId(5L).configurationId(11L).status("RUNNING").build();

    @BeforeEach
    void setUp() {
        when(sessions.findByStatus("RUNNING")).thenReturn(List.of(session));
        when(sessions.findByStatus("STARTING")).thenReturn(List.of());
        when(positions.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(anyLong(), anyString(), anyString()))
                .thenReturn(Optional.empty());
    }

    private BotConfigurationEntity runningBot(String market, String symbol) {
        BotConfigurationEntity config = BotConfigurationEntity.builder().id(11L).userId(5L)
                .market(market).symbol(symbol).enabled(true).build();
        when(configurations.findByEnabledTrue()).thenReturn(List.of(config));
        return config;
    }

    private void assertStillManaging(BotConfigurationEntity config, String reason) {
        assertTrue(config.getEnabled());
        assertTrue(config.getEntriesBlocked());
        assertEquals(reason, config.getEntriesBlockedReason());
        assertEquals("RUNNING", session.getStatus());
    }

    @Test
    void flatBotIsStoppedOnRestart() {
        BotConfigurationEntity config = runningBot("BINANCE_SPOT", "BTCUSDT");

        service.run(null);

        assertFalse(config.getEnabled());
        assertEquals("INTERRUPTED", session.getStatus());
        assertEquals("Uygulama yeniden başlatıldı; güvenlik için bot otomatik durduruldu.", config.getLastError());
    }

    @ParameterizedTest
    @ValueSource(strings = {"OPEN", "PARTIALLY_CLOSED"})
    void botWithOpenPositionKeepsManagingButBlocksEntries(String status) {
        BotConfigurationEntity config = runningBot("BINANCE_SPOT", "BTCUSDT");
        when(positions.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(5L, "BTCUSDT", status))
                .thenReturn(Optional.of(new PositionEntity()));

        service.run(null);

        assertStillManaging(config, "RESTART");
    }

    @Test
    void botWithUnresolvedOrderKeepsManaging() {
        BotConfigurationEntity config = runningBot("BINANCE_SPOT", "BTCUSDT");
        when(orders.existsByUser_IdAndSymbolAndStatusIn(eq(5L), eq("BTCUSDT"),
                argThat(statuses -> statuses.containsAll(List.of("PENDING", "NEW", "PARTIALLY_FILLED"))))).thenReturn(true);

        service.run(null);

        assertStillManaging(config, "RESTART");
    }

    @Test
    void botWhoseFillIsNotBookedYetKeepsManaging() {
        BotConfigurationEntity config = runningBot("BINANCE_SPOT", "BTCUSDT");
        when(orders.hasUnbookedBotFill(eq(5L), eq("BTCUSDT"), any())).thenReturn(true);

        service.run(null);

        assertStillManaging(config, "RESTART");
    }

    @Test
    void stockBotWithStoredStopKeepsManaging() {
        BotConfigurationEntity config = runningBot("US_STOCKS", "AAPL");
        config.setActiveStopLossPrice(new BigDecimal("90"));

        service.run(null);

        assertStillManaging(config, "RESTART");
    }

}
