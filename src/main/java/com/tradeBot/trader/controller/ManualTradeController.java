package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.ManualTradeService;
import com.tradeBot.trader.service.OrderExecutionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/bot")
@RequiredArgsConstructor
public class ManualTradeController {

    private final UserRepository userRepository;
    private final ManualTradeService manualTradeService;

    @PostMapping("/manual-trade")
    public ResponseEntity<?> executeManualTrade(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody ManualTradeRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        if (userDetails == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new TradeError("Oturum açmanız gerekiyor."));
        }

        UserEntity user = userRepository.findByUsername(userDetails.getUsername())
                .orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new TradeError("Kullanıcı oturumu geçersiz."));
        }

        try {
            if ("LIVE".equalsIgnoreCase(user.getBinanceEnvironment()) && !request.isConfirmLiveTrading()) {
                return ResponseEntity.badRequest().body(new TradeError("Canlı emir için açık onay gerekli."));
            }
            OrderExecutionService.OrderResult result = manualTradeService.execute(
                    user,
                    request.getSymbol(),
                    request.getSide(),
                    request.getAmount(),
                    idempotencyKey
            );
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new TradeError(e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new TradeError(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError()
                    .body(new TradeError("Emir gönderilemedi. İşlem geçmişini kontrol edin."));
        }
    }

    @Data
    public static class ManualTradeRequest {
        @NotBlank
        @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9]{4,20}")
        private String symbol;

        @NotBlank
        private String side;

        @NotNull
        @DecimalMin(value = "0.00000001")
        private BigDecimal amount;
        private boolean confirmLiveTrading;
    }

    public record TradeError(String message) { }
}
