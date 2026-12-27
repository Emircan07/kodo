package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.entity.BotSessionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.entity.UserWatchlistSymbolEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.BotSessionRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.repository.UserWatchlistSymbolRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class MarketBotService {
    private static final BigDecimal AUTO_OVERSOLD = new BigDecimal("30.00");
    private static final BigDecimal AUTO_ENTRY = new BigDecimal("35.00");
    private static final BigDecimal AUTO_OVERBOUGHT = new BigDecimal("70.00");

    private final BotConfigurationRepository configurationRepository;
    private final BotSessionRepository sessionRepository;
    private final UserWatchlistSymbolRepository watchlistRepository;
    private final PositionRepository positionRepository;
    private final OrderRepository orderRepository;
    private final BinanceMarketCatalogService binanceMarketCatalogService;
    private final AlpacaPaperService alpacaPaperService;
    private final UserRepository userRepository;

    public List<BotInstanceResponse> list(UserEntity user, String rawMarket) {
        String market = normalizeMarket(rawMarket);
        return watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(user.getId(), market).stream()
                .map(item -> toResponse(item, getOrCreate(user, market, item.getSymbol())))
                .toList();
    }

    @Transactional
    public BotInstanceResponse start(UserEntity user, String rawMarket, String rawSymbol, boolean confirmLiveTrading) {
        String market = normalizeMarket(rawMarket);
        String symbol = normalizeSymbol(rawSymbol);
        UserWatchlistSymbolEntity watched = requireWatched(user, market, symbol);
        requireProviderReady(user, market, symbol);
        if (market.equals("BINANCE_SPOT") && "LIVE".equalsIgnoreCase(user.getBinanceEnvironment()) && !confirmLiveTrading) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Canlı Binance botunu başlatmak için açık onay gerekli.");
        }
        userRepository.lockById(user.getId());
        BotConfigurationEntity config = getOrCreate(user, market, symbol);
        if (Boolean.TRUE.equals(config.getEnabled())) return toResponse(watched, config);

        config.setEnabled(true);
        config.setLastError(null);
        allowEntries(config);
        BotSessionEntity session = BotSessionEntity.builder()
                .userId(user.getId())
                .configurationId(config.getId())
                .status("RUNNING")
                .startedAt(OffsetDateTime.now())
                .lastHeartbeatAt(OffsetDateTime.now())
                .build();
        sessionRepository.save(session);
        return toResponse(watched, config);
    }

    @Transactional
    public BotInstanceResponse stop(UserEntity user, String rawMarket, String rawSymbol) {
        String market = normalizeMarket(rawMarket);
        String symbol = normalizeSymbol(rawSymbol);
        UserWatchlistSymbolEntity watched = requireWatched(user, market, symbol);
        BotConfigurationEntity config = configurationRepository
                .findByUserIdAndMarketAndSymbol(user.getId(), market, symbol)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bu sembol için bot ayarı bulunamadı."));
        if (!Boolean.TRUE.equals(config.getEnabled())) return toResponse(watched, config);
        if (hasOpenPosition(user, config) || hasUnresolvedOrder(user, market, symbol)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Açık pozisyon veya emir var. Pozisyon yönetimi tamamlandıktan sonra botu durdurabilirsin.");
        }
        disable(config);
        return toResponse(watched, config);
    }

    /** "Devam et": a bot kept on after a restart only to manage its position may buy again. */
    @Transactional
    public BotInstanceResponse renew(UserEntity user, String rawMarket, String rawSymbol) {
        String market = normalizeMarket(rawMarket);
        String symbol = normalizeSymbol(rawSymbol);
        UserWatchlistSymbolEntity watched = requireWatched(user, market, symbol);
        BotConfigurationEntity config = configurationRepository
                .findByUserIdAndMarketAndSymbol(user.getId(), market, symbol)
                .filter(found -> Boolean.TRUE.equals(found.getEnabled()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Bu sembol için çalışan bir bot yok."));
        userRepository.lockById(user.getId());
        allowEntries(config);
        return toResponse(watched, config);
    }

    private void allowEntries(BotConfigurationEntity config) {
        config.setEntriesBlocked(false);
        config.setEntriesBlockedReason(null);
        configurationRepository.save(config);
    }

    @Transactional
    public void disable(BotConfigurationEntity config) {
        config.setEnabled(false);
        configurationRepository.save(config);
        sessionRepository.findTopByConfigurationIdAndStatusOrderByCreatedAtDesc(config.getId(), "RUNNING")
                .ifPresent(session -> {
                    session.setStatus("STOPPED");
                    session.setStoppedAt(OffsetDateTime.now());
                    session.setLastHeartbeatAt(OffsetDateTime.now());
                    sessionRepository.save(session);
                });
    }

    @Transactional
    public BotInstanceResponse saveSettings(UserEntity user, String rawMarket, String rawSymbol,
                                            StrategySettingsRequest request) {
        String market = normalizeMarket(rawMarket);
        String symbol = normalizeSymbol(rawSymbol);
        UserWatchlistSymbolEntity watched = requireWatched(user, market, symbol);
        BotConfigurationEntity config = getOrCreate(user, market, symbol);
        if (Boolean.TRUE.equals(config.getEnabled())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu bot çalışırken ayarları değiştiremezsin.");
        }
        String mode = request.mode() == null ? "" : request.mode().trim().toUpperCase(Locale.ROOT);
        if (!mode.equals("AUTO") && !mode.equals("CUSTOM")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ayar modu AUTO veya CUSTOM olmalıdır.");
        }
        config.setStrategyMode(mode);
        if (mode.equals("AUTO")) {
            config.setRsiOversold(AUTO_OVERSOLD);
            config.setRsiEntry(AUTO_ENTRY);
            config.setRsiOverbought(AUTO_OVERBOUGHT);
            config.setEma50Enabled(true);
            config.setConfirmationCount(2);
            config.setRiskPercent(new BigDecimal("1.00"));
        } else {
            if (request.rsiOversold() == null || request.rsiEntry() == null || request.rsiOverbought() == null
                    || request.ema50Enabled() == null || request.confirmationCount() == null || request.riskPercent() == null
                    || request.rsiOversold().compareTo(BigDecimal.ONE) < 0
                    || request.rsiOversold().compareTo(new BigDecimal("49")) > 0
                    || request.rsiOversold().compareTo(request.rsiEntry()) >= 0
                    || request.rsiEntry().compareTo(request.rsiOverbought()) >= 0
                    || request.rsiOverbought().compareTo(new BigDecimal("99")) > 0
                    || request.confirmationCount() < 1 || request.confirmationCount() > 5
                    || request.riskPercent().compareTo(new BigDecimal("0.10")) < 0
                    || request.riskPercent().compareTo(new BigDecimal("5.00")) > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "RSI değerleri ve teyit sayısı geçersiz.");
            }
            config.setRsiOversold(request.rsiOversold());
            config.setRsiEntry(request.rsiEntry());
            config.setRsiOverbought(request.rsiOverbought());
            config.setEma50Enabled(request.ema50Enabled());
            config.setConfirmationCount(request.confirmationCount());
            config.setRiskPercent(request.riskPercent());
        }
        return toResponse(watched, configurationRepository.save(config));
    }

    public BotConfigurationEntity getOrCreate(UserEntity user, String market, String symbol) {
        return configurationRepository.findByUserIdAndMarketAndSymbol(user.getId(), market, symbol)
                .orElseGet(() -> {
                    BotConfigurationEntity config = new BotConfigurationEntity();
                    config.setUserId(user.getId());
                    config.setMarket(market);
                    config.setSymbol(symbol);
                    return configurationRepository.save(config);
                });
    }

    private BotInstanceResponse toResponse(UserWatchlistSymbolEntity watched, BotConfigurationEntity config) {
        String status = Boolean.TRUE.equals(config.getEnabled()) ? "RUNNING" : "STOPPED";
        return new BotInstanceResponse(config.getMarket(), config.getSymbol(), watched.getDisplayName(), status,
                config.getStrategyMode(), config.getRsiOversold(), config.getRsiEntry(), config.getRsiOverbought(),
                Boolean.TRUE.equals(config.getEma50Enabled()), config.getConfirmationCount(), config.getRiskPercent(), config.getLastRsi(),
                config.getLastError(), config.getLastProcessedCandleAt(),
                Boolean.TRUE.equals(config.getEntriesBlocked()), config.getEntriesBlockedReason());
    }

    private UserWatchlistSymbolEntity requireWatched(UserEntity user, String market, String symbol) {
        return watchlistRepository.findByUserIdAndMarketAndSymbol(user.getId(), market, symbol)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Bot yalnızca izleme listendeki sembollerde çalışabilir."));
    }

    private void requireProviderReady(UserEntity user, String market, String symbol) {
        if (market.equals("BINANCE_SPOT")) {
            if (user.getBinanceApiKey() == null || user.getBinanceApiKey().isBlank()
                    || user.getBinanceApiSecret() == null || user.getBinanceApiSecret().isBlank()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Önce profilden Binance API bağlantısı kur.");
            }
            BinanceMarketCatalogService.MarketSymbol pair = binanceMarketCatalogService.requireSpotSymbol(symbol);
            if (!"USDT".equals(pair.quoteAsset())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "RSI botu şu an Binance Spot USDT paritelerinde çalışır.");
            }
            return;
        }
        if (user.getAlpacaPaperApiKey() == null || user.getAlpacaPaperApiKey().isBlank()
                || user.getAlpacaPaperApiSecret() == null || user.getAlpacaPaperApiSecret().isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Önce profilden Alpaca Paper hesabını bağla.");
        }
        var account = alpacaPaperService.verifyAndGetAccount(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret());
        if (account.tradingBlocked()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Alpaca Paper hesabında işlem kısıtlı.");
        }
    }

    /** Only what the bot itself bought counts; shares the user holds by hand never keep a bot running. */
    private boolean hasOpenPosition(UserEntity user, BotConfigurationEntity config) {
        String symbol = config.getSymbol();
        return (config.getMarket().equals("US_STOCKS") && config.getActiveStopLossPrice() != null)
                || positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(user.getId(), symbol, "OPEN").isPresent()
                || positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(user.getId(), symbol, "PARTIALLY_CLOSED").isPresent();
    }

    private boolean hasUnresolvedOrder(UserEntity user, String market, String symbol) {
        return orderRepository.findByUserAndStatusInOrderByCreatedAtAsc(user, List.of("PENDING", "NEW", "PARTIALLY_FILLED"))
                .stream().anyMatch(order -> symbol.equalsIgnoreCase(order.getSymbol()))
                || orderRepository.hasUnbookedBotFill(user.getId(), symbol, OffsetDateTime.now().minusDays(1))
                || (market.equals("US_STOCKS") && alpacaPaperService.hasOpenOrders(user.getAlpacaPaperApiKey(),
                        user.getAlpacaPaperApiSecret(), symbol));
    }

    private String normalizeMarket(String market) {
        String value = market == null ? "" : market.trim().toUpperCase(Locale.ROOT);
        if (!value.equals("BINANCE_SPOT") && !value.equals("US_STOCKS")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Desteklenmeyen piyasa.");
        }
        return value;
    }

    private String normalizeSymbol(String symbol) {
        String value = symbol == null ? "" : symbol.trim().toUpperCase(Locale.ROOT);
        if (!value.matches("[A-Z0-9.\\-]{1,20}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sembol geçersiz.");
        return value;
    }

    public record StrategySettingsRequest(String mode, BigDecimal rsiOversold, BigDecimal rsiEntry,
                                          BigDecimal rsiOverbought, Boolean ema50Enabled, Integer confirmationCount,
                                          BigDecimal riskPercent) { }
    public record BotInstanceResponse(String market, String symbol, String displayName, String status,
                                      String mode, BigDecimal rsiOversold, BigDecimal rsiEntry,
                                      BigDecimal rsiOverbought, boolean ema50Enabled, int confirmationCount,
                                      BigDecimal riskPercent, BigDecimal currentRsi, String error, OffsetDateTime updatedAt,
                                      boolean entriesBlocked, String entriesBlockedReason) {
        public BotInstanceResponse withCurrentRsi(BigDecimal rsi) {
            return new BotInstanceResponse(market, symbol, displayName, status, mode, rsiOversold, rsiEntry, rsiOverbought,
                    ema50Enabled, confirmationCount, riskPercent, rsi, error, updatedAt, entriesBlocked, entriesBlockedReason);
        }
    }
}
