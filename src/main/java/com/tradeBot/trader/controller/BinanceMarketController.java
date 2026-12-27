package com.tradeBot.trader.controller;

import com.tradeBot.trader.service.BinanceMarketCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/market")
@RequiredArgsConstructor
public class BinanceMarketController {
    private final BinanceMarketCatalogService marketCatalogService;

    @GetMapping("/symbols")
    public List<BinanceMarketCatalogService.MarketSymbol> searchSymbols(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "30") int limit) {
        return marketCatalogService.searchSpotSymbols(q, limit);
    }

    @GetMapping("/prices")
    public List<PriceResponse> prices(@RequestParam List<String> symbols) {
        if (symbols.isEmpty() || symbols.size() > 20) {
            throw new IllegalArgumentException("Bir istekte en fazla 20 izleme paritesi alınabilir.");
        }
        symbols.forEach(marketCatalogService::requireSpotSymbol);
        Map<String, BigDecimal> prices = marketCatalogService.getPrices(symbols);
        return symbols.stream().distinct().map(symbol -> new PriceResponse(symbol.toUpperCase(), prices.get(symbol.toUpperCase())))
                .filter(item -> item.price() != null).toList();
    }

    public record PriceResponse(String symbol, BigDecimal price) { }
}
