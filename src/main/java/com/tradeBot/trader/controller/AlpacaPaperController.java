package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.service.AlpacaPaperService;
import com.tradeBot.trader.service.EquityOrderService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/user/alpaca-paper")
@RequiredArgsConstructor
public class AlpacaPaperController {
    private final UserRepository userRepository;
    private final BotConfigurationRepository botConfigurationRepository;
    private final AlpacaPaperService alpacaPaperService;
    private final EquityOrderService equityOrderService;

    @GetMapping
    public ConnectionResponse getConnection(@AuthenticationPrincipal UserDetails principal) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        if (!hasCredentials(user)) return new ConnectionResponse(false, null, null);
        try {
            return new ConnectionResponse(true,
                    alpacaPaperService.verifyAndGetAccount(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret()), null);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            return new ConnectionResponse(true, null, exception.getMessage());
        }
    }

    @PutMapping
    public ConnectionResponse connect(@AuthenticationPrincipal UserDetails principal,
                                      @Valid @RequestBody CredentialsRequest request) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireNoRunningBot(user);
        String apiKey = request.getApiKey().trim();
        String apiSecret = request.getApiSecret().trim();
        AlpacaPaperService.PaperAccount account;
        try {
            account = alpacaPaperService.verifyAndGetAccount(apiKey, apiSecret);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
        }
        user.setAlpacaPaperApiKey(apiKey);
        user.setAlpacaPaperApiSecret(apiSecret);
        userRepository.save(user);
        return new ConnectionResponse(true, account, null);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect(@AuthenticationPrincipal UserDetails principal) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireNoRunningBot(user);
        user.setAlpacaPaperApiKey(null);
        user.setAlpacaPaperApiSecret(null);
        userRepository.save(user);
    }

    @PostMapping("/orders")
    public AlpacaPaperService.PaperOrder submitPaperOrder(
            @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody PaperOrderRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireCredentials(user);
        try {
            return equityOrderService.submit(user, request.getSymbol(), request.getSide(), request.getQuantity(),
                    "USER", null, null, null, idempotencyKey);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        } catch (RestClientResponseException exception) {
            HttpStatus status = exception.getStatusCode().is4xxClientError()
                    ? HttpStatus.BAD_REQUEST : HttpStatus.BAD_GATEWAY;
            throw new ResponseStatusException(status,
                    "Alpaca Paper emri reddetti (HTTP " + exception.getStatusCode().value()
                            + "). Alım gücünü, hisse miktarını ve işlem durumunu kontrol et.");
        }
    }

    @GetMapping("/positions")
    public List<AlpacaPaperService.HeldPosition> getPositions(@AuthenticationPrincipal UserDetails principal) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireCredentials(user);
        try {
            return alpacaPaperService.getPositions(user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret());
        } catch (RestClientResponseException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Alpaca Paper pozisyonları alınamadı (HTTP " + exception.getStatusCode().value() + ").");
        }
    }

    @GetMapping("/positions/{symbol}")
    public PositionResponse getPosition(@AuthenticationPrincipal UserDetails principal, @PathVariable String symbol) {
        UserEntity user = CurrentUser.require(userRepository, principal);
        requireCredentials(user);
        try {
            return new PositionResponse(symbol.trim().toUpperCase(java.util.Locale.ROOT),
                    alpacaPaperService.getPositionQuantity(user.getAlpacaPaperApiKey(),
                            user.getAlpacaPaperApiSecret(), symbol));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    private boolean hasCredentials(UserEntity user) {
        return user.getAlpacaPaperApiKey() != null && !user.getAlpacaPaperApiKey().isBlank()
                && user.getAlpacaPaperApiSecret() != null && !user.getAlpacaPaperApiSecret().isBlank();
    }

    private void requireNoRunningBot(UserEntity user) {
        if (!botConfigurationRepository.findByUserIdAndMarketAndEnabledTrue(user.getId(), "US_STOCKS").isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Alpaca bağlantısını değiştirmek için önce çalışan hisse botlarını durdur.");
        }
        if (hasCredentials(user) && alpacaPaperService.hasPositionsOrOpenOrders(
                user.getAlpacaPaperApiKey(), user.getAlpacaPaperApiSecret())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Alpaca bağlantısını değiştirmeden önce açık emirleri iptal et ve pozisyonları kapat.");
        }
    }

    private void requireCredentials(UserEntity user) {
        if (!hasCredentials(user)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Önce Alpaca Paper hesabını bağla.");
        }
    }


    @Data
    public static class CredentialsRequest {
        @NotBlank @Size(max = 128)
        private String apiKey;
        @NotBlank @Size(max = 256)
        private String apiSecret;
    }

    @Data
    public static class PaperOrderRequest {
        @NotBlank @Size(max = 10)
        private String symbol;
        @NotBlank @Size(max = 4)
        private String side;
        @NotNull @DecimalMin("0.000000001")
        private BigDecimal quantity;
    }

    public record ConnectionResponse(boolean connected, AlpacaPaperService.PaperAccount account, String error) { }
    public record PositionResponse(String symbol, BigDecimal quantity) { }
}
