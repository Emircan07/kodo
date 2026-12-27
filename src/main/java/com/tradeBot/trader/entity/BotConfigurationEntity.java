package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
        name = "bot_configurations",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_bot_config_user_market_symbol",
                        columnNames = {"user_id", "market", "symbol"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BotConfigurationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "strategy_name", nullable = false)
    @Builder.Default
    private String strategyName = "RSI";

    @Column(name = "strategy_mode", nullable = false)
    @Builder.Default
    private String strategyMode = "AUTO";

    @Column(nullable = false)
    @Builder.Default
    private String symbol = "BTCUSDT";

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String market = "BINANCE_SPOT";

    @Column(name = "candle_interval", nullable = false)
    @Builder.Default
    private String interval = "1m";

    @Column(name = "rsi_period", nullable = false)
    @Builder.Default
    private Integer rsiPeriod = 14;

    @Column(name = "rsi_oversold", nullable = false)
    @Builder.Default
    private BigDecimal rsiOversold =
            new BigDecimal("30.00");

    @Column(name = "rsi_entry", nullable = false)
    @Builder.Default
    private BigDecimal rsiEntry = new BigDecimal("35.00");

    @Column(name = "rsi_overbought", nullable = false)
    @Builder.Default
    private BigDecimal rsiOverbought =
            new BigDecimal("70.00");

    @Column(name = "ema50_enabled", nullable = false)
    @Builder.Default
    private Boolean ema50Enabled = true;

    @Column(name = "confirmation_count", nullable = false)
    @Builder.Default
    private Integer confirmationCount = 2;

    @Column(name = "risk_percent", nullable = false)
    @Builder.Default
    private BigDecimal riskPercent =
            new BigDecimal("1.00");

    @Column(name = "stop_loss_percent", nullable = false)
    @Builder.Default
    private BigDecimal stopLossPercent =
            new BigDecimal("2.00");

    @Column(name = "take_profit_percent", nullable = false)
    @Builder.Default
    private BigDecimal takeProfitPercent =
            new BigDecimal("4.00");

    @Column(nullable = false)
    @Builder.Default
    private Boolean enabled = false;

    @Column(name = "last_processed_candle_at")
    private OffsetDateTime lastProcessedCandleAt;

    @Column(name = "last_candle_fetch_at")
    private OffsetDateTime lastCandleFetchAt;

    @Column(name = "last_rsi", precision = 6, scale = 2)
    private BigDecimal lastRsi;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "last_order_submitted_at")
    private OffsetDateTime lastOrderSubmittedAt;

    @Column(name = "oversold_detected", nullable = false)
    @Builder.Default
    private Boolean oversoldDetected = false;

    @Column(name = "current_confirmation_count", nullable = false)
    @Builder.Default
    private Integer currentConfirmationCount = 0;

    @Column(name = "active_stop_loss_price", precision = 28, scale = 12)
    private BigDecimal activeStopLossPrice;

    @Column(name = "active_take_profit_price", precision = 28, scale = 12)
    private BigDecimal activeTakeProfitPrice;

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(name = "entries_blocked", nullable = false)
    @Builder.Default
    private Boolean entriesBlocked = false;

    @Column(name = "entries_blocked_reason", length = 30)
    private String entriesBlockedReason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
