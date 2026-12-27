package com.tradeBot.trader.controller;

import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.AccountService;
import com.tradeBot.trader.service.BinanceMarketCatalogService;
import com.tradeBot.trader.service.MarketDataService;
import com.tradeBot.trader.strategy.RsiStrategyService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.User;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class BotStatusControllerTest {

    private final BotStatusController controller = new BotStatusController(mock(OrderRepository.class),
            mock(UserRepository.class), mock(RsiStrategyService.class),
            mock(AccountService.class), mock(MarketDataService.class), mock(BinanceMarketCatalogService.class));

    @Test
    void legacyStartEndpointIsGone() {
        var principal = User.withUsername("alice").password("unused").authorities("ROLE_USER").build();

        var response = controller.startBot(principal, null);

        assertEquals(HttpStatus.GONE, response.getStatusCode());
    }

    @Test
    void stockPnlIsReturnedWithoutBinanceKeys() {
        UserRepository users = mock(UserRepository.class);
        AccountService accounts = mock(AccountService.class);
        MarketDataService marketData = mock(MarketDataService.class);
        var user = com.tradeBot.trader.entity.UserEntity.builder().id(3L).username("alice").build();
        when(users.findByUsername("alice")).thenReturn(java.util.Optional.of(user));
        when(marketData.getSeries()).thenReturn(new org.ta4j.core.BaseBarSeriesBuilder().build());
        when(accounts.getAccountBalanceForUser(user, 0)).thenReturn(AccountService.AccountBalance.builder().hasApiKeys(false).build());
        when(accounts.realizedPnl(3L, "US_STOCKS")).thenReturn(
                new AccountService.RealizedPnl(new java.math.BigDecimal("12"), new java.math.BigDecimal("1.5")));
        var dashboard = new BotStatusController(mock(OrderRepository.class), users, mock(RsiStrategyService.class),
                accounts, marketData, mock(BinanceMarketCatalogService.class));

        var response = dashboard.getDashboardData(User.withUsername("alice").password("unused").authorities("ROLE_USER").build());

        var body = (BotStatusController.DashboardResponse) response.getBody();
        assertEquals(12.0, body.getEquityPnlUsd());
        assertEquals(1.5, body.getEquityPnlPercentage());
    }

    @Test
    void btcChartUsesFullHistoryLikeEveryOtherSymbol() {
        UserRepository users = mock(UserRepository.class);
        MarketDataService marketData = mock(MarketDataService.class);
        BinanceMarketCatalogService catalog = mock(BinanceMarketCatalogService.class);
        when(users.findByUsername("alice")).thenReturn(java.util.Optional.of(
                com.tradeBot.trader.entity.UserEntity.builder().id(3L).username("alice").build()));
        when(catalog.requireSpotSymbol("BTCUSDT")).thenReturn(new BinanceMarketCatalogService.MarketSymbol("BTCUSDT", "BTC", "USDT"));
        // The live series only holds what streamed in since an offline start.
        when(marketData.getSeries()).thenReturn(new org.ta4j.core.BaseBarSeriesBuilder().build());
        when(marketData.getCandlesForSymbol("BTCUSDT", 500)).thenReturn(java.util.List.of(
                new MarketDataService.MarketCandle(60, 1, 3, 1, 2, 5), new MarketDataService.MarketCandle(120, 2, 4, 2, 3, 6)));
        var charts = new BotStatusController(mock(OrderRepository.class), users, mock(RsiStrategyService.class),
                mock(AccountService.class), marketData, catalog);

        var candles = charts.getMarketCandles(User.withUsername("alice").password("unused").authorities("ROLE_USER").build(),
                500, "BTCUSDT").getBody();

        assertEquals(java.util.List.of(60L, 120L), candles.stream().map(BotStatusController.CandleResponse::time).toList());
    }

    private BotStatusController.DashboardResponse dashboardWhenBalanceFails(RuntimeException failure) {
        UserRepository users = mock(UserRepository.class);
        AccountService accounts = mock(AccountService.class);
        MarketDataService marketData = mock(MarketDataService.class);
        var user = com.tradeBot.trader.entity.UserEntity.builder().id(3L).username("alice").build();
        when(users.findByUsername("alice")).thenReturn(java.util.Optional.of(user));
        when(marketData.getSeries()).thenReturn(new org.ta4j.core.BaseBarSeriesBuilder().build());
        when(accounts.getAccountBalanceForUser(user, 0)).thenThrow(failure);
        when(accounts.realizedPnl(3L, "BINANCE_SPOT")).thenReturn(
                new AccountService.RealizedPnl(new java.math.BigDecimal("7"), new java.math.BigDecimal("0.5")));
        when(accounts.realizedPnl(3L, "US_STOCKS")).thenReturn(
                new AccountService.RealizedPnl(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO));
        var dashboard = new BotStatusController(mock(OrderRepository.class), users, mock(RsiStrategyService.class),
                accounts, marketData, mock(BinanceMarketCatalogService.class));
        return (BotStatusController.DashboardResponse) dashboard.getDashboardData(
                User.withUsername("alice").password("unused").authorities("ROLE_USER").build()).getBody();
    }

    @Test
    void dashboardOpensWithTheReasonWhenBinanceIsUnreachable() {
        var body = dashboardWhenBalanceFails(new IllegalStateException("x", new java.net.ConnectException("refused")));

        assertEquals("alice", body.getUsername());
        assertEquals(7.0, body.getPnlUsdt());
        org.junit.jupiter.api.Assertions.assertTrue(body.getBalanceError().contains("ulaşılamıyor"));
        // Unknown must not look like an empty account.
        org.junit.jupiter.api.Assertions.assertNull(body.getTotalBalanceUsdt());
        org.junit.jupiter.api.Assertions.assertNull(body.getAssetBalances());
    }

    @Test
    void dashboardPointsToTheKeysWhenBinanceRefusesThem() {
        var body = dashboardWhenBalanceFails(new IllegalStateException("x", new RuntimeException("Invalid API-key")));

        org.junit.jupiter.api.Assertions.assertTrue(body.getBalanceError().contains("API anahtarlarını"));
    }
}
