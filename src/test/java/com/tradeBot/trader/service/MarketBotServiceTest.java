package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.entity.BotSessionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.entity.UserWatchlistSymbolEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.BotSessionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.repository.UserWatchlistSymbolRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MarketBotServiceTest {

    private final BotConfigurationRepository configurationRepository = mock(BotConfigurationRepository.class);
    private final BotSessionRepository sessionRepository = mock(BotSessionRepository.class);
    private final UserWatchlistSymbolRepository watchlistRepository = mock(UserWatchlistSymbolRepository.class);
    private final PositionRepository positionRepository = mock(PositionRepository.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final BinanceMarketCatalogService marketCatalogService = mock(BinanceMarketCatalogService.class);
    private final AlpacaPaperService alpacaPaperService = mock(AlpacaPaperService.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final MarketBotService service = new MarketBotService(configurationRepository, sessionRepository,
            watchlistRepository, positionRepository, orderRepository, marketCatalogService, alpacaPaperService,
            userRepository);

    @Test
    void startsMultipleSymbolsForTheSameUserIndependently() {
        UserEntity user = UserEntity.builder().id(9L).username("alice")
                .binanceApiKey("key").binanceApiSecret("secret").binanceEnvironment("TESTNET").build();
        stubWatched(user, "BTCUSDT");
        stubWatched(user, "ETHUSDT");
        when(marketCatalogService.requireSpotSymbol("BTCUSDT"))
                .thenReturn(new BinanceMarketCatalogService.MarketSymbol("BTCUSDT", "BTC", "USDT"));
        when(marketCatalogService.requireSpotSymbol("ETHUSDT"))
                .thenReturn(new BinanceMarketCatalogService.MarketSymbol("ETHUSDT", "ETH", "USDT"));

        AtomicLong ids = new AtomicLong(100);
        when(configurationRepository.findByUserIdAndMarketAndSymbol(eq(9L), eq("BINANCE_SPOT"), anyString()))
                .thenReturn(Optional.empty());
        when(configurationRepository.save(any(BotConfigurationEntity.class))).thenAnswer(invocation -> {
            BotConfigurationEntity config = invocation.getArgument(0);
            if (config.getId() == null) config.setId(ids.incrementAndGet());
            return config;
        });
        when(sessionRepository.save(any(BotSessionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MarketBotService.BotInstanceResponse bitcoin = service.start(user, "BINANCE_SPOT", "BTCUSDT", false);
        MarketBotService.BotInstanceResponse ether = service.start(user, "BINANCE_SPOT", "ETHUSDT", false);

        assertEquals("RUNNING", bitcoin.status());
        assertEquals("RUNNING", ether.status());
        verify(sessionRepository, times(2)).save(any(BotSessionEntity.class));
    }

    private UserEntity binanceUser() {
        UserEntity user = UserEntity.builder().id(9L).username("alice")
                .binanceApiKey("key").binanceApiSecret("secret").binanceEnvironment("TESTNET").build();
        stubWatched(user, "BTCUSDT");
        when(marketCatalogService.requireSpotSymbol("BTCUSDT"))
                .thenReturn(new BinanceMarketCatalogService.MarketSymbol("BTCUSDT", "BTC", "USDT"));
        when(configurationRepository.save(any(BotConfigurationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sessionRepository.save(any(BotSessionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        return user;
    }

    private BotConfigurationEntity stubConfig(boolean enabled) {
        BotConfigurationEntity config = BotConfigurationEntity.builder().id(40L).userId(9L)
                .market("BINANCE_SPOT").symbol("BTCUSDT").enabled(enabled).build();
        when(configurationRepository.findByUserIdAndMarketAndSymbol(9L, "BINANCE_SPOT", "BTCUSDT")).thenReturn(Optional.of(config));
        return config;
    }

    @Test
    void renewAfterARestartAllowsBuyingAgain() {
        UserEntity user = binanceUser();
        BotConfigurationEntity config = stubConfig(true);
        config.setEntriesBlocked(true);
        config.setEntriesBlockedReason("RESTART");

        MarketBotService.BotInstanceResponse response = service.renew(user, "BINANCE_SPOT", "BTCUSDT");

        assertFalse(response.entriesBlocked());
        assertNull(config.getEntriesBlockedReason());
    }

    @Test
    void renewRejectsBotThatIsNotRunning() {
        UserEntity user = binanceUser();
        stubConfig(false);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.renew(user, "BINANCE_SPOT", "BTCUSDT"));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    @Test
    void renewRejectsOtherUsersBot() {
        UserEntity stranger = UserEntity.builder().id(99L).username("mallory").build();

        assertThrows(ResponseStatusException.class, () -> service.renew(stranger, "BINANCE_SPOT", "BTCUSDT"));
        verify(configurationRepository, never()).save(any());
    }

    @Test
    void botCannotBeStoppedBeforeItsFillIsBooked() {
        UserEntity user = binanceUser();
        stubWatched(user, "BTCUSDT");
        when(configurationRepository.findByUserIdAndMarketAndSymbol(9L, "BINANCE_SPOT", "BTCUSDT"))
                .thenReturn(Optional.of(BotConfigurationEntity.builder().id(3L).userId(9L)
                        .market("BINANCE_SPOT").symbol("BTCUSDT").enabled(true).build()));
        when(orderRepository.hasUnbookedBotFill(eq(9L), eq("BTCUSDT"), any())).thenReturn(true);

        assertThrows(ResponseStatusException.class, () -> service.stop(user, "BINANCE_SPOT", "BTCUSDT"));
    }

    @Test
    void manualSharesDoNotPreventStoppingTheBot() {
        UserEntity user = UserEntity.builder().id(9L).username("alice")
                .alpacaPaperApiKey("akey").alpacaPaperApiSecret("asecret").build();
        when(watchlistRepository.findByUserIdAndMarketAndSymbol(9L, "US_STOCKS", "AAPL"))
                .thenReturn(Optional.of(new UserWatchlistSymbolEntity()));
        BotConfigurationEntity config = BotConfigurationEntity.builder().id(3L).userId(9L)
                .market("US_STOCKS").symbol("AAPL").enabled(true).build();
        when(configurationRepository.findByUserIdAndMarketAndSymbol(9L, "US_STOCKS", "AAPL")).thenReturn(Optional.of(config));
        when(alpacaPaperService.getPosition("akey", "asecret", "AAPL")).thenReturn(new AlpacaPaperService.PaperPosition(
                "AAPL", java.math.BigDecimal.TEN, java.math.BigDecimal.TEN));

        assertEquals("STOPPED", service.stop(user, "US_STOCKS", "AAPL").status());

        config.setEnabled(true);
        config.setActiveStopLossPrice(java.math.BigDecimal.ONE);
        assertThrows(ResponseStatusException.class, () -> service.stop(user, "US_STOCKS", "AAPL"));
    }

    private void stubWatched(UserEntity user, String symbol) {
        UserWatchlistSymbolEntity watched = new UserWatchlistSymbolEntity();
        watched.setUserId(user.getId());
        watched.setMarket("BINANCE_SPOT");
        watched.setSymbol(symbol);
        when(watchlistRepository.findByUserIdAndMarketAndSymbol(user.getId(), "BINANCE_SPOT", symbol))
                .thenReturn(Optional.of(watched));
    }
}
