package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.AlpacaPaperService;
import com.tradeBot.trader.service.EquityLogoService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;

@RestController
@RequestMapping("/api/market/us-stocks")
@RequiredArgsConstructor
public class AlpacaPaperMarketController {
    private final UserRepository userRepository;
    private final AlpacaPaperService alpacaPaperService;
    private final EquityLogoService equityLogoService;

    @GetMapping("/logos/{symbol}")
    public ResponseEntity<byte[]> logo(@PathVariable String symbol) {
        return equityLogoService.logo(symbol)
                .map(logo -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(logo.contentType()))
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
                        .body(logo.bytes()))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                        .build());
    }

    @GetMapping("/symbols")
    public List<AlpacaPaperService.EquityAsset> searchSymbols(
            @AuthenticationPrincipal UserDetails principal,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "20") int limit) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireCredentials(user);
        return alpacaPaperService.searchAssets(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), q, limit);
    }

    @GetMapping("/prices")
    public List<PriceResponse> prices(@AuthenticationPrincipal UserDetails principal,
                                      @RequestParam List<String> symbols) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireCredentials(user);
        Map<String, BigDecimal> prices = alpacaPaperService.getLatestPrices(
                user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), symbols);
        List<PriceResponse> result = new ArrayList<>();
        prices.forEach((symbol, price) -> result.add(new PriceResponse(symbol, price, "USD", "IEX")));
        return List.copyOf(result);
    }

    @GetMapping("/{symbol}/candles")
    public List<AlpacaPaperService.MarketCandle> candles(
            @AuthenticationPrincipal UserDetails principal,
            @PathVariable String symbol,
            @RequestParam(defaultValue = "300") int limit) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireCredentials(user);
        return alpacaPaperService.getCandles(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), normalize(symbol), limit);
    }

    @GetMapping("/{symbol}/price")
    public PriceResponse price(@AuthenticationPrincipal UserDetails principal, @PathVariable String symbol) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireCredentials(user);
        BigDecimal price = alpacaPaperService.getLatestPrice(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret(), normalize(symbol));
        return new PriceResponse(normalize(symbol), price, "USD", "IEX");
    }


    private void requireCredentials(UserEntity user) {
        if (user.getAlpacaPaperApiKey() == null || user.getAlpacaPaperApiKey().isBlank()
                || user.getAlpacaPaperApiSecret() == null || user.getAlpacaPaperApiSecret().isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Önce profilinden Alpaca Paper hesabını bağla.");
        }
    }

    private String normalize(String symbol) {
        String normalized = symbol == null ? "" : symbol.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z][A-Z0-9.\\-]{0,9}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hisse sembolü geçersiz.");
        }
        return normalized;
    }

    public record PriceResponse(String symbol, BigDecimal price, String currency, String feed) { }
}
