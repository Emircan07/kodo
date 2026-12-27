package com.tradeBot.trader.strategy;

import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.service.DistributedStrategyLockService;
import com.tradeBot.trader.service.OrderExecutionService;
import com.tradeBot.trader.service.PositionReconciliationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.EMAIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class RsiStrategyService {

    private final OrderExecutionService orderExecutionService;
    private final PositionRepository positionRepository;
    private final OrderRepository orderRepository;
    private final PositionReconciliationService positionReconciliationService;
    private final DistributedStrategyLockService distributedStrategyLockService;
    private final BotConfigurationRepository configurationRepository;

    private static final String SYMBOL = "BTCUSDT";

    private static final int RSI_PERIOD = 14;
    private static final int EMA_PERIOD = 50;
    private static final int ATR_PERIOD = 14;

    private static final double DEFAULT_OVERSOLD_RSI = 30.0;
    private static final double DEFAULT_ENTRY_RSI = 35.0;
    private static final double DEFAULT_EXIT_RSI = 70.0;

    private static final double RISK_PERCENT = 0.01;
    private static final double STOP_ATR_MULTIPLIER = 2.0;
    private static final double TARGET_ATR_MULTIPLIER = 3.0;

    private static final Set<String> UNRESOLVED_ORDER_STATUSES =
            Set.of("PENDING", "NEW", "PARTIALLY_FILLED");

    private static final List<String> ACTIVE_POSITION_STATUSES =
            List.of("OPEN", "PARTIALLY_CLOSED");

    private static final int DEFAULT_CONFIRMATION_THRESHOLD = 2;

    private final ConcurrentMap<Long, StrategyState> userStates =
            new ConcurrentHashMap<>();

    private volatile double latestRsi = 0.0;
    private volatile double latestEma = 0.0;
    private volatile double latestAtr = 0.0;
    private volatile boolean indicatorsReady = false;

    public record IndicatorValues(double rsi, double ema, double atr) {}

    public IndicatorValues calculateIndicatorValues(BarSeries series) {

        if (series == null || series.getBarCount() < EMA_PERIOD + 1) {
            return null;
        }

        try {

            ClosePriceIndicator close =
                    new ClosePriceIndicator(series);

            RSIIndicator rsi =
                    new RSIIndicator(close, RSI_PERIOD);

            EMAIndicator ema =
                    new EMAIndicator(close, EMA_PERIOD);

            ATRIndicator atr =
                    new ATRIndicator(series, ATR_PERIOD);

            int index = series.getEndIndex();

            double rsiValue =
                    rsi.getValue(index).doubleValue();

            double emaValue =
                    ema.getValue(index).doubleValue();

            double atrValue =
                    atr.getValue(index).doubleValue();

            if (!Double.isFinite(rsiValue)
                    || !Double.isFinite(emaValue)
                    || !Double.isFinite(atrValue)
                    || atrValue <= 0) {

                return null;
            }

            return new IndicatorValues(
                    rsiValue,
                    emaValue,
                    atrValue
            );

        } catch (Exception e) {

            log.error("Indicator calculation failed.", e);
            return null;
        }
    }

    public void updateIndicators(BarSeries series) {

        IndicatorValues values =
                calculateIndicatorValues(series);

        if (values == null) {
            indicatorsReady = false;
            return;
        }

        latestRsi = values.rsi();
        latestEma = values.ema();
        latestAtr = values.atr();

        indicatorsReady = true;

        log.debug(
                "Indicators updated. RSI={}, EMA={}, ATR={}",
                latestRsi,
                latestEma,
                latestAtr
        );
    }

    public void evaluate(
            UserEntity user,
            BarSeries series,
            double currentPrice
    ) {

        if (user == null || user.getId() == null) {
            log.warn("Strategy evaluation skipped: invalid user.");
            return;
        }

        if (series == null || series.getBarCount() == 0) {
            return;
        }

        if (!Double.isFinite(currentPrice) || currentPrice <= 0) {
            return;
        }

        distributedStrategyLockService.executeWithLock(
                user.getId(),
                () -> {

                    StrategyState state = getState(user);

                    synchronized (state) {

                        evaluateLocked(
                                user,
                                series,
                                currentPrice,
                                state
                        );
                    }

                    return null;
                }
        );
    }

    private void evaluateLocked(
            UserEntity user,
            BarSeries series,
            double currentPrice,
            StrategyState state
    ) {

        state.barCount = series.getBarCount();
        state.lastPrice = currentPrice;

        StrategySettings settings = loadSettings(user);
        if (!settings.equals(state.settings)) {
            state.oversoldDetected = false;
            state.confirmationCount = 0;
            state.settings = settings;
        }

        if (state.barCount < EMA_PERIOD + 1) {
            return;
        }

        try {

            positionReconciliationService
                    .reconcileUserPositions(user);

        } catch (Exception e) {

            log.error(
                    "Strategy paused: position reconciliation failed for user {}.",
                    user.getUsername(),
                    e
            );

            return;
        }

        refreshPositionState(user, state);

        if (hasUnresolvedOrder(user)) {

            state.orderPending = true;

            log.warn(
                    "Strategy paused because user {} has an unresolved order.",
                    user.getUsername()
            );

            return;
        }

        state.orderPending = false;

        IndicatorValues indicators =
                calculateIndicatorValues(series);

        if (indicators == null) {
            return;
        }

        double rsiValue = indicators.rsi();
        double emaValue = indicators.ema();
        double atrValue = indicators.atr();

        state.lastRsi = rsiValue;

        log.info(
                "Strategy: user={}, price={}, RSI={}, EMA={}, ATR={}, position={}",
                user.getUsername(),
                currentPrice,
                rsiValue,
                emaValue,
                atrValue,
                state.hasOpenPosition
        );

        if (state.hasOpenPosition) {

            managePosition(
                    user,
                    state,
                    currentPrice,
                    rsiValue,
                    settings.exitRsi()
            );

            return;
        }

        if (rsiValue < settings.oversoldRsi()) {

            state.oversoldDetected = true;
            state.confirmationCount = 0;

            log.info(
                    "Oversold detected. user={}, RSI={}",
                    user.getUsername(),
                    rsiValue
            );

            return;
        }

        boolean trendAllowed = !settings.ema50Enabled() || currentPrice > emaValue;
        if (state.oversoldDetected
                && rsiValue > settings.entryRsi()
                && trendAllowed) {

            state.confirmationCount++;

            if (state.confirmationCount >= settings.confirmationCount()) {

                openPosition(
                        user,
                        state,
                        currentPrice,
                        atrValue
                );

            } else {

                log.info(
                        "Signal detected but awaiting confirmation. user={}, count={}/{}",
                        user.getUsername(),
                        state.confirmationCount,
                        settings.confirmationCount()
                );
            }

        } else {

            if (rsiValue <= settings.entryRsi() || !state.oversoldDetected || !trendAllowed) {
                state.confirmationCount = 0;
            }
        }
    }

    private StrategySettings loadSettings(UserEntity user) {
        BotConfigurationEntity config = configurationRepository
                .findByUserIdAndMarketAndSymbol(user.getId(), "BINANCE_SPOT", SYMBOL).orElse(null);
        if (config == null || !"CUSTOM".equalsIgnoreCase(config.getStrategyMode())) {
            return new StrategySettings(DEFAULT_OVERSOLD_RSI, DEFAULT_ENTRY_RSI, DEFAULT_EXIT_RSI, true,
                    DEFAULT_CONFIRMATION_THRESHOLD);
        }
        return new StrategySettings(config.getRsiOversold().doubleValue(), config.getRsiEntry().doubleValue(),
                config.getRsiOverbought().doubleValue(), Boolean.TRUE.equals(config.getEma50Enabled()),
                config.getConfirmationCount() == null ? DEFAULT_CONFIRMATION_THRESHOLD : config.getConfirmationCount());
    }

    private boolean hasUnresolvedOrder(UserEntity user) {

        List<OrderEntity> orders =
                orderRepository.findByUserAndMarketAndStatusInOrderByCreatedAtAsc(
                        user,
                        "BINANCE_SPOT",
                        List.copyOf(UNRESOLVED_ORDER_STATUSES)
                );

        if (!orders.isEmpty()) {

            log.warn(
                    "Unresolved order found. user={}, orderCount={}, clientOrderId={}",
                    user.getUsername(),
                    orders.size(),
                    orders.get(0).getClientOrderId()
            );

            return true;
        }

        return false;
    }

    private void openPosition(
            UserEntity user,
            StrategyState state,
            double price,
            double atrValue
    ) {

        state.orderPending = true;

        try {

            refreshPositionState(user, state);

            if (state.hasOpenPosition) {

                log.warn(
                        "BUY skipped: an active position already exists. user={}",
                        user.getUsername()
                );

                return;
            }

            if (hasUnresolvedOrder(user)) {
                return;
            }

            BigDecimal availableUsdt =
                    orderExecutionService.getAvailableBalance(
                            user,
                            "USDT"
                    );

            if (availableUsdt == null
                    || availableUsdt.signum() <= 0) {

                log.warn(
                        "No available USDT balance. user={}",
                        user.getUsername()
                );

                return;
            }

            BigDecimal entry = BigDecimal.valueOf(price);

            BigDecimal stopDistance = BigDecimal.valueOf(
                    atrValue * STOP_ATR_MULTIPLIER
            );

            if (stopDistance.signum() <= 0) {
                return;
            }

            BigDecimal riskAmount =
                    availableUsdt.multiply(
                            BigDecimal.valueOf(RISK_PERCENT)
                    );

            BigDecimal quantity = riskAmount.divide(
                    stopDistance,
                    12,
                    RoundingMode.DOWN
            );

            BigDecimal affordableQuantity =
                    availableUsdt.divide(
                            entry,
                            12,
                            RoundingMode.DOWN
                    );

            quantity = quantity.min(affordableQuantity);

            OrderExecutionService.SymbolRules rules =
                    orderExecutionService.getSymbolRules(
                            user,
                            SYMBOL
                    );

            if (rules == null
                    || rules.marketStepSize() == null
                    || rules.marketMinQty() == null
                    || rules.minNotional() == null) {

                log.error(
                        "BUY skipped: invalid symbol rules. user={}, symbol={}",
                        user.getUsername(),
                        SYMBOL
                );

                return;
            }

            quantity = orderExecutionService.roundQuantityDown(
                    quantity,
                    rules.marketStepSize()
            );

            if (quantity == null || quantity.signum() <= 0) {

                log.warn(
                        "BUY skipped: invalid quantity after exchange rounding. user={}, quantity={}",
                        user.getUsername(),
                        quantity
                );

                return;
            }

            BigDecimal estimatedNotional =
                    quantity.multiply(entry);

            if (quantity.compareTo(rules.marketMinQty()) < 0
                    || estimatedNotional.compareTo(
                    rules.minNotional()) < 0) {

                log.warn(
                        "BUY quantity below exchange minimum. user={}, quantity={}, notional={}",
                        user.getUsername(),
                        quantity,
                        estimatedNotional
                );

                return;
            }

            BigDecimal plannedStopLoss =
                    entry.subtract(stopDistance);

            BigDecimal plannedTakeProfit =
                    entry.add(
                            BigDecimal.valueOf(
                                    atrValue * TARGET_ATR_MULTIPLIER
                            )
                    );

            OrderExecutionService.OrderResult result =
                    orderExecutionService.executeMarketOrder(
                            user,
                            SYMBOL,
                            "BUY",
                            quantity,
                            entry,
                            plannedStopLoss,
                            plannedTakeProfit
                    );

            if (result == null
                    || result.executedQuantity() == null
                    || result.executedQuantity().signum() <= 0) {

                log.warn(
                        "BUY has no confirmed execution. user={}, status={}",
                        user.getUsername(),
                        result == null ? "NO_RESULT" : result.status()
                );

                return;
            }

            positionReconciliationService
                    .reconcileUserPositions(user);

            refreshPositionState(user, state);

            state.oversoldDetected = false;
            state.confirmationCount = 0;

            log.info(
                    "BUY processed. user={}, orderId={}, status={}, executed={}",
                    user.getUsername(),
                    result.orderId(),
                    result.status(),
                    result.executedQuantity()
            );

        } catch (Exception e) {

            log.error(
                    "BUY processing failed for user {}. "
                            + "Order reconciliation is required before retrying.",
                    user.getUsername(),
                    e
            );

        } finally {

            state.orderPending = false;
        }
    }

    private void managePosition(
            UserEntity user,
            StrategyState state,
            double price,
            double rsiValue,
            double exitRsi
    ) {

        if (state.stopLossPrice <= 0
                || state.takeProfitPrice <= 0) {

            log.error(
                    "Position management skipped: invalid SL/TP. user={}",
                    user.getUsername()
            );

            return;
        }

        String reason = null;

        if (price <= state.stopLossPrice) {
            reason = "STOP_LOSS";
        } else if (price >= state.takeProfitPrice) {
            reason = "TAKE_PROFIT";
        } else if (rsiValue >= exitRsi) {
            reason = "RSI_EXIT";
        }

        if (reason != null) {
            closePosition(user, state, price, reason);
        }
    }

    private void closePosition(
            UserEntity user,
            StrategyState state,
            double price,
            String reason
    ) {

        state.orderPending = true;

        try {

            refreshPositionState(user, state);

            if (!state.hasOpenPosition
                    || state.positionEntity == null) {

                log.warn(
                        "SELL skipped: no active position. user={}",
                        user.getUsername()
                );

                return;
            }

            if (hasUnresolvedOrder(user)) {
                return;
            }

            BigDecimal availableBtc =
                    orderExecutionService.getAvailableBalance(
                            user,
                            "BTC"
                    );

            if (availableBtc == null
                    || availableBtc.signum() <= 0) {

                log.error(
                        "No available BTC balance. user={}",
                        user.getUsername()
                );

                return;
            }

            BigDecimal quantity =
                    state.positionQuantity.min(availableBtc);

            OrderExecutionService.SymbolRules rules =
                    orderExecutionService.getSymbolRules(
                            user,
                            SYMBOL
                    );

            if (rules == null
                    || rules.marketStepSize() == null
                    || rules.marketMinQty() == null
                    || rules.minNotional() == null) {

                log.error(
                        "SELL skipped: invalid symbol rules. user={}, symbol={}",
                        user.getUsername(),
                        SYMBOL
                );

                return;
            }

            quantity = orderExecutionService.roundQuantityDown(
                    quantity,
                    rules.marketStepSize()
            );

            if (quantity == null || quantity.signum() <= 0) {

                log.warn(
                        "SELL skipped: invalid quantity after exchange rounding. user={}, quantity={}",
                        user.getUsername(),
                        quantity
                );

                return;
            }

            BigDecimal estimatedNotional =
                    quantity.multiply(BigDecimal.valueOf(price));

            if (quantity.compareTo(rules.marketMinQty()) < 0
                    || estimatedNotional.compareTo(
                    rules.minNotional()) < 0) {

                log.error(
                        "SELL quantity below exchange minimum. user={}, quantity={}, notional={}",
                        user.getUsername(),
                        quantity,
                        estimatedNotional
                );

                return;
            }

            OrderExecutionService.OrderResult result =
                    orderExecutionService.executeMarketOrder(
                            user,
                            SYMBOL,
                            "SELL",
                            quantity,
                            BigDecimal.valueOf(price)
                    );

            if (result == null
                    || result.executedQuantity() == null
                    || result.executedQuantity().signum() <= 0) {

                log.warn(
                        "SELL has no confirmed execution. user={}, status={}",
                        user.getUsername(),
                        result == null ? "NO_RESULT" : result.status()
                );

                return;
            }

            positionReconciliationService
                    .reconcileUserPositions(user);

            refreshPositionState(user, state);

            log.info(
                    "SELL processed. user={}, reason={}, orderId={}, status={}, executed={}",
                    user.getUsername(),
                    reason,
                    result.orderId(),
                    result.status(),
                    result.executedQuantity()
            );

        } catch (Exception e) {

            log.error(
                    "SELL processing failed for user {}. "
                            + "Order reconciliation is required before retrying.",
                    user.getUsername(),
                    e
            );

        } finally {

            state.orderPending = false;
        }
    }

    private void refreshPositionState(
            UserEntity user,
            StrategyState state
    ) {

        List<PositionEntity> positions =
                positionRepository.findByUserIdAndSymbol(
                        user.getId(),
                        SYMBOL
                );

        PositionEntity activePosition = null;

        for (PositionEntity position : positions) {

            if (ACTIVE_POSITION_STATUSES.contains(position.getStatus())) {

                if (activePosition != null) {

                    throw new IllegalStateException(
                            "Multiple active positions found for user "
                                    + user.getId()
                                    + " and symbol "
                                    + SYMBOL
                    );
                }

                activePosition = position;
            }
        }

        if (activePosition == null) {
            clearPositionState(state);
            return;
        }

        BigDecimal remaining =
                activePosition.getRemainingQuantity();

        if (remaining == null) {
            remaining = activePosition.getQuantity();
        }

        if (remaining == null || remaining.signum() <= 0) {

            throw new IllegalStateException(
                    "Invalid remaining position quantity. Position ID: "
                            + activePosition.getId()
            );
        }

        if (activePosition.getEntryPrice() == null
                || activePosition.getStopLossPrice() == null
                || activePosition.getTakeProfitPrice() == null) {

            throw new IllegalStateException(
                    "Position has incomplete price information. Position ID: "
                            + activePosition.getId()
            );
        }

        state.positionEntity = activePosition;
        state.hasOpenPosition = true;
        state.positionQuantity = remaining;

        state.entryPrice =
                activePosition.getEntryPrice().doubleValue();

        state.stopLossPrice =
                activePosition.getStopLossPrice().doubleValue();

        state.takeProfitPrice =
                activePosition.getTakeProfitPrice().doubleValue();
    }

    private void clearPositionState(StrategyState state) {

        state.positionEntity = null;
        state.hasOpenPosition = false;
        state.positionQuantity = BigDecimal.ZERO;

        state.entryPrice = 0.0;
        state.stopLossPrice = 0.0;
        state.takeProfitPrice = 0.0;
    }

    public boolean hasOpenPosition(UserEntity user) {

        StrategyState state = getState(user);

        synchronized (state) {
            refreshPositionState(user, state);
            return state.hasOpenPosition;
        }
    }

    public BigDecimal getPositionQuantity(UserEntity user) {

        StrategyState state = getState(user);

        synchronized (state) {
            refreshPositionState(user, state);
            return state.positionQuantity;
        }
    }

    public double getEntryPrice(UserEntity user) {

        StrategyState state = getState(user);

        synchronized (state) {
            refreshPositionState(user, state);
            return state.entryPrice;
        }
    }

    public double getStopLossPrice(UserEntity user) {

        StrategyState state = getState(user);

        synchronized (state) {
            refreshPositionState(user, state);
            return state.stopLossPrice;
        }
    }

    public double getTakeProfitPrice(UserEntity user) {

        StrategyState state = getState(user);

        synchronized (state) {
            refreshPositionState(user, state);
            return state.takeProfitPrice;
        }
    }

    public double getLastRsi(UserEntity user) {
        return indicatorsReady ? latestRsi : 0.0;
    }

    public double getLatestEma() {
        return indicatorsReady ? latestEma : 0.0;
    }

    public double getLatestAtr() {
        return indicatorsReady ? latestAtr : 0.0;
    }

    private StrategyState getState(UserEntity user) {

        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException("Invalid user.");
        }

        return userStates.computeIfAbsent(
                user.getId(),
                this::loadStateFromDatabase
        );
    }

    private StrategyState loadStateFromDatabase(Long userId) {

        StrategyState state = new StrategyState();

        List<PositionEntity> positions =
                positionRepository.findByUserIdAndSymbol(
                        userId,
                        SYMBOL
                );

        for (PositionEntity position : positions) {

            if (ACTIVE_POSITION_STATUSES.contains(position.getStatus())) {

                BigDecimal remaining =
                        position.getRemainingQuantity();

                if (remaining == null) {
                    remaining = position.getQuantity();
                }

                if (remaining == null || remaining.signum() <= 0
                        || position.getEntryPrice() == null
                        || position.getStopLossPrice() == null
                        || position.getTakeProfitPrice() == null) {

                    throw new IllegalStateException(
                            "Cannot restore incomplete position. Position ID: "
                                    + position.getId()
                    );
                }

                if (state.hasOpenPosition) {

                    throw new IllegalStateException(
                            "Multiple active positions found for user "
                                    + userId
                    );
                }

                state.positionEntity = position;
                state.hasOpenPosition = true;
                state.positionQuantity = remaining;

                state.entryPrice =
                        position.getEntryPrice().doubleValue();

                state.stopLossPrice =
                        position.getStopLossPrice().doubleValue();

                state.takeProfitPrice =
                        position.getTakeProfitPrice().doubleValue();
            }
        }

        return state;
    }

    private static class StrategyState {

        private boolean hasOpenPosition = false;
        private boolean oversoldDetected = false;
        private boolean orderPending = false;

        private int barCount = 0;

        private double entryPrice = 0.0;
        private double stopLossPrice = 0.0;
        private double takeProfitPrice = 0.0;

        private double lastPrice = 0.0;
        private double lastRsi = 0.0;
        private double lastEma = 0.0;

        private int confirmationCount = 0;

        private BigDecimal positionQuantity = BigDecimal.ZERO;

        private PositionEntity positionEntity;
        private StrategySettings settings;
    }

    private record StrategySettings(double oversoldRsi, double entryRsi, double exitRsi,
                                    boolean ema50Enabled, int confirmationCount) { }
}
