package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/bot/strategy-settings")
@RequiredArgsConstructor
public class BotStrategySettingsController {

    private static final BigDecimal AUTO_OVERSOLD = new BigDecimal("30.00");
    private static final BigDecimal AUTO_ENTRY = new BigDecimal("35.00");
    private static final BigDecimal AUTO_OVERBOUGHT = new BigDecimal("70.00");

    private final BotConfigurationRepository configurationRepository;
    private final UserRepository userRepository;

    @GetMapping
    public SettingsResponse getSettings(@AuthenticationPrincipal UserDetails principal) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        return toResponse(getOrCreate(user));
    }

    @PutMapping
    public SettingsResponse saveSettings(
            @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody SettingsRequest request) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        BotConfigurationEntity config = getOrCreate(user);
        if (Boolean.TRUE.equals(config.getEnabled())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "BTC/USDT sembol botu çalışırken bu ayarlar değiştirilemez.");
        }
        config.setStrategyMode(request.getMode());
        if ("AUTO".equals(request.getMode())) {
            config.setRsiOversold(AUTO_OVERSOLD);
            config.setRsiEntry(AUTO_ENTRY);
            config.setRsiOverbought(AUTO_OVERBOUGHT);
            config.setEma50Enabled(true);
            config.setConfirmationCount(2);
        } else {
            BigDecimal oversold = request.getRsiOversold();
            BigDecimal entry = request.getRsiEntry();
            BigDecimal overbought = request.getRsiOverbought();
            if (oversold.compareTo(entry) >= 0 || entry.compareTo(overbought) >= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "RSI değerleri alış eşiği < giriş eşiği < satış eşiği sırasına uymalı.");
            }
            config.setRsiOversold(oversold);
            config.setRsiEntry(entry);
            config.setRsiOverbought(overbought);
            config.setEma50Enabled(request.getEma50Enabled());
            config.setConfirmationCount(request.getConfirmationCount());
        }
        return toResponse(configurationRepository.save(config));
    }

    private BotConfigurationEntity getOrCreate(UserEntity user) {
        return configurationRepository.findByUserIdAndMarketAndSymbol(user.getId(), "BINANCE_SPOT", "BTCUSDT").orElseGet(() -> {
            BotConfigurationEntity config = new BotConfigurationEntity();
            config.setUserId(user.getId());
            config.setMarket("BINANCE_SPOT");
            config.setSymbol("BTCUSDT");
            return configurationRepository.save(config);
        });
    }


    private SettingsResponse toResponse(BotConfigurationEntity config) {
        return new SettingsResponse(config.getStrategyMode(), config.getRsiOversold(), config.getRsiEntry(),
                config.getRsiOverbought(), config.getEma50Enabled(), config.getConfirmationCount());
    }

    @Data
    public static class SettingsRequest {
        @NotBlank @Pattern(regexp = "AUTO|CUSTOM")
        private String mode;
        @NotNull @DecimalMin("1.0") @DecimalMax("49.0")
        private BigDecimal rsiOversold;
        @NotNull @DecimalMin("2.0") @DecimalMax("98.0")
        private BigDecimal rsiEntry;
        @NotNull @DecimalMin("3.0") @DecimalMax("99.0")
        private BigDecimal rsiOverbought;
        @NotNull
        private Boolean ema50Enabled;
        @NotNull @Min(1) @Max(5)
        private Integer confirmationCount;
    }

    public record SettingsResponse(String mode, BigDecimal rsiOversold, BigDecimal rsiEntry,
                                   BigDecimal rsiOverbought, boolean ema50Enabled, int confirmationCount) { }
}
