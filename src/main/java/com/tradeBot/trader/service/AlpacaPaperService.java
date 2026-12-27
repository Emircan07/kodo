package com.tradeBot.trader.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;

@Service
@Slf4j
public class AlpacaPaperService {
    private static final String PAPER_API_URL = "https://paper-api.alpaca.markets";
    private static final String MARKET_DATA_URL = "https://data.alpaca.markets";
    private static final long ASSET_CATALOG_TTL_SECONDS = 300;
    private volatile AssetCatalogSnapshot assetCatalogSnapshot;

    public List<EquityAsset> searchAssets(String apiKey, String apiSecret, String query, int limit) {
        List<EquityAsset> matches = rankAssets(loadAssetCatalog(apiKey, apiSecret), query, limit);
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (!matches.isEmpty() || !needle.matches("[a-z][a-z0-9.\\-]{0,9}")) return matches;

        EquityAsset exactMatch = findTradableAsset(apiKey, apiSecret, needle.toUpperCase(Locale.ROOT));
        return exactMatch == null ? List.of() : List.of(exactMatch);
    }

    /**
     * Ranks catalog entries for a free-text query so company names match without exact spelling:
     * "take two", "take-two" and "taketwo" all find Take-Two Interactive (TTWO).
     * Ranks: exact symbol, symbol prefix, name prefix, every query word starts a name word,
     * then the query appearing anywhere in the name with separators removed.
     */
    static List<EquityAsset> rankAssets(List<EquityAsset> assets, String query, int limit) {
        String symbolNeedle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<String> queryWords = SearchText.words(query);
        String compactQuery = String.join("", queryWords);
        int max = Math.max(1, Math.min(limit, 30));
        if (compactQuery.isEmpty()) {
            return assets.stream().sorted(Comparator.comparing(EquityAsset::symbol)).limit(max).toList();
        }
        record Ranked(EquityAsset asset, int rank) { }
        return assets.stream()
                .map(asset -> new Ranked(asset, matchRank(asset, symbolNeedle, queryWords, compactQuery)))
                .filter(ranked -> ranked.rank() >= 0)
                .sorted(Comparator.comparingInt(Ranked::rank)
                        .thenComparingInt(ranked -> ranked.asset().symbol().length())
                        .thenComparing(ranked -> ranked.asset().symbol()))
                .limit(max)
                .map(Ranked::asset)
                .toList();
    }

    private static int matchRank(EquityAsset asset, String symbolNeedle, List<String> queryWords, String compactQuery) {
        String symbol = asset.symbol().toLowerCase(Locale.ROOT);
        if (symbol.equals(symbolNeedle)) return 0;
        if (symbol.startsWith(symbolNeedle)) return 1;
        List<String> nameWords = SearchText.words(asset.name());
        String compactName = String.join("", nameWords);
        if (compactName.startsWith(compactQuery)) return 2;
        if (SearchText.everyWordStartsOneOf(queryWords, nameWords)) return 3;
        if (compactName.contains(compactQuery)) return 4;
        return -1;
    }

    private EquityAsset findTradableAsset(String apiKey, String apiSecret, String symbol) {
        try {
            JsonNode asset = client(apiKey, apiSecret).get().uri("/v2/assets/{symbol}", symbol)
                    .retrieve().body(JsonNode.class);
            if (asset == null || !asset.path("tradable").asBoolean(false)
                    || !"active".equalsIgnoreCase(asset.path("status").asText())
                    || !"us_equity".equalsIgnoreCase(asset.path("class").asText("us_equity"))) {
                return null;
            }
            return new EquityAsset(asset.path("symbol").asText(), asset.path("name").asText(),
                    asset.path("exchange").asText(), asset.path("fractionable").asBoolean(false), "USD");
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) return null;
            throw assetCatalogError(exception);
        }
    }

    private synchronized List<EquityAsset> loadAssetCatalog(String apiKey, String apiSecret) {
        AssetCatalogSnapshot cached = assetCatalogSnapshot;
        if (cached != null && Instant.now().isBefore(cached.expiresAt())) return cached.assets();

        try {
            JsonNode response = client(apiKey, apiSecret).get()
                    .uri(uri -> uri.path("/v2/assets").queryParam("asset_class", "us_equity")
                            .queryParam("status", "active").build())
                    .retrieve().body(JsonNode.class);
            JsonNode assets = response == null ? null : response;
            if (assets == null || !assets.isArray()) return List.of();

            List<EquityAsset> catalog = new ArrayList<>();
            for (JsonNode asset : assets) {
                if (!asset.path("tradable").asBoolean(false)) continue;
                catalog.add(new EquityAsset(asset.path("symbol").asText(), asset.path("name").asText(),
                        asset.path("exchange").asText(), asset.path("fractionable").asBoolean(false), "USD"));
            }
            List<EquityAsset> immutableCatalog = List.copyOf(catalog);
            assetCatalogSnapshot = new AssetCatalogSnapshot(immutableCatalog,
                    Instant.now().plusSeconds(ASSET_CATALOG_TTL_SECONDS));
            return immutableCatalog;
        } catch (RestClientResponseException exception) {
            throw assetCatalogError(exception);
        }
    }

    private ResponseStatusException assetCatalogError(RestClientResponseException exception) {
        int status = exception.getStatusCode().value();
        log.warn("Alpaca asset catalog request failed with HTTP {}", status);
        HttpStatus responseStatus = status == 429 ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
        String detail = status == 401 || status == 403
                ? "Alpaca Paper API anahtarı doğrulanamadı. Profilindeki bağlantıyı kontrol et."
                : status == 429
                ? "Alpaca sembol kataloğu şu anda yoğun. Birkaç dakika sonra tekrar dene."
                : "Alpaca hisse kataloğu alınamadı (HTTP " + status + ").";
        return new ResponseStatusException(responseStatus, detail, exception);
    }

    /**
     * Without a start time Alpaca returns only bars since the beginning of the current day, so a
     * symbol viewed before the open, on a weekend or with a thin feed gets a handful of bars.
     * Asking newest-first over a look-back window that spans weekends and holidays returns the
     * latest {@code limit} bars across previous sessions; they are re-sorted oldest-first.
     */
    static final Duration CANDLE_LOOKBACK = Duration.ofDays(10);
    /** The free plan may read consolidated (SIP) bars only when they are older than 15 minutes. */
    static final Duration SIP_DELAY = Duration.ofMinutes(16);
    /** Minutes without a trade inside a session are filled up to this gap; longer gaps are session breaks. */
    static final long MAX_FILLED_GAP_SECONDS = 15 * 60;

    /**
     * 1-minute bars, oldest first. IEX alone sees only a few percent of US volume, so thinly traded
     * stocks had a bar every few minutes: too few for RSI and a jagged chart. History therefore comes
     * from the consolidated SIP feed (all exchanges, allowed when 15+ minutes old), the last minutes
     * from IEX, and minutes with no trade inside a session are drawn as flat bars at the last close.
     */
    public List<MarketCandle> getCandles(String apiKey, String apiSecret, String symbol, int limit) {
        int max = Math.max(1, Math.min(limit, 1000));
        Instant now = Instant.now();
        Instant start = now.minus(CANDLE_LOOKBACK).truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        Instant sipEnd = now.minus(SIP_DELAY).truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        Map<Long, MarketCandle> merged = new java.util.TreeMap<>();
        try {
            fetchBars(apiKey, apiSecret, symbol, "sip", start, sipEnd, max).forEach(bar -> merged.put(bar.time(), bar));
        } catch (RestClientResponseException sipRefused) {
            if (sipRefused.getStatusCode().value() == 401) throw sipRefused;
            log.debug("SIP bars unavailable for {} (HTTP {}); using IEX only", symbol, sipRefused.getStatusCode().value());
        }
        Instant iexStart = merged.isEmpty() ? start : sipEnd;
        fetchBars(apiKey, apiSecret, symbol, "iex", iexStart, null, max).forEach(bar -> merged.putIfAbsent(bar.time(), bar));
        List<MarketCandle> filled = fillGaps(List.copyOf(merged.values()), now.getEpochSecond());
        return filled.size() <= max ? filled : List.copyOf(filled.subList(filled.size() - max, filled.size()));
    }

    private List<MarketCandle> fetchBars(String apiKey, String apiSecret, String symbol, String feed,
                                         Instant start, Instant end, int limit) {
        JsonNode response = dataClient(apiKey, apiSecret).get()
                .uri(uri -> {
                    var builder = uri.path("/v2/stocks/{symbol}/bars").queryParam("timeframe", "1Min")
                            .queryParam("start", start.toString())
                            .queryParam("limit", limit)
                            .queryParam("feed", feed).queryParam("sort", "desc");
                    if (end != null) builder.queryParam("end", end.toString());
                    return builder.build(symbol);
                })
                .retrieve().body(JsonNode.class);
        return parseBars(response == null ? null : response.path("bars"));
    }

    /**
     * Inserts a flat bar (open = high = low = close = previous close, no volume) for each minute
     * without trades between two bars at most {@link #MAX_FILLED_GAP_SECONDS} apart, and after the
     * last bar up to the current minute while that gap is still short.
     */
    static List<MarketCandle> fillGaps(List<MarketCandle> bars, long nowEpochSeconds) {
        if (bars.isEmpty()) return bars;
        List<MarketCandle> result = new ArrayList<>(bars.size());
        MarketCandle previous = null;
        for (MarketCandle bar : bars) {
            if (previous != null) addFlatBars(result, previous, bar.time());
            result.add(bar);
            previous = bar;
        }
        long lastClosedMinute = Math.floorDiv(nowEpochSeconds, 60) * 60 - 60;
        addFlatBars(result, previous, lastClosedMinute + 60);
        return result;
    }

    private static void addFlatBars(List<MarketCandle> result, MarketCandle previous, long untilExclusive) {
        long gap = untilExclusive - previous.time();
        if (gap <= 60 || gap > MAX_FILLED_GAP_SECONDS) return;
        double close = previous.close();
        for (long time = previous.time() + 60; time < untilExclusive; time += 60) {
            result.add(new MarketCandle(time, close, close, close, close, 0));
        }
    }

    static List<MarketCandle> parseBars(JsonNode bars) {
        if (bars == null || !bars.isArray()) return List.of();
        Map<Long, MarketCandle> byTime = new java.util.TreeMap<>();
        for (JsonNode bar : bars) {
            Instant time = Instant.parse(bar.path("t").asText());
            long seconds = time.toEpochMilli() / 1000;
            byTime.put(seconds, new MarketCandle(seconds,
                    decimal(bar, "o").doubleValue(), decimal(bar, "h").doubleValue(),
                    decimal(bar, "l").doubleValue(), decimal(bar, "c").doubleValue(),
                    decimal(bar, "v").doubleValue()));
        }
        return List.copyOf(byTime.values());
    }

    public BigDecimal getLatestPrice(String apiKey, String apiSecret, String symbol) {
        JsonNode response = dataClient(apiKey, apiSecret).get()
                .uri(uri -> uri.path("/v2/stocks/{symbol}/trades/latest").queryParam("feed", "iex").build(symbol))
                .retrieve().body(JsonNode.class);
        JsonNode trade = response == null ? null : response.path("trade");
        if (trade == null || trade.path("p").isMissingNode()) return null;
        return decimal(trade, "p");
    }

    public Map<String, BigDecimal> getLatestPrices(String apiKey, String apiSecret, List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) return Map.of();
        List<String> normalized = symbols.stream().map(symbol -> symbol.trim().toUpperCase(Locale.ROOT))
                .distinct().peek(symbol -> {
                    if (!symbol.matches("[A-Z][A-Z0-9.\\-]{0,9}"))
                        throw new IllegalArgumentException("Hisse sembolü geçersiz.");
                }).limit(20).toList();
        JsonNode response = dataClient(apiKey, apiSecret).get()
                .uri(uri -> uri.path("/v2/stocks/trades/latest")
                        .queryParam("symbols", String.join(",", normalized))
                        .queryParam("feed", "iex").build())
                .retrieve().body(JsonNode.class);
        JsonNode trades = response == null ? null : response.path("trades");
        if (trades == null || !trades.isObject()) return Map.of();
        Map<String, BigDecimal> prices = new LinkedHashMap<>();
        trades.properties().forEach(entry -> {
            if (!entry.getValue().path("p").isMissingNode()) prices.put(entry.getKey(), decimal(entry.getValue(), "p"));
        });
        return Map.copyOf(prices);
    }

    public BigDecimal getPositionQuantity(String apiKey, String apiSecret, String rawSymbol) {
        PaperPosition position = getPosition(apiKey, apiSecret, rawSymbol);
        return position == null ? BigDecimal.ZERO : position.quantity();
    }

    public PaperPosition getPosition(String apiKey, String apiSecret, String rawSymbol) {
        String symbol = rawSymbol.trim().toUpperCase(Locale.ROOT);
        if (!symbol.matches("[A-Z][A-Z0-9.\\-]{0,9}")) throw new IllegalArgumentException("Hisse sembolü geçersiz.");
        try {
            JsonNode position = client(apiKey, apiSecret).get().uri("/v2/positions/{symbol}", symbol)
                    .retrieve().body(JsonNode.class);
            return position == null ? null : new PaperPosition(symbol,
                    new BigDecimal(position.path("qty").asText("0")),
                    decimal(position, "avg_entry_price"),
                    new BigDecimal(position.path("qty_available").asText(position.path("qty").asText("0"))));
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) return null;
            throw exception;
        }
    }

    public boolean hasOpenOrders(String apiKey, String apiSecret, String symbol) {
        JsonNode orders = client(apiKey, apiSecret).get()
                .uri(uri -> uri.path("/v2/orders").queryParam("status", "open")
                        .queryParam("symbols", symbol).queryParam("limit", 100).build())
                .retrieve().body(JsonNode.class);
        return orders != null && orders.isArray() && !orders.isEmpty();
    }

    public List<HeldPosition> getPositions(String apiKey, String apiSecret) {
        return parsePositions(client(apiKey, apiSecret).get().uri("/v2/positions").retrieve().body(JsonNode.class));
    }

    static List<HeldPosition> parsePositions(JsonNode positions) {
        if (positions == null || !positions.isArray()) return List.of();
        List<HeldPosition> held = new ArrayList<>();
        for (JsonNode position : positions) {
            BigDecimal quantity = amount(position, "qty");
            if (quantity.signum() == 0) continue;
            held.add(new HeldPosition(position.path("symbol").asText(), quantity,
                    amount(position, "avg_entry_price"), amount(position, "market_value")));
        }
        held.sort(Comparator.comparing(HeldPosition::symbol));
        return List.copyOf(held);
    }

    private static BigDecimal amount(JsonNode node, String field) {
        String value = node.path(field).asText("0");
        return value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value);
    }

    public boolean hasPositionsOrOpenOrders(String apiKey, String apiSecret) {
        JsonNode positions = client(apiKey, apiSecret).get().uri("/v2/positions")
                .retrieve().body(JsonNode.class);
        JsonNode orders = client(apiKey, apiSecret).get()
                .uri(uri -> uri.path("/v2/orders").queryParam("status", "open")
                        .queryParam("limit", 500).build())
                .retrieve().body(JsonNode.class);
        return (positions != null && positions.isArray() && !positions.isEmpty())
                || (orders != null && orders.isArray() && !orders.isEmpty());
    }

    public PaperOrder submitMarketOrder(String apiKey, String apiSecret, String rawSymbol,
                                        String rawSide, BigDecimal quantity, String idempotencyKey) {
        String clientOrderId = normalizeClientOrderId(idempotencyKey);
        String symbol = rawSymbol.trim().toUpperCase(Locale.ROOT);
        String side = rawSide.trim().toLowerCase(Locale.ROOT);
        if (!symbol.matches("[A-Z][A-Z0-9.\\-]{0,9}")) throw new IllegalArgumentException("Hisse sembolü geçersiz.");
        if (!side.equals("buy") && !side.equals("sell")) throw new IllegalArgumentException("İşlem yönü BUY veya SELL olmalıdır.");
        if (quantity == null || quantity.signum() <= 0 || quantity.scale() > 9) throw new IllegalArgumentException("Hisse miktarı geçersiz.");

        JsonNode asset = client(apiKey, apiSecret).get().uri("/v2/assets/{symbol}", symbol)
                .retrieve().body(JsonNode.class);
        if (asset == null || !asset.path("tradable").asBoolean(false)
                || !"active".equalsIgnoreCase(asset.path("status").asText())) {
            throw new IllegalArgumentException("Bu hisse Alpaca Paper'da işlem görmüyor.");
        }
        if (side.equals("sell")) ensureOwnedQuantity(apiKey, apiSecret, symbol, quantity);

        JsonNode response;
        try {
            response = client(apiKey, apiSecret).post().uri("/v2/orders")
                    .body(Map.of("symbol", symbol, "qty", quantity.stripTrailingZeros().toPlainString(),
                            "side", side, "type", "market", "time_in_force", "day",
                            "client_order_id", clientOrderId))
                    .retrieve().body(JsonNode.class);
        } catch (RestClientResponseException submissionError) {
            try {
                response = client(apiKey, apiSecret).get()
                        .uri(uri -> uri.path("/v2/orders:by_client_order_id")
                                .queryParam("client_order_id", clientOrderId).build())
                        .retrieve().body(JsonNode.class);
            } catch (RestClientResponseException lookupError) {
                if (lookupError.getStatusCode().value() == 404) throw submissionError;
                throw lookupError;
            }
        }
        if (response == null) throw new IllegalStateException("Alpaca Paper boş emir yanıtı döndürdü.");
        return new PaperOrder(response.path("id").asText(), response.path("symbol").asText(),
                response.path("side").asText(), response.path("qty").asText(),
                response.path("status").asText(), response.path("submitted_at").asText(), true);
    }

    /** The order as Alpaca knows it now, or empty when no order with this client id ever arrived. */
    public java.util.Optional<OrderState> findOrder(String apiKey, String apiSecret, String clientOrderId) {
        try {
            JsonNode order = client(apiKey, apiSecret).get()
                    .uri(uri -> uri.path("/v2/orders:by_client_order_id")
                            .queryParam("client_order_id", clientOrderId).build())
                    .retrieve().body(JsonNode.class);
            if (order == null || order.path("id").asText().isBlank()) {
                throw new IllegalStateException("Alpaca Paper emir durumu için boş yanıt döndürdü.");
            }
            return java.util.Optional.of(parseOrderState(order));
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) return java.util.Optional.empty();
            throw exception;
        }
    }

    static OrderState parseOrderState(JsonNode order) {
        return new OrderState(order.path("id").asText(), order.path("status").asText(),
                filled(order, "filled_qty"), filled(order, "filled_avg_price"));
    }

    // Alpaca sends an explicit null average price until the first fill.
    private static BigDecimal filled(JsonNode order, String field) {
        return order.path(field).isNull() ? BigDecimal.ZERO : amount(order, field);
    }

    static String normalizeClientOrderId(String value) {
        try {
            String normalized = java.util.UUID.fromString(value == null ? "" : value.trim()).toString();
            if (!normalized.equalsIgnoreCase(value.trim())) throw new IllegalArgumentException();
            return normalized;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Idempotency-Key UUID biçiminde olmalıdır.");
        }
    }

    private void ensureOwnedQuantity(String apiKey, String apiSecret, String symbol, BigDecimal requested) {
        try {
            JsonNode position = client(apiKey, apiSecret).get().uri("/v2/positions/{symbol}", symbol)
                    .retrieve().body(JsonNode.class);
            BigDecimal owned = position == null ? BigDecimal.ZERO : new BigDecimal(position.path("qty").asText("0"));
            if (owned.compareTo(requested) < 0) throw new IllegalArgumentException("Paper hesabında bu satış için yeterli hisse yok; açığa satış kapalı.");
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) {
                throw new IllegalArgumentException("Paper hesabında bu hisseden satış yapılabilecek miktar yok.");
            }
            throw exception;
        }
    }

    public PaperAccount verifyAndGetAccount(String apiKey, String apiSecret) {
        try {
            JsonNode account = client(apiKey, apiSecret)
                    .get().uri("/v2/account")
                    .retrieve().body(JsonNode.class);
            if (account == null || account.path("id").asText().isBlank()) {
                throw new IllegalStateException("Alpaca paper hesabından geçerli yanıt alınamadı.");
            }
            return new PaperAccount(
                    account.path("id").asText(),
                    account.path("status").asText(),
                    account.path("currency").asText("USD"),
                    decimal(account, "cash"),
                    decimal(account, "buying_power"),
                    decimal(account, "portfolio_value"),
                    account.path("trading_blocked").asBoolean(false),
                    true
            );
        } catch (RestClientResponseException exception) {
            log.warn("Alpaca paper account verification rejected with HTTP {}.", exception.getStatusCode().value());
            throw new IllegalArgumentException("Alpaca paper API anahtarları doğrulanamadı. Paper hesabının API Key ve Secret değerlerini kontrol et.");
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("Alpaca paper account verification failed: {}", exception.getMessage());
            throw new IllegalStateException("Alpaca paper hesabına şu anda bağlanılamıyor. İnternet bağlantısını kontrol et.");
        }
    }

    private RestClient client(String apiKey, String apiSecret) {
        return buildClient(PAPER_API_URL, apiKey, apiSecret);
    }

    private RestClient dataClient(String apiKey, String apiSecret) {
        return buildClient(MARKET_DATA_URL, apiKey, apiSecret);
    }

    private RestClient buildClient(String baseUrl, String apiKey, String apiSecret) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        // Bars and the asset catalog are large; over a VPN 8s was occasionally too short.
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        return RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(baseUrl)
                .defaultHeader("APCA-API-KEY-ID", apiKey)
                .defaultHeader("APCA-API-SECRET-KEY", apiSecret)
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .build();
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        String value = node.path(field).asText("0");
        return value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value);
    }

    public record PaperAccount(String accountId, String status, String currency, BigDecimal cash,
                               BigDecimal buyingPower, BigDecimal portfolioValue, boolean tradingBlocked,
                               boolean paperOnly) { }
    public record EquityAsset(String symbol, String name, String exchange, boolean fractionable, String currency) { }
    public record MarketCandle(long time, double open, double high, double low, double close, double volume) { }
    public record PaperOrder(String orderId, String symbol, String side, String quantity, String status,
                             String submittedAt, boolean paperOnly) { }
    public record OrderState(String orderId, String status, BigDecimal filledQuantity, BigDecimal averageFillPrice) { }
    /** {@code available} leaves out shares reserved by open sell orders. */
    public record PaperPosition(String symbol, BigDecimal quantity, BigDecimal averageEntryPrice, BigDecimal available) {
        public PaperPosition(String symbol, BigDecimal quantity, BigDecimal averageEntryPrice) {
            this(symbol, quantity, averageEntryPrice, quantity);
        }
    }
    public record HeldPosition(String symbol, BigDecimal quantity, BigDecimal averageEntryPrice, BigDecimal marketValue) { }
    private record AssetCatalogSnapshot(List<EquityAsset> assets, Instant expiresAt) { }
}
