
package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.CommissionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.repository.TradeRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PartialFillReconciliationTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PositionRepository positionRepository;

    @Mock
    private CommissionRepository commissionRepository;

    @Mock
    private TradeRepository tradeRepository;

    @Mock
    private CommissionValuationService commissionValuationService;

    @InjectMocks
    private PositionReconciliationService reconciliationService;

    private UserEntity user;
    private OrderEntity order;
    private PositionEntity position;

    @BeforeEach
    void setUp() {
        user = new UserEntity();
        user.setId(1L);

        order = OrderEntity.builder()
                .id(10L)
                .user(user)
                .symbol("BTCUSDT")
                .orderId("BINANCE-100")
                .clientOrderId("CLIENT-100")
                .side("BUY")
                .type("MARKET")
                .status("PARTIALLY_FILLED")
                .quantity(bd("0.010"))
                .requestedQuantity(bd("0.020"))
                .cumulativeQuoteQty(bd("1000"))
                .processedExecutedQuantity(BigDecimal.ZERO)
                .processedQuoteQuantity(BigDecimal.ZERO)
                .processedBtcCommissionAmount(BigDecimal.ZERO)
                .processedUsdtCommissionAmount(BigDecimal.ZERO)
                .commissionSyncStatus("SYNCED")
                .build();

        position = PositionEntity.builder()
                .userId(1L)
                .symbol("BTCUSDT")
                .side("BUY")
                .status("OPEN")
                .quantity(bd("0.010"))
                .remainingQuantity(bd("0.010"))
                .entryPrice(bd("100000"))
                .sourceOrderDbId(10L)
                .build();

        position.setId(20L);

        lenient().when(commissionRepository.findByOrder_Id(anyLong()))
                .thenReturn(Collections.emptyList());

        lenient().when(commissionRepository
                        .existsUnresolvedThirdAssetCommissionForPosition(anyLong()))
                .thenReturn(false);

        lenient().when(positionRepository.findByIdForUpdate(anyLong()))
                .thenAnswer(invocation ->
                        Optional.of(position));

        lenient().when(positionRepository.save(any(PositionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        lenient().when(orderRepository.save(any(OrderEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        lenient().when(orderRepository.findByUserAndSymbolOrderByCreatedAtAsc(
                        any(UserEntity.class), anyString()))
                .thenReturn(Collections.emptyList());
    }

    @Test
    void rejectsNullUser() {
        assertThrows(
                IllegalArgumentException.class,
                () -> reconciliationService.reconcileUserPositions(null)
        );
    }

    @Test
    void rejectsUserWithoutId() {
        UserEntity invalidUser = new UserEntity();

        assertThrows(
                IllegalArgumentException.class,
                () -> reconciliationService.reconcileUserPositions(invalidUser)
        );
    }

    @Test
    void newPositionInheritsOrderMarket() {
        order.setMarket("US_STOCKS");
        order.setSymbol("AAPL");
        when(orderRepository.findUnprocessedBotOrders(1L)).thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        when(positionRepository.findByUserIdAndSymbol(1L, "AAPL")).thenReturn(Collections.emptyList());

        reconciliationService.reconcileUserPositions(user);

        assertEquals("US_STOCKS", order.getPosition().getMarket());
    }

    @Test
    void fillsOfOrdersThatEndedEarlyAreStillPickedUp() throws Exception {
        String query = OrderRepository.class.getMethod("findUnprocessedBotOrders", Long.class)
                .getAnnotation(org.springframework.data.jpa.repository.Query.class).value();

        for (String status : List.of("CANCELED", "EXPIRED", "EXPIRED_IN_MATCH")) {
            assertTrue(query.contains("'" + status + "'"), status);
        }
    }

    @Test
    void endedOrderThatNoLongerFitsDoesNotBlockTheOthers() {
        OrderEntity orphanSell = OrderEntity.builder().id(9L).user(user).symbol("ETHUSDT").side("SELL").type("MARKET")
                .status("CANCELED").quantity(bd("1")).cumulativeQuoteQty(bd("10")).commissionSyncStatus("SYNCED").build();
        when(orderRepository.findUnprocessedBotOrders(1L)).thenReturn(List.of(orphanSell, order));
        when(orderRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(orphanSell));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        when(positionRepository.findOpenPositionsForUpdate(1L, "ETHUSDT")).thenReturn(Collections.emptyList());
        when(positionRepository.findByUserIdAndSymbol(1L, "BTCUSDT")).thenReturn(Collections.emptyList());

        assertEquals(1, reconciliationService.reconcileUserPositions(user));
        assertNotNull(order.getPosition());
    }

    @Test
    void externalSaleBooksProfitAtGivenPrice() {
        position.setQuantity(bd("5"));
        position.setRemainingQuantity(bd("5"));
        position.setEntryPrice(bd("100"));

        reconciliationService.writeDownExternalSale(position, bd("2"), bd("110"));

        assertEquals(0, bd("2").compareTo(position.getRemainingQuantity()));
        assertEquals(0, bd("30").compareTo(position.getRealizedNetPnl()));
        assertEquals("PARTIALLY_CLOSED", position.getStatus());

        reconciliationService.writeDownExternalSale(position, BigDecimal.ZERO, bd("110"));

        assertEquals("CLOSED", position.getStatus());
        assertNotNull(position.getClosedAt());
        assertEquals(0, bd("50").compareTo(position.getRealizedNetPnl()));
    }

    @Test
    void createsPositionFromFirstPartialBuyFill() {
        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        when(positionRepository.findByUserIdAndSymbol(1L, "BTCUSDT"))
                .thenReturn(Collections.emptyList());

        when(positionRepository.findOpenPositionsForUpdate(1L, "BTCUSDT"))
                .thenReturn(Collections.emptyList());

        when(positionRepository.save(any(PositionEntity.class)))
                .thenAnswer(invocation -> {
                    PositionEntity saved = invocation.getArgument(0);
                    saved.setId(20L);
                    return saved;
                });

        int processed = reconciliationService.reconcileUserPositions(user);

        assertEquals(1, processed);

        assertEquals(
                0,
                order.getProcessedExecutedQuantity().compareTo(bd("0.010"))
        );

        assertEquals(
                0,
                order.getProcessedQuoteQuantity().compareTo(bd("1000"))
        );

        assertNotNull(order.getPosition());
        assertEquals(20L, order.getPosition().getId());

        verify(positionRepository, times(2)).save(any(PositionEntity.class));
    }

    @Test
    void processesOnlyNewQuantityWhenPartialFillIncreases() {
        order.setPosition(position);

        order.setQuantity(bd("0.015"));
        order.setCumulativeQuoteQty(bd("1530"));

        order.setProcessedExecutedQuantity(bd("0.010"));
        order.setProcessedQuoteQuantity(bd("1000"));

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        when(positionRepository.findByIdForUpdate(20L))
                .thenReturn(Optional.of(position));

        int processed = reconciliationService.reconcileUserPositions(user);

        assertEquals(1, processed);

        // Önceki miktar + yalnızca yeni 0.005 BTC
        assertEquals(0, position.getQuantity().compareTo(bd("0.015")));
        assertEquals(0, position.getRemainingQuantity().compareTo(bd("0.015")));

        // (1000 + 530) / 0.015
        assertEquals(
                0,
                position.getEntryPrice().compareTo(
                        bd("102000")
                )
        );

        assertEquals(
                0,
                order.getProcessedExecutedQuantity().compareTo(bd("0.015"))
        );

        assertEquals(
                0,
                order.getProcessedQuoteQuantity().compareTo(bd("1530"))
        );
    }

    @Test
    void doesNotApplySamePartialFillTwice() {
        order.setPosition(position);

        order.setProcessedExecutedQuantity(bd("0.010"));
        order.setProcessedQuoteQuantity(bd("1000"));

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        int processed = reconciliationService.reconcileUserPositions(user);

        assertEquals(0, processed);

        assertEquals(0, position.getQuantity().compareTo(bd("0.010")));
        assertEquals(0, position.getRemainingQuantity().compareTo(bd("0.010")));

        verify(positionRepository, never()).save(any(PositionEntity.class));
    }

    @Test
    void rejectsDecreasedExecutedQuantity() {
        order.setProcessedExecutedQuantity(bd("0.015"));
        order.setQuantity(bd("0.010"));

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        assertThrows(
                IllegalStateException.class,
                () -> reconciliationService.reconcileUserPositions(user)
        );
    }

    @Test
    void rejectsDecreasedCumulativeQuote() {
        order.setProcessedExecutedQuantity(bd("0.010"));
        order.setProcessedQuoteQuantity(bd("1100"));

        order.setQuantity(bd("0.010"));
        order.setCumulativeQuoteQty(bd("1000"));

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        assertThrows(
                IllegalStateException.class,
                () -> reconciliationService.reconcileUserPositions(user)
        );
    }

    @Test
    void skipsOrderWhenLockCannotBeAcquired() {
        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.empty());

        int processed = reconciliationService.reconcileUserPositions(user);

        assertEquals(0, processed);

        verify(positionRepository, never()).save(any(PositionEntity.class));
    }

    @Test
    void skipsOrderBelongingToAnotherUser() {
        UserEntity anotherUser = new UserEntity();
        anotherUser.setId(2L);

        order.setUser(anotherUser);

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        int processed = reconciliationService.reconcileUserPositions(user);

        assertEquals(0, processed);

        verify(positionRepository, never()).save(any(PositionEntity.class));
    }

    @Test
    void rejectsUnsupportedOrderSide() {
        order.setSide("UNKNOWN");

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        assertThrows(
                IllegalStateException.class,
                () -> reconciliationService.reconcileUserPositions(user)
        );
    }

    @Test
    void appliesPartialSellAndUpdatesRemainingQuantity() {
        order.setSide("SELL");
        order.setQuantity(bd("0.004"));
        order.setCumulativeQuoteQty(bd("440"));

        order.setProcessedExecutedQuantity(BigDecimal.ZERO);
        order.setProcessedQuoteQuantity(BigDecimal.ZERO);
        order.setPosition(position);

        position.setQuantity(bd("0.010"));
        position.setRemainingQuantity(bd("0.010"));
        position.setEntryPrice(bd("100000"));

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        when(positionRepository.findByIdForUpdate(20L))
                .thenReturn(Optional.of(position));

        int processed = reconciliationService.reconcileUserPositions(user);

        assertEquals(1, processed);

        assertEquals(
                0,
                position.getRemainingQuantity().compareTo(bd("0.006"))
        );

        assertEquals("PARTIALLY_CLOSED", position.getStatus());

        assertEquals(
                0,
                position.getRealizedQuoteProceeds().compareTo(bd("440"))
        );

        assertEquals(
                0,
                position.getRealizedCostBasis().compareTo(bd("400"))
        );

        assertEquals(
                0,
                position.getRealizedGrossPnl().compareTo(bd("40"))
        );
    }

    @Test
    void rejectsSellQuantityGreaterThanRemainingPosition() {
        order.setSide("SELL");
        order.setQuantity(bd("0.020"));
        order.setCumulativeQuoteQty(bd("2000"));
        order.setPosition(position);

        position.setRemainingQuantity(bd("0.010"));

        when(orderRepository.findUnprocessedBotOrders(user.getId()))
                .thenReturn(List.of(order));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        when(positionRepository.findByIdForUpdate(20L))
                .thenReturn(Optional.of(position));

        assertThrows(
                IllegalStateException.class,
                () -> reconciliationService.reconcileUserPositions(user)
        );
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
