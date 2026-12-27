package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.strategy.RsiStrategyService;
import com.tradeBot.trader.service.BinanceMarketCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ManualTradeService {

    private final AccountService accountService;
    private final BinanceMarketCatalogService marketCatalogService;
    private final OrderExecutionService orderExecutionService;
    private final RsiStrategyService rsiStrategyService;
    private final DistributedStrategyLockService distributedStrategyLockService;

    public OrderExecutionService.OrderResult execute(
            UserEntity user,
            String symbol,
            String side,
            BigDecimal amount
    ) {
        return execute(user, symbol, side, amount, java.util.UUID.randomUUID().toString());
    }

    public OrderExecutionService.OrderResult execute(
            UserEntity user,
            String symbol,
            String side,
            BigDecimal amount,
            String idempotencyKey
    ) {
        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException("Kullanıcı oturumu geçersiz.");
        }
        if (user.getBinanceApiKey() == null || user.getBinanceApiKey().isBlank()
                || user.getBinanceApiSecret() == null || user.getBinanceApiSecret().isBlank()) {
            throw new IllegalStateException("Önce Binance API anahtarlarını kaydedin.");
        }
        if (side == null || amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("İşlem yönü ve tutarı geçerli olmalıdır.");
        }

        String normalizedSide = side.trim().toUpperCase(Locale.ROOT);
        if (!"BUY".equals(normalizedSide) && !"SELL".equals(normalizedSide)) {
            throw new IllegalArgumentException("İşlem yönü BUY veya SELL olmalıdır.");
        }
        BinanceMarketCatalogService.MarketSymbol marketSymbol = marketCatalogService.requireSpotSymbol(symbol);
        OrderExecutionService.OrderResult result = distributedStrategyLockService
                .executeWithLock(user.getId(), () -> executeWithLock(user, marketSymbol, normalizedSide, amount, idempotencyKey));
        if (result == null) {
            throw new IllegalStateException(
                    "Başka bir bot işlemi sürüyor. Biraz sonra yeniden deneyin."
            );
        }
        return result;
    }

    private OrderExecutionService.OrderResult executeWithLock(
            UserEntity user,
            BinanceMarketCatalogService.MarketSymbol marketSymbol,
            String normalizedSide,
            BigDecimal amount,
            String idempotencyKey
    ) {
        OrderExecutionService.OrderResult existing = orderExecutionService.findExistingManualOrder(
                user, marketSymbol.symbol(), normalizedSide, idempotencyKey);
        if (existing != null) return existing;
        if (rsiStrategyService.hasOpenPosition(user)) {
            throw new IllegalStateException(
                    "Manuel işlem için bot durmuş ve bot pozisyonu kapalı olmalıdır."
            );
        }

        BigDecimal referencePrice = marketCatalogService.getPrices(List.of(marketSymbol.symbol()))
                .get(marketSymbol.symbol());
        if (referencePrice == null || referencePrice.signum() <= 0) {
            throw new IllegalStateException("Seçilen paritenin güncel fiyatı alınamadı.");
        }
        String asset = "BUY".equals(normalizedSide) ? marketSymbol.quoteAsset() : marketSymbol.baseAsset();
        BigDecimal available = orderExecutionService.getAvailableBalance(user, asset);
        if (amount.compareTo(available) > 0) {
            throw new IllegalArgumentException(
                    "Yetersiz kullanılabilir " + asset + " bakiyesi."
            );
        }

        BigDecimal quantity = "BUY".equals(normalizedSide)
                ? amount.divide(referencePrice, 12, RoundingMode.DOWN)
                : amount;

        accountService.invalidateBalanceCacheForUser(user.getId());
        return orderExecutionService.executeMarketOrder(
                user,
                marketSymbol.symbol(),
                normalizedSide,
                quantity,
                referencePrice,
                null,
                null,
                "USER",
                null,
                idempotencyKey
        );
    }

}
