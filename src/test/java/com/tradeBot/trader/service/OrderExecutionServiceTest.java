package com.tradeBot.trader.service;

import com.binance.connector.client.SpotClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeBot.trader.config.BinanceClientFactory;
import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.BotSessionRepository;
import com.tradeBot.trader.repository.CommissionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.TradeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderExecutionServiceTest {

    @Mock
    private BinanceClientFactory binanceClientFactory;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CommissionRepository commissionRepository;

    @Mock
    private TradeRepository tradeRepository;

    @Mock
    private BotSessionRepository botSessionRepository;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private SpotClient spotClient;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private UserEntity user;

    @InjectMocks
    private OrderExecutionService service;

    private static final String SYMBOL = "BTCUSDT";

    private static final BigDecimal REFERENCE_PRICE =
            new BigDecimal("50000");

    @BeforeEach
    void setUp() throws Exception {

        lenient().when(user.getId()).thenReturn(1L);
        lenient().when(user.getUsername()).thenReturn("test-user");
        lenient().when(user.getBinanceApiKey()).thenReturn("test-api-key");
        lenient().when(user.getBinanceApiSecret()).thenReturn("test-api-secret");

        lenient().when(binanceClientFactory.getClientForUser(user))
                .thenReturn(spotClient);

        lenient().when(
                orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(
                        eq(user), anyList()
                )
        ).thenReturn(List.of());

        lenient().when(
                botSessionRepository.findTopByUserIdAndStatusOrderByCreatedAtDesc(
                        1L, "RUNNING"
                )
        ).thenReturn(Optional.empty());

        lenient().when(orderRepository.save(any(OrderEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Gerçek JSON parse işlemini kullan.
        lenient().doAnswer(invocation -> {
            String json = invocation.getArgument(0, String.class);
            return new ObjectMapper().readTree(json);
        }).when(objectMapper).readTree(org.mockito.ArgumentMatchers.anyString());
    }

    // ---------------------------------------------------------
    // VALIDATION
    // ---------------------------------------------------------

    @Test
    void rejectsNullUser() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        null,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                )
        );

        verifyNoInteractions(binanceClientFactory);
    }

    @Test
    void rejectsUserWithoutCredentials() {

        when(user.getBinanceApiKey()).thenReturn(null);

        assertThrows(
                IllegalStateException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                )
        );

        verifyNoInteractions(binanceClientFactory);
    }

    @Test
    void rejectsInvalidSymbol() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        " ",
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                )
        );
    }

    @Test
    void rejectsInvalidSide() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "HOLD",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                )
        );
    }

    @Test
    void rejectsZeroOrNegativeQuantity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user, SYMBOL, "BUY",
                        BigDecimal.ZERO, REFERENCE_PRICE
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user, SYMBOL, "BUY",
                        new BigDecimal("-1"), REFERENCE_PRICE
                )
        );
    }

    @Test
    void rejectsInvalidReferencePrice() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user, SYMBOL, "BUY",
                        new BigDecimal("0.01"), BigDecimal.ZERO
                )
        );
    }

    @Test
    void rejectsInvalidBuyStopLoss() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE,
                        REFERENCE_PRICE,
                        null
                )
        );
    }

    @Test
    void rejectsInvalidBuyTakeProfit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE,
                        null,
                        REFERENCE_PRICE
                )
        );
    }

    @Test
    void rejectsInvalidSellStopLoss() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "SELL",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE,
                        new BigDecimal("49000"),
                        null
                )
        );
    }

    @Test
    void rejectsInvalidSellTakeProfit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "SELL",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE,
                        null,
                        new BigDecimal("51000")
                )
        );
    }

    // ---------------------------------------------------------
    // QUANTITY ROUNDING
    // ---------------------------------------------------------

    @Test
    void roundsQuantityDownCorrectly() {

        BigDecimal result = service.roundQuantityDown(
                new BigDecimal("0.012345"),
                new BigDecimal("0.001")
        );

        assertEquals(
                0,
                new BigDecimal("0.012").compareTo(result)
        );
    }

    @Test
    void rejectsZeroQuantityDuringRounding() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.roundQuantityDown(
                        BigDecimal.ZERO,
                        new BigDecimal("0.001")
                )
        );
    }

    @Test
    void rejectsNegativeStepSize() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.roundQuantityDown(
                        BigDecimal.ONE,
                        new BigDecimal("-0.001")
                )
        );
    }

    @Test
    void rejectsNullRoundingParameters() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.roundQuantityDown(
                        null,
                        new BigDecimal("0.001")
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.roundQuantityDown(
                        BigDecimal.ONE,
                        null
                )
        );
    }

    // ---------------------------------------------------------
    // SYMBOL RULES
    // ---------------------------------------------------------

    @Test
    void loadsSymbolRulesCorrectly() {

        mockSymbolRules();

        OrderExecutionService.SymbolRules rules =
                service.getSymbolRules(user, SYMBOL);

        assertEquals(
                0,
                new BigDecimal("0.0001").compareTo(rules.lotStepSize())
        );

        assertEquals(
                0,
                new BigDecimal("0.001").compareTo(rules.lotMinQty())
        );

        assertEquals(
                0,
                new BigDecimal("0.0001").compareTo(rules.marketStepSize())
        );

        assertEquals(
                0,
                new BigDecimal("0.001").compareTo(rules.marketMinQty())
        );

        assertEquals(
                0,
                new BigDecimal("10").compareTo(rules.minNotional())
        );
    }

    @Test
    void cachesSymbolRules() {

        mockSymbolRules();

        service.getSymbolRules(user, SYMBOL);
        service.getSymbolRules(user, SYMBOL);

        verify(spotClient.createMarket(), times(1))
                .exchangeInfo(anyMap());
    }

    @Test
    void normalizesSymbolBeforeLoadingRules() {

        mockSymbolRules();

        service.getSymbolRules(user, " btcusdt ");

        ArgumentCaptor<Map<String, Object>> captor =
                ArgumentCaptor.forClass(Map.class);

        verify(spotClient.createMarket())
                .exchangeInfo(captor.capture());

        assertEquals("BTCUSDT", captor.getValue().get("symbol"));
    }

    @Test
    void rejectsMissingSymbolRules() {

        when(spotClient.createMarket().exchangeInfo(anyMap()))
                .thenReturn("{\"symbols\":[]}");

        assertThrows(
                IllegalStateException.class,
                () -> service.getSymbolRules(user, SYMBOL)
        );
    }

    @Test
    void rejectsMissingLotSizeFilter() {

        when(spotClient.createMarket().exchangeInfo(anyMap()))
                .thenReturn("""
                        {
                          "symbols": [{
                            "filters": []
                          }]
                        }
                        """);

        assertThrows(
                IllegalStateException.class,
                () -> service.getSymbolRules(user, SYMBOL)
        );
    }

    @Test
    void rejectsBlankSymbolRulesRequest() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getSymbolRules(user, " ")
        );
    }

    // ---------------------------------------------------------
    // ORDER FILTERS
    // ---------------------------------------------------------

    @Test
    void rejectsQuantityBelowMinimumMarketQuantity() {

        mockSymbolRules();

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.0005"),
                        REFERENCE_PRICE
                )
        );

        verify(orderRepository, never()).save(any());
        verify(spotClient.createTrade(), never()).newOrder(anyMap());
    }

    @Test
    void rejectsOrderBelowMinimumNotional() {

        mockSymbolRules();

        assertThrows(
                IllegalArgumentException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.001"),
                        new BigDecimal("1000")
                )
        );

        verify(orderRepository, never()).save(any());
        verify(spotClient.createTrade(), never()).newOrder(anyMap());
    }

    // ---------------------------------------------------------
    // IDEMPOTENCY
    // ---------------------------------------------------------

    @Test
    void rejectsNewOrderWhenUnresolvedOrderExists() {

        mockSymbolRules();

        OrderEntity unresolvedOrder = mock(OrderEntity.class);

        lenient().when(unresolvedOrder.getSymbol())
                .thenReturn(SYMBOL);

        lenient().when(
                orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(
                        eq(user), anyList()
                )
        ).thenReturn(List.of(unresolvedOrder));

        assertThrows(
                IllegalStateException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                )
        );

        verify(orderRepository, never()).save(any());
        verify(spotClient.createTrade(), never()).newOrder(anyMap());
    }

    // ---------------------------------------------------------
    // SUCCESSFUL ORDER
    // ---------------------------------------------------------

    @Test
    void submitsMarketOrderAndProcessesResponse() {

        mockSymbolRules();

        when(spotClient.createTrade().newOrder(anyMap()))
                .thenReturn("""
                        {
                          "orderId": 12345,
                          "status": "FILLED",
                          "executedQty": "0.01",
                          "cummulativeQuoteQty": "500"
                        }
                        """);

        when(spotClient.createTrade().myTrades(anyMap()))
                .thenReturn("[]");

        OrderExecutionService.OrderResult result =
                service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                );

        assertEquals("12345", result.orderId());
        assertEquals("FILLED", result.status());

        assertEquals(
                0,
                new BigDecimal("0.01").compareTo(result.executedQuantity())
        );

        assertEquals(
                0,
                new BigDecimal("500").compareTo(
                        result.cumulativeQuoteQuantity()
                )
        );

        assertEquals(
                0,
                new BigDecimal("50000").compareTo(result.averagePrice())
        );

        verify(spotClient.createTrade(), times(1))
                .newOrder(anyMap());
    }



    @Test
    void persistsOrderIntentBeforeSubmittingToBinance() {

        mockSymbolRules();

        List<String> savedStatuses = new java.util.ArrayList<>();

        // Entity'nin değişebilen referansını değil, kayıt anındaki
        // status değerini sakla.
        doAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            savedStatuses.add(order.getStatus());
            return order;
        }).when(orderRepository).save(any(OrderEntity.class));

        when(spotClient.createTrade().newOrder(anyMap()))
                .thenReturn("""
                    {
                      "orderId": 12345,
                      "status": "NEW",
                      "executedQty": "0",
                      "cummulativeQuoteQty": "0"
                    }
                    """);

        when(spotClient.createTrade().myTrades(anyMap()))
                .thenReturn("[]");

        service.executeMarketOrder(
                user,
                SYMBOL,
                "BUY",
                new BigDecimal("0.01"),
                REFERENCE_PRICE
        );

        // Kayıt anındaki durumları kontrol et.
        assertTrue(
                savedStatuses.contains("PENDING"),
                "Binance çağrısından önce PENDING kaydı oluşturulmalı"
        );

        assertTrue(
                savedStatuses.contains("NEW"),
                "Binance yanıtından sonra emir NEW durumuna güncellenmeli"
        );

        verify(spotClient.createTrade(), times(1))
                .newOrder(anyMap());
    }



    // ---------------------------------------------------------
    // API TIMEOUT / UNKNOWN RESULT
    // ---------------------------------------------------------

    @Test
    void queriesOrderAfterSubmissionTimeoutWithoutResubmitting() {

        mockSymbolRules();

        when(spotClient.createTrade().newOrder(anyMap()))
                .thenThrow(new RuntimeException("Simulated timeout"));

        when(spotClient.createTrade().getOrder(anyMap()))
                .thenReturn("""
                        {
                          "orderId": 12345,
                          "status": "NEW",
                          "executedQty": "0",
                          "cummulativeQuoteQty": "0"
                        }
                        """);

        when(spotClient.createTrade().myTrades(anyMap()))
                .thenReturn("[]");

        OrderExecutionService.OrderResult result =
                service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                );

        assertEquals("12345", result.orderId());
        assertEquals("NEW", result.status());

        verify(spotClient.createTrade(), times(1))
                .newOrder(anyMap());

        verify(spotClient.createTrade(), times(1))
                .getOrder(anyMap());
    }

    @Test
    void keepsOrderPendingWhenSubmissionAndStatusQueryFail() {

        mockSymbolRules();

        when(spotClient.createTrade().newOrder(anyMap()))
                .thenThrow(new RuntimeException("Simulated timeout"));

        when(spotClient.createTrade().getOrder(anyMap()))
                .thenThrow(new RuntimeException("Query failed"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> service.executeMarketOrder(
                        user,
                        SYMBOL,
                        "BUY",
                        new BigDecimal("0.01"),
                        REFERENCE_PRICE
                )
        );

        assertTrue(exception.getMessage().contains("NOT resubmitted"));
        assertTrue(exception.getMessage().contains("clientOrderId="));

        verify(spotClient.createTrade(), times(1))
                .newOrder(anyMap());

        verify(spotClient.createTrade(), times(1))
                .getOrder(anyMap());

        ArgumentCaptor<OrderEntity> captor =
                ArgumentCaptor.forClass(OrderEntity.class);

        verify(orderRepository, atLeastOnce()).save(captor.capture());

        assertEquals(
                "PENDING",
                captor.getAllValues().get(0).getStatus()
        );
    }

    // ---------------------------------------------------------
    // REJECTED ORDERS
    // ---------------------------------------------------------

    private static final com.binance.connector.client.exceptions.BinanceClientException INSUFFICIENT =
            new com.binance.connector.client.exceptions.BinanceClientException("{}", "Account has insufficient balance.", 400, -2010);
    private static final com.binance.connector.client.exceptions.BinanceClientException NO_SUCH_ORDER =
            new com.binance.connector.client.exceptions.BinanceClientException("{}", "Order does not exist.", 400, -2013);

    private OrderEntity submitAndCaptureOrder(RuntimeException submitError, RuntimeException queryError,
                                              Class<? extends RuntimeException> expected) {
        mockSymbolRules();
        when(spotClient.createTrade().newOrder(anyMap())).thenThrow(submitError);
        when(spotClient.createTrade().getOrder(anyMap())).thenThrow(queryError);

        assertThrows(expected, () -> service.executeMarketOrder(
                user, SYMBOL, "SELL", new BigDecimal("0.01"), REFERENCE_PRICE));

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository, atLeastOnce()).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void orderRefusedByBinanceDoesNotStayPending() {
        assertEquals("REJECTED", submitAndCaptureOrder(INSUFFICIENT, NO_SUCH_ORDER, IllegalArgumentException.class).getStatus());
    }

    @Test
    void refusedOrderStaysPendingWhileItsAbsenceIsUnconfirmed() {
        assertEquals("PENDING", submitAndCaptureOrder(INSUFFICIENT, new RuntimeException("timeout"),
                IllegalStateException.class).getStatus());
    }

    @Test
    void timeoutStaysPendingEvenWhenTheOrderIsNotVisibleYet() {
        assertEquals("PENDING", submitAndCaptureOrder(new RuntimeException("timeout"), NO_SUCH_ORDER,
                IllegalStateException.class).getStatus());
    }

    @Test
    void unknownExecutionStatusIsNotARejection() {
        var unknown = new com.binance.connector.client.exceptions.BinanceClientException("{}", "Execution status unknown.", 408, -1007);
        assertEquals("PENDING", submitAndCaptureOrder(unknown, NO_SUCH_ORDER, IllegalStateException.class).getStatus());
    }

    private OrderEntity reconcileMissingOrder(int ageMinutes, String binanceOrderId, RuntimeException queryError) {
        OrderEntity order = OrderEntity.builder().id(3L).user(user).symbol(SYMBOL).side("SELL").status("PENDING")
                .clientOrderId("client-1").orderId(binanceOrderId).requestedQuantity(BigDecimal.ONE)
                .createdAt(java.time.OffsetDateTime.now().minusMinutes(ageMinutes)).build();
        when(orderRepository.findByUserAndMarketAndStatusInOrderByCreatedAtAsc(eq(user), eq("BINANCE_SPOT"), anyList()))
                .thenReturn(List.of(order));
        when(spotClient.createTrade().getOrder(anyMap())).thenThrow(queryError);
        service.reconcilePendingOrders(user);
        return order;
    }

    @Test
    void orderThatNeverReachedBinanceIsClosedAfterTheGracePeriod() {
        assertEquals("REJECTED", reconcileMissingOrder(3, null, NO_SUCH_ORDER).getStatus());
    }

    @Test
    void freshMissingOrderIsNotClosedYet() {
        assertEquals("PENDING", reconcileMissingOrder(0, null, NO_SUCH_ORDER).getStatus());
    }

    @Test
    void outageIsNeverTreatedAsMissing() {
        assertEquals("PENDING", reconcileMissingOrder(60, null, new RuntimeException("timeout")).getStatus());
    }

    @Test
    void orderKnownToBinanceIsNeverTreatedAsMissing() {
        assertEquals("PENDING", reconcileMissingOrder(60, "12345", NO_SUCH_ORDER).getStatus());
    }

    @Test
    void retryingARejectedManualOrderReportsTheRejection() {
        String key = "3f2b8c1e-7a54-4d1b-9c55-0a1b2c3d4e5f";
        when(orderRepository.findByUserAndClientOrderId(user, key)).thenReturn(Optional.of(OrderEntity.builder()
                .symbol(SYMBOL).side("SELL").performedBy("USER").status("REJECTED").build()));

        assertThrows(IllegalArgumentException.class, () -> service.findExistingManualOrder(user, SYMBOL, "SELL", key));
    }

    @Test
    void totalBalanceIncludesCoinsLockedInOpenOrders() {
        when(spotClient.createTrade().account(anyMap()))
                .thenReturn("{\"balances\":[{\"asset\":\"BTC\",\"free\":\"0.3\",\"locked\":\"0.2\"}]}");

        var balance = service.getBalance(user, "BTC");

        assertEquals(new BigDecimal("0.3"), balance.free());
        assertEquals(new BigDecimal("0.5"), balance.total());
    }

    @Test
    void recognisesQuantitiesTooSmallToSell() {
        mockSymbolRules();

        assertTrue(service.isBelowMinimumOrder(user, SYMBOL, new BigDecimal("0.0009"), REFERENCE_PRICE));
        assertTrue(service.isBelowMinimumOrder(user, SYMBOL, new BigDecimal("0.001"), new BigDecimal("9000")));
        assertFalse(service.isBelowMinimumOrder(user, SYMBOL, new BigDecimal("0.001"), new BigDecimal("10000")));
        assertTrue(service.isBelowMinimumOrder(user, SYMBOL, BigDecimal.ZERO, REFERENCE_PRICE));
    }

    // ---------------------------------------------------------
    // HELPERS
    // ---------------------------------------------------------

    private void mockSymbolRules() {

        when(spotClient.createMarket().exchangeInfo(anyMap()))
                .thenReturn("""
                        {
                          "symbols": [{
                            "symbol": "BTCUSDT",
                            "filters": [
                              {
                                "filterType": "LOT_SIZE",
                                "stepSize": "0.0001",
                                "minQty": "0.001"
                              },
                              {
                                "filterType": "MARKET_LOT_SIZE",
                                "stepSize": "0.0001",
                                "minQty": "0.001"
                              },
                              {
                                "filterType": "MIN_NOTIONAL",
                                "minNotional": "10",
                                "applyToMarket": true
                              }
                            ]
                          }]
                        }
                        """);
    }
}
