package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.service.AlpacaPaperService.OrderState;
import com.tradeBot.trader.service.AlpacaPaperService.PaperOrder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Records every Alpaca Paper order in the same ledger as Binance orders and keeps it in step with Alpaca.
 * Deliberately not transactional: the intent must be stored before the order leaves, so an order whose
 * response is lost is still known and is looked up instead of being sent again.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EquityOrderService {

    static final String MARKET = "US_STOCKS";
    private static final Duration UNKNOWN_ORDER_GRACE = Duration.ofMinutes(2);

    private final OrderRepository orderRepository;
    private final AlpacaPaperService alpacaPaperService;

    public PaperOrder submit(UserEntity user, String rawSymbol, String rawSide, BigDecimal rawQuantity, String performedBy,
                             BigDecimal stopPrice, BigDecimal targetPrice, Long sessionId, String rawClientOrderId) {
        String clientOrderId = AlpacaPaperService.normalizeClientOrderId(
                rawClientOrderId == null ? UUID.randomUUID().toString() : rawClientOrderId);
        String symbol = rawSymbol.trim().toUpperCase(Locale.ROOT);
        String side = rawSide.trim().toUpperCase(Locale.ROOT);
        // Quantities read back from the ledger carry 12 decimals; Alpaca takes at most 9.
        BigDecimal quantity = rawQuantity.stripTrailingZeros();

        Optional<OrderEntity> earlier = orderRepository.findByUserAndClientOrderId(user, clientOrderId);
        if (earlier.isPresent()) {
            OrderEntity known = earlier.get();
            if (!symbol.equals(known.getSymbol()) || !side.equals(known.getSide())
                    || known.getRequestedQuantity() == null || known.getRequestedQuantity().compareTo(quantity) != 0) {
                throw new IllegalStateException("Idempotency-Key farklı bir emir isteği için daha önce kullanılmış.");
            }
            if (known.getOrderId() != null) {
                return new PaperOrder(known.getOrderId(), symbol, side.toLowerCase(Locale.ROOT),
                        known.getRequestedQuantity().stripTrailingZeros().toPlainString(),
                        known.getStatus().toLowerCase(Locale.ROOT), known.getCreatedAt().toString(), true);
            }
        }

        // Sending a known key again is safe: Alpaca accepts each client order id only once.
        OrderEntity order = earlier.orElseGet(() -> OrderEntity.builder()
                .user(user)
                .market(MARKET)
                .sessionId(sessionId)
                .symbol(symbol)
                .clientOrderId(clientOrderId)
                .side(side)
                .performedBy(performedBy)
                .type("MARKET")
                .quantity(BigDecimal.ZERO)
                .requestedQuantity(quantity)
                .plannedStopLossPrice(stopPrice)
                .plannedTakeProfitPrice(targetPrice)
                .commissionSyncStatus("SYNCED")
                .build());
        order.setStatus("PENDING");
        try {
            order = orderRepository.save(order);
        } catch (DataIntegrityViolationException exception) {
            throw new IllegalStateException("Bu hisse için sonuçlanmamış bir emir var; yeni emir gönderilmedi.", exception);
        }

        PaperOrder accepted;
        try {
            accepted = alpacaPaperService.submitMarketOrder(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(),
                    symbol, side, quantity, clientOrderId);
        } catch (RuntimeException exception) {
            if (isDefiniteRejection(exception)) {
                order.setStatus("REJECTED");
                orderRepository.save(order);
            }
            throw exception;
        }
        order.setOrderId(accepted.orderId());
        // Fills are only taken from reconcilePending, which reads them together with their price.
        order.setStatus("NEW");
        orderRepository.save(order);
        return accepted;
    }

    /** Copies the current Alpaca state onto every unfinished stock order; returns how many were updated. */
    public int reconcilePending(UserEntity user) {
        int updated = 0;
        for (OrderEntity order : orderRepository.findByUserAndMarketAndStatusInOrderByCreatedAtAsc(
                user, MARKET, List.of("PENDING", "NEW", "PARTIALLY_FILLED"))) {
            try {
                Optional<OrderState> state = alpacaPaperService.findOrder(
                        user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), order.getClientOrderId());
                if (state.isPresent()) {
                    apply(order, state.get());
                } else if (order.getOrderId() == null
                        && order.getCreatedAt().isBefore(OffsetDateTime.now().minus(UNKNOWN_ORDER_GRACE))) {
                    order.setStatus("REJECTED");
                } else {
                    continue;
                }
                orderRepository.save(order);
                updated++;
            } catch (RuntimeException exception) {
                log.warn("Could not reconcile Alpaca order. userId={}, clientOrderId={}: {}",
                        user.getId(), order.getClientOrderId(), exception.toString());
            }
        }
        return updated;
    }

    private static void apply(OrderEntity order, OrderState state) {
        order.setOrderId(state.orderId());
        order.setStatus(switch (state.status()) {
            case "partially_filled" -> "PARTIALLY_FILLED";
            case "filled" -> "FILLED";
            case "canceled", "replaced" -> "CANCELED";
            case "expired" -> "EXPIRED";
            case "rejected" -> "REJECTED";
            default -> "NEW";
        });
        BigDecimal known = order.getQuantity() == null ? BigDecimal.ZERO : order.getQuantity();
        if (state.filledQuantity().compareTo(known) > 0) {
            order.setQuantity(state.filledQuantity());
            order.setPrice(state.averageFillPrice());
            order.setCumulativeQuoteQty(state.filledQuantity().multiply(state.averageFillPrice())
                    .setScale(12, RoundingMode.HALF_UP));
        }
    }

    private static boolean isDefiniteRejection(RuntimeException exception) {
        if (exception instanceof IllegalArgumentException) return true;
        if (!(exception instanceof RestClientResponseException response)) return false;
        int status = response.getStatusCode().value();
        return status >= 400 && status < 500 && status != 408 && status != 429;
    }
}
