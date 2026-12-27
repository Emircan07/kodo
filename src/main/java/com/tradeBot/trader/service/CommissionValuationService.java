package com.tradeBot.trader.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeBot.trader.entity.CommissionEntity;
import com.tradeBot.trader.entity.TradeEntity;
import com.tradeBot.trader.repository.CommissionRepository;
import com.tradeBot.trader.repository.TradeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;

/**
 * Values non-quote-asset commissions using the closest Binance aggregate trade
 * around the original fill timestamp. It never substitutes a current price.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CommissionValuationService {

    private static final String USDT = "USDT";
    private static final long LOOKUP_WINDOW_MILLIS = 60_000L;
    private static final long MAX_PRICE_AGE_MILLIS = 60_000L;

    private final CommissionRepository commissionRepository;
    private final TradeRepository tradeRepository;
    private final ObjectMapper objectMapper;

    @Value("${binance.api.market-data-url}")
    private String marketDataUrl;

    private final HttpClient httpClient = com.tradeBot.trader.config.BinanceProxy.configure(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)))
            .build();

    /**
     * Attempts to value one commission. Returns false if its original fill or
     * a sufficiently close historical market trade cannot be found. In that
     * case the record remains PENDING and can safely be retried later.
     */
    @Transactional
    public boolean valueCommission(Long commissionId) {
        CommissionEntity commission = commissionRepository.findById(commissionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Commission not found: " + commissionId));

        if ("VALUED".equals(commission.getValuationStatus())) {
            return true;
        }
        if (commission.isAccountingProcessed()) {
            log.warn("Skipping already-accounted commission {} without valuation", commissionId);
            return false;
        }

        String asset = normalizeAsset(commission.getAsset());
        if (asset == null || USDT.equals(asset)) {
            return false;
        }

        var order = commission.getOrder();
        if (order == null || order.getUser() == null
                || order.getUser().getId() == null
                || order.getOrderId() == null || order.getOrderId().isBlank()) {
            return false;
        }
        Optional<TradeEntity> tradeOptional = tradeRepository
                .findFirstByUserIdAndSymbolAndBinanceOrderIdAndBinanceTradeId(
                        order.getUser().getId(),
                        order.getSymbol(),
                        order.getOrderId(),
                        commission.getTradeId().toString());

        if (tradeOptional.isEmpty() || tradeOptional.get().getExecutedAt() == null) {
            log.debug("No original fill found for commission {}", commissionId);
            return false;
        }

        TradeEntity fill = tradeOptional.get();
        OffsetDateTime executedAt = fill.getExecutedAt();
        String valuationSymbol = asset + USDT;
        Optional<HistoricalPrice> historicalPrice = findNearestHistoricalPrice(
                valuationSymbol, executedAt.toInstant());

        if (historicalPrice.isEmpty()) {
            log.debug("No suitable historical {} price for commission {} at {}",
                    valuationSymbol, commissionId, executedAt);
            return false;
        }

        BigDecimal price = historicalPrice.get().price();
        BigDecimal value = commission.getAmount().multiply(price);
        if (value.signum() < 0) {
            throw new IllegalStateException("Commission valuation cannot be negative.");
        }

        commission.setExecutedAt(executedAt);
        commission.setValuationSymbol(valuationSymbol);
        commission.setValuationPrice(price);
        commission.setValuedUsdtAmount(value);
        commission.setValuationStatus("VALUED");
        commission.setValuedAt(OffsetDateTime.now(ZoneOffset.UTC));
        commissionRepository.save(commission);
        return true;
    }

    /** Retries all unresolved third-asset commissions for one user. */
    @Transactional
    public int valuePendingCommissions(Long userId) {
        if (userId == null) {
            return 0;
        }
        var pending = commissionRepository
                .findByOrder_User_IdAndValuationStatusAndAccountingProcessedFalse(
                        userId, "PENDING");
        int valued = 0;
        for (CommissionEntity commission : pending) {
            String asset = normalizeAsset(commission.getAsset());
            if (asset == null || USDT.equals(asset) || "BTC".equals(asset)
                    || PositionReconciliationService.isBaseFee(commission.getOrder(), asset)) {
                continue;
            }
            try {
                if (valueCommission(commission.getId())) {
                    valued++;
                }
            } catch (RuntimeException exception) {
                // One malformed or unavailable fill must not block other fees.
                log.warn("Commission valuation failed for record {}: {}",
                        commission.getId(), exception.getMessage());
            }
        }
        return valued;
    }

    private Optional<HistoricalPrice> findNearestHistoricalPrice(
            String symbol,
            Instant executionTime
    ) {
        if (!symbol.matches("[A-Z0-9]{2,20}USDT")) {
            return Optional.empty();
        }

        long timestamp = executionTime.toEpochMilli();
        long start = Math.max(0L, timestamp - LOOKUP_WINDOW_MILLIS);
        long end = timestamp + LOOKUP_WINDOW_MILLIS;
        String url = marketDataUrl.replaceAll("/$", "")
                + "/api/v3/aggTrades?symbol="
                + URLEncoder.encode(symbol, StandardCharsets.UTF_8)
                + "&startTime=" + start
                + "&endTime=" + end
                + "&limit=1000";

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("Historical commission price request failed: symbol={}, status={}",
                        symbol, response.statusCode());
                return Optional.empty();
            }

            JsonNode trades = objectMapper.readTree(response.body());
            if (!trades.isArray() || trades.isEmpty()) {
                return Optional.empty();
            }

            long nearestDelta = Long.MAX_VALUE;
            BigDecimal nearestPrice = null;
            for (JsonNode trade : trades) {
                long tradeTime = trade.path("T").asLong(-1L);
                String priceText = trade.path("p").asText(null);
                if (tradeTime < 0 || priceText == null) {
                    continue;
                }
                long delta = Math.abs(tradeTime - timestamp);
                if (delta < nearestDelta) {
                    BigDecimal candidate;
                    try {
                        candidate = new BigDecimal(priceText);
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    if (candidate.signum() > 0) {
                        nearestDelta = delta;
                        nearestPrice = candidate;
                    }
                }
            }

            if (nearestPrice == null || nearestDelta > MAX_PRICE_AGE_MILLIS) {
                return Optional.empty();
            }
            return Optional.of(new HistoricalPrice(nearestPrice, nearestDelta));
        } catch (Exception exception) {
            log.warn("Could not retrieve historical {} price: {}", symbol,
                    exception.getMessage());
            return Optional.empty();
        }
    }

    private String normalizeAsset(String asset) {
        if (asset == null || asset.isBlank()) {
            return null;
        }
        return asset.trim().toUpperCase(Locale.ROOT);
    }

    private record HistoricalPrice(BigDecimal price, long ageMillis) { }
}
