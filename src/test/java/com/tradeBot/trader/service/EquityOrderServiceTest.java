package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.service.AlpacaPaperService.OrderState;
import com.tradeBot.trader.service.AlpacaPaperService.PaperOrder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EquityOrderServiceTest {

    private static final String KEY = "6f1c2a34-5b6d-4e7f-8a9b-0c1d2e3f4a5b";

    private final OrderRepository orders = mock(OrderRepository.class);
    private final AlpacaPaperService alpaca = mock(AlpacaPaperService.class);
    private final EquityOrderService service = new EquityOrderService(orders, alpaca);
    private final UserEntity user = UserEntity.builder().id(5L).username("alice")
            .alpacaPaperApiKey("akey").alpacaPaperApiSecret("asecret").build();
    private final List<String> savedStatuses = new ArrayList<>();
    private OrderEntity stored;

    @BeforeEach
    void setUp() {
        when(orders.findByUserAndClientOrderId(any(), any())).thenAnswer(inv -> Optional.ofNullable(stored));
        when(orders.save(any(OrderEntity.class))).thenAnswer(inv -> {
            stored = inv.getArgument(0);
            if (stored.getCreatedAt() == null) stored.setCreatedAt(OffsetDateTime.now());
            savedStatuses.add(stored.getStatus());
            return stored;
        });
        when(orders.findByUserAndMarketAndStatusInOrderByCreatedAtAsc(any(), eq("US_STOCKS"), anyCollection()))
                .thenAnswer(inv -> List.of(stored));
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private PaperOrder submit(String side, String quantity) {
        return service.submit(user, "aapl", side, bd(quantity), "BOT", bd("90"), bd("120"), 70L, KEY);
    }

    private static PaperOrder accepted() {
        return new PaperOrder("alpaca-1", "AAPL", "buy", "3", "accepted", "now", true);
    }

    private static OrderEntity pending(String clientOrderId, OffsetDateTime createdAt) {
        return OrderEntity.builder().market("US_STOCKS").symbol("AAPL").side("BUY").clientOrderId(clientOrderId)
                .status("PENDING").quantity(BigDecimal.ZERO).createdAt(createdAt).build();
    }

    @Test
    void submitStoresIntentBeforeCallingAlpaca() {
        when(alpaca.submitMarketOrder(any(), any(), any(), any(), any(), any())).thenAnswer(inv -> {
            assertEquals(List.of("PENDING"), savedStatuses);
            return accepted();
        });

        submit("buy", "3");

        verify(alpaca).submitMarketOrder("akey", "asecret", "AAPL", "BUY", bd("3"), KEY);
        assertEquals("US_STOCKS", stored.getMarket());
        assertEquals("MARKET", stored.getType());
        assertEquals("SYNCED", stored.getCommissionSyncStatus());
        assertEquals("BOT", stored.getPerformedBy());
        assertEquals(bd("90"), stored.getPlannedStopLossPrice());
        assertEquals(bd("120"), stored.getPlannedTakeProfitPrice());
        assertEquals(70L, stored.getSessionId());
        assertEquals("alpaca-1", stored.getOrderId());
        assertEquals("NEW", stored.getStatus());
    }

    @Test
    void ledgerQuantityIsSentWithoutPaddingZeros() {
        when(alpaca.submitMarketOrder(any(), any(), any(), any(), any(), any())).thenReturn(accepted());

        submit("SELL", "5.250000000000");

        verify(alpaca).submitMarketOrder("akey", "asecret", "AAPL", "SELL", bd("5.25"), KEY);
    }

    @Test
    void rejectedOrderIsMarkedRejected() {
        when(alpaca.submitMarketOrder(any(), any(), any(), any(), any(), any()))
                .thenThrow(new HttpClientErrorException(HttpStatus.UNPROCESSABLE_ENTITY));

        assertThrows(HttpClientErrorException.class, () -> submit("BUY", "3"));

        assertEquals("REJECTED", stored.getStatus());
    }

    @Test
    void rateLimitedOrderIsNotTreatedAsRejected() {
        when(alpaca.submitMarketOrder(any(), any(), any(), any(), any(), any()))
                .thenThrow(new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS));

        assertThrows(HttpClientErrorException.class, () -> submit("BUY", "3"));

        assertEquals("PENDING", stored.getStatus());
    }

    @Test
    void lostResponseStaysPendingAndIsNotResent() {
        when(alpaca.submitMarketOrder(any(), any(), any(), any(), any(), any()))
                .thenThrow(new ResourceAccessException("timeout"));
        assertThrows(ResourceAccessException.class, () -> submit("BUY", "3"));
        assertEquals("PENDING", stored.getStatus());

        when(alpaca.findOrder("akey", "asecret", KEY))
                .thenReturn(Optional.of(new OrderState("alpaca-1", "filled", bd("3"), bd("100"))));
        assertEquals(1, service.reconcilePending(user));

        assertEquals("FILLED", stored.getStatus());
        assertEquals("alpaca-1", stored.getOrderId());
        verify(alpaca, times(1)).submitMarketOrder(any(), any(), any(), any(), any(), any());
    }

    @Test
    void repeatedManualKeyDoesNotCreateSecondRow() {
        when(alpaca.submitMarketOrder(any(), any(), any(), any(), any(), any())).thenReturn(accepted());
        submit("BUY", "3");
        int savesAfterFirst = savedStatuses.size();

        assertEquals("alpaca-1", submit("BUY", "3").orderId());

        assertEquals(savesAfterFirst, savedStatuses.size());
        verify(alpaca, times(1)).submitMarketOrder(any(), any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, () -> submit("SELL", "3"));
        assertThrows(IllegalStateException.class, () -> submit("BUY", "4"));
    }

    @Test
    void malformedKeyIsRefusedBeforeAnythingIsStored() {
        assertThrows(IllegalArgumentException.class, () -> service.submit(user, "AAPL", "BUY", bd("1"),
                "USER", null, null, null, "not-a-uuid"));

        assertNull(stored);
        verifyNoInteractions(alpaca);
    }

    @Test
    void reconcileCopiesPartialFill() {
        stored = pending(KEY, OffsetDateTime.now());
        when(alpaca.findOrder("akey", "asecret", KEY))
                .thenReturn(Optional.of(new OrderState("alpaca-1", "partially_filled", bd("3"), bd("10.50"))));

        service.reconcilePending(user);

        assertEquals("PARTIALLY_FILLED", stored.getStatus());
        assertEquals(0, bd("3").compareTo(stored.getQuantity()));
        assertEquals(0, bd("31.50").compareTo(stored.getCumulativeQuoteQty()));
        assertEquals(0, bd("10.50").compareTo(stored.getPrice()));
    }

    @Test
    void unknownOrderIsRejectedOnlyAfterTwoMinutes() {
        when(alpaca.findOrder(any(), any(), any())).thenReturn(Optional.empty());
        stored = pending(KEY, OffsetDateTime.now().minusSeconds(100));
        service.reconcilePending(user);
        assertEquals("PENDING", stored.getStatus());

        stored = pending(KEY, OffsetDateTime.now().minusSeconds(121));
        service.reconcilePending(user);
        assertEquals("REJECTED", stored.getStatus());
    }

    @Test
    void oneFailingOrderDoesNotStopTheRest() {
        OrderEntity failing = pending("a", OffsetDateTime.now());
        OrderEntity healthy = pending("b", OffsetDateTime.now());
        when(orders.findByUserAndMarketAndStatusInOrderByCreatedAtAsc(any(), eq("US_STOCKS"), anyCollection()))
                .thenReturn(List.of(failing, healthy));
        when(alpaca.findOrder("akey", "asecret", "a")).thenThrow(new ResourceAccessException("timeout"));
        when(alpaca.findOrder("akey", "asecret", "b"))
                .thenReturn(Optional.of(new OrderState("alpaca-2", "canceled", BigDecimal.ZERO, BigDecimal.ZERO)));

        assertEquals(1, service.reconcilePending(user));

        assertEquals("PENDING", failing.getStatus());
        assertEquals("CANCELED", healthy.getStatus());
    }
}
