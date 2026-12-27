package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.entity.BotSessionEntity;
import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.BotSessionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.repository.UserWatchlistSymbolRepository;
import com.tradeBot.trader.strategy.RsiStrategyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MarketBotWindDownTest {

    private final BotConfigurationRepository configurationRepository = mock(BotConfigurationRepository.class);
    private final BotSessionRepository sessionRepository = mock(BotSessionRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final PositionRepository positionRepository = mock(PositionRepository.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final MarketDataService marketDataService = mock(MarketDataService.class);
    private final AlpacaPaperService alpacaPaperService = mock(AlpacaPaperService.class);
    private final BinanceMarketCatalogService marketCatalogService = mock(BinanceMarketCatalogService.class);
    private final OrderExecutionService orderExecutionService = mock(OrderExecutionService.class);
    private final PositionReconciliationService reconciliationService = mock(PositionReconciliationService.class);
    private final RsiStrategyService rsiStrategyService = mock(RsiStrategyService.class);
    private final EquityOrderService equityOrderService = mock(EquityOrderService.class);
    private final EntryLimitService entryLimitService = mock(EntryLimitService.class);
    private final DistributedStrategyLockService lock = mock(DistributedStrategyLockService.class);

    private final MarketBotService botService = new MarketBotService(configurationRepository, sessionRepository,
            mock(UserWatchlistSymbolRepository.class), positionRepository, orderRepository, marketCatalogService, alpacaPaperService,
            userRepository);
    private final MarketBotRunner runner = new MarketBotRunner(configurationRepository, sessionRepository, userRepository,
            positionRepository, orderRepository, marketDataService, alpacaPaperService, marketCatalogService,
            orderExecutionService, reconciliationService, rsiStrategyService, lock, botService, equityOrderService, entryLimitService);

    private final UserEntity user = UserEntity.builder().id(5L).username("alice")
            .binanceApiKey("key").binanceApiSecret("secret")
            .alpacaPaperApiKey("akey").alpacaPaperApiSecret("asecret").build();
    private final BotSessionEntity session = BotSessionEntity.builder().id(70L).userId(5L).configurationId(11L).status("RUNNING").build();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(configurationRepository.save(any(BotConfigurationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        when(entryLimitService.blockReason(any(), any())).thenReturn(Optional.empty());
        when(entryLimitService.capQuantity(any(), any(), any(), any())).thenAnswer(inv -> inv.getArgument(1));
        when(lock.executeWithLock(eq(5L), any())).thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(1)).get());
        when(sessionRepository.findTopByConfigurationIdAndStatusOrderByCreatedAtDesc(11L, "RUNNING")).thenReturn(Optional.of(session));
        when(positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(anyLong(), anyString(), anyString()))
                .thenReturn(Optional.empty());
        when(orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(any(), anyList())).thenReturn(List.of());
        when(marketDataService.getCandlesForSymbol(anyString(), anyInt())).thenReturn(List.of());
    }

    private BotConfigurationEntity blockedBot(String market, String symbol) {
        BotConfigurationEntity config = BotConfigurationEntity.builder().id(11L).userId(5L)
                .market(market).symbol(symbol).enabled(true)
                .entriesBlocked(true).entriesBlockedReason("RESTART").build();
        when(configurationRepository.findByEnabledTrue()).thenReturn(List.of(config));
        when(configurationRepository.findById(11L)).thenReturn(Optional.of(config));
        return config;
    }

    /** Like JPA: save() returns a new instance with a bumped version and rejects a stale one. */
    private java.util.concurrent.atomic.AtomicReference<BotConfigurationEntity> versionedStore(BotConfigurationEntity initial) {
        initial.setVersion(0L);
        var stored = new java.util.concurrent.atomic.AtomicReference<>(copyOf(initial));
        when(configurationRepository.findById(11L)).thenAnswer(inv -> Optional.of(copyOf(stored.get())));
        when(configurationRepository.save(any(BotConfigurationEntity.class))).thenAnswer(inv -> {
            BotConfigurationEntity incoming = inv.getArgument(0);
            if (!incoming.getVersion().equals(stored.get().getVersion())) {
                throw new org.springframework.dao.OptimisticLockingFailureException("stale");
            }
            BotConfigurationEntity saved = copyOf(incoming);
            saved.setVersion(incoming.getVersion() + 1);
            stored.set(saved);
            return copyOf(saved);
        });
        return stored;
    }

    private static BotConfigurationEntity copyOf(BotConfigurationEntity source) {
        BotConfigurationEntity copy = new BotConfigurationEntity();
        org.springframework.beans.BeanUtils.copyProperties(source, copy);
        return copy;
    }

    private void stubFreshCandles(double close) {
        long minute = Math.floorDiv(java.time.Instant.now().getEpochSecond(), 60) * 60;
        List<MarketDataService.MarketCandle> candles = new java.util.ArrayList<>();
        for (int i = 60; i >= 1; i--) {
            candles.add(new MarketDataService.MarketCandle(minute - 60L * i, close, close + 1, close - 1, close, 10));
        }
        when(marketDataService.getCandlesForSymbol("BTCUSDT", 500)).thenReturn(candles);
        when(rsiStrategyService.calculateIndicatorValues(any())).thenReturn(new RsiStrategyService.IndicatorValues(40, 90, 10));
        when(marketCatalogService.requireSpotSymbol("BTCUSDT"))
                .thenReturn(new BinanceMarketCatalogService.MarketSymbol("BTCUSDT", "BTC", "USDT"));
        when(orderExecutionService.getAvailableBalance(user, "USDT")).thenReturn(new java.math.BigDecimal("1000"));
    }

    private static void armBuySignal(BotConfigurationEntity config) {
        config.setOversoldDetected(true);
        config.setConfirmationCount(1);
        config.setCurrentConfirmationCount(0);
        config.setEma50Enabled(false);
    }

    private static PositionEntity position(String stop) {
        PositionEntity position = new PositionEntity();
        position.setEntryPrice(new java.math.BigDecimal("100"));
        position.setQuantity(java.math.BigDecimal.ONE);
        position.setStopLossPrice(new java.math.BigDecimal(stop));
        position.setTakeProfitPrice(new java.math.BigDecimal("1000"));
        return position;
    }

    @Test
    void blockedEntryPlacesNoOrderAndDropsTheSignal() {
        BotConfigurationEntity config = stockBot(100);
        armBuySignal(config);
        when(entryLimitService.blockReason(user, "US_STOCKS")).thenReturn(Optional.of("Acil durdurma açık; bot yeni alım yapmıyor."));

        runner.evaluateEnabledBots();

        verifyNoStockOrder();
        assertEquals("Acil durdurma açık; bot yeni alım yapmıyor.", config.getLastError());
        assertFalse(config.getOversoldDetected());
        assertEquals(0, config.getCurrentConfirmationCount());
    }

    @Test
    void pausedBotStillSellsAtStop() {
        stockBot(100);
        stockLedger("OPEN", "5", "5", "150");
        heldAtAlpaca("5");
        when(entryLimitService.blockReason(any(), any())).thenReturn(Optional.of("Acil durdurma açık; bot yeni alım yapmıyor."));

        runner.evaluateEnabledBots();

        verifyStockSell("5");
    }

    /** A running Binance bot holding {@code remaining} BTC in the ledger; price is 100. */
    private BotConfigurationEntity binanceLedger(String status, String remaining, String stop, String free, String total) {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        stubFreshCandles(100);
        PositionEntity position = position(stop);
        position.setStatus(status);
        position.setRemainingQuantity(new java.math.BigDecimal(remaining));
        when(positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(5L, "BTCUSDT", status))
                .thenReturn(Optional.of(position));
        when(orderExecutionService.getBalance(user, "BTC")).thenReturn(new OrderExecutionService.AssetBalance(
                new java.math.BigDecimal(free), new java.math.BigDecimal(total)));
        return config;
    }

    private void verifyBinanceSell(String quantity) {
        verify(orderExecutionService).executeMarketOrder(eq(user), eq("BTCUSDT"), eq("SELL"),
                argThat(sold -> sold.compareTo(new java.math.BigDecimal(quantity)) == 0), any(), isNull(), isNull(), eq("BOT"), any());
    }

    private void verifyNoBinanceOrder() {
        verify(orderExecutionService, never()).executeMarketOrder(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    private void verifyWrittenDownTo(String held) {
        verify(reconciliationService).writeDownExternalSale(any(),
                argThat(left -> left.compareTo(new java.math.BigDecimal(held)) == 0), any());
    }

    @Test
    void coinsSoldByHandCloseTheBinancePosition() {
        binanceLedger("OPEN", "1", "150", "0", "0");

        runner.evaluateEnabledBots();

        verifyWrittenDownTo("0");
        verifyNoBinanceOrder();
    }

    @Test
    void binanceStopSellsWhatIsLeftInTheAccount() {
        binanceLedger("OPEN", "1", "150", "0.4", "0.4");

        runner.evaluateEnabledBots();

        verifyWrittenDownTo("0.4");
        verifyBinanceSell("0.4");
    }

    @Test
    void coinsLockedByTheUsersOrderAreNotWrittenOff() {
        BotConfigurationEntity config = binanceLedger("OPEN", "1", "150", "0.4", "1");

        runner.evaluateEnabledBots();

        verify(reconciliationService, never()).writeDownExternalSale(any(), any(), any());
        verifyBinanceSell("0.4");
        assertTrue(config.getLastError().contains("kilitli"));
    }

    @Test
    void missingFeeIsNotMistakenForASale() {
        binanceLedger("OPEN", "1", "150", "0.999", "0.999");
        when(orderRepository.findOrdersPendingCommissionSync(5L)).thenReturn(List.of(
                OrderEntity.builder().symbol("BTCUSDT").build()));

        runner.evaluateEnabledBots();

        verify(reconciliationService, never()).writeDownExternalSale(any(), any(), any());
        verifyBinanceSell("0.999");
    }

    @Test
    void unsellableRemainderClosesThePosition() {
        BotConfigurationEntity config = binanceLedger("PARTIALLY_CLOSED", "0.00004", "50", "0.00004", "0.00004");
        when(orderExecutionService.isBelowMinimumOrder(eq(user), eq("BTCUSDT"), any(), any())).thenReturn(true);

        runner.evaluateEnabledBots();

        verifyWrittenDownTo("0");
        verifyNoBinanceOrder();
        assertTrue(config.getLastError().contains("hesabında kaldı"));
    }

    @Test
    void smallOpenPositionIsKeptUntilItsExit() {
        binanceLedger("OPEN", "0.05", "50", "0.05", "0.05");
        when(orderExecutionService.isBelowMinimumOrder(eq(user), eq("BTCUSDT"), any(), any())).thenReturn(true);

        runner.evaluateEnabledBots();

        verify(reconciliationService, never()).writeDownExternalSale(any(), any(), any());
    }

    @Test
    void unreadableBalanceDoesNotSuspendTheStop() {
        binanceLedger("OPEN", "1", "150", "1", "1");
        when(orderExecutionService.getBalance(user, "BTC")).thenThrow(new IllegalStateException("timeout"));

        runner.evaluateEnabledBots();

        verifyBinanceSell("1");
    }

    @Test
    void windDownWaitsUntilTheFillIsBooked() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        when(orderRepository.hasUnbookedBotFill(eq(5L), eq("BTCUSDT"), any())).thenReturn(true);

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
    }

    @Test
    void binanceSignalIsUsedUpEvenWhenTheResponseIsLost() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        config.setEntriesBlocked(false);
        stubFreshCandles(100);
        armBuySignal(config);
        var stored = versionedStore(config);
        when(orderExecutionService.executeMarketOrder(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("timeout"));

        runner.evaluateEnabledBots();

        assertFalse(stored.get().getOversoldDetected());
        assertNotNull(stored.get().getLastError());
    }

    @Test
    void ordersPlacedByHandDoNotSuspendTheStop() {
        stockBot(100);
        stockLedger("OPEN", "5", "5", "150");
        heldAtAlpaca("5");
        when(alpacaPaperService.hasOpenOrders("akey", "asecret", "AAPL")).thenReturn(true);
        when(orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(any(), anyList())).thenReturn(List.of(
                OrderEntity.builder().symbol("AAPL").status("NEW").performedBy("USER").build()));

        runner.evaluateEnabledBots();

        verifyStockSell("5");
    }

    @Test
    void ownPendingOrderStillHoldsBackASecondSell() {
        stockBot(100);
        stockLedger("OPEN", "5", "5", "150");
        heldAtAlpaca("5");
        when(orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(any(), anyList())).thenReturn(List.of(
                OrderEntity.builder().symbol("AAPL").status("NEW").performedBy("BOT").build()));

        runner.evaluateEnabledBots();

        verifyNoStockOrder();
    }

    @Test
    void sharesReservedByTheUsersSellOrderAreNotSoldOrWrittenOff() {
        stockBot(100);
        stockLedger("OPEN", "5", "5", "150");
        when(alpacaPaperService.hasOpenOrders("akey", "asecret", "AAPL")).thenReturn(true);
        when(alpacaPaperService.getPosition("akey", "asecret", "AAPL")).thenReturn(new AlpacaPaperService.PaperPosition(
                "AAPL", new java.math.BigDecimal("5"), new java.math.BigDecimal("100"), new java.math.BigDecimal("2")));

        runner.evaluateEnabledBots();

        verifyStockSell("2");
        verify(reconciliationService, never()).writeDownExternalSale(any(), any(), any());
    }

    @Test
    void openOrderPlacedByHandStillHoldsBackABuy() {
        BotConfigurationEntity config = stockBot(100);
        armBuySignal(config);
        when(alpacaPaperService.hasOpenOrders("akey", "asecret", "AAPL")).thenReturn(true);

        runner.evaluateEnabledBots();

        verifyNoStockOrder();
    }

    @Test
    void windDownBlocksNewBuysAndStopsOnceFlat() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");

        runner.evaluateEnabledBots();

        assertFalse(config.getEnabled());
        assertEquals("STOPPED", session.getStatus());
        assertNotNull(session.getStoppedAt());
        verifyNoInteractions(orderExecutionService);
        verify(marketDataService, never()).getCandlesForSymbol(anyString(), anyInt());
    }

    @Test
    void windDownKeepsManagingOpenPosition() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        when(positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(5L, "BTCUSDT", "OPEN"))
                .thenReturn(Optional.of(new PositionEntity()));

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
        assertEquals("RUNNING", session.getStatus());
        verify(marketDataService).getCandlesForSymbol("BTCUSDT", 500);
    }

    @Test
    void windDownWaitsForUnresolvedOrder() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        OrderEntity pending = new OrderEntity();
        pending.setSymbol("BTCUSDT");
        when(orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(any(), anyList())).thenReturn(List.of(pending));

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
        assertEquals("RUNNING", session.getStatus());
    }

    @Test
    void windDownWaitsForAlpacaOpenOrder() {
        BotConfigurationEntity config = blockedBot("US_STOCKS", "AAPL");
        when(alpacaPaperService.hasOpenOrders("akey", "asecret", "AAPL")).thenReturn(true);

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
    }

    @Test
    void runnerActsOnFreshConfigNotTheStaleListCopy() {
        BotConfigurationEntity fresh = blockedBot("BINANCE_SPOT", "BTCUSDT");
        BotConfigurationEntity stale = BotConfigurationEntity.builder().id(11L).userId(5L)
                .market("BINANCE_SPOT").symbol("BTCUSDT").enabled(true).entriesBlocked(false).build();
        when(configurationRepository.findByEnabledTrue()).thenReturn(List.of(stale));

        runner.evaluateEnabledBots();

        assertFalse(fresh.getEnabled());
        verify(marketDataService, never()).getCandlesForSymbol(anyString(), anyInt());
        verify(configurationRepository, never()).save(stale);
    }

    @Test
    void unblockedBotStillBuysOnSignal() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        config.setEntriesBlocked(false);
        armBuySignal(config);
        stubFreshCandles(100);

        runner.evaluateEnabledBots();

        verify(orderExecutionService).executeMarketOrder(eq(user), eq("BTCUSDT"), eq("BUY"), any(), any(), any(), any(), eq("BOT"), any());
    }

    @Test
    void evaluationResultIsPersistedAfterTheFetchTimestampSave() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        config.setEntriesBlocked(false);
        config.setEma50Enabled(false);
        config.setConfirmationCount(2);
        var stored = versionedStore(config);
        stubFreshCandles(100);
        when(rsiStrategyService.calculateIndicatorValues(any())).thenReturn(new RsiStrategyService.IndicatorValues(20, 90, 10));

        runner.evaluateEnabledBots();

        assertEquals(new java.math.BigDecimal("20.00"), stored.get().getLastRsi());
        assertTrue(stored.get().getOversoldDetected());
        assertNotNull(stored.get().getLastProcessedCandleAt());
    }

    private BotConfigurationEntity stockBot(double close) {
        BotConfigurationEntity config = blockedBot("US_STOCKS", "AAPL");
        config.setEntriesBlocked(false);
        stubFreshCandles(close);
        List<AlpacaPaperService.MarketCandle> bars = marketDataService.getCandlesForSymbol("BTCUSDT", 500).stream()
                .map(c -> new AlpacaPaperService.MarketCandle(c.time(), c.open(), c.high(), c.low(), c.close(), c.volume())).toList();
        when(alpacaPaperService.getCandles("akey", "asecret", "AAPL", 500)).thenReturn(bars);
        when(alpacaPaperService.verifyAndGetAccount("akey", "asecret")).thenReturn(new AlpacaPaperService.PaperAccount("id", "ACTIVE",
                "USD", java.math.BigDecimal.TEN, new java.math.BigDecimal("1000"), java.math.BigDecimal.TEN, false, true));
        return config;
    }

    private void stockLedger(String status, String quantity, String remaining, String stop) {
        PositionEntity position = position(stop);
        position.setMarket("US_STOCKS");
        position.setQuantity(new java.math.BigDecimal(quantity));
        position.setRemainingQuantity(new java.math.BigDecimal(remaining));
        when(positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(5L, "AAPL", status))
                .thenReturn(Optional.of(position));
    }

    private void heldAtAlpaca(String quantity) {
        when(alpacaPaperService.getPosition("akey", "asecret", "AAPL")).thenReturn(new AlpacaPaperService.PaperPosition(
                "AAPL", new java.math.BigDecimal(quantity), new java.math.BigDecimal("100")));
    }

    private void verifyStockSell(String quantity) {
        verify(equityOrderService).submit(eq(user), eq("AAPL"), eq("SELL"), eq(new java.math.BigDecimal(quantity)),
                eq("BOT"), isNull(), isNull(), eq(70L), isNull());
    }

    private void verifyNoStockOrder() {
        verify(equityOrderService, never()).submit(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void stockBuyCarriesItsStopEvenWhenTheResponseIsLost() {
        BotConfigurationEntity config = stockBot(100);
        armBuySignal(config);
        var stored = versionedStore(config);
        when(equityOrderService.submit(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("timeout"));

        runner.evaluateEnabledBots();

        verify(equityOrderService).submit(eq(user), eq("AAPL"), eq("BUY"), any(), eq("BOT"),
                argThat(stop -> stop.compareTo(new java.math.BigDecimal("80")) == 0),
                argThat(target -> target.compareTo(new java.math.BigDecimal("130")) == 0), eq(70L), isNull());
        assertFalse(stored.get().getOversoldDetected());
        assertNotNull(stored.get().getLastError());
    }

    @Test
    void stockStopSurvivesPartiallyFilledSell() {
        stockBot(100);
        stockLedger("PARTIALLY_CLOSED", "10", "6", "150");
        heldAtAlpaca("6");

        runner.evaluateEnabledBots();

        verifyStockSell("6");
    }

    @Test
    void botSellsOnlyItsOwnShares() {
        stockBot(100);
        stockLedger("OPEN", "5", "5", "150");
        heldAtAlpaca("12");

        runner.evaluateEnabledBots();

        verifyStockSell("5");
    }

    @Test
    void manuallyHeldStockIsExplainedAndLeftAlone() {
        BotConfigurationEntity config = stockBot(100);
        armBuySignal(config);
        heldAtAlpaca("3");

        runner.evaluateEnabledBots();

        verifyNoStockOrder();
        assertEquals("Hesapta elle alınmış 3 adet AAPL var. Bot bunları satmaz ve bu hissede alım yapmaz.", config.getLastError());
    }

    @Test
    void sharesSoldOutsideTheBotCloseThePosition() {
        stockBot(100);
        stockLedger("OPEN", "5", "5", "150");

        runner.evaluateEnabledBots();

        verify(reconciliationService).writeDownExternalSale(any(), eq(java.math.BigDecimal.ZERO),
                argThat(price -> price.compareTo(new java.math.BigDecimal("100")) == 0));
        verifyNoStockOrder();
    }

    @Test
    void legacyStockPositionIsAdopted() {
        BotConfigurationEntity config = stockBot(100);
        config.setActiveStopLossPrice(new java.math.BigDecimal("90"));
        config.setActiveTakeProfitPrice(new java.math.BigDecimal("120"));
        heldAtAlpaca("4");

        runner.evaluateEnabledBots();

        var adopted = org.mockito.ArgumentCaptor.forClass(PositionEntity.class);
        verify(positionRepository).save(adopted.capture());
        assertEquals("US_STOCKS", adopted.getValue().getMarket());
        assertEquals("OPEN", adopted.getValue().getStatus());
        assertEquals(new java.math.BigDecimal("4"), adopted.getValue().getRemainingQuantity());
        assertEquals(new java.math.BigDecimal("100"), adopted.getValue().getEntryPrice());
        assertEquals(new java.math.BigDecimal("90"), adopted.getValue().getStopLossPrice());
        assertEquals(new java.math.BigDecimal("120"), adopted.getValue().getTakeProfitPrice());
        assertNull(config.getActiveStopLossPrice());
        assertNull(config.getActiveTakeProfitPrice());
    }

    @Test
    void legacyStopWithoutSharesIsCleared() {
        BotConfigurationEntity config = stockBot(100);
        config.setActiveStopLossPrice(new java.math.BigDecimal("90"));

        runner.evaluateEnabledBots();

        verify(positionRepository, never()).save(any());
        assertNull(config.getActiveStopLossPrice());
    }

    @Test
    void blockedBotDoesNotBuyWhenPositionClosesDuringEvaluation() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        armBuySignal(config);
        stubFreshCandles(100);
        when(positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(5L, "BTCUSDT", "OPEN"))
                .thenReturn(Optional.of(position("50")), Optional.empty());

        runner.evaluateEnabledBots();

        verify(orderExecutionService, never()).executeMarketOrder(any(), any(), eq("BUY"), any(), any(), any(), any(), any(), any());
    }

    @Test
    void blockedBotStillExitsAtStopLoss() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        stubFreshCandles(100);
        when(positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(5L, "BTCUSDT", "OPEN"))
                .thenReturn(Optional.of(position("150")));

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
        verify(orderExecutionService).executeMarketOrder(eq(user), eq("BTCUSDT"), eq("SELL"), any(), any(), isNull(), isNull(), eq("BOT"), any());
    }

    @Test
    void partiallyClosedPositionKeepsBlockedBotRunning() {
        BotConfigurationEntity config = blockedBot("BINANCE_SPOT", "BTCUSDT");
        when(positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(5L, "BTCUSDT", "PARTIALLY_CLOSED"))
                .thenReturn(Optional.of(position("50")));

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
    }

    @Test
    void openStockPositionKeepsBlockedBotRunning() {
        BotConfigurationEntity config = blockedBot("US_STOCKS", "AAPL");
        stockLedger("PARTIALLY_CLOSED", "5", "2", "50");

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
    }

    @Test
    void sharesHeldByHandDoNotKeepABlockedBotRunning() {
        BotConfigurationEntity config = blockedBot("US_STOCKS", "AAPL");
        heldAtAlpaca("2");

        runner.evaluateEnabledBots();

        assertFalse(config.getEnabled());
    }

    @Test
    void flatCheckFailureLeavesBotRunningAndRecordsError() {
        BotConfigurationEntity config = blockedBot("US_STOCKS", "AAPL");
        when(alpacaPaperService.hasOpenOrders("akey", "asecret", "AAPL")).thenThrow(new IllegalStateException("Alpaca down"));

        runner.evaluateEnabledBots();

        assertTrue(config.getEnabled());
        assertEquals("Alpaca down", config.getLastError());
    }
}
