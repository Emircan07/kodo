package com.tradeBot.trader.service;

import com.binance.connector.client.SpotClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeBot.trader.config.BinanceClientFactory;
import com.tradeBot.trader.service.BinanceMarketCatalogService;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.PositionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

class AccountServiceTest {

    private final BinanceClientFactory clientFactory = mock(BinanceClientFactory.class);
    private final BinanceMarketCatalogService marketCatalogService = mock(BinanceMarketCatalogService.class);
    private final PositionRepository positionRepository = mock(PositionRepository.class);
    private final SpotClient spotClient = mock(SpotClient.class, RETURNS_DEEP_STUBS);
    private final UserEntity user = UserEntity.builder()
            .id(7L).username("alice").binanceApiKey("key").binanceApiSecret("secret").build();
    private AccountService service;

    @BeforeEach
    void setUp() {
        service = new AccountService(clientFactory, marketCatalogService, new ObjectMapper(), positionRepository);
        when(clientFactory.getClientForUser(user)).thenReturn(spotClient);
    }

    @Test
    void returnsEmptyBalanceWithoutCallingExchangeWhenKeysAreMissing() {
        user.setBinanceApiKey(null);

        AccountService.AccountBalance result = service.getAccountBalanceForUser(user, 50_000);

        assertFalse(result.isHasApiKeys());
        assertEquals(0.0, result.getTotalBalanceUsdt());
        verifyNoInteractions(clientFactory);
    }

    @Test
    void includesLockedFundsButDoesNotCountExistingBtcAsBotPnl() {
        when(spotClient.createTrade().account(anyMap())).thenReturn("""
                {"balances":[
                  {"asset":"USDT","free":"900","locked":"100"},
                  {"asset":"BTC","free":"0.008","locked":"0.002"},
                  {"asset":"BNB","free":"4","locked":"0"}
                ]}
                """);

        AccountService.AccountBalance result = service.getAccountBalanceForUser(user, 30_000);

        assertEquals(1_000.0, result.getUsdtBalance());
        assertEquals(0.01, result.getBtcBalance(), 1e-12);
        assertEquals(1_300.0, result.getTotalBalanceUsdt());
        assertEquals(0.0, result.getPnlUsdt());
        assertEquals(0.0, result.getPnlPercentage());
    }

    @Test
    void showsNoPnlBeforeTheFirstBotPosition() {
        when(spotClient.createTrade().account(anyMap()))
                .thenReturn("{\"balances\":[{\"asset\":\"USDT\",\"free\":\"50\",\"locked\":\"0\"}]}");

        AccountService.AccountBalance result = service.getAccountBalanceForUser(user, 30_000);

        assertEquals(50.0, result.getTotalBalanceUsdt());
        assertEquals(0.0, result.getPnlUsdt());
        assertEquals(0.0, result.getPnlPercentage());
    }

    private void realized(String netPnl, String costBasis) {
        PositionRepository.RealizedTotals totals = mock(PositionRepository.RealizedTotals.class);
        when(totals.getNetPnl()).thenReturn(netPnl == null ? null : new BigDecimal(netPnl));
        when(totals.getCostBasis()).thenReturn(costBasis == null ? null : new BigDecimal(costBasis));
        when(positionRepository.sumRealized(7L, "BINANCE_SPOT")).thenReturn(totals);
    }

    @Test
    void pnlCoversEverySession() {
        when(spotClient.createTrade().account(anyMap()))
                .thenReturn("{\"balances\":[{\"asset\":\"USDT\",\"free\":\"50\",\"locked\":\"0\"}]}");
        realized("45", "900");

        AccountService.AccountBalance result = service.getAccountBalanceForUser(user, 30_000);

        assertEquals(45.0, result.getPnlUsdt());
        assertEquals(5.0, result.getPnlPercentage());
    }

    @Test
    void pnlPercentIsZeroWithoutSales() {
        realized(null, null);

        AccountService.RealizedPnl pnl = service.realizedPnl(7L, "BINANCE_SPOT");

        assertEquals(0, pnl.amount().signum());
        assertEquals(0, pnl.percent().signum());
    }

    @Test
    void rejectsInvalidPricesAndMalformedExchangeBalances() {
        assertThrows(IllegalArgumentException.class,
                () -> service.getAccountBalanceForUser(user, Double.NaN));

        when(spotClient.createTrade().account(anyMap())).thenReturn("{\"balances\":{}}");
        assertThrows(IllegalStateException.class,
                () -> service.getAccountBalanceForUser(user, 30_000));
    }

    @Test
    void rejectsNullAndUnpersistedUsers() {
        assertThrows(IllegalArgumentException.class,
                () -> service.getAccountBalanceForUser(null, 30_000));
        assertThrows(IllegalArgumentException.class,
                () -> service.getAccountBalanceForUser(UserEntity.builder().build(), 30_000));
    }
}
