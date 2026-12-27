
package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.*;
import com.tradeBot.trader.repository.*;
import com.tradeBot.trader.strategy.RsiStrategyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.ta4j.core.BarSeries;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StrategyStressTest {

    @Mock
    private OrderExecutionService orderExecutionService;

    @Mock
    private PositionRepository positionRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PositionReconciliationService reconciliationService;

    @Mock
    private DistributedStrategyLockService distributedStrategyLockService;

    @Mock
    private BotConfigurationRepository configurationRepository;

    @Mock
    private BarSeries mockSeries;

    @Spy
    @InjectMocks
    private RsiStrategyService strategyService;

    private UserEntity user;
    private BarSeries series;

    @BeforeEach
    void setUp() {

        user = new UserEntity();
        user.setId(1L);
        user.setUsername("stress_user");

        lenient().when(mockSeries.getBarCount()).thenReturn(60);
        lenient().when(mockSeries.getEndIndex()).thenReturn(59);

        series = mockSeries;

        lenient().doReturn(
                new RsiStrategyService.IndicatorValues(50.0, 100.0, 2.0)
        ).when(strategyService).calculateIndicatorValues(any());
    }

    private void mockLockSuccess() {

        lenient().when(
                distributedStrategyLockService.executeWithLock(
                        anyLong(),
                        any()
                )
        ).thenAnswer(invocation -> {

            Object action = invocation.getArgument(1);

            if (action instanceof Runnable runnable) {
                runnable.run();
                return null;
            }

            if (action instanceof Callable<?> callable) {
                return callable.call();
            }

            if (action instanceof java.util.function.Supplier<?> supplier) {
                return supplier.get();
            }

            return null;
        });
    }

    private void mockEmptyDatabaseState() {

        lenient().when(
                positionRepository.findByUserIdAndSymbol(
                        anyLong(),
                        anyString()
                )
        ).thenReturn(Collections.emptyList());

        lenient().when(
                orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(
                        any(),
                        any()
                )
        ).thenReturn(Collections.emptyList());
    }

    private void mockBuyPrerequisites() {

        mockEmptyDatabaseState();

        lenient().when(
                orderExecutionService.getAvailableBalance(
                        any(),
                        eq("USDT")
                )
        ).thenReturn(new BigDecimal("1000.0"));

        lenient().when(
                orderExecutionService.getSymbolRules(
                        any(),
                        anyString()
                )
        ).thenReturn(new OrderExecutionService.SymbolRules(
                new BigDecimal("0.0001"),
                new BigDecimal("0.001"),
                new BigDecimal("0.0001"),
                new BigDecimal("0.001"),
                new BigDecimal("10.0")
        ));

        // Mock sonucu null olmasın.
        // Testte yuvarlama davranışını değil, strateji akışını test ediyoruz.
        lenient().when(
                orderExecutionService.roundQuantityDown(
                        any(BigDecimal.class),
                        any(BigDecimal.class)
                )
        ).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    @DisplayName("Security: Handle NaN or Infinite prices gracefully")
    void testInvalidPriceHandling() {

        mockLockSuccess();

        assertDoesNotThrow(() ->
                strategyService.evaluate(user, series, Double.NaN)
        );

        assertDoesNotThrow(() ->
                strategyService.evaluate(
                        user,
                        series,
                        Double.POSITIVE_INFINITY
                )
        );

        assertDoesNotThrow(() ->
                strategyService.evaluate(user, series, -100.0)
        );

        verify(
                orderExecutionService,
                never()
        ).executeMarketOrder(
                any(),
                anyString(),
                anyString(),
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    @DisplayName("Stability: Recovery from API failure during BUY")
    void testApiFailureRecovery() {

        mockLockSuccess();
        mockBuyPrerequisites();

        // İlk değerlendirme: RSI aşırı satım bölgesinde.
        doReturn(
                new RsiStrategyService.IndicatorValues(
                        20.0,
                        100.0,
                        2.0
                )
        ).when(strategyService).calculateIndicatorValues(any());

        strategyService.evaluate(user, series, 100.0);

        // İkinci aşama: BUY sinyali.
        doReturn(
                new RsiStrategyService.IndicatorValues(
                        36.0,
                        100.0,
                        2.0
                )
        ).when(strategyService).calculateIndicatorValues(any());

        when(
                orderExecutionService.executeMarketOrder(
                        any(),
                        anyString(),
                        anyString(),
                        any(),
                        any(),
                        any(),
                        any()
                )
        ).thenThrow(new RuntimeException("Binance API Down"));

        // İlk onay.
        assertDoesNotThrow(() ->
                strategyService.evaluate(user, series, 105.0)
        );

        // İkinci onay: emir gönderimi denenmeli.
        assertDoesNotThrow(() ->
                strategyService.evaluate(user, series, 105.0)
        );

        verify(
                orderExecutionService,
                times(1)
        ).executeMarketOrder(
                any(),
                anyString(),
                anyString(),
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    @DisplayName("Concurrency: Multiple simultaneous evaluations should not double-buy")
    void testConcurrentEvaluations() throws InterruptedException {

        mockLockSuccess();
        mockBuyPrerequisites();

        // İlk olarak oversold durumu oluştur.
        doReturn(
                new RsiStrategyService.IndicatorValues(
                        20.0,
                        100.0,
                        2.0
                )
        ).when(strategyService).calculateIndicatorValues(any());

        strategyService.evaluate(user, series, 100.0);

        // Ardından BUY sinyali oluştur.
        doReturn(
                new RsiStrategyService.IndicatorValues(
                        36.0,
                        100.0,
                        2.0
                )
        ).when(strategyService).calculateIndicatorValues(any());

        when(
                orderExecutionService.executeMarketOrder(
                        any(),
                        anyString(),
                        anyString(),
                        any(),
                        any(),
                        any(),
                        any()
                )
        ).thenAnswer(invocation -> {

            Thread.sleep(50);

            return new OrderExecutionService.OrderResult(
                    "ord123",
                    "FILLED",
                    new BigDecimal("0.1"),
                    new BigDecimal("0.1"),
                    new BigDecimal("10.0"),
                    new BigDecimal("100.0"),
                    BigDecimal.ZERO,
                    "BNB"
            );
        });

        int threadCount = 5;

        ExecutorService executor =
                Executors.newFixedThreadPool(threadCount);

        CountDownLatch latch =
                new CountDownLatch(threadCount);

        try {

            for (int i = 0; i < threadCount; i++) {

                executor.submit(() -> {

                    try {

                        strategyService.evaluate(
                                user,
                                series,
                                110.0
                        );

                    } finally {

                        latch.countDown();
                    }
                });
            }

            assertTrue(
                    latch.await(5, TimeUnit.SECONDS),
                    "Threads did not finish within timeout."
            );

        } finally {

            executor.shutdownNow();
        }

        verify(
                orderExecutionService,
                times(1)
        ).executeMarketOrder(
                any(),
                anyString(),
                anyString(),
                any(),
                any(),
                any(),
                any()
        );
    }
}
