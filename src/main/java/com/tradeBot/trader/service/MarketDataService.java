
package com.tradeBot.trader.service;

import com.binance.connector.client.WebSocketStreamClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeBot.trader.strategy.RsiStrategyService;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Slf4j
@Service
public class MarketDataService {

    private static final String REST_URL =
            "https://data-api.binance.vision/api/v3/klines";
    private static final String PRIMARY_REST_URL =
            "https://api.binance.com/api/v3/klines";

    private static final String SYMBOL = "BTCUSDT";
    private static final String INTERVAL = "1m";

    private static final int HISTORICAL_LIMIT = 1000;
    private static final int MAX_BAR_COUNT = 1000;
    private final WebSocketStreamClient webSocketStreamClient;
    private final RsiStrategyService rsiStrategyService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient marketDataClient = com.tradeBot.trader.config.BinanceProxy.configure(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))).build();

    /*
     * Shared BTCUSDT candle series.
     * All users analyze the same market data.
     *
     * Access to the series must be synchronized because
     * ta4j BarSeries is not designed for concurrent modification.
     */
    private final BarSeries series = new BaseBarSeriesBuilder()
            .withName("BTCUSDT_1M")
            .withMaxBarCount(MAX_BAR_COUNT)
            .build();

    /*
     * Only users with an active trading bot are stored here.
     */
    private final ConcurrentMap<String, CachedMarketCandles> marketCandleCache =
            new ConcurrentHashMap<>();

    private volatile double latestTradePrice;

    private static final long STREAM_SILENCE_MILLIS = 60_000;
    private volatile long lastTradeAt;
    private volatile long lastKlineAt;
    private int tradeConnection;
    private int klineConnection;

    public MarketDataService(
            WebSocketStreamClient webSocketStreamClient,
            RsiStrategyService rsiStrategyService
    ) {
        this.webSocketStreamClient = webSocketStreamClient;
        this.rsiStrategyService = rsiStrategyService;
    }

    @PostConstruct
    public void init() {

        loadHistoricalData();

        synchronized (series) {
            // Calculate indicators even when no bot is active.
            rsiStrategyService.updateIndicators(series);
        }

        markStreamsAlive(System.currentTimeMillis());
        startPriceStream();
    }

    @Scheduled(fixedDelay = 15_000)
    void checkStream() {
        restartStreamIfStale(System.currentTimeMillis());
    }

    /** Both streams send several messages a minute, so silence means a dropped connection, even one that never reported closing. */
    void restartStreamIfStale(long nowMillis) {
        if (nowMillis - Math.min(lastTradeAt, lastKlineAt) < STREAM_SILENCE_MILLIS) return;
        log.warn("Live {} stream went silent; reopening it.", SYMBOL);
        // Also spaces attempts: the next one is due only after another full silence.
        markStreamsAlive(nowMillis);
        // Until a new tick arrives, the last closed candle is closer to the truth than the frozen price.
        latestTradePrice = 0;
        closeQuietly(tradeConnection);
        closeQuietly(klineConnection);
        try {
            loadHistoricalData();
            synchronized (series) {
                rsiStrategyService.updateIndicators(series);
            }
            startPriceStream();
        } catch (RuntimeException failure) {
            log.warn("Live {} stream could not be reopened; trying again in a minute: {}", SYMBOL, failure.getMessage());
        }
    }

    private void markStreamsAlive(long nowMillis) {
        lastTradeAt = nowMillis;
        lastKlineAt = nowMillis;
    }

    private void closeQuietly(int connection) {
        try {
            webSocketStreamClient.closeConnection(connection);
        } catch (RuntimeException failure) {
            log.debug("Old stream connection {} could not be closed.", connection, failure);
        }
    }

    /*
     * Returns the shared series.
     *
     * Callers that read or modify the series must synchronize
     * on the returned series object.
     */
    public BarSeries getSeries() {
        return series;
    }

    public List<MarketCandle> getCandlesForSymbol(String symbol, int limit) {
        String normalizedSymbol = symbol.trim().toUpperCase(java.util.Locale.ROOT);
        String cacheKey = normalizedSymbol + ":" + limit;
        CachedMarketCandles cached = marketCandleCache.get(cacheKey);
        // Only closed candles are cached, so the list is complete until the next minute closes one more.
        long currentMinute = System.currentTimeMillis() / 60_000;
        if (cached != null && cached.minute() == currentMinute) {
            return cached.candles().size() <= limit
                    ? cached.candles()
                    : cached.candles().subList(cached.candles().size() - limit, cached.candles().size());
        }
        try {
            Exception lastFailure = null;
            for (String endpoint : List.of(PRIMARY_REST_URL, REST_URL)) {
                try {
                    String url = endpoint + "?symbol=" + normalizedSymbol + "&interval=" + INTERVAL + "&limit=" + limit;
                    HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url))
                            .header("Accept", "application/json").timeout(Duration.ofSeconds(4)).GET().build();
                    HttpResponse<String> response = marketDataClient.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() != 200) {
                        lastFailure = new IllegalStateException("Binance mum verisi HTTP " + response.statusCode() + " ile reddedildi.");
                        continue;
                    }
                    JsonNode rows = objectMapper.readTree(response.body());
                    if (!rows.isArray()) {
                        lastFailure = new IllegalStateException("Binance mum verisi geçersiz.");
                        continue;
                    }
                    List<MarketCandle> result = parseClosedCandles(rows, System.currentTimeMillis());
                    marketCandleCache.put(cacheKey, new CachedMarketCandles(result, currentMinute));
                    return result;
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw exception;
                } catch (Exception exception) {
                    lastFailure = exception;
                }
            }
            throw new IllegalStateException("Binance mum verisi alınamadı.", lastFailure);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Binance mum verisi isteği kesildi.", exception);
        } catch (Exception exception) {
            if (exception instanceof IllegalStateException illegalState) throw illegalState;
            throw new IllegalStateException("Binance mum verisi alınamadı.", exception);
        }
    }

    static List<MarketCandle> parseClosedCandles(JsonNode rows, long nowMillis) {
        List<MarketCandle> candles = new ArrayList<>();
        for (JsonNode row : rows) {
            if (row.size() < 7 || row.get(6).asLong() >= nowMillis) continue;
            candles.add(new MarketCandle(row.get(0).asLong() / 1000,
                    row.get(1).asDouble(), row.get(2).asDouble(), row.get(3).asDouble(),
                    row.get(4).asDouble(), row.get(5).asDouble()));
        }
        return List.copyOf(candles);
    }

    private record CachedMarketCandles(List<MarketCandle> candles, long minute) { }

    /** {@code time} is the candle's opening second, as with Alpaca bars; it closes 60 seconds later. */
    public record MarketCandle(long time, double open, double high, double low, double close, double volume) { }

    void loadHistoricalData() {

        log.info("Loading historical market candles for the reference feed ({} {})...", SYMBOL, INTERVAL);

        HttpClient client = com.tradeBot.trader.config.BinanceProxy.configure(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10)))
                .build();

        String url = REST_URL
                + "?symbol=" + SYMBOL
                + "&interval=" + INTERVAL
                + "&limit=" + HISTORICAL_LIMIT;

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() != 200) {
                log.error(
                        "Binance REST request failed. HTTP Status: {}, Response: {}",
                        response.statusCode(),
                        response.body()
                );
                return;
            }

            JsonNode klinesNode =
                    objectMapper.readTree(response.body());

            if (!klinesNode.isArray()) {
                log.error(
                        "Binance returned invalid historical candle data."
                );
                return;
            }

            long now = System.currentTimeMillis();

            synchronized (series) {

                for (JsonNode kline : klinesNode) {

                    if (kline.size() < 7) {
                        continue;
                    }

                    long closeTime = kline.get(6).asLong();

                    // Ignore candles that have not closed yet.
                    if (closeTime >= now) {
                        continue;
                    }

                    double open = kline.get(1).asDouble();
                    double high = kline.get(2).asDouble();
                    double low = kline.get(3).asDouble();
                    double close = kline.get(4).asDouble();
                    double volume = kline.get(5).asDouble();

                    ZonedDateTime dateTime = ZonedDateTime.ofInstant(
                            Instant.ofEpochMilli(closeTime),
                            ZoneOffset.UTC
                    );

                    addClosedBar(
                            dateTime,
                            open,
                            high,
                            low,
                            close,
                            volume
                    );
                }

                log.info(
                        "Market data ready: {} closed {} candles loaded for {}.",
                        series.getBarCount(),
                        INTERVAL,
                        SYMBOL
                );

                if (series.getBarCount() < 51) {
                    log.warn(
                            "Not enough historical candles for {}. Current: {}",
                            SYMBOL,
                            series.getBarCount()
                    );
                }
            }

        } catch (Exception e) {
            if (com.tradeBot.trader.config.BinanceProxy.isNetworkFailure(e)) {
                log.error("Could not load historical candles for {} ({}). {}", SYMBOL,
                        com.tradeBot.trader.config.BinanceProxy.rootMessage(e),
                        com.tradeBot.trader.config.BinanceProxy.networkHint());
            } else {
                log.error("Could not load Binance historical candle data.", e);
            }
        }
    }

    private void startPriceStream() {

        tradeConnection = webSocketStreamClient.tradeStream(SYMBOL.toLowerCase(), event -> {
            lastTradeAt = System.currentTimeMillis();
            try {
                double price = objectMapper.readTree(event).path("p").asDouble();
                if (Double.isFinite(price) && price > 0) latestTradePrice = price;
            } catch (Exception e) {
                log.debug("Could not read live {} price tick.", SYMBOL, e);
            }
        });

        log.info(
                "Starting live market data stream: {} {}",
                SYMBOL,
                INTERVAL
        );

        klineConnection = webSocketStreamClient.klineStream(
                SYMBOL.toLowerCase(),
                INTERVAL,
                event -> {
                    lastKlineAt = System.currentTimeMillis();

                    try {
                        JsonNode root = objectMapper.readTree(event);
                        JsonNode kline = root.get("k");

                        if (kline == null || kline.isNull()) {
                            return;
                        }

                        // Process only closed candles.
                        boolean isBarClosed =
                                kline.path("x").asBoolean(false);

                        if (!isBarClosed) {
                            return;
                        }

                        double open = kline.path("o").asDouble();
                        double high = kline.path("h").asDouble();
                        double low = kline.path("l").asDouble();
                        double close = kline.path("c").asDouble();
                        double volume = kline.path("v").asDouble();

                        long closeTime = kline.path("T").asLong();

                        if (closeTime <= 0 || close <= 0) {
                            return;
                        }

                        ZonedDateTime dateTime =
                                ZonedDateTime.ofInstant(
                                        Instant.ofEpochMilli(closeTime),
                                        ZoneOffset.UTC
                                );

                        /*
                         * Keep the complete market-data operation
                         * under one lock:
                         *
                         * 1. Add the closed candle.
                         * 2. Update indicators.
                         * 3. Evaluate active users.
                         *
                         * This prevents another thread from modifying
                         * the series while it is being read.
                         */
                        synchronized (series) {

                            boolean added = addClosedBar(
                                    dateTime,
                                    open,
                                    high,
                                    low,
                                    close,
                                    volume
                            );

                            if (!added) {
                                return;
                            }

                            // One line per minute is noise at INFO; keep it for debugging only.
                            log.debug(
                                    "Candle closed: {} {} close={} time={}",
                                    SYMBOL,
                                    INTERVAL,
                                    close,
                                    dateTime
                            );

                            rsiStrategyService.updateIndicators(series);
                        }

                    } catch (Exception e) {
                        log.error(
                                "Error processing WebSocket message.",
                                e
                        );
                    }
                }
        );
    }

    public double getCurrentPrice() {
        double price = latestTradePrice;
        if (price > 0) return price;
        synchronized (series) {
            return series.getBarCount() == 0 ? 0 : series.getLastBar().getClosePrice().doubleValue();
        }
    }

    private boolean addClosedBar(
            ZonedDateTime dateTime,
            double open,
            double high,
            double low,
            double close,
            double volume
    ) {

        if (dateTime == null
                || !Double.isFinite(open)
                || !Double.isFinite(high)
                || !Double.isFinite(low)
                || !Double.isFinite(close)
                || !Double.isFinite(volume)
                || open <= 0
                || high <= 0
                || low <= 0
                || close <= 0
                || volume < 0
                || high < low
                || high < open
                || high < close
                || low > open
                || low > close) {

            return false;
        }

        if (series.getBarCount() > 0) {

            ZonedDateTime lastBarTime =
                    series.getLastBar().getEndTime();

            // Reject old or duplicate candles.
            if (!dateTime.isAfter(lastBarTime)) {
                return false;
            }
        }

        series.addBar(
                dateTime,
                open,
                high,
                low,
                close,
                volume
        );

        return true;
    }
}
