package com.tradeBot.trader.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class BinanceMarketCatalogService {
    private static final String BASE_URL = "https://data-api.binance.vision";
    private static final String FALLBACK_URL = "https://api.binance.com";
    private static final long SYMBOL_CACHE_SECONDS = 900;
    private static final long PRICE_CACHE_SECONDS = 15;
    private static final long STALE_PRICE_GRACE_SECONDS = 120;

    private final RestClient client = createClient(BASE_URL);
    private final RestClient fallbackClient = createClient(FALLBACK_URL);
    private volatile SymbolSnapshot symbolSnapshot;
    private volatile PriceSnapshot priceSnapshot;

    private static RestClient createClient(String baseUrl) {
        HttpClient httpClient = com.tradeBot.trader.config.BinanceProxy.configure(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        // The all-symbols ticker is large; over a VPN or proxy 8s was occasionally too short.
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public List<MarketSymbol> searchSpotSymbols(String query, int limit) {
        return rankSymbols(getSymbols(), query, limit);
    }

    /**
     * Ranks Spot pairs for a free-text query: "btc/usdt", "btc usdt" and "btcusdt" find BTCUSDT,
     * and common coin names ("bitcoin", "solana") find their tickers. Ranks: exact pair, exact base
     * asset, ticker prefix, exact coin name, every word starting the coin name or an asset, then the
     * name containing the query. USDT pairs come first within a rank.
     */
    static List<MarketSymbol> rankSymbols(List<MarketSymbol> symbols, String query, int limit) {
        List<String> queryWords = SearchText.words(query);
        String compactQuery = String.join("", queryWords);
        int max = Math.max(1, Math.min(limit, 50));
        if (compactQuery.isEmpty()) {
            return symbols.stream().sorted(Comparator.comparing(MarketSymbol::symbol)).limit(max).toList();
        }
        record Ranked(MarketSymbol symbol, int rank) { }
        return symbols.stream()
                .map(item -> new Ranked(item, matchRank(item, queryWords, compactQuery)))
                .filter(ranked -> ranked.rank() >= 0)
                .sorted(Comparator.comparingInt(Ranked::rank)
                        // Real, widely traded coins before testnet filler tickers ("try" lists USDT/TRY before A/TRY).
                        .thenComparingInt(ranked -> COIN_NAMES.containsKey(ranked.symbol().baseAsset()) ? 0 : 1)
                        .thenComparingInt(ranked -> "USDT".equals(ranked.symbol().quoteAsset()) ? 0 : 1)
                        .thenComparingInt(ranked -> ranked.symbol().symbol().length())
                        .thenComparing(ranked -> ranked.symbol().symbol()))
                .limit(max)
                .map(Ranked::symbol)
                .toList();
    }

    private static int matchRank(MarketSymbol item, List<String> queryWords, String compactQuery) {
        String symbol = item.symbol().toLowerCase(Locale.ROOT);
        String base = item.baseAsset().toLowerCase(Locale.ROOT);
        String quote = item.quoteAsset().toLowerCase(Locale.ROOT);
        if (symbol.equals(compactQuery)) return 0;
        if (base.equals(queryWords.get(0))
                && (queryWords.size() == 1 || (queryWords.size() == 2 && quote.startsWith(queryWords.get(1))))) return 1;
        if (symbol.startsWith(compactQuery)) return 2;
        List<String> nameWords = SearchText.words(COIN_NAMES.get(item.baseAsset()));
        String compactName = String.join("", nameWords);
        // "bitcoin" names BTC exactly; Bitcoin Cash only starts with it.
        if (!compactName.isEmpty() && (compactName.equals(compactQuery) || (compactName + quote).equals(compactQuery))) return 3;
        List<String> candidates = new ArrayList<>(nameWords);
        candidates.add(base);
        candidates.add(quote);
        if (SearchText.everyWordStartsOneOf(queryWords, candidates)) return 4;
        if (!compactName.isEmpty() && compactName.contains(compactQuery)) return 5;
        return -1;
    }

    // Binance's exchangeInfo carries tickers only; names let people search "bitcoin" or "shiba".
    private static final Map<String, String> COIN_NAMES = Map.ofEntries(
            Map.entry("BTC", "Bitcoin"), Map.entry("ETH", "Ethereum"), Map.entry("BNB", "BNB Binance Coin"),
            Map.entry("SOL", "Solana"), Map.entry("XRP", "XRP Ripple"), Map.entry("ADA", "Cardano"),
            Map.entry("DOGE", "Dogecoin"), Map.entry("TRX", "TRON"), Map.entry("TON", "Toncoin"),
            Map.entry("AVAX", "Avalanche"), Map.entry("SHIB", "Shiba Inu"), Map.entry("DOT", "Polkadot"),
            Map.entry("LINK", "Chainlink"), Map.entry("BCH", "Bitcoin Cash"), Map.entry("LTC", "Litecoin"),
            Map.entry("NEAR", "NEAR Protocol"), Map.entry("UNI", "Uniswap"), Map.entry("POL", "Polygon"),
            Map.entry("ICP", "Internet Computer"), Map.entry("ETC", "Ethereum Classic"), Map.entry("APT", "Aptos"),
            Map.entry("XLM", "Stellar"), Map.entry("ATOM", "Cosmos"), Map.entry("FIL", "Filecoin"),
            Map.entry("HBAR", "Hedera"), Map.entry("ARB", "Arbitrum"), Map.entry("OP", "Optimism"),
            Map.entry("INJ", "Injective"), Map.entry("SUI", "Sui"), Map.entry("PEPE", "Pepe"),
            Map.entry("RENDER", "Render"), Map.entry("AAVE", "Aave"), Map.entry("ALGO", "Algorand"),
            Map.entry("VET", "VeChain"), Map.entry("SAND", "The Sandbox"), Map.entry("MANA", "Decentraland"),
            Map.entry("AXS", "Axie Infinity"), Map.entry("GRT", "The Graph"), Map.entry("FET", "Fetch.ai Artificial Superintelligence"),
            Map.entry("WIF", "dogwifhat"), Map.entry("FLOKI", "Floki"), Map.entry("BONK", "Bonk"),
            Map.entry("SEI", "Sei"), Map.entry("TIA", "Celestia"), Map.entry("STX", "Stacks"),
            Map.entry("USDC", "USD Coin"), Map.entry("FDUSD", "First Digital USD"), Map.entry("USDT", "Tether"),
            Map.entry("TRY", "Turkish Lira Türk Lirası"), Map.entry("EUR", "Euro"));

    public MarketSymbol requireSpotSymbol(String rawSymbol) {
        String symbol = rawSymbol == null ? "" : rawSymbol.trim().toUpperCase(Locale.ROOT);
        return getSymbols().stream().filter(item -> item.symbol().equals(symbol)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Binance Spot'ta işlem gören bir parite seç."));
    }

    public Map<String, BigDecimal> getPrices(Collection<String> symbols) {
        Set<String> requested = symbols.stream().map(value -> value.toUpperCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());
        Map<String, BigDecimal> allPrices = getAllPrices();
        Map<String, BigDecimal> selected = new HashMap<>();
        requested.forEach(symbol -> {
            BigDecimal price = allPrices.get(symbol);
            if (price != null) selected.put(symbol, price);
        });
        return Map.copyOf(selected);
    }

    private List<MarketSymbol> getSymbols() {
        SymbolSnapshot current = symbolSnapshot;
        if (current != null && Instant.now().isBefore(current.expiresAt())) return current.symbols();
        synchronized (this) {
            current = symbolSnapshot;
            if (current != null && Instant.now().isBefore(current.expiresAt())) return current.symbols();
            JsonNode root = fetchJson("/api/v3/exchangeInfo");
            JsonNode items = root == null ? null : root.path("symbols");
            if (items == null || !items.isArray()) throw new IllegalStateException("Binance piyasa listesi alınamadı.");
            List<MarketSymbol> symbols = new ArrayList<>();
            for (JsonNode item : items) {
                if (!"TRADING".equals(item.path("status").asText())
                        || !item.path("isSpotTradingAllowed").asBoolean(false)) continue;
                symbols.add(new MarketSymbol(item.path("symbol").asText(), item.path("baseAsset").asText(), item.path("quoteAsset").asText()));
            }
            current = new SymbolSnapshot(List.copyOf(symbols), Instant.now().plusSeconds(SYMBOL_CACHE_SECONDS));
            symbolSnapshot = current;
            return current.symbols();
        }
    }

    private Map<String, BigDecimal> getAllPrices() {
        PriceSnapshot current = priceSnapshot;
        if (current != null && Instant.now().isBefore(current.expiresAt())) return current.prices();
        synchronized (this) {
            current = priceSnapshot;
            if (current != null && Instant.now().isBefore(current.expiresAt())) return current.prices();
            JsonNode items;
            try {
                items = fetchJson("/api/v3/ticker/price");
            } catch (IllegalStateException failure) {
                // Prices a minute or two old beat an error on every screen during a short outage.
                if (current != null && Instant.now().isBefore(current.expiresAt().plusSeconds(STALE_PRICE_GRACE_SECONDS))) {
                    log.warn("Binance prices unavailable; serving the last snapshot for now.");
                    return current.prices();
                }
                throw failure;
            }
            if (items == null || !items.isArray()) throw new IllegalStateException("Binance fiyatları alınamadı.");
            Map<String, BigDecimal> prices = new HashMap<>();
            for (JsonNode item : items) {
                String symbol = item.path("symbol").asText();
                String price = item.path("price").asText();
                if (!symbol.isBlank() && !price.isBlank()) prices.put(symbol, new BigDecimal(price));
            }
            current = new PriceSnapshot(Map.copyOf(prices), Instant.now().plusSeconds(PRICE_CACHE_SECONDS));
            priceSnapshot = current;
            return current.prices();
        }
    }

    private JsonNode fetchJson(String path) {
        RuntimeException lastFailure = null;
        List<RestClient> endpoints = List.of(client, fallbackClient);
        for (int i = 0; i < endpoints.size(); i++) {
            try {
                JsonNode response = endpoints.get(i).get().uri(path).retrieve().body(JsonNode.class);
                if (response != null) return response;
                lastFailure = new IllegalStateException("Binance boş yanıt döndürdü.");
            } catch (RuntimeException exception) {
                lastFailure = exception;
                // One slow host is normal (the other usually answers); only all hosts failing is worth a warning.
                log.debug("Binance market endpoint {} failed for {}: {}", i, path, exception.getMessage());
            }
        }
        log.warn("Binance market data failed on every endpoint for {}: {}{}", path,
                lastFailure == null ? "-" : lastFailure.getMessage(),
                com.tradeBot.trader.config.BinanceProxy.isNetworkFailure(lastFailure)
                        ? ". " + com.tradeBot.trader.config.BinanceProxy.networkHint() : "");
        throw new IllegalStateException("Binance verileri alınamadı. İnternet bağlantısını ve Binance erişimini kontrol edin.", lastFailure);
    }

    public record MarketSymbol(String symbol, String baseAsset, String quoteAsset) { }
    private record SymbolSnapshot(List<MarketSymbol> symbols, Instant expiresAt) { }
    private record PriceSnapshot(Map<String, BigDecimal> prices, Instant expiresAt) { }
}
