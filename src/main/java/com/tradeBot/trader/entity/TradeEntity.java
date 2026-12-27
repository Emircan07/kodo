package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
        name = "trades",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_trade_user_symbol_binance_id",
                        columnNames = {
                                "user_id",
                                "symbol",
                                "binance_trade_id"
                        }
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TradeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "position_id")
    private Long positionId;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(name = "binance_order_id", nullable = false)
    private String binanceOrderId;

    @Column(name = "binance_trade_id")
    private String binanceTradeId;

    @Column(nullable = false, length = 10)
    private String side;

    @Column(nullable = false,
            precision = 28, scale = 12)
    private BigDecimal price;

    @Column(nullable = false,
            precision = 28, scale = 12)
    private BigDecimal quantity;

    @Column(name = "quote_quantity",
            precision = 28, scale = 12)
    private BigDecimal quoteQuantity;

    @Column(precision = 28, scale = 12)
    private BigDecimal commission;

    @Column(name = "commission_asset", length = 20)
    private String commissionAsset;

    @Column(name = "executed_at")
    private OffsetDateTime executedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
    }
}