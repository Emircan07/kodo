
package com.tradeBot.trader.service;

import com.binance.connector.client.SpotClient;
import com.binance.connector.client.exceptions.BinanceClientException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeBot.trader.config.BinanceClientFactory;
import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.repository.BotSessionRepository;
import com.tradeBot.trader.repository.TradeRepository;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.CommissionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderExecutionService {

    private final BinanceClientFactory binanceClientFactory;
    private final OrderRepository orderRepository;
    private final CommissionRepository commissionRepository;
    private final TradeRepository tradeRepository;
    private final BotSessionRepository botSessionRepository;
    private final ObjectMapper objectMapper;

    private final ConcurrentMap<String, SymbolRules> symbolRulesCache =
            new ConcurrentHashMap<>();

    private static final List<String> UNRESOLVED_STATUSES =
            List.of("PENDING", "NEW", "PARTIALLY_FILLED");
    private static final int ORDER_DOES_NOT_EXIST = -2013;
    /** No readable code, unknown error, disconnected, unexpected response, timeout. */
    private static final Set<Integer> UNCERTAIN_CODES = Set.of(0, -1000, -1001, -1006, -1007);
    /** Requests expire after seconds; an order Binance still does not know after this long was never placed. */
    private static final Duration UNKNOWN_ORDER_GRACE = Duration.ofMinutes(2);

    // ---------------------------------------------------------
    // BALANCE
    // ---------------------------------------------------------

    /** {@code total} includes coins reserved by the user's own open orders; {@code free} does not. */
    public record AssetBalance(BigDecimal free, BigDecimal total) { }


    /** True when Binance would refuse this quantity as too small, so it can never be sold on its own. */
    public boolean isBelowMinimumOrder(UserEntity user, String symbol, BigDecimal quantity, BigDecimal price) {
        SymbolRules rules = getSymbolRules(user, symbol);
        if (quantity.signum() <= 0) return true;
        BigDecimal rounded = roundQuantityDown(quantity, rules.marketStepSize());
        return rounded.signum() == 0 || rounded.compareTo(rules.marketMinQty()) < 0
                || rounded.multiply(price).compareTo(rules.minNotional()) < 0;
    }

    public BigDecimal getAvailableBalance(UserEntity user, String asset) {
        return getBalance(user, asset).free();
    }

    public AssetBalance getBalance(
            UserEntity user,
            String asset
    ) {
        validateUser(user);

        if (asset == null || asset.isBlank()) {
            throw new IllegalArgumentException("Asset cannot be empty.");
        }

        String normalizedAsset = asset.trim().toUpperCase(Locale.ROOT);

        try {
            SpotClient client =
                    binanceClientFactory.getClientForUser(user);

            String response =
                    client.createTrade().account(new HashMap<>());

            JsonNode root = objectMapper.readTree(response);
            JsonNode balances = root.path("balances");

            if (!balances.isArray()) {
                throw new IllegalStateException(
                        "Invalid Binance account response."
                );
            }

            for (JsonNode balance : balances) {
                if (normalizedAsset.equalsIgnoreCase(
                        balance.path("asset").asText()
                )) {
                    BigDecimal free = new BigDecimal(balance.path("free").asText("0"));
                    return new AssetBalance(free, free.add(new BigDecimal(balance.path("locked").asText("0"))));
                }
            }

            return new AssetBalance(BigDecimal.ZERO, BigDecimal.ZERO);

        } catch (Exception e) {
            log.error(
                    "Failed to retrieve balance. user={}, asset={}",
                    user.getUsername(),
                    normalizedAsset,
                    e
            );

            throw new IllegalStateException(
                    "Could not retrieve Binance balance.",
                    e
            );
        }
    }

    // ---------------------------------------------------------
    // SYMBOL RULES
    // ---------------------------------------------------------

    public SymbolRules getSymbolRules(
            UserEntity user,
            String symbol
    ) {
        validateUser(user);

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Symbol cannot be empty.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        return symbolRulesCache.computeIfAbsent(
                normalizedSymbol,
                key -> loadSymbolRules(user, key)
        );
    }

    private SymbolRules loadSymbolRules(
            UserEntity user,
            String symbol
    ) {
        try {
            SpotClient client =
                    binanceClientFactory.getClientForUser(user);

            Map<String, Object> parameters = new HashMap<>();
            parameters.put("symbol", symbol);

            String response =
                    client.createMarket().exchangeInfo(parameters);

            JsonNode root = objectMapper.readTree(response);
            JsonNode symbols = root.path("symbols");

            if (!symbols.isArray() || symbols.isEmpty()) {
                throw new IllegalStateException(
                        "Symbol information not found: " + symbol
                );
            }

            JsonNode symbolNode = symbols.get(0);

            BigDecimal stepSize = null;
            BigDecimal minQty = null;

            BigDecimal marketStepSize = null;
            BigDecimal marketMinQty = null;

            BigDecimal minNotional = BigDecimal.ZERO;

            JsonNode filters = symbolNode.path("filters");

            for (JsonNode filter : filters) {
                String filterType =
                        filter.path("filterType").asText();

                switch (filterType) {
                    case "LOT_SIZE" -> {
                        stepSize = new BigDecimal(
                                filter.path("stepSize").asText()
                        );

                        minQty = new BigDecimal(
                                filter.path("minQty").asText()
                        );
                    }

                    case "MARKET_LOT_SIZE" -> {
                        marketStepSize = new BigDecimal(
                                filter.path("stepSize").asText()
                        );

                        marketMinQty = new BigDecimal(
                                filter.path("minQty").asText()
                        );
                    }

                    case "MIN_NOTIONAL" -> {
                        if (filter.path("applyToMarket")
                                .asBoolean(true)) {

                            minNotional = new BigDecimal(
                                    filter.path("minNotional").asText()
                            );
                        }
                    }

                    case "NOTIONAL" -> {
                        if (filter.path("applyMinToMarket")
                                .asBoolean(true)) {

                            minNotional = new BigDecimal(
                                    filter.path("minNotional").asText()
                            );
                        }
                    }

                    default -> {
                    }
                }
            }

            if (stepSize == null || minQty == null) {
                throw new IllegalStateException(
                        "LOT_SIZE filter missing for " + symbol
                );
            }

            if (marketStepSize == null
                    || marketStepSize.compareTo(BigDecimal.ZERO) <= 0) {

                marketStepSize = stepSize;
            }

            if (marketMinQty == null
                    || marketMinQty.compareTo(BigDecimal.ZERO) <= 0) {

                marketMinQty = minQty;
            }

            return new SymbolRules(
                    stepSize,
                    minQty,
                    marketStepSize,
                    marketMinQty,
                    minNotional
            );

        } catch (Exception e) {
            log.error(
                    "Failed to load symbol rules for {}",
                    symbol,
                    e
            );

            throw new IllegalStateException(
                    "Could not load Binance symbol rules for " + symbol,
                    e
            );
        }
    }

    public BigDecimal roundQuantityDown(
            BigDecimal quantity,
            BigDecimal stepSize
    ) {
        if (quantity == null
                || stepSize == null
                || quantity.compareTo(BigDecimal.ZERO) <= 0
                || stepSize.compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalArgumentException(
                    "Invalid quantity or step size."
            );
        }

        return quantity.divide(
                stepSize,
                0,
                RoundingMode.DOWN
        ).multiply(stepSize);
    }

    // ---------------------------------------------------------
    // MARKET ORDER EXECUTION
    // ---------------------------------------------------------

    public OrderResult executeMarketOrder(
            UserEntity user,
            String symbol,
            String side,
            BigDecimal quantity,
            BigDecimal referencePrice
    ) {
        return executeMarketOrder(
                user,
                symbol,
                side,
                quantity,
                referencePrice,
                null,
                null
        );
    }

    public OrderResult executeMarketOrder(
            UserEntity user,
            String symbol,
            String side,
            BigDecimal quantity,
            BigDecimal referencePrice,
            BigDecimal plannedStopLossPrice,
            BigDecimal plannedTakeProfitPrice
    ) {
        validateUser(user);

        return executeMarketOrder(
                user,
                symbol,
                side,
                quantity,
                referencePrice,
                plannedStopLossPrice,
                plannedTakeProfitPrice,
                "BOT"
        );
    }

    public OrderResult executeMarketOrder(
            UserEntity user,
            String symbol,
            String side,
            BigDecimal quantity,
            BigDecimal referencePrice,
            BigDecimal plannedStopLossPrice,
            BigDecimal plannedTakeProfitPrice,
            String performedBy
    ) {
        return executeMarketOrder(user, symbol, side, quantity, referencePrice,
                plannedStopLossPrice, plannedTakeProfitPrice, performedBy, null);
    }

    public OrderResult executeMarketOrder(
            UserEntity user,
            String symbol,
            String side,
            BigDecimal quantity,
            BigDecimal referencePrice,
            BigDecimal plannedStopLossPrice,
            BigDecimal plannedTakeProfitPrice,
            String performedBy,
            Long configurationSessionId
    ) {
        return executeMarketOrder(user, symbol, side, quantity, referencePrice,
                plannedStopLossPrice, plannedTakeProfitPrice, performedBy, configurationSessionId, null);
    }

    public OrderResult executeMarketOrder(
            UserEntity user,
            String symbol,
            String side,
            BigDecimal quantity,
            BigDecimal referencePrice,
            BigDecimal plannedStopLossPrice,
            BigDecimal plannedTakeProfitPrice,
            String performedBy,
            Long configurationSessionId,
            String idempotencyKey
    ) {
        validateUser(user);

        String normalizedPerformer = performedBy == null
                ? ""
                : performedBy.trim().toUpperCase(Locale.ROOT);
        if (!"BOT".equals(normalizedPerformer)
                && !"USER".equals(normalizedPerformer)) {
            throw new IllegalArgumentException("Invalid order performer.");
        }

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Symbol cannot be empty.");
        }

        if (side == null
                || (!"BUY".equalsIgnoreCase(side)
                && !"SELL".equalsIgnoreCase(side))) {

            throw new IllegalArgumentException(
                    "Side must be BUY or SELL."
            );
        }

        if (quantity == null
                || quantity.compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalArgumentException(
                    "Quantity must be greater than zero."
            );
        }

        if (referencePrice == null
                || referencePrice.compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalArgumentException(
                    "Reference price must be greater than zero."
            );
        }

        String normalizedSide = side.trim().toUpperCase(Locale.ROOT);

        validatePlannedPrices(
                normalizedSide,
                referencePrice,
                plannedStopLossPrice,
                plannedTakeProfitPrice
        );

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        SymbolRules rules =
                getSymbolRules(user, normalizedSymbol);

        BigDecimal roundedQuantity = roundQuantityDown(
                quantity,
                rules.marketStepSize()
        );

        if (roundedQuantity.compareTo(rules.marketMinQty()) < 0) {
            throw new IllegalArgumentException(
                    "Quantity is below Binance minimum market quantity."
            );
        }

        BigDecimal estimatedNotional =
                roundedQuantity.multiply(referencePrice);

        if (rules.minNotional().compareTo(BigDecimal.ZERO) > 0
                && estimatedNotional.compareTo(rules.minNotional()) < 0) {

            throw new IllegalArgumentException(
                    "Order notional is below Binance minimum notional."
            );
        }

        // Build/validate the authenticated client before persisting an order
        // intent. Client construction cannot submit an order; doing it first
        // prevents a permanently unresolved PENDING row when credentials or
        // client configuration are invalid.
        SpotClient client =
                binanceClientFactory.getClientForUser(user);

        // IDEMPOTENCY GUARD: Prevent duplicate orders for the same symbol
        // if an unresolved order (PENDING, NEW, PARTIALLY_FILLED) already exists.
        boolean hasUnresolved = orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(
                user, UNRESOLVED_STATUSES).stream()
                .anyMatch(o -> o.getSymbol().equalsIgnoreCase(normalizedSymbol));

        if (hasUnresolved) {
            throw new IllegalStateException(
                    "An unresolved order already exists for " + normalizedSymbol
                    + ". Reconciliation must complete before a new order can be placed."
            );
        }

        String clientOrderId = idempotencyKey == null ? UUID.randomUUID().toString() : normalizeIdempotencyKey(idempotencyKey);

        Long activeSessionId = configurationSessionId != null ? configurationSessionId
                : botSessionRepository.findTopByUserIdAndStatusOrderByCreatedAtDesc(user.getId(), "RUNNING")
                        .map(session -> session.getId()).orElse(null);

        OrderEntity pendingOrder = OrderEntity.builder()
                .user(user)
                .sessionId(activeSessionId)
                .symbol(normalizedSymbol)
                .clientOrderId(clientOrderId)
                .side(normalizedSide)
                .performedBy(normalizedPerformer)
                .type("MARKET")
                .quantity(BigDecimal.ZERO)
                .requestedQuantity(roundedQuantity)
                .plannedStopLossPrice(plannedStopLossPrice)
                .plannedTakeProfitPrice(plannedTakeProfitPrice)
                .status("PENDING")
                .commissionSyncStatus("PENDING")
                .build();

        try {
            pendingOrder = orderRepository.save(pendingOrder);

        } catch (DataIntegrityViolationException e) {
            log.warn(
                    "Order intent rejected by database. "
                            + "user={}, symbol={}, side={}",
                    user.getUsername(),
                    normalizedSymbol,
                    normalizedSide
            );

            throw new IllegalStateException(
                    "Order intent could not be saved because it violates a database constraint.",
                    e
            );
        }

        log.info(
                "Order intent saved. user={}, clientOrderId={}, side={}, quantity={}",
                user.getUsername(),
                clientOrderId,
                normalizedSide,
                roundedQuantity
        );

        Map<String, Object> parameters = new HashMap<>();

        parameters.put("symbol", normalizedSymbol);
        parameters.put("side", normalizedSide);
        parameters.put("type", "MARKET");
        parameters.put(
                "quantity",
                roundedQuantity.stripTrailingZeros().toPlainString()
        );
        parameters.put("newClientOrderId", clientOrderId);
        parameters.put("newOrderRespType", "FULL");

        try {
            String response =
                    client.createTrade().newOrder(parameters);

            JsonNode root = objectMapper.readTree(response);

            return updateOrderFromResponse(
                    pendingOrder,
                    root,
                    roundedQuantity
            );

        } catch (Exception submissionException) {
            log.error(
                    "Order submission response was unsuccessful or uncertain. "
                            + "Checking Binance using clientOrderId={}",
                    clientOrderId,
                    submissionException
            );

            try {
                JsonNode orderNode = queryBinanceOrder(
                        client,
                        normalizedSymbol,
                        clientOrderId
                );

                return updateOrderFromResponse(
                        pendingOrder,
                        orderNode,
                        roundedQuantity
                );

            } catch (Exception queryException) {
                // Both answers agree that nothing was placed, so the order must not block the symbol.
                if (submissionException instanceof BinanceClientException refusal
                        && isDefiniteRejection(refusal) && isUnknownOrder(queryException)) {
                    pendingOrder.setStatus("REJECTED");
                    orderRepository.save(pendingOrder);
                    throw new IllegalArgumentException("Binance emri reddetti: " + refusal.getErrMsg(), refusal);
                }
                log.error(
                        "Order status is still unknown. "
                                + "Database record remains PENDING. "
                                + "clientOrderId={}",
                        clientOrderId,
                        queryException
                );

                throw new IllegalStateException(
                        "Order status is unknown. "
                                + "The order was NOT resubmitted. "
                                + "Reconciliation is required. "
                                + "clientOrderId=" + clientOrderId,
                        submissionException
                );
            }
        }
    }

    public OrderResult findExistingManualOrder(UserEntity user, String symbol, String side, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) return null;
        String clientOrderId = normalizeIdempotencyKey(idempotencyKey);
        return orderRepository.findByUserAndClientOrderId(user, clientOrderId).map(order -> {
            if (!"USER".equalsIgnoreCase(order.getPerformedBy())
                    || !symbol.equalsIgnoreCase(order.getSymbol())
                    || !side.equalsIgnoreCase(order.getSide())) {
                throw new IllegalStateException("Idempotency-Key farklı bir emir isteği için daha önce kullanılmış.");
            }
            if ("REJECTED".equals(order.getStatus())) {
                throw new IllegalArgumentException("Binance bu emri kabul etmedi; işlem yapılmadı. Yeni bir emir verebilirsin.");
            }
            return new OrderResult(order.getOrderId(), order.getStatus(), order.getRequestedQuantity(),
                    order.getQuantity(), order.getCumulativeQuoteQty(), order.getPrice(),
                    order.getCommissionAmount(), order.getCommissionAsset());
        }).orElse(null);
    }

    private String normalizeIdempotencyKey(String value) {
        try {
            String normalized = UUID.fromString(value.trim()).toString();
            if (!normalized.equalsIgnoreCase(value.trim())) throw new IllegalArgumentException();
            return normalized;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Idempotency-Key UUID biçiminde olmalıdır.");
        }
    }

    private void validatePlannedPrices(
            String side,
            BigDecimal referencePrice,
            BigDecimal stopLoss,
            BigDecimal takeProfit
    ) {
        if (stopLoss != null
                && stopLoss.compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalArgumentException(
                    "Stop-loss price must be greater than zero."
            );
        }

        if (takeProfit != null
                && takeProfit.compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalArgumentException(
                    "Take-profit price must be greater than zero."
            );
        }

        if ("BUY".equalsIgnoreCase(side)) {
            if (stopLoss != null
                    && stopLoss.compareTo(referencePrice) >= 0) {

                throw new IllegalArgumentException(
                        "BUY stop-loss must be below reference price."
                );
            }

            if (takeProfit != null
                    && takeProfit.compareTo(referencePrice) <= 0) {

                throw new IllegalArgumentException(
                        "BUY take-profit must be above reference price."
                );
            }
        } else if ("SELL".equalsIgnoreCase(side)) {
            if (stopLoss != null
                    && stopLoss.compareTo(referencePrice) <= 0) {

                throw new IllegalArgumentException(
                        "SELL stop-loss must be above reference price."
                );
            }

            if (takeProfit != null
                    && takeProfit.compareTo(referencePrice) >= 0) {

                throw new IllegalArgumentException(
                        "SELL take-profit must be below reference price."
                );
            }
        }
    }

    // ---------------------------------------------------------
    // RECONCILIATION
    // ---------------------------------------------------------

    public int reconcilePendingOrders(UserEntity user) {
        validateUser(user);

        SpotClient client =
                binanceClientFactory.getClientForUser(user);

        int synchronizedCount = 0;

        Set<Long> processedOrderIds = new HashSet<>();

        List<OrderEntity> unresolvedOrders =
                orderRepository.findByUserAndMarketAndStatusInOrderByCreatedAtAsc(
                        user,
                        "BINANCE_SPOT",
                        UNRESOLVED_STATUSES
                );

        for (OrderEntity order : unresolvedOrders) {
            try {
                if (order.getClientOrderId() == null
                        || order.getClientOrderId().isBlank()) {

                    log.error(
                            "Cannot reconcile order without clientOrderId. "
                                    + "user={}, databaseOrderId={}",
                            user.getUsername(),
                            order.getId()
                    );

                    continue;
                }

                JsonNode response = queryBinanceOrder(
                        client,
                        order.getSymbol(),
                        order.getClientOrderId()
                );

                BigDecimal requestedQuantity =
                        order.getRequestedQuantity();

                if (requestedQuantity == null) {
                    requestedQuantity = order.getQuantity();
                }

                if (requestedQuantity == null) {
                    requestedQuantity = BigDecimal.ZERO;
                }

                updateOrderFromResponse(
                        order,
                        response,
                        requestedQuantity
                );

                processedOrderIds.add(order.getId());
                synchronizedCount++;

            } catch (Exception e) {
                if (isUnknownOrder(e) && (order.getOrderId() == null || order.getOrderId().isBlank())
                        && order.getCreatedAt().isBefore(OffsetDateTime.now().minus(UNKNOWN_ORDER_GRACE))) {
                    log.warn("Order never reached Binance; closing it. user={}, clientOrderId={}",
                            user.getUsername(), order.getClientOrderId());
                    order.setStatus("REJECTED");
                    orderRepository.save(order);
                    synchronizedCount++;
                    continue;
                }
                log.warn(
                        "Could not reconcile order. user={}, clientOrderId={}",
                        user.getUsername(),
                        order.getClientOrderId(),
                        e
                );
            }
        }

        List<OrderEntity> commissionPendingOrders =
                orderRepository.findOrdersPendingCommissionSync(
                        user.getId()
                );

        for (OrderEntity order : commissionPendingOrders) {
            if (processedOrderIds.contains(order.getId())) {
                continue;
            }

            try {
                synchronizeOrderCommissions(order);
                synchronizedCount++;

            } catch (Exception e) {
                log.warn(
                        "Commission retry failed. user={}, orderId={}, "
                                + "clientOrderId={}. Status remains PENDING.",
                        user.getUsername(),
                        order.getOrderId(),
                        order.getClientOrderId(),
                        e
                );
            }
        }

        return synchronizedCount;
    }

    /** Binance refused the request itself; timeouts and "execution status unknown" answers do not count. */
    private static boolean isDefiniteRejection(BinanceClientException exception) {
        return exception.getHttpStatusCode() != 408 && !UNCERTAIN_CODES.contains(exception.getErrorCode());
    }

    private static boolean isUnknownOrder(Exception exception) {
        return exception instanceof BinanceClientException response && response.getErrorCode() == ORDER_DOES_NOT_EXIST;
    }

    private JsonNode queryBinanceOrder(
            SpotClient client,
            String symbol,
            String clientOrderId
    ) throws Exception {

        Map<String, Object> parameters = new HashMap<>();

        parameters.put("symbol", symbol);
        parameters.put("origClientOrderId", clientOrderId);

        String response =
                client.createTrade().getOrder(parameters);

        JsonNode root = objectMapper.readTree(response);

        if (root == null || root.isMissingNode() || root.isNull()) {
            throw new IllegalStateException(
                    "Binance returned an empty order response."
            );
        }

        return root;
    }

    // ---------------------------------------------------------
    // RESPONSE PROCESSING
    // ---------------------------------------------------------

    private OrderResult updateOrderFromResponse(
            OrderEntity order,
            JsonNode root,
            BigDecimal requestedQuantity
    ) {
        String orderId = root.path("orderId").asText(null);
        String status = root.path("status").asText(null);

        if (orderId == null || orderId.isBlank()) {
            orderId = order.getOrderId();
        }

        if (orderId == null || orderId.isBlank()
                || status == null || status.isBlank()) {

            throw new IllegalStateException(
                    "Binance returned an incomplete order response."
            );
        }

        status = status.toUpperCase(Locale.ROOT);

        BigDecimal executedQty = new BigDecimal(
                root.path("executedQty").asText("0")
        );

        BigDecimal cumulativeQuoteQty = new BigDecimal(
                root.path("cummulativeQuoteQty").asText("0")
        );

        BigDecimal averagePrice = BigDecimal.ZERO;

        if (executedQty.compareTo(BigDecimal.ZERO) > 0) {
            averagePrice = cumulativeQuoteQty.divide(
                    executedQty,
                    12,
                    RoundingMode.HALF_UP
            );
        }

        CommissionInfo commissionInfo = new CommissionInfo(
                order.getCommissionAmount() == null
                        ? BigDecimal.ZERO
                        : order.getCommissionAmount(),
                order.getCommissionAsset()
        );

        order.setOrderId(orderId);
        order.setStatus(status);
        order.setPrice(averagePrice);
        order.setQuantity(executedQty);
        order.setRequestedQuantity(requestedQuantity);
        order.setCumulativeQuoteQty(cumulativeQuoteQty);
        order.setCommissionSyncStatus("PENDING");

        orderRepository.save(order);

        try {
            commissionInfo = synchronizeCommissions(order);

            order.setCommissionAmount(commissionInfo.amount());
            order.setCommissionAsset(commissionInfo.asset());
            order.setCommissionSyncStatus("SYNCED");

            orderRepository.save(order);

        } catch (Exception e) {
            order.setCommissionSyncStatus("PENDING");
            orderRepository.save(order);

            log.warn(
                    "Commission synchronization failed. "
                            + "orderId={}, clientOrderId={}.",
                    orderId,
                    order.getClientOrderId(),
                    e
            );
        }

        log.info(
                "Order synchronized. user={}, orderId={}, status={}, "
                        + "executed={}, commissionSyncStatus={}",
                order.getUser().getUsername(),
                orderId,
                status,
                executedQty,
                order.getCommissionSyncStatus()
        );

        return new OrderResult(
                orderId,
                status,
                requestedQuantity,
                executedQty,
                cumulativeQuoteQty,
                averagePrice,
                commissionInfo.amount(),
                commissionInfo.asset()
        );
    }

    // ---------------------------------------------------------
    // COMMISSION SYNCHRONIZATION AND RETRY
    // ---------------------------------------------------------

    private void synchronizeOrderCommissions(OrderEntity order) {
        CommissionInfo commissionInfo =
                synchronizeCommissions(order);

        order.setCommissionAmount(commissionInfo.amount());
        order.setCommissionAsset(commissionInfo.asset());
        order.setCommissionSyncStatus("SYNCED");

        orderRepository.save(order);

        log.info(
                "Commission synchronization completed. "
                        + "orderId={}, clientOrderId={}",
                order.getOrderId(),
                order.getClientOrderId()
        );
    }

    private CommissionInfo synchronizeCommissions(
            OrderEntity order
    ) {
        if (order.getOrderId() == null
                || order.getOrderId().isBlank()) {

            throw new IllegalStateException(
                    "Cannot synchronize commissions without Binance order ID."
            );
        }

        final long binanceOrderId;

        try {
            binanceOrderId = Long.parseLong(order.getOrderId());
        } catch (NumberFormatException e) {
            throw new IllegalStateException(
                    "Invalid Binance order ID.",
                    e
            );
        }

        SpotClient client =
                binanceClientFactory.getClientForUser(order.getUser());

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("symbol", order.getSymbol());
        parameters.put("orderId", binanceOrderId);

        try {
            String response =
                    client.createTrade().myTrades(parameters);

            JsonNode trades = objectMapper.readTree(response);

            if (trades == null || !trades.isArray()) {
                throw new IllegalStateException(
                        "Invalid Binance myTrades response."
                );
            }

            // A filled order may appear before its trade details
            // become available through myTrades. Keep it PENDING.
            if (trades.isEmpty()
                    && order.getQuantity() != null
                    && order.getQuantity().compareTo(BigDecimal.ZERO) > 0) {

                throw new IllegalStateException(
                        "Binance has not returned trade details for executed order yet."
                );
            }

            Map<String, BigDecimal> commissionByAsset =
                    new HashMap<>();

            for (JsonNode trade : trades) {
                String tradeIdText = trade.path("id").asText(null);

                if (tradeIdText == null || tradeIdText.isBlank()) {
                    throw new IllegalStateException(
                            "Binance trade response contains a trade without ID."
                    );
                }

                final long tradeId;

                try {
                    tradeId = Long.parseLong(tradeIdText);
                } catch (NumberFormatException e) {
                    throw new IllegalStateException(
                            "Binance returned an invalid trade ID.",
                            e
                    );
                }

                String asset =
                        trade.path("commissionAsset").asText(null);

                if (asset == null || asset.isBlank()) {
                    throw new IllegalStateException(
                            "Binance trade response contains a missing commission asset."
                    );
                }

                asset = asset.trim().toUpperCase(Locale.ROOT);

                BigDecimal commission;

                try {
                    commission = new BigDecimal(
                            trade.path("commission").asText()
                    );
                } catch (NumberFormatException e) {
                    throw new IllegalStateException(
                            "Binance returned an invalid commission amount.",
                            e
                    );
                }

                if (commission.compareTo(BigDecimal.ZERO) < 0) {
                    throw new IllegalStateException(
                            "Binance returned a negative commission amount."
                    );
                }

                BigDecimal fillPrice = parsePositiveDecimal(
                        trade.path("price").asText(null),
                        "trade price",
                        tradeId
                );
                BigDecimal fillQuantity = parsePositiveDecimal(
                        trade.path("qty").asText(null),
                        "trade quantity",
                        tradeId
                );
                BigDecimal quoteQuantity = parsePositiveDecimal(
                        trade.path("quoteQty").asText(null),
                        "trade quote quantity",
                        tradeId
                );

                long executedAtMillis = trade.path("time").asLong(-1L);
                if (executedAtMillis < 0) {
                    throw new IllegalStateException(
                            "Binance trade response contains an invalid execution time."
                    );
                }

                tradeRepository.insertIfAbsent(
                        order.getUser().getId(),
                        order.getSessionId(),
                        order.getPosition() == null
                                ? null
                                : order.getPosition().getId(),
                        order.getSymbol(),
                        Long.toString(binanceOrderId),
                        Long.toString(tradeId),
                        order.getSide().toUpperCase(Locale.ROOT),
                        fillPrice,
                        fillQuantity,
                        quoteQuantity,
                        commission,
                        asset,
                        java.time.Instant.ofEpochMilli(executedAtMillis)
                                .atOffset(java.time.ZoneOffset.UTC)
                );

                if (commission.compareTo(BigDecimal.ZERO) == 0) {
                    continue;
                }

                commissionRepository.insertIfAbsent(
                        order.getId(),
                        tradeId,
                        asset,
                        commission
                );

                commissionByAsset.merge(
                        asset,
                        commission,
                        BigDecimal::add
                );
            }

            if (commissionByAsset.isEmpty()) {
                return new CommissionInfo(BigDecimal.ZERO, null);
            }

            if (commissionByAsset.size() == 1) {
                Map.Entry<String, BigDecimal> entry =
                        commissionByAsset.entrySet().iterator().next();

                return new CommissionInfo(
                        entry.getValue(),
                        entry.getKey()
                );
            }

            return new CommissionInfo(
                    BigDecimal.ZERO,
                    "MULTIPLE"
            );

        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not synchronize Binance trade commissions.",
                    e
            );
        }
    }

    private BigDecimal parsePositiveDecimal(
            String value,
            String fieldName,
            long tradeId
    ) {
        try {
            BigDecimal parsed = new BigDecimal(value);
            if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
                throw new NumberFormatException("Value must be positive.");
            }
            return parsed;
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Binance returned an invalid " + fieldName
                            + " for trade " + tradeId,
                    e
            );
        }
    }

    // ---------------------------------------------------------
    // VALIDATION
    // ---------------------------------------------------------

    private void validateUser(UserEntity user) {
        if (user == null) {
            throw new IllegalArgumentException("User cannot be null.");
        }

        if (user.getId() == null) {
            throw new IllegalArgumentException(
                    "User must be persisted."
            );
        }

        if (user.getBinanceApiKey() == null
                || user.getBinanceApiKey().isBlank()
                || user.getBinanceApiSecret() == null
                || user.getBinanceApiSecret().isBlank()) {

            throw new IllegalStateException(
                    "User has not configured Binance API credentials."
            );
        }
    }

    // ---------------------------------------------------------
    // RECORDS
    // ---------------------------------------------------------

    private record CommissionInfo(
            BigDecimal amount,
            String asset
    ) {
    }

    public record SymbolRules(
            BigDecimal lotStepSize,
            BigDecimal lotMinQty,
            BigDecimal marketStepSize,
            BigDecimal marketMinQty,
            BigDecimal minNotional
    ) {
    }

    public record OrderResult(
            String orderId,
            String status,
            BigDecimal requestedQuantity,
            BigDecimal executedQuantity,
            BigDecimal cumulativeQuoteQuantity,
            BigDecimal averagePrice,
            BigDecimal commissionAmount,
            String commissionAsset
    ) {
    }
}
