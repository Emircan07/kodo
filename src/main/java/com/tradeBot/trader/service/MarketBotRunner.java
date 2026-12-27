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
import com.tradeBot.trader.service.AlpacaPaperService.PaperPosition;
import com.tradeBot.trader.service.MarketDataService.MarketCandle;
import com.tradeBot.trader.strategy.RsiStrategyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class MarketBotRunner {
    private static final BigDecimal STOP_ATR_MULTIPLIER = new BigDecimal("2.0");
    private static final BigDecimal TARGET_ATR_MULTIPLIER = new BigDecimal("3.0");
    private static final Set<String> UNRESOLVED = Set.of("PENDING", "NEW", "PARTIALLY_FILLED");

    private final BotConfigurationRepository configurationRepository;
    private final BotSessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final PositionRepository positionRepository;
    private final OrderRepository orderRepository;
    private final MarketDataService marketDataService;
    private final AlpacaPaperService alpacaPaperService;
    private final BinanceMarketCatalogService marketCatalogService;
    private final OrderExecutionService orderExecutionService;
    private final PositionReconciliationService positionReconciliationService;
    private final RsiStrategyService rsiStrategyService;
    private final DistributedStrategyLockService distributedLock;
    private final MarketBotService marketBotService;
    private final EquityOrderService equityOrderService;
    private final EntryLimitService entryLimitService;

    @Scheduled(initialDelay = 30_000, fixedDelay = 15_000)
    public void evaluateEnabledBots() {
        for (BotConfigurationEntity config : configurationRepository.findByEnabledTrue()) {
            UserEntity user = userRepository.findById(config.getUserId()).orElse(null);
            if (user == null) continue;
            try {
                distributedLock.executeWithLock(user.getId(), () -> {
                    // Re-read under the lock: the list copy may predate a stop written meanwhile.
                    configurationRepository.findById(config.getId()).ifPresent(fresh -> evaluateOne(user, fresh));
                    return null;
                });
            } catch (org.springframework.dao.OptimisticLockingFailureException concurrentChange) {
                // A stop landed mid-evaluation; the next cycle re-reads it. Not a user-facing error.
                log.debug("Bot configuration {} changed during evaluation", config.getId());
            } catch (Exception exception) {
                String reason = describeFailure(config.getMarket(), exception);
                markError(config.getId(), exception, reason);
                if (reason != null) {
                    // Network trouble with the exchange: one readable line, no stack trace.
                    log.warn("Bot skipped this cycle for user={}, market={}, symbol={}: {}",
                            user.getId(), config.getMarket(), config.getSymbol(), reason);
                } else {
                    log.warn("Market bot evaluation failed for user={}, market={}, symbol={}",
                            user.getId(), config.getMarket(), config.getSymbol(), exception);
                }
            }
        }
    }

    private void evaluateOne(UserEntity user, BotConfigurationEntity config) {
        if (!Boolean.TRUE.equals(config.getEnabled())) return;
        validateCredentials(user, config);
        boolean stocks = config.getMarket().equals("US_STOCKS");
        if (stocks) {
            equityOrderService.reconcilePending(user);
            positionReconciliationService.reconcileUserPositions(user);
            config = adoptLegacyStockPosition(user, config);
        }
        boolean entriesBlocked = Boolean.TRUE.equals(config.getEntriesBlocked());
        if (entriesBlocked && isFlat(user, config)) {
            marketBotService.disable(config);
            return;
        }
        long currentMinuteStart = Math.floorDiv(Instant.now().getEpochSecond(), 60) * 60;
        long expectedClosedBarStart = currentMinuteStart - 60;
        OffsetDateTime expectedClosedBarAt = OffsetDateTime.ofInstant(
                Instant.ofEpochSecond(expectedClosedBarStart), ZoneOffset.UTC);
        if (config.getLastProcessedCandleAt() != null
                && !config.getLastProcessedCandleAt().isBefore(expectedClosedBarAt)) return;
        OffsetDateTime fetchStartedAt = OffsetDateTime.now(ZoneOffset.UTC);
        if (config.getLastCandleFetchAt() != null
                && config.getLastCandleFetchAt().isAfter(fetchStartedAt.minusSeconds(50))) return;
        config.setLastCandleFetchAt(fetchStartedAt);
        // Keep the returned copy: save() bumps @Version, so saving the old instance again would be rejected as stale.
        config = configurationRepository.save(config);

        List<MarketCandle> candles = candlesFor(user, config);
        long now = Instant.now().getEpochSecond();
        candles = candles.stream().filter(candle -> candle.time() + 60 <= now).toList();
        if (candles.size() < BotRsiPreviewService.MIN_CANDLES) {
            config.setLastError("RSI için yeterli mum yok (" + candles.size() + "/" + BotRsiPreviewService.MIN_CANDLES
                    + "). Yeni mumlar geldikçe bot değerlendirmeye başlayacak.");
            configurationRepository.save(config);
            return;
        }
        BarSeries series = toSeries(config.getSymbol(), candles);
        RsiStrategyService.IndicatorValues indicators = rsiStrategyService.calculateIndicatorValues(series);
        if (indicators == null) return;
        // RSI is recorded on every fetch, even when the last bar is too old to trade on.
        config.setLastRsi(BigDecimal.valueOf(indicators.rsi()).setScale(2, RoundingMode.HALF_UP));

        MarketCandle latest = candles.get(candles.size() - 1);
        long staleSeconds = now - (latest.time() + 60);
        if (staleSeconds > 180) {
            config.setLastError("Son mum " + (staleSeconds / 60) + " dakika önce kapandı (piyasa kapalı ya da işlem az). "
                    + "RSI güncel; yeni mum gelince alım-satım değerlendirilecek.");
            configurationRepository.save(config);
            return;
        }
        OffsetDateTime barAt = OffsetDateTime.ofInstant(Instant.ofEpochSecond(latest.time()), ZoneOffset.UTC);
        if (config.getLastProcessedCandleAt() != null && !barAt.isAfter(config.getLastProcessedCandleAt())) {
            configurationRepository.save(config);
            return;
        }

        config.setLastProcessedCandleAt(barAt);
        config.setLastError(null);
        // Read before booking: a fee that arrives in between must not look like coins sold by hand.
        String symbol = config.getSymbol();
        boolean feesPending = !stocks && orderRepository.findOrdersPendingCommissionSync(user.getId()).stream()
                .anyMatch(order -> symbol.equalsIgnoreCase(order.getSymbol()));
        if (!stocks) {
            positionReconciliationService.reconcileUserPositions(user);
        }

        // A person's own stock order may wait for weeks; it holds back buys but must not suspend the bot's stop.
        if (stocks ? hasUnresolvedBotOrder(user, config) : hasUnresolvedOrder(user, config)) {
            config.setLastError("Emir durumu eşitleniyor; yeni emir gönderilmiyor.");
            configurationRepository.save(config);
            return;
        }

        PositionEntity position = openPosition(user, config);
        boolean otherOrderOpen = stocks && (hasUnresolvedOrder(user, config) || alpacaPaperService.hasOpenOrders(
                user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), config.getSymbol()));
        if (otherOrderOpen && position == null) {
            config.setLastError("Alpaca Paper emri tamamlanmayı bekliyor.");
            configurationRepository.save(config);
            return;
        }

        BigDecimal price = BigDecimal.valueOf(latest.close());
        BigDecimal atr = BigDecimal.valueOf(indicators.atr());
        BigDecimal sellable = position == null ? BigDecimal.ZERO : remaining(position);
        PaperPosition shares = stocks ? alpacaPaperService.getPosition(
                user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), config.getSymbol()) : null;
        OrderExecutionService.AssetBalance coins = stocks || position == null ? null : binanceBalance(user, config);
        BigDecimal held = stocks ? (shares == null ? BigDecimal.ZERO : shares.quantity())
                : coins == null ? sellable : coins.total();
        if (position != null) {
            if (held.compareTo(sellable) < 0) {
                // While another order is still filling, the final holding is unknown; book the difference afterwards.
                if (!otherOrderOpen && !feesPending) positionReconciliationService.writeDownExternalSale(position, held, price);
                sellable = held;
            }
            if (otherOrderOpen) {
                sellable = sellable.min(shares == null ? BigDecimal.ZERO : shares.available());
                config.setLastError("Alpaca'da bu hisse için bekleyen başka bir emir var. Bot kendi hisselerini yönetmeye devam ediyor.");
            }
            boolean exit = shouldExit(config, position, price, indicators.rsi());
            if (!stocks && !feesPending && sellable.signum() > 0
                    && (exit || "PARTIALLY_CLOSED".equals(position.getStatus()))
                    && orderExecutionService.isBelowMinimumOrder(user, config.getSymbol(), sellable, price)) {
                // Binance refuses such a small order for good; without this the bot could neither sell nor stop.
                positionReconciliationService.writeDownExternalSale(position, BigDecimal.ZERO, price);
                config.setLastError("Kalan " + sellable.stripTrailingZeros().toPlainString() + " adet "
                        + config.getSymbol() + " Binance'in en küçük emir sınırının altında; satılamadı ve hesabında kaldı. "
                        + "Bot bu pozisyonu kapattı.");
                exit = false;
            }
            if (coins != null && coins.free().compareTo(sellable) < 0) {
                sellable = coins.free();
                config.setLastError("Coinlerin bir kısmı Binance'teki başka bir emirde kilitli; bot yalnızca boştakini satabilir.");
                exit = exit && !orderExecutionService.isBelowMinimumOrder(user, config.getSymbol(), sellable, price);
            }
            if (exit && sellable.signum() > 0) sellPosition(user, config, sellable, price);
        } else if (held.signum() != 0) {
            config.setLastError("Hesapta elle alınmış " + held.stripTrailingZeros().toPlainString() + " adet "
                    + config.getSymbol() + " var. Bot bunları satmaz ve bu hissede alım yapmaz.");
        } else if (!entriesBlocked) {
            config = maybeBuy(user, config, latest, price, atr, indicators.rsi(), BigDecimal.valueOf(indicators.ema()));
        }
        configurationRepository.save(config);
        sessionRepository.findTopByConfigurationIdAndStatusOrderByCreatedAtDesc(config.getId(), "RUNNING")
                .ifPresent(session -> {
                    session.setLastHeartbeatAt(OffsetDateTime.now());
                    sessionRepository.save(session);
                });
    }

    private List<MarketCandle> candlesFor(UserEntity user, BotConfigurationEntity config) {
        if (config.getMarket().equals("BINANCE_SPOT")) {
            return marketDataService.getCandlesForSymbol(config.getSymbol(), 500);
        }
        return alpacaPaperService.getCandles(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), config.getSymbol(), 500)
                .stream().filter(candle -> candle.time() < Instant.now().getEpochSecond() - 60)
                .map(candle -> new MarketCandle(candle.time(), candle.open(), candle.high(), candle.low(), candle.close(), candle.volume()))
                .toList();
    }

    private BarSeries toSeries(String symbol, List<MarketCandle> candles) {
        return BotRsiPreviewService.toSeries(symbol, candles);
    }

    /** Returns the configuration to keep using: a new instance when it was saved before the order. */
    private BotConfigurationEntity maybeBuy(UserEntity user, BotConfigurationEntity config, MarketCandle candle,
                          BigDecimal price, BigDecimal atr, double rsi, BigDecimal ema) {
        double oversold = config.getRsiOversold().doubleValue();
        double entry = config.getRsiEntry().doubleValue();
        boolean trendAllowed = !Boolean.TRUE.equals(config.getEma50Enabled()) || price.compareTo(ema) > 0;
        if (rsi < oversold) {
            config.setOversoldDetected(true);
            config.setCurrentConfirmationCount(0);
            return config;
        }
        if (!Boolean.TRUE.equals(config.getOversoldDetected()) || rsi <= entry || !trendAllowed) {
            if (rsi <= entry || !trendAllowed) config.setCurrentConfirmationCount(0);
            return config;
        }
        int confirmations = (config.getCurrentConfirmationCount() == null ? 0 : config.getCurrentConfirmationCount()) + 1;
        config.setCurrentConfirmationCount(confirmations);
        if (confirmations < config.getConfirmationCount()) return config;

        String blocked = entryLimitService.blockReason(user, config.getMarket()).orElse(null);
        if (blocked != null) {
            // The signal is dropped: once the block lifts, the bot waits for a fresh one instead of buying late.
            config.setLastError(blocked);
            config.setOversoldDetected(false);
            config.setCurrentConfirmationCount(0);
            return config;
        }

        BigDecimal stopDistance = atr.multiply(STOP_ATR_MULTIPLIER);
        if (stopDistance.signum() <= 0) return config;
        BigDecimal available;
        String quoteAsset = "USD";
        if (config.getMarket().equals("BINANCE_SPOT")) {
            BinanceMarketCatalogService.MarketSymbol pair = marketCatalogService.requireSpotSymbol(config.getSymbol());
            quoteAsset = pair.quoteAsset();
            available = orderExecutionService.getAvailableBalance(user, quoteAsset);
        } else {
            available = alpacaPaperService.verifyAndGetAccount(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret()).buyingPower();
        }
        if (available == null || available.signum() <= 0) return config;
        BigDecimal riskPercent = config.getRiskPercent() == null ? BigDecimal.ONE : config.getRiskPercent();
        BigDecimal riskFraction = riskPercent.divide(new BigDecimal("100"), 8, RoundingMode.DOWN);
        BigDecimal quantity = available.multiply(riskFraction).divide(stopDistance, 8, RoundingMode.DOWN);
        BigDecimal maxQuantity = available.divide(price, 8, RoundingMode.DOWN);
        if (quantity.compareTo(maxQuantity) > 0) quantity = maxQuantity;
        quantity = entryLimitService.capQuantity(user.getId(), quantity, price, available);
        if (config.getMarket().equals("US_STOCKS")) quantity = quantity.setScale(4, RoundingMode.DOWN);
        if (quantity.signum() <= 0) return config;

        BigDecimal stop = price.subtract(stopDistance);
        BigDecimal target = price.add(atr.multiply(TARGET_ATR_MULTIPLIER));
        config.setLastOrderSubmittedAt(OffsetDateTime.now());
        config.setOversoldDetected(false);
        config.setCurrentConfirmationCount(0);
        // Saved first so the used-up signal cannot trigger a second buy when the response is lost.
        config = configurationRepository.save(config);
        if (config.getMarket().equals("BINANCE_SPOT")) {
            orderExecutionService.executeMarketOrder(user, config.getSymbol(), "BUY", quantity, price, stop, target,
                    "BOT", runningSessionId(config));
        } else {
            equityOrderService.submit(user, config.getSymbol(), "BUY", quantity, "BOT", stop, target,
                    runningSessionId(config), null);
        }
        return config;
    }

    /** Null when the balance cannot be read: the stop then works from the ledger alone. */
    private OrderExecutionService.AssetBalance binanceBalance(UserEntity user, BotConfigurationEntity config) {
        try {
            return orderExecutionService.getBalance(user,
                    marketCatalogService.requireSpotSymbol(config.getSymbol()).baseAsset());
        } catch (RuntimeException exception) {
            log.warn("Could not compare the {} position with the Binance balance: {}", config.getSymbol(), exception.toString());
            return null;
        }
    }

    private static boolean shouldExit(BotConfigurationEntity config, PositionEntity position, BigDecimal price, double rsi) {
        BigDecimal stop = position.getStopLossPrice();
        BigDecimal target = position.getTakeProfitPrice();
        return rsi >= config.getRsiOverbought().doubleValue()
                || (stop != null && price.compareTo(stop) <= 0)
                || (target != null && price.compareTo(target) >= 0);
    }

    private void sellPosition(UserEntity user, BotConfigurationEntity config, BigDecimal quantity, BigDecimal price) {
        config.setLastOrderSubmittedAt(OffsetDateTime.now());
        if (config.getMarket().equals("BINANCE_SPOT")) {
            orderExecutionService.executeMarketOrder(user, config.getSymbol(), "SELL", quantity, price, null, null,
                    "BOT", runningSessionId(config));
        } else {
            equityOrderService.submit(user, config.getSymbol(), "SELL", quantity, "BOT", null, null,
                    runningSessionId(config), null);
        }
    }

    /**
     * Stock positions opened before stock orders were recorded kept their stop on the bot itself. The first
     * run after the upgrade moves such a position, with its stop and target, into the ledger.
     */
    private BotConfigurationEntity adoptLegacyStockPosition(UserEntity user, BotConfigurationEntity config) {
        if (config.getActiveStopLossPrice() == null) return config;
        if (openPosition(user, config) == null) {
            if (hasUnresolvedOrder(user, config) || alpacaPaperService.hasOpenOrders(
                    user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), config.getSymbol())) return config;
            PaperPosition held = alpacaPaperService.getPosition(
                    user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), config.getSymbol());
            if (held != null && held.quantity().signum() > 0) {
                positionRepository.save(PositionEntity.builder()
                        .userId(user.getId()).sessionId(runningSessionId(config))
                        .market("US_STOCKS").symbol(config.getSymbol()).side("BUY")
                        .entryPrice(held.averageEntryPrice())
                        .quantity(held.quantity()).remainingQuantity(held.quantity())
                        .stopLossPrice(config.getActiveStopLossPrice())
                        .takeProfitPrice(config.getActiveTakeProfitPrice())
                        .build());
            }
        }
        config.setActiveStopLossPrice(null);
        config.setActiveTakeProfitPrice(null);
        return configurationRepository.save(config);
    }

    private Long runningSessionId(BotConfigurationEntity config) {
        return sessionRepository.findTopByConfigurationIdAndStatusOrderByCreatedAtDesc(config.getId(), "RUNNING")
                .map(BotSessionEntity::getId).orElse(null);
    }

    private static BigDecimal remaining(PositionEntity position) {
        return position.getRemainingQuantity() == null ? position.getQuantity() : position.getRemainingQuantity();
    }

    private PositionEntity openPosition(UserEntity user, BotConfigurationEntity config) {
        return positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(user.getId(), config.getSymbol(), "OPEN")
                .or(() -> positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(user.getId(), config.getSymbol(), "PARTIALLY_CLOSED"))
                .orElse(null);
    }

    private boolean isFlat(UserEntity user, BotConfigurationEntity config) {
        return openPosition(user, config) == null && !hasUnresolvedOrder(user, config)
                && !orderRepository.hasUnbookedBotFill(user.getId(), config.getSymbol(), OffsetDateTime.now().minusDays(1))
                && (!config.getMarket().equals("US_STOCKS") || !alpacaPaperService.hasOpenOrders(
                        user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), config.getSymbol()));
    }

    private boolean hasUnresolvedOrder(UserEntity user, BotConfigurationEntity config) {
        return orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(user, List.copyOf(UNRESOLVED)).stream()
                .anyMatch(order -> config.getSymbol().equalsIgnoreCase(order.getSymbol()));
    }

    private boolean hasUnresolvedBotOrder(UserEntity user, BotConfigurationEntity config) {
        return orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(user, List.copyOf(UNRESOLVED)).stream()
                .anyMatch(order -> "BOT".equals(order.getPerformedBy())
                        && config.getSymbol().equalsIgnoreCase(order.getSymbol()));
    }

    private void validateCredentials(UserEntity user, BotConfigurationEntity config) {
        if (config.getMarket().equals("BINANCE_SPOT")) {
            if (user.getBinanceApiKey() == null || user.getBinanceApiKey().isBlank()
                    || user.getBinanceApiSecret() == null || user.getBinanceApiSecret().isBlank()) {
                throw new IllegalStateException("Binance API bağlantısı gerekli.");
            }
        } else if (user.getAlpacaPaperApiKey() == null || user.getAlpacaPaperApiKey().isBlank()
                || user.getAlpacaPaperApiSecret() == null || user.getAlpacaPaperApiSecret().isBlank()) {
            throw new IllegalStateException("Alpaca Paper bağlantısı gerekli.");
        }
    }

    /**
     * A plain-language reason for failures caused by the exchange or the network (shown on the bot
     * card and logged without a stack trace), or null when the failure is unexpected.
     */
    static String describeFailure(String market, Exception exception) {
        String venue = "US_STOCKS".equals(market) ? "Alpaca" : "Binance";
        if (exception instanceof org.springframework.web.client.ResourceAccessException) {
            boolean timeout = hasCause(exception, java.net.http.HttpTimeoutException.class)
                    || hasCause(exception, java.net.SocketTimeoutException.class);
            return timeout
                    ? venue + " zamanında yanıt vermedi (zaman aşımı). Bot bir sonraki turda tekrar deneyecek; sürerse internet veya VPN bağlantını kontrol et."
                    : venue + " sunucusuna bağlanılamadı. Bot bir sonraki turda tekrar deneyecek; internet veya VPN bağlantını kontrol et.";
        }
        if (exception instanceof org.springframework.web.client.RestClientResponseException response) {
            int status = response.getStatusCode().value();
            if (status == 401 || status == 403) return venue + " API anahtarı reddedildi. Profilindeki bağlantıyı kontrol et.";
            if (status == 429) return venue + " çok fazla istek nedeniyle geçici olarak sınırladı. Bot biraz sonra devam edecek.";
            if (status >= 500) return venue + " geçici bir sunucu hatası verdi (HTTP " + status + "). Bot bir sonraki turda tekrar deneyecek.";
        }
        return null;
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (type.isInstance(current)) return true;
        }
        return false;
    }

    private void markError(Long configId, Exception exception, String reason) {
        String message = reason != null ? reason
                : exception.getMessage() == null ? "Bot verisi veya emir servisi kullanılamıyor." : exception.getMessage();
        try {
            configurationRepository.findById(configId).ifPresent(config -> {
                config.setLastError(message.substring(0, Math.min(message.length(), 1000)));
                configurationRepository.save(config);
            });
        } catch (RuntimeException saveFailure) {
            log.warn("Could not record bot error for configuration={}", configId, saveFailure);
        }
    }
}
