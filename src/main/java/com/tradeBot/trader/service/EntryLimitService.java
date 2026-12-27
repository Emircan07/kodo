package com.tradeBot.trader.service;

import com.tradeBot.trader.config.SecurityEvents;
import com.tradeBot.trader.entity.AutomationLimitsEntity;
import com.tradeBot.trader.entity.DailyEquityEntity;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.AutomationLimitsRepository;
import com.tradeBot.trader.repository.DailyEquityRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** The user's own ceilings on automatic buys. They never touch sells: open positions stay managed. */
@Slf4j
@Service
public class EntryLimitService {

    private static final String BINANCE = "BINANCE_SPOT";
    private static final String STOCKS = EquityOrderService.MARKET;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal MAX_DAILY_LOSS_PERCENT = new BigDecimal("5");
    private static final int MAX_DAILY_ENTRIES = 20;
    private static final BigDecimal MAX_POSITION_PERCENT = new BigDecimal("50");

    private final AutomationLimitsRepository limitsRepository;
    private final DailyEquityRepository equityRepository;
    private final OrderRepository orderRepository;
    private final PositionRepository positionRepository;
    private final AccountService accountService;
    private final MarketDataService marketDataService;
    private final BinanceMarketCatalogService marketCatalogService;
    private final AlpacaPaperService alpacaPaperService;
    private final Clock clock;

    @Autowired
    public EntryLimitService(AutomationLimitsRepository limitsRepository, DailyEquityRepository equityRepository,
                             OrderRepository orderRepository, PositionRepository positionRepository,
                             AccountService accountService, MarketDataService marketDataService,
                             BinanceMarketCatalogService marketCatalogService, AlpacaPaperService alpacaPaperService) {
        this(limitsRepository, equityRepository, orderRepository, positionRepository, accountService,
                marketDataService, marketCatalogService, alpacaPaperService, Clock.systemUTC());
    }

    EntryLimitService(AutomationLimitsRepository limitsRepository, DailyEquityRepository equityRepository,
                      OrderRepository orderRepository, PositionRepository positionRepository,
                      AccountService accountService, MarketDataService marketDataService,
                      BinanceMarketCatalogService marketCatalogService, AlpacaPaperService alpacaPaperService,
                      Clock clock) {
        this.limitsRepository = limitsRepository;
        this.equityRepository = equityRepository;
        this.orderRepository = orderRepository;
        this.positionRepository = positionRepository;
        this.accountService = accountService;
        this.marketDataService = marketDataService;
        this.marketCatalogService = marketCatalogService;
        this.alpacaPaperService = alpacaPaperService;
        this.clock = clock;
    }

    /** Why the bot may not buy on this market right now; empty when it may. */
    public Optional<String> blockReason(UserEntity user, String market) {
        AutomationLimitsEntity limits = limits(user.getId());
        return reason(limits, () -> entriesToday(user, market), () -> lossPercent(user, market));
    }

    /** Shrinks an order so that the position is worth at most the allowed share of the available balance. */
    public BigDecimal capQuantity(Long userId, BigDecimal quantity, BigDecimal price, BigDecimal available) {
        BigDecimal percent = limits(userId).getMaxPositionPercent();
        if (percent == null) return quantity;
        return quantity.min(available.multiply(percent).divide(HUNDRED.multiply(price), 8, RoundingMode.DOWN));
    }

    public LimitsView view(UserEntity user) {
        AutomationLimitsEntity limits = limits(user.getId());
        return new LimitsView(limits.getDailyLossPercent(), limits.getDailyMaxEntries(), limits.getMaxPositionPercent(),
                limits.isEntriesPaused(), limits.getPausedAt(),
                List.of(status(user, limits, BINANCE), status(user, limits, STOCKS)));
    }

    public LimitsView update(UserEntity user, LimitsRequest request) {
        BigDecimal loss = percent(request.dailyLossPercent(), MAX_DAILY_LOSS_PERCENT,
                "Günlük zarar sınırı %0,01 ile %5 arasında olmalı.");
        BigDecimal position = percent(request.maxPositionPercent(), MAX_POSITION_PERCENT,
                "Azami pozisyon %0,01 ile %50 arasında olmalı.");
        Integer entries = request.dailyMaxEntries();
        if (entries != null && (entries < 1 || entries > MAX_DAILY_ENTRIES)) {
            throw invalid("Günlük alım sınırı 1 ile 20 arasında olmalı.");
        }
        limitsRepository.createIfMissing(user.getId());
        limitsRepository.setLimits(user.getId(), loss, entries, position);
        return view(user);
    }

    public LimitsView pause(UserEntity user, String actor) {
        limitsRepository.createIfMissing(user.getId());
        limitsRepository.setPaused(user.getId(), true, OffsetDateTime.now(clock), actor);
        SecurityEvents.info("BOT_ENTRIES_PAUSED", "userId=" + user.getId() + " actor=" + actor);
        return view(user);
    }

    public LimitsView resume(UserEntity user) {
        limitsRepository.setPaused(user.getId(), false, null, null);
        SecurityEvents.info("BOT_ENTRIES_RESUMED", "userId=" + user.getId());
        return view(user);
    }

    private AutomationLimitsEntity limits(Long userId) {
        return limitsRepository.findById(userId).orElseGet(AutomationLimitsEntity::new);
    }

    private MarketStatus status(UserEntity user, AutomationLimitsEntity limits, String market) {
        long entries = entriesToday(user, market);
        String key = BINANCE.equals(market) ? user.getBinanceApiKey() : user.getAlpacaPaperApiKey();
        boolean measured = limits.getDailyLossPercent() != null && key != null && !key.isBlank();
        BigDecimal loss = measured ? lossPercent(user, market) : null;
        // An account that is not connected has no loss to measure; do not report it as a failure.
        String reason = reason(limits, () -> entries, () -> measured ? loss : BigDecimal.ZERO).orElse(null);
        return new MarketStatus(market, entries, loss == null ? null : loss.setScale(2, RoundingMode.HALF_UP), reason);
    }

    private static Optional<String> reason(AutomationLimitsEntity limits, LongSupplier entriesToday,
                                           Supplier<BigDecimal> lossPercent) {
        if (limits.isEntriesPaused()) return Optional.of("Acil durdurma açık; bot yeni alım yapmıyor.");
        Integer maxEntries = limits.getDailyMaxEntries();
        if (maxEntries != null) {
            long entries = entriesToday.getAsLong();
            if (entries >= maxEntries) {
                return Optional.of("Günlük alım sınırı doldu (" + entries + "/" + maxEntries + "). Yeni alım yarın açılır.");
            }
        }
        BigDecimal maxLoss = limits.getDailyLossPercent();
        if (maxLoss != null) {
            BigDecimal loss = lossPercent.get();
            if (loss == null) return Optional.of("Günlük zarar hesaplanamadı; güvenlik için yeni alım yapılmıyor.");
            if (loss.compareTo(maxLoss) >= 0) {
                return Optional.of("Günlük zarar sınırına ulaşıldı (%"
                        + maxLoss.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',')
                        + "). Yeni alım yarın açılır.");
            }
        }
        return Optional.empty();
    }

    private long entriesToday(UserEntity user, String market) {
        return orderRepository.countByUserAndMarketAndSideAndPerformedByAndStatusNotAndCreatedAtGreaterThanEqual(
                user, market, "BUY", "BOT", "REJECTED", dayStart(market));
    }

    /** Today's loss as a share of the day's opening value, zero when not losing; null when it cannot be measured. */
    private BigDecimal lossPercent(UserEntity user, String market) {
        try {
            BigDecimal opening = openingEquity(user, market);
            if (opening == null || opening.signum() <= 0) return null;
            List<PositionEntity> positions = positionRepository.findOpenOrClosedSince(user.getId(), market, dayStart(market));
            List<PositionEntity> open = positions.stream().filter(position -> !"CLOSED".equals(position.getStatus())).toList();
            Map<String, BigDecimal> prices = open.isEmpty() ? Map.of()
                    : prices(user, market, open.stream().map(PositionEntity::getSymbol).distinct().toList());
            BigDecimal result = BigDecimal.ZERO;
            for (PositionEntity position : positions) {
                if (position.getRealizedNetPnl() != null) result = result.add(position.getRealizedNetPnl());
            }
            // Losses carried over from earlier days count on purpose: they are still at risk today.
            for (PositionEntity position : open) {
                BigDecimal price = prices.get(position.getSymbol());
                if (price == null || price.signum() <= 0) return null;
                BigDecimal remaining = position.getRemainingQuantity() == null
                        ? position.getQuantity() : position.getRemainingQuantity();
                result = result.add(price.subtract(position.getEntryPrice()).multiply(remaining));
            }
            return result.negate().max(BigDecimal.ZERO).multiply(HUNDRED).divide(opening, 8, RoundingMode.HALF_UP);
        } catch (RuntimeException failure) {
            log.warn("Daily loss could not be measured for user={}, market={}: {}", user.getId(), market, failure.getMessage());
            return null;
        }
    }

    private Map<String, BigDecimal> prices(UserEntity user, String market, List<String> symbols) {
        // shortcut: Alpaca prices come 20 symbols at a time; more open stock positions than that block new buys.
        return BINANCE.equals(market) ? marketCatalogService.getPrices(symbols)
                : alpacaPaperService.getLatestPrices(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), symbols);
    }

    private BigDecimal openingEquity(UserEntity user, String market) {
        LocalDate today = tradingDay(market);
        Optional<DailyEquityEntity> stored = equityRepository.findById(
                new DailyEquityEntity.Key(user.getId(), market, today));
        if (stored.isPresent()) return stored.get().getEquity();
        BigDecimal equity;
        if (BINANCE.equals(market)) {
            double btcPrice = marketDataService.getCurrentPrice();
            // Without a BTC price the total would leave out the user's BTC and stay wrong all day.
            if (btcPrice <= 0) return null;
            equity = BigDecimal.valueOf(accountService.getAccountBalanceForUser(user, btcPrice).getTotalBalanceUsdt());
        } else {
            equity = alpacaPaperService.verifyAndGetAccount(
                    user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret()).portfolioValue();
        }
        if (equity == null || equity.signum() <= 0) return null;
        equityRepository.recordIfMissing(user.getId(), market, today, equity);
        return equity;
    }

    LocalDate tradingDay(String market) {
        return LocalDate.ofInstant(clock.instant(), zone(market));
    }

    private OffsetDateTime dayStart(String market) {
        return tradingDay(market).atStartOfDay(zone(market)).toOffsetDateTime();
    }

    private static ZoneId zone(String market) {
        return STOCKS.equals(market) ? ZoneId.of("America/New_York") : ZoneOffset.UTC;
    }

    private static BigDecimal percent(BigDecimal value, BigDecimal max, String message) {
        if (value == null) return null;
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
        if (rounded.signum() <= 0 || rounded.compareTo(max) > 0) throw invalid(message);
        return rounded;
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public record LimitsRequest(BigDecimal dailyLossPercent, Integer dailyMaxEntries, BigDecimal maxPositionPercent) { }

    public record LimitsView(BigDecimal dailyLossPercent, Integer dailyMaxEntries, BigDecimal maxPositionPercent,
                             boolean entriesPaused, OffsetDateTime pausedAt, List<MarketStatus> markets) { }

    /** lossPercent is null when no loss limit is set, the account is not connected, or it could not be measured. */
    public record MarketStatus(String market, long entriesToday, BigDecimal lossPercent, String blockReason) { }
}
