
package com.tradeBot.trader.service;

import com.binance.connector.client.SpotClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeBot.trader.config.BinanceClientFactory;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.PositionRepository;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccountService {

    private static final long BALANCE_CACHE_TTL_NANOS =
            java.util.concurrent.TimeUnit.SECONDS.toNanos(10);

    private final BinanceClientFactory binanceClientFactory;
    private final BinanceMarketCatalogService marketCatalogService;
    private final ObjectMapper objectMapper;
    private final PositionRepository positionRepository;
    private final ConcurrentMap<Long, CachedBalances> balanceCache =
            new ConcurrentHashMap<>();

    /**
     * Retrieves a user's Binance account balance
     * and calculates portfolio value and realized PnL from bot-managed positions.
     */
    public AccountBalance getAccountBalanceForUser(
            UserEntity user,
            double currentBtcPrice
    ) {

        if (user == null) {
            throw new IllegalArgumentException("User cannot be null.");
        }

        if (user.getId() == null) {
            throw new IllegalArgumentException("User must be persisted.");
        }

        if (user.getBinanceApiKey() == null
                || user.getBinanceApiKey().isBlank()
                || user.getBinanceApiSecret() == null
                || user.getBinanceApiSecret().isBlank()) {

            return emptyBalance(false);
        }

        if (!Double.isFinite(currentBtcPrice) || currentBtcPrice < 0) {
            throw new IllegalArgumentException("Invalid BTC price.");
        }

        BigDecimal btcPrice = BigDecimal.valueOf(currentBtcPrice);

        CachedBalances balances = getBalances(user);
        BigDecimal usdtBalance = balances.usdt();
        BigDecimal btcBalance = balances.btc();
        List<String> valuationSymbols = balances.assets().keySet().stream()
                .filter(asset -> !"USDT".equalsIgnoreCase(asset) && !"BTC".equalsIgnoreCase(asset))
                .flatMap(asset -> java.util.stream.Stream.of(
                        asset.toUpperCase(java.util.Locale.ROOT) + "USDT",
                        asset.toUpperCase(java.util.Locale.ROOT) + "BTC",
                        // Fiat such as TRY trades as USDTTRY: its USDT price is the inverse.
                        "USDT" + asset.toUpperCase(java.util.Locale.ROOT)))
                .toList();
        Map<String, BigDecimal> marketPrices = Map.of();
        if (!valuationSymbols.isEmpty()) {
            try {
                marketPrices = marketCatalogService.getPrices(valuationSymbols);
            } catch (RuntimeException exception) {
                log.warn("Could not price non-USDT portfolio assets for user {}.", user.getUsername());
            }
        }
        Map<String, BigDecimal> assetValuesUsdt = new java.util.LinkedHashMap<>();
        BigDecimal totalBalanceUsdt = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal> entry : balances.assets().entrySet()) {
            String asset = entry.getKey().toUpperCase(java.util.Locale.ROOT);
            BigDecimal assetPrice = switch (asset) {
                case "USDT" -> BigDecimal.ONE;
                case "BTC" -> btcPrice;
                default -> {
                    BigDecimal directPrice = marketPrices.get(asset + "USDT");
                    if (directPrice != null) yield directPrice;
                    BigDecimal btcQuotePrice = marketPrices.get(asset + "BTC");
                    if (btcQuotePrice != null) yield btcQuotePrice.multiply(btcPrice);
                    BigDecimal inversePrice = marketPrices.get("USDT" + asset);
                    yield inversePrice == null || inversePrice.signum() <= 0 ? null
                            : BigDecimal.ONE.divide(inversePrice, 12, java.math.RoundingMode.HALF_UP);
                }
            };
            if (assetPrice == null) continue;
            BigDecimal valueUsdt = entry.getValue().multiply(assetPrice);
            assetValuesUsdt.put(entry.getKey(), valueUsdt);
            totalBalanceUsdt = totalBalanceUsdt.add(valueUsdt);
        }

        // Portfolio valuation includes assets the user held outside the bot, so PnL comes only from bot positions.
        RealizedPnl pnl = realizedPnl(user.getId(), "BINANCE_SPOT");

        log.debug(
                "Account balance retrieved for {}. Total: {}, PnL: {}",
                user.getUsername(),
                totalBalanceUsdt,
                pnl.amount()
        );

        return AccountBalance.builder()
                .hasApiKeys(true)
                .usdtBalance(usdtBalance.doubleValue())
                .btcBalance(btcBalance.doubleValue())
                .totalBalanceUsdt(totalBalanceUsdt.doubleValue())
                .pnlUsdt(pnl.amount().doubleValue())
                .pnlPercentage(pnl.percent().doubleValue())
                .assetBalances(balances.assets().entrySet().stream().collect(java.util.stream.Collectors.toMap(
                        Map.Entry::getKey, entry -> entry.getValue().doubleValue())))
                .assetValuesUsdt(assetValuesUsdt.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                        Map.Entry::getKey, entry -> entry.getValue().doubleValue())))
                .build();
    }

    /** Realized result of every bot position on one market, in that market's currency, as a share of what the sold part cost. */
    public RealizedPnl realizedPnl(Long userId, String market) {
        PositionRepository.RealizedTotals totals = positionRepository.sumRealized(userId, market);
        BigDecimal amount = totals == null || totals.getNetPnl() == null ? BigDecimal.ZERO : totals.getNetPnl();
        BigDecimal cost = totals == null || totals.getCostBasis() == null ? BigDecimal.ZERO : totals.getCostBasis();
        BigDecimal percent = cost.signum() <= 0 ? BigDecimal.ZERO
                : amount.multiply(BigDecimal.valueOf(100)).divide(cost, 8, RoundingMode.HALF_UP);
        return new RealizedPnl(amount, percent);
    }

    public record RealizedPnl(BigDecimal amount, BigDecimal percent) { }

    public void invalidateBalanceCacheForUser(Long userId) {
        if (userId != null) {
            balanceCache.remove(userId);
        }
    }

    private CachedBalances getBalances(UserEntity user) {
        long now = System.nanoTime();
        CachedBalances cached = balanceCache.get(user.getId());
        if (cached != null && now - cached.fetchedAtNanos() < BALANCE_CACHE_TTL_NANOS) {
            return cached;
        }

        try {
            SpotClient spotClient = binanceClientFactory.getClientForUser(user);
            // Binance Connector modifies this map internally.
            String response = spotClient.createTrade().account(new HashMap<>());
            JsonNode balances = objectMapper.readTree(response).path("balances");
            if (!balances.isArray()) {
                throw new IllegalStateException("Invalid Binance account response.");
            }

            BigDecimal usdt = BigDecimal.ZERO;
            BigDecimal btc = BigDecimal.ZERO;
            Map<String, BigDecimal> assets = new HashMap<>();
            for (JsonNode asset : balances) {
                String assetName = asset.path("asset").asText();
                BigDecimal free = new BigDecimal(asset.path("free").asText("0"));
                BigDecimal total = free.add(new BigDecimal(asset.path("locked").asText("0")));
                if (!assetName.isBlank() && total.signum() > 0) assets.put(assetName, total);
                if ("USDT".equalsIgnoreCase(assetName)) {
                    usdt = total;
                } else if ("BTC".equalsIgnoreCase(assetName)) {
                    btc = total;
                }
            }
            CachedBalances fresh = new CachedBalances(usdt, btc, Map.copyOf(assets), now);
            balanceCache.put(user.getId(), fresh);
            return fresh;
        } catch (Exception e) {
            if (com.tradeBot.trader.config.BinanceProxy.isNetworkFailure(e)) {
                log.error("Binance balance retrieval failed for user {} ({}). {}", user.getUsername(),
                        com.tradeBot.trader.config.BinanceProxy.rootMessage(e),
                        com.tradeBot.trader.config.BinanceProxy.networkHint());
            } else {
                log.error("Binance balance retrieval failed for user {}", user.getUsername(), e);
            }
            throw new IllegalStateException("Could not retrieve Binance account balance.", e);
        }
    }

    private record CachedBalances(
            BigDecimal usdt,
            BigDecimal btc,
            Map<String, BigDecimal> assets,
            long fetchedAtNanos
    ) { }

    /**
     * Returns an empty balance response.
     */
    private AccountBalance emptyBalance(boolean hasApiKeys) {

        return AccountBalance.builder()
                .hasApiKeys(hasApiKeys)
                .usdtBalance(0.0)
                .btcBalance(0.0)
                .totalBalanceUsdt(0.0)
                .pnlUsdt(0.0)
                .pnlPercentage(0.0)
                .assetBalances(Map.of())
                .assetValuesUsdt(Map.of())
                .build();
    }

    @Data
    @Builder
    public static class AccountBalance {

        private boolean hasApiKeys;

        private double usdtBalance;

        private double btcBalance;

        private double totalBalanceUsdt;

        private double pnlUsdt;

        private double pnlPercentage;

        private Map<String, Double> assetBalances;

        private Map<String, Double> assetValuesUsdt;
    }
}
