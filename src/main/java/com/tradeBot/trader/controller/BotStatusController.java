
package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.AccountService;
import com.tradeBot.trader.service.BinanceMarketCatalogService;
import com.tradeBot.trader.service.MarketDataService;
import com.tradeBot.trader.strategy.RsiStrategyService;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/bot")
@RequiredArgsConstructor
public class BotStatusController {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final RsiStrategyService rsiStrategyService;
    private final AccountService accountService;
    private final MarketDataService marketDataService;
    private final BinanceMarketCatalogService marketCatalogService;

    /**
     * Returns the authenticated user's dashboard information.
     */
    @GetMapping("/dashboard")
    public ResponseEntity<?> getDashboardData(
            @AuthenticationPrincipal UserDetails userDetails) {

        UserEntity currentUser = CurrentUser.require(userRepository, userDetails);


        int barCount = marketDataService.getSeries().getBarCount();

        double currentPrice = marketDataService.getCurrentPrice();

        AccountService.AccountBalance balance = null;
        String balanceError = null;
        try {
            balance = accountService.getAccountBalanceForUser(currentUser, currentPrice);
        } catch (RuntimeException failure) {
            // The account, limits and history do not need Binance, so the page opens and says what is missing.
            balanceError = com.tradeBot.trader.config.BinanceProxy.isNetworkFailure(failure)
                    ? "Binance'e ulaşılamıyor. İnternet bağlantını ve Binance erişimini kontrol et."
                    : "Binance bakiyesi alınamadı. Sürerse profilinden API anahtarlarını kontrol et.";
        }
        AccountService.RealizedPnl binancePnl = balance == null
                ? accountService.realizedPnl(currentUser.getId(), "BINANCE_SPOT") : null;

        AccountService.RealizedPnl equityPnl = accountService.realizedPnl(currentUser.getId(), "US_STOCKS");

        DashboardResponse data = DashboardResponse.builder()
                .username(currentUser.getUsername())
                .binanceEnvironment(currentUser.getBinanceEnvironment())
                .hasApiKeys(balance == null || balance.isHasApiKeys())
                .balanceError(balanceError)
                .currentPrice(currentPrice)
                .currentRsi(rsiStrategyService.getLastRsi(currentUser))
                .hasOpenPosition(
                        rsiStrategyService.hasOpenPosition(currentUser)
                )
                .barCount(barCount)
                .positionQuantity(
                        rsiStrategyService.getPositionQuantity(currentUser)
                )
                .entryPrice(
                        rsiStrategyService.getEntryPrice(currentUser)
                )
                .stopLossPrice(
                        rsiStrategyService.getStopLossPrice(currentUser)
                )
                .takeProfitPrice(
                        rsiStrategyService.getTakeProfitPrice(currentUser)
                )
                .usdtBalance(balance == null ? null : (Double) balance.getUsdtBalance())
                .btcBalance(balance == null ? null : (Double) balance.getBtcBalance())
                .totalBalanceUsdt(balance == null ? null : (Double) balance.getTotalBalanceUsdt())
                .pnlUsdt(balance == null ? binancePnl.amount().doubleValue() : balance.getPnlUsdt())
                .pnlPercentage(balance == null ? binancePnl.percent().doubleValue() : balance.getPnlPercentage())
                .equityPnlUsd(equityPnl.amount().doubleValue())
                .equityPnlPercentage(equityPnl.percent().doubleValue())
                .assetBalances(balance == null ? null : balance.getAssetBalances())
                .assetValuesUsdt(balance == null ? null : balance.getAssetValuesUsdt())
                .build();

        return ResponseEntity.ok(data);
    }

    static final int MAX_ORDER_HISTORY = 500;

    @GetMapping("/orders")
    public ResponseEntity<?> getOrderHistory(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) OffsetDateTime from,
            @RequestParam(required = false) OffsetDateTime to,
            @RequestParam(required = false) OffsetDateTime after,
            @RequestParam(required = false) String performedBy,
            @RequestParam(defaultValue = "200") int limit) {

        UserEntity currentUser = CurrentUser.require(userRepository, userDetails);
        if (limit < 1 || limit > MAX_ORDER_HISTORY) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "Emir geçmişi en fazla 500 kayıt olarak istenebilir."));
        }
        if (from != null && to != null && !from.isBefore(to)) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "Tarih aralığı geçersiz: başlangıç tarihi bitişten önce olmalı."));
        }

        String actor = performedBy == null || performedBy.isBlank()
                ? null : performedBy.trim().toUpperCase(java.util.Locale.ROOT);
        if (actor != null && !"USER".equals(actor) && !"BOT".equals(actor)) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "Emir filtresi geçersiz; Hepsi, Kullanıcı ya da Bot seç."));
        }

        Specification<OrderEntity> filters = (root, query, criteriaBuilder) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new java.util.ArrayList<>();
            predicates.add(criteriaBuilder.equal(root.get("user"), currentUser));
            if (from != null) {
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(
                        root.<OffsetDateTime>get("createdAt"), from));
            }
            if (after != null) {
                // Exclusive bound: "Geçmişi temizle" hides everything up to and including the newest
                // order the user saw, using the server's own timestamp so client clock skew cannot hide
                // orders placed after the clear.
                predicates.add(criteriaBuilder.greaterThan(
                        root.<OffsetDateTime>get("createdAt"), after));
            }
            if (to != null) {
                predicates.add(criteriaBuilder.lessThan(
                        root.<OffsetDateTime>get("createdAt"), to));
            }
            if (actor != null) {
                predicates.add(criteriaBuilder.equal(root.get("performedBy"), actor));
            }
            return criteriaBuilder.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        // Newest first, capped: a long-lived account must not load its whole history in one response.
        List<OrderSummary> orders = orderRepository
                .findAll(filters, org.springframework.data.domain.PageRequest.of(0, limit,
                        Sort.by(Sort.Direction.DESC, "createdAt")))
                .stream()
                .map(this::toOrderSummary)
                .toList();
        return ResponseEntity.ok(orders);
    }

    /**
     * Legacy single-bot start. Removed so plan limits cannot be bypassed; stop and dashboard remain
     * for sessions that were already running.
     */
    @PostMapping("/start")
    public ResponseEntity<?> startBot(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestBody(required = false) BotStartRequest request) {
        return ResponseEntity.status(HttpStatus.GONE)
                .body(new BotActionResponse(false, "Bu uç kaldırıldı; sembol botlarını kullan."));
    }

    public record BotStartRequest(boolean confirmLiveTrading) { }

    @GetMapping("/market/candles")
    public ResponseEntity<List<CandleResponse>> getMarketCandles(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(defaultValue = "300") int limit,
            @RequestParam(defaultValue = "BTCUSDT") String symbol) {
        CurrentUser.require(userRepository, userDetails);
        if (limit < 1 || limit > 500) return ResponseEntity.badRequest().build();
        BinanceMarketCatalogService.MarketSymbol marketSymbol = marketCatalogService.requireSpotSymbol(symbol);
        List<CandleResponse> candles = marketDataService.getCandlesForSymbol(marketSymbol.symbol(), limit).stream()
                .map(candle -> new CandleResponse(candle.time(), candle.open(), candle.high(), candle.low(), candle.close(), candle.volume()))
                .toList();
        return ResponseEntity.ok(candles);
    }

    public record CandleResponse(long time, double open, double high, double low, double close, double volume) { }

    /**
     * Converts OrderEntity into a safe response DTO.
     */
    private OrderSummary toOrderSummary(OrderEntity order) {

        return OrderSummary.builder()
                .orderId(order.getOrderId())
                .symbol(order.getSymbol())
                .side(order.getSide())
                .performedBy(order.getPerformedBy())
                .type(order.getType())
                .price(order.getPrice())
                .quantity(order.getQuantity())
                .requestedQuantity(order.getRequestedQuantity())
                .cumulativeQuoteQty(order.getCumulativeQuoteQty())
                .commissionAmount(order.getCommissionAmount())
                .commissionAsset(order.getCommissionAsset())
                .status(order.getStatus())
                .createdAt(order.getCreatedAt())
                .build();
    }

    @Data
    @Builder
    public static class DashboardResponse {

        private String username;
        private String binanceEnvironment;

        private boolean hasApiKeys;
        private boolean hasOpenPosition;

        private double currentPrice;
        private double currentRsi;

        private int barCount;

        private BigDecimal positionQuantity;

        private double entryPrice;
        private double stopLossPrice;
        private double takeProfitPrice;

        /** Why the Binance balance is missing; the balance fields are then null, never zero. */
        private String balanceError;
        private Double usdtBalance;
        private Double btcBalance;
        private Double totalBalanceUsdt;

        private double pnlUsdt;
        private double pnlPercentage;

        private double equityPnlUsd;
        private double equityPnlPercentage;

        private java.util.Map<String, Double> assetBalances;

        private java.util.Map<String, Double> assetValuesUsdt;

    }

    @Data
    @Builder
    public static class OrderSummary {

        private String orderId;
        private String symbol;
        private String side;
        private String performedBy;
        private String type;

        private BigDecimal price;
        private BigDecimal quantity;
        private BigDecimal requestedQuantity;
        private BigDecimal cumulativeQuoteQty;

        private BigDecimal commissionAmount;
        private String commissionAsset;

        private String status;

        private OffsetDateTime createdAt;
    }

    public record BotActionResponse(
            boolean success,
            String message
    ) {
    }
}
