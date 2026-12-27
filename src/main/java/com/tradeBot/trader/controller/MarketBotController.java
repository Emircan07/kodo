package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.MarketBotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/bot/instances")
@RequiredArgsConstructor
@Slf4j
public class MarketBotController {
    private final UserRepository userRepository;
    private final MarketBotService marketBotService;
    private final com.tradeBot.trader.service.BotRsiPreviewService rsiPreviewService;

    @GetMapping
    public List<MarketBotService.BotInstanceResponse> list(
            @AuthenticationPrincipal UserDetails principal,
            @RequestParam String market) {
        var user = CurrentUser.require(userRepository, principal);
        // A stopped bot never evaluates, and a running one only records RSI on a fresh bar; show the
        // live value from the chart's candles so every card has one when there is enough data.
        // Symbols are fetched in parallel so one slow exchange reply does not hold up the whole page.
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = marketBotService.list(user, market).stream()
                    .map(bot -> "RUNNING".equals(bot.status()) && bot.currentRsi() != null
                            ? java.util.concurrent.CompletableFuture.completedFuture(bot)
                            : java.util.concurrent.CompletableFuture.supplyAsync(
                                    () -> withPreview(bot, rsiPreviewService.currentRsi(user, bot.market(), bot.symbol())), executor))
                    .toList();
            return futures.stream().map(java.util.concurrent.CompletableFuture::join).toList();
        }
    }

    private static MarketBotService.BotInstanceResponse withPreview(MarketBotService.BotInstanceResponse bot, java.math.BigDecimal rsi) {
        return rsi == null ? bot : bot.withCurrentRsi(rsi);
    }

    @PostMapping("/{market}/{symbol}/start")
    public MarketBotService.BotInstanceResponse start(@AuthenticationPrincipal UserDetails principal,
                                                       @PathVariable String market,
                                                       @PathVariable String symbol,
                                                       @RequestBody(required = false) StartRequest request) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        try {
            return marketBotService.start(user, market, symbol,
                    request != null && request.confirmLiveTrading());
        } catch (ResponseStatusException expected) {
            throw expected;
        } catch (Exception exception) {
            log.error("Market bot start failed: userId={}, market={}, symbol={}, exceptionType={}",
                    user.getId(), market, symbol, exception.getClass().getSimpleName(), exception);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Bot başlatılamadı; başlangıç hatası sunucu loguna kaydedildi.", exception);
        }
    }

    @PostMapping("/{market}/{symbol}/renew")
    public MarketBotService.BotInstanceResponse renew(@AuthenticationPrincipal UserDetails principal,
                                                       @PathVariable String market,
                                                       @PathVariable String symbol) {
        return marketBotService.renew(CurrentUser.require(userRepository, principal), market, symbol);
    }

    @PostMapping("/{market}/{symbol}/stop")
    public MarketBotService.BotInstanceResponse stop(@AuthenticationPrincipal UserDetails principal,
                                                      @PathVariable String market,
                                                      @PathVariable String symbol) {
        return marketBotService.stop(CurrentUser.require(userRepository, principal), market, symbol);
    }

    @PutMapping("/{market}/{symbol}/settings")
    public MarketBotService.BotInstanceResponse saveSettings(@AuthenticationPrincipal UserDetails principal,
                                                              @PathVariable String market,
                                                              @PathVariable String symbol,
                                                              @RequestBody MarketBotService.StrategySettingsRequest request) {
        return marketBotService.saveSettings(CurrentUser.require(userRepository, principal), market, symbol, request);
    }


    public record StartRequest(boolean confirmLiveTrading) { }
}
