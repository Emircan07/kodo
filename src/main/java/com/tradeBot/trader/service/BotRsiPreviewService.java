package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.service.MarketDataService.MarketCandle;
import com.tradeBot.trader.strategy.RsiStrategyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The current 1-minute RSI for a symbol, computed from the same candles the bot uses, so a bot card
 * shows it even while the bot is stopped or the market has no fresh bar. Values are cached briefly
 * per symbol because the bot page polls; a failed fetch simply yields no value.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BotRsiPreviewService {

    static final int MIN_CANDLES = 53;
    private static final long CACHE_TTL_SECONDS = 60;

    private final MarketDataService marketDataService;
    private final AlpacaPaperService alpacaPaperService;
    private final RsiStrategyService rsiStrategyService;

    private record Cached(BigDecimal rsi, Instant expiresAt) { }
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public BigDecimal currentRsi(UserEntity user, String market, String symbol) {
        String key = market + "|" + symbol;
        Cached cached = cache.get(key);
        if (cached != null && Instant.now().isBefore(cached.expiresAt())) return cached.rsi();
        BigDecimal rsi = null;
        try {
            rsi = rsiOf(symbol, closedCandles(user, market, symbol));
        } catch (RuntimeException unavailable) {
            log.debug("RSI preview unavailable for {} {}: {}", market, symbol, unavailable.getMessage());
        }
        cache.put(key, new Cached(rsi, Instant.now().plusSeconds(CACHE_TTL_SECONDS)));
        return rsi;
    }

    /** Closed 1-minute candles, oldest first; the bar still forming is left out. */
    public List<MarketCandle> closedCandles(UserEntity user, String market, String symbol) {
        long now = Instant.now().getEpochSecond();
        List<MarketCandle> candles;
        if ("BINANCE_SPOT".equals(market)) {
            candles = marketDataService.getCandlesForSymbol(symbol, 500);
        } else {
            if (user.getAlpacaPaperApiKey() == null || user.getAlpacaPaperApiSecret() == null) return List.of();
            candles = alpacaPaperService.getCandles(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), symbol, 500)
                    .stream()
                    .map(candle -> new MarketCandle(candle.time(), candle.open(), candle.high(), candle.low(), candle.close(), candle.volume()))
                    .toList();
        }
        return candles.stream().filter(candle -> candle.time() + 60 <= now).toList();
    }

    public BigDecimal rsiOf(String symbol, List<MarketCandle> candles) {
        if (candles.size() < MIN_CANDLES) return null;
        RsiStrategyService.IndicatorValues indicators = rsiStrategyService.calculateIndicatorValues(toSeries(symbol, candles));
        if (indicators == null || Double.isNaN(indicators.rsi())) return null;
        return BigDecimal.valueOf(indicators.rsi()).setScale(2, RoundingMode.HALF_UP);
    }

    public static BarSeries toSeries(String symbol, List<MarketCandle> candles) {
        BarSeries series = new BaseBarSeriesBuilder().withName(symbol + "_RSI_1M").withMaxBarCount(500).build();
        for (MarketCandle candle : candles) {
            ZonedDateTime end = ZonedDateTime.ofInstant(Instant.ofEpochSecond(candle.time() + 60), ZoneOffset.UTC);
            series.addBar(end, candle.open(), candle.high(), candle.low(), candle.close(), candle.volume());
        }
        return series;
    }
}
