package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.entity.UserWatchlistSymbolEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.repository.UserWatchlistSymbolRepository;
import com.tradeBot.trader.service.AlpacaPaperService;
import com.tradeBot.trader.service.BinanceMarketCatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserWatchlistControllerTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserWatchlistSymbolRepository watchlistRepository = mock(UserWatchlistSymbolRepository.class);
    private final BotConfigurationRepository botConfigurationRepository = mock(BotConfigurationRepository.class);
    private final BinanceMarketCatalogService marketCatalogService = mock(BinanceMarketCatalogService.class);
    private final AlpacaPaperService alpacaPaperService = mock(AlpacaPaperService.class);
    private final UserWatchlistController controller = new UserWatchlistController(userRepository, watchlistRepository,
            botConfigurationRepository, marketCatalogService, alpacaPaperService);

    @Test
    void removesTheOnlyUsStockFromTheWatchlist() {
        UserEntity user = UserEntity.builder().id(7L).username("alice").build();
        UserWatchlistSymbolEntity apple = new UserWatchlistSymbolEntity();
        apple.setUserId(user.getId());
        apple.setMarket("US_STOCKS");
        apple.setSymbol("AAPL");
        apple.setQuoteCurrency("USD");
        apple.setDisplayName("Apple Inc.");

        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        when(watchlistRepository.findByUserIdAndMarketAndSymbol(7L, "US_STOCKS", "AAPL"))
                .thenReturn(Optional.of(apple));
        when(watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(7L, "US_STOCKS"))
                .thenReturn(List.of());

        List<UserWatchlistController.WatchlistSymbolResponse> result = controller.removeSymbol(
                User.withUsername("alice").password("unused").authorities("ROLE_USER").build(),
                "US_STOCKS", "aapl");

        assertTrue(result.isEmpty());
        verify(watchlistRepository).deleteByUserIdAndMarketAndSymbol(7L, "US_STOCKS", "AAPL");
        verify(watchlistRepository, never()).countByUserIdAndMarket(7L, "US_STOCKS");
    }

    private List<UserWatchlistController.WatchlistSymbolResponse> binanceListWhileOffline(List<UserWatchlistSymbolEntity> first,
                                                                                        List<UserWatchlistSymbolEntity> then) {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(UserEntity.builder().id(7L).username("alice").build()));
        when(marketCatalogService.requireSpotSymbol(anyString())).thenThrow(new IllegalStateException("offline"));
        when(watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(7L, "BINANCE_SPOT")).thenReturn(first, then);
        return controller.getWatchlist(User.withUsername("alice").password("unused").authorities("ROLE_USER").build(), "BINANCE_SPOT");
    }

    private static UserWatchlistSymbolEntity pair(String symbol, String quote) {
        UserWatchlistSymbolEntity entity = new UserWatchlistSymbolEntity();
        entity.setUserId(7L);
        entity.setMarket("BINANCE_SPOT");
        entity.setSymbol(symbol);
        entity.setQuoteCurrency(quote);
        return entity;
    }

    @Test
    void savedListOpensWithoutBinance() {
        var list = binanceListWhileOffline(List.of(pair("ETHBTC", "BTC")), List.of());

        assertEquals("ETH", list.get(0).baseAsset());
        assertEquals("BTC", list.get(0).quoteAsset());
    }

    @Test
    void firstListIsCreatedWithoutBinance() {
        var list = binanceListWhileOffline(List.of(), List.of(pair("BTCUSDT", "USDT")));

        assertEquals("BTC", list.get(0).baseAsset());
        verify(watchlistRepository).save(argThat(saved -> saved.getSymbol().equals("BTCUSDT") && saved.getQuoteCurrency().equals("USDT")));
    }

    @Test
    void rowWithAWrongQuoteCurrencyIsLookedUp() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(UserEntity.builder().id(7L).username("alice").build()));
        when(marketCatalogService.requireSpotSymbol("ETHBTC"))
                .thenReturn(new BinanceMarketCatalogService.MarketSymbol("ETHBTC", "ETH", "BTC"));
        // Rows older than migration V40 all carry the default "USDT".
        when(watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(7L, "BINANCE_SPOT")).thenReturn(List.of(pair("ETHBTC", "USDT")));

        var list = controller.getWatchlist(User.withUsername("alice").password("unused").authorities("ROLE_USER").build(), "BINANCE_SPOT");

        assertEquals("BTC", list.get(0).quoteAsset());
    }
}
