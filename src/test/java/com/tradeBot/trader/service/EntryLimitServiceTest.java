package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.AutomationLimitsEntity;
import com.tradeBot.trader.entity.DailyEquityEntity;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.AutomationLimitsRepository;
import com.tradeBot.trader.repository.DailyEquityRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EntryLimitServiceTest {

    private static final String LOSS_UNKNOWN = "Günlük zarar hesaplanamadı; güvenlik için yeni alım yapılmıyor.";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

    private final AutomationLimitsRepository limitsRepository = mock(AutomationLimitsRepository.class);
    private final DailyEquityRepository equityRepository = mock(DailyEquityRepository.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final PositionRepository positionRepository = mock(PositionRepository.class);
    private final AccountService accountService = mock(AccountService.class);
    private final MarketDataService marketDataService = mock(MarketDataService.class);
    private final BinanceMarketCatalogService catalog = mock(BinanceMarketCatalogService.class);
    private final AlpacaPaperService alpaca = mock(AlpacaPaperService.class);
    private final EntryLimitService service = new EntryLimitService(limitsRepository, equityRepository, orderRepository,
            positionRepository, accountService, marketDataService, catalog, alpaca,
            Clock.fixed(Instant.parse("2026-12-28T03:00:00Z"), ZoneOffset.UTC));

    private final UserEntity user = UserEntity.builder().id(5L).username("alice")
            .binanceApiKey("key").binanceApiSecret("secret").build();
    private final AutomationLimitsEntity limits = AutomationLimitsEntity.builder().userId(5L).build();

    @BeforeEach
    void setUp() {
        when(limitsRepository.findById(5L)).thenReturn(Optional.of(limits));
        when(equityRepository.findById(any())).thenReturn(Optional.empty());
        when(marketDataService.getCurrentPrice()).thenReturn(30_000.0);
        when(positionRepository.findOpenOrClosedSince(any(), any(), any())).thenReturn(List.of());
    }

    private static BigDecimal bd(String value) { return new BigDecimal(value); }

    private void equity(double total) {
        when(accountService.getAccountBalanceForUser(user, 30_000.0))
                .thenReturn(AccountService.AccountBalance.builder().hasApiKeys(true).totalBalanceUsdt(total).build());
    }

    private void positions(PositionEntity... positions) {
        when(positionRepository.findOpenOrClosedSince(5L, "BINANCE_SPOT", OffsetDateTime.parse("2026-12-28T00:00:00Z")))
                .thenReturn(List.of(positions));
    }

    private static PositionEntity closed(String netPnl) {
        return PositionEntity.builder().symbol("ETHUSDT").status("CLOSED").realizedNetPnl(bd(netPnl)).build();
    }

    private static PositionEntity open(String entryPrice) {
        return PositionEntity.builder().symbol("BTCUSDT").status("OPEN").entryPrice(bd(entryPrice))
                .quantity(BigDecimal.ONE).remainingQuantity(BigDecimal.ONE).realizedNetPnl(BigDecimal.ZERO).build();
    }

    private void entries(long count) {
        when(orderRepository.countByUserAndMarketAndSideAndPerformedByAndStatusNotAndCreatedAtGreaterThanEqual(
                user, "BINANCE_SPOT", "BUY", "BOT", "REJECTED", OffsetDateTime.parse("2026-12-28T00:00:00Z"))).thenReturn(count);
    }

    @Test
    void noLimitsMeansNoBlockAndNoExchangeCalls() {
        when(limitsRepository.findById(5L)).thenReturn(Optional.empty());

        assertTrue(service.blockReason(user, "BINANCE_SPOT").isEmpty());
        verifyNoInteractions(accountService, catalog, alpaca, equityRepository);
    }

    @Test
    void pauseBlocksEveryMarket() {
        limits.setEntriesPaused(true);

        for (String market : List.of("BINANCE_SPOT", "US_STOCKS")) {
            assertEquals("Acil durdurma açık; bot yeni alım yapmıyor.", service.blockReason(user, market).orElseThrow());
        }
    }

    @Test
    void entryLimitCountsBotBuysOnly() {
        limits.setDailyMaxEntries(6);
        entries(6);
        assertEquals("Günlük alım sınırı doldu (6/6). Yeni alım yarın açılır.",
                service.blockReason(user, "BINANCE_SPOT").orElseThrow());

        entries(5);
        assertTrue(service.blockReason(user, "BINANCE_SPOT").isEmpty());
    }

    @Test
    void dailyLossUsesRealizedAndOpenLoss() {
        limits.setDailyLossPercent(bd("2.00"));
        equity(1000);
        positions(closed("-12"), open("100"));

        when(catalog.getPrices(List.of("BTCUSDT"))).thenReturn(Map.of("BTCUSDT", bd("92")));
        assertEquals("Günlük zarar sınırına ulaşıldı (%2,00). Yeni alım yarın açılır.",
                service.blockReason(user, "BINANCE_SPOT").orElseThrow());

        when(catalog.getPrices(List.of("BTCUSDT"))).thenReturn(Map.of("BTCUSDT", bd("93")));
        assertTrue(service.blockReason(user, "BINANCE_SPOT").isEmpty());
    }

    @Test
    void missingPriceBlocksWhenLossLimitIsOn() {
        limits.setDailyLossPercent(bd("2"));
        equity(1000);
        positions(open("100"));
        when(catalog.getPrices(any())).thenReturn(Map.of());
        assertEquals(LOSS_UNKNOWN, service.blockReason(user, "BINANCE_SPOT").orElseThrow());

        when(catalog.getPrices(any())).thenThrow(new IllegalStateException("down"));
        assertEquals(LOSS_UNKNOWN, service.blockReason(user, "BINANCE_SPOT").orElseThrow());
    }

    @Test
    void zeroEquityBlocksWhenLossLimitIsOn() {
        limits.setDailyLossPercent(bd("2"));
        equity(0);

        assertEquals(LOSS_UNKNOWN, service.blockReason(user, "BINANCE_SPOT").orElseThrow());
        verify(equityRepository, never()).recordIfMissing(any(), any(), any(), any());
    }

    @Test
    void openingValueIsNotStoredWithoutABitcoinPrice() {
        limits.setDailyLossPercent(bd("2"));
        when(marketDataService.getCurrentPrice()).thenReturn(0.0);

        assertEquals(LOSS_UNKNOWN, service.blockReason(user, "BINANCE_SPOT").orElseThrow());
        verify(equityRepository, never()).recordIfMissing(any(), any(), any(), any());
    }

    @Test
    void stockDayFollowsNewYork() {
        assertEquals(LocalDate.of(2026, 12, 27), service.tradingDay("US_STOCKS"));
        assertEquals(TODAY, service.tradingDay("BINANCE_SPOT"));
    }

    @Test
    void baselineIsStoredOncePerDay() {
        limits.setDailyLossPercent(bd("2"));
        equity(1000);
        positions(closed("-15"));
        assertTrue(service.blockReason(user, "BINANCE_SPOT").isEmpty());
        verify(equityRepository).recordIfMissing(5L, "BINANCE_SPOT", TODAY, bd("1000.0"));

        when(equityRepository.findById(new DailyEquityEntity.Key(5L, "BINANCE_SPOT", TODAY)))
                .thenReturn(Optional.of(new DailyEquityEntity(5L, "BINANCE_SPOT", TODAY, bd("1000"))));
        equity(500);
        assertTrue(service.blockReason(user, "BINANCE_SPOT").isEmpty());
        verify(accountService, times(1)).getAccountBalanceForUser(any(), anyDouble());
    }

    @Test
    void capQuantityLimitsPositionValue() {
        limits.setMaxPositionPercent(bd("20"));
        assertEquals(0, bd("4").compareTo(service.capQuantity(5L, BigDecimal.TEN, bd("50"), bd("1000"))));

        limits.setMaxPositionPercent(null);
        assertEquals(BigDecimal.TEN, service.capQuantity(5L, BigDecimal.TEN, bd("50"), bd("1000")));
    }

    @Test
    void updateRejectsValuesAboveMaximum() {
        List<EntryLimitService.LimitsRequest> invalid = List.of(
                new EntryLimitService.LimitsRequest(bd("5.01"), null, null),
                new EntryLimitService.LimitsRequest(BigDecimal.ZERO, null, null),
                new EntryLimitService.LimitsRequest(null, 21, null),
                new EntryLimitService.LimitsRequest(null, 0, null),
                new EntryLimitService.LimitsRequest(null, null, bd("50.01")),
                new EntryLimitService.LimitsRequest(null, null, bd("-1")));

        for (var request : invalid) {
            var error = assertThrows(ResponseStatusException.class, () -> service.update(user, request));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        }
        verify(limitsRepository, never()).setLimits(any(), any(), any(), any());

        service.update(user, new EntryLimitService.LimitsRequest(bd("5"), null, bd("50")));
        verify(limitsRepository).setLimits(5L, bd("5.00"), null, bd("50.00"));
    }

    @Test
    void accountThatIsNotConnectedIsNotReportedAsAFailure() {
        limits.setDailyLossPercent(bd("2"));
        equity(1000);

        var stocks = service.view(user).markets().get(1);

        assertEquals("US_STOCKS", stocks.market());
        assertNull(stocks.lossPercent());
        assertNull(stocks.blockReason());
        verifyNoInteractions(alpaca);
    }
}
