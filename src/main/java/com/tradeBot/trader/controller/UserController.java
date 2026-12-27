
package com.tradeBot.trader.controller;

import com.tradeBot.trader.config.BinanceClientFactory;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.service.AccountService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository userRepository;
    private final BotConfigurationRepository botConfigurationRepository;
    private final PositionRepository positionRepository;
    private final BinanceClientFactory binanceClientFactory;
    private final AccountService accountService;

    @GetMapping("/api-keys")
    public ApiKeysStatus getApiKeyStatus(@AuthenticationPrincipal UserDetails userDetails) {
        UserEntity user = CurrentUser.require(userRepository, userDetails);
        boolean configured = user.getBinanceApiKey() != null && !user.getBinanceApiKey().isBlank()
                && user.getBinanceApiSecret() != null && !user.getBinanceApiSecret().isBlank();
        String environment = user.getBinanceEnvironment() == null ? "TESTNET" : user.getBinanceEnvironment();
        return new ApiKeysStatus(configured, environment);
    }

    @PostMapping("/api-keys")
    public ResponseEntity<String> updateApiKeys(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody ApiKeysRequest request) {

        if (userDetails == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Oturum açmanız gerekiyor."
            );
        }

        if (request == null
                || request.getApiKey() == null
                || request.getApiSecret() == null
                || request.getApiKey().isBlank()
                || request.getApiSecret().isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "API Key ve API Secret boş olamaz."
            );
        }

        UserEntity user = CurrentUser.require(userRepository, userDetails);

        boolean marketBotRunning = !botConfigurationRepository
                .findByUserIdAndMarketAndEnabledTrue(user.getId(), "BINANCE_SPOT").isEmpty();
        boolean hasOpenPosition = positionRepository.findByUserIdAndMarket(user.getId(), "BINANCE_SPOT").stream()
                .anyMatch(position -> ("OPEN".equals(position.getStatus()) || "PARTIALLY_CLOSED".equals(position.getStatus()))
                        && (position.getRemainingQuantity() == null
                        ? position.getQuantity() != null && position.getQuantity().signum() > 0
                        : position.getRemainingQuantity().signum() > 0));
        if (hasOpenPosition || marketBotRunning) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Borsa ortamını veya API anahtarlarını değiştirmek için botu durdurup pozisyonu kapatın.");
        }

        user.setBinanceApiKey(request.getApiKey().trim());
        user.setBinanceApiSecret(request.getApiSecret().trim());
        String environment = request.getEnvironment() == null ? "TESTNET"
                : request.getEnvironment().trim().toUpperCase(java.util.Locale.ROOT);
        if (!environment.equals("TESTNET") && !environment.equals("LIVE")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ortam TESTNET veya LIVE olmalıdır.");
        }
        if (environment.equals("LIVE") && !binanceClientFactory.isLiveTradingEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Test sürecinde canlı işlem kapalı; şimdilik yalnızca Binance Testnet kullanılabilir.");
        }
        user.setBinanceEnvironment(environment);

        userRepository.save(user);

        // Eski Binance istemcisini temizle.
        // Bir sonraki istekte yeni API anahtarlarıyla oluşturulacak.
        binanceClientFactory.clearCacheForUser(user.getId());
        accountService.invalidateBalanceCacheForUser(user.getId());

        return ResponseEntity.ok(
                "Binance API anahtarları başarıyla güncellendi."
        );
    }

    @Data
    public static class ApiKeysRequest {

        @NotBlank
        @Size(max = 512)
        private String apiKey;
        @NotBlank
        @Size(max = 512)
        private String apiSecret;
        private String environment;
    }

    public record ApiKeysStatus(boolean configured, String environment) { }
}
