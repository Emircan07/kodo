package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.entity.UserWatchlistSymbolEntity;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.repository.UserWatchlistSymbolRepository;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.service.BinanceMarketCatalogService;
import com.tradeBot.trader.service.AlpacaPaperService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/user/watchlist")
@RequiredArgsConstructor
public class UserWatchlistController {
    private static final int MAX_WATCHLIST_SIZE = 20;
    private static final String MARKET = "BINANCE_SPOT";
    private final UserRepository userRepository;
    private final UserWatchlistSymbolRepository watchlistRepository;
    private final BotConfigurationRepository botConfigurationRepository;
    private final BinanceMarketCatalogService marketCatalogService;
    private final AlpacaPaperService alpacaPaperService;

    @GetMapping
    public List<WatchlistSymbolResponse> getWatchlist(@AuthenticationPrincipal UserDetails principal,
                                                       @RequestParam(defaultValue = MARKET) String market) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        String normalizedMarket = normalizeMarket(market);
        List<UserWatchlistSymbolEntity> items = watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(user.getId(), normalizedMarket);
        if (items.isEmpty() && MARKET.equals(normalizedMarket)) {
            saveSymbol(user.getId(), new BinanceMarketCatalogService.MarketSymbol("BTCUSDT", "BTC", "USDT"));
            items = watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(user.getId(), normalizedMarket);
        }
        return toResponse(items);
    }

    @PostMapping
    public List<WatchlistSymbolResponse> addSymbol(
            @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody AddWatchlistSymbolRequest request) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        String normalizedMarket = normalizeMarket(request.getMarket());
        String symbol = request.getSymbol().trim().toUpperCase(java.util.Locale.ROOT);
        if (watchlistRepository.findByUserIdAndMarketAndSymbol(user.getId(), normalizedMarket, symbol).isEmpty()) {
            if (watchlistRepository.countByUserIdAndMarket(user.getId(), normalizedMarket) >= MAX_WATCHLIST_SIZE) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "İzleme listesinde en fazla 20 varlık olabilir.");
            }
            if (MARKET.equals(normalizedMarket)) {
                saveSymbol(user.getId(), marketCatalogService.requireSpotSymbol(symbol));
            } else {
                requireAlpacaCredentials(user);
                AlpacaPaperService.EquityAsset asset = alpacaPaperService.searchAssets(
                                user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), symbol, 30)
                        .stream().filter(item -> item.symbol().equalsIgnoreCase(symbol)).findFirst()
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                "Alpaca Paper'da işlem gören hisse bulunamadı."));
                saveEquity(user.getId(), asset);
            }
        }
        return toResponse(watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(user.getId(), normalizedMarket));
    }

    @DeleteMapping("/{symbol}")
    public List<WatchlistSymbolResponse> removeSymbol(
            @AuthenticationPrincipal UserDetails principal,
            @RequestParam(defaultValue = MARKET) String market,
            @PathVariable String symbol) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        String normalizedMarket = normalizeMarket(market);
        String normalized = symbol.trim().toUpperCase(java.util.Locale.ROOT);
        if (watchlistRepository.findByUserIdAndMarketAndSymbol(user.getId(), normalizedMarket, normalized).isEmpty()) {
            return toResponse(watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(user.getId(), normalizedMarket));
        }
        if (MARKET.equals(normalizedMarket)
                && watchlistRepository.countByUserIdAndMarket(user.getId(), normalizedMarket) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "İzleme listende en az bir varlık kalmalı.");
        }
        if (botConfigurationRepository.existsByUserIdAndMarketAndSymbolAndEnabledTrue(user.getId(), normalizedMarket, normalized)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Önce bu sembolün botunu durdur, ardından izleme listesinden çıkar.");
        }
        watchlistRepository.deleteByUserIdAndMarketAndSymbol(user.getId(), normalizedMarket, normalized);
        return toResponse(watchlistRepository.findByUserIdAndMarketOrderByCreatedAtAsc(user.getId(), normalizedMarket));
    }

    private void saveSymbol(Long userId, BinanceMarketCatalogService.MarketSymbol symbol) {
        UserWatchlistSymbolEntity entity = new UserWatchlistSymbolEntity();
        entity.setUserId(userId);
        entity.setSymbol(symbol.symbol());
        entity.setMarket(MARKET);
        entity.setAssetClass("CRYPTO");
        entity.setQuoteCurrency(symbol.quoteAsset());
        watchlistRepository.save(entity);
    }

    private void saveEquity(Long userId, AlpacaPaperService.EquityAsset asset) {
        UserWatchlistSymbolEntity entity = new UserWatchlistSymbolEntity();
        entity.setUserId(userId);
        entity.setSymbol(asset.symbol());
        entity.setMarket("US_STOCKS");
        entity.setAssetClass("EQUITY");
        entity.setQuoteCurrency("USD");
        entity.setDisplayName(asset.name());
        watchlistRepository.save(entity);
    }

    private List<WatchlistSymbolResponse> toResponse(List<UserWatchlistSymbolEntity> items) {
        return items.stream().map(item -> {
            if ("US_STOCKS".equals(item.getMarket())) {
                return new WatchlistSymbolResponse(item.getSymbol(), item.getSymbol(), item.getQuoteCurrency(),
                        item.getMarket(), item.getDisplayName());
            }
            // The saved list must open while Binance is unreachable; only rows older than V40 need the lookup.
            String quote = item.getQuoteCurrency();
            BinanceMarketCatalogService.MarketSymbol symbol = item.getSymbol().endsWith(quote)
                    ? new BinanceMarketCatalogService.MarketSymbol(item.getSymbol(),
                            item.getSymbol().substring(0, item.getSymbol().length() - quote.length()), quote)
                    : marketCatalogService.requireSpotSymbol(item.getSymbol());
            return new WatchlistSymbolResponse(symbol.symbol(), symbol.baseAsset(), symbol.quoteAsset(),
                    item.getMarket(), item.getDisplayName());
        }).toList();
    }

    private String normalizeMarket(String market) {
        String normalized = market == null ? MARKET : market.trim().toUpperCase(java.util.Locale.ROOT);
        if (!MARKET.equals(normalized) && !"US_STOCKS".equals(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Desteklenmeyen piyasa.");
        }
        return normalized;
    }

    private void requireAlpacaCredentials(UserEntity user) {
        if (user.getAlpacaPaperApiKey() == null || user.getAlpacaPaperApiKey().isBlank()
                || user.getAlpacaPaperApiSecret() == null || user.getAlpacaPaperApiSecret().isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Önce profilinden Alpaca Paper hesabını bağla.");
        }
    }


    @Data
    public static class AddWatchlistSymbolRequest {
        @NotBlank @Pattern(regexp = "[A-Za-z0-9.\\-]{1,20}")
        private String symbol;
        private String market = MARKET;
    }

    public record WatchlistSymbolResponse(String symbol, String baseAsset, String quoteAsset, String market,
                                          String displayName) { }
}
