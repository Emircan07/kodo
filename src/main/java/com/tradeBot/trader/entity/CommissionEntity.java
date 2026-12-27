package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
        name = "commission_records",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_commission_order_trade_asset",
                        columnNames = {"order_id", "trade_id", "asset"}
                )
        },
        indexes = {
                @Index(
                        name = "idx_commission_records_order",
                        columnList = "order_id"
                ),
                @Index(
                        name = "idx_commission_records_asset",
                        columnList = "asset"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommissionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private OrderEntity order;

    @Column(name = "trade_id", nullable = false)
    private Long tradeId;

    @Column(nullable = false, length = 20)
    private String asset;

    @Column(nullable = false, precision = 24, scale = 12)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "accounting_processed", nullable = false)
    @Builder.Default
    private boolean accountingProcessed = false;

    // Valuation and accounting application are deliberately separate states.
    @Column(name = "valuation_status", nullable = false, length = 20)
    @Builder.Default
    private String valuationStatus = "PENDING";

    @Column(name = "valued_usdt_amount", precision = 28, scale = 12)
    private BigDecimal valuedUsdtAmount;

    @Column(name = "valuation_price", precision = 28, scale = 12)
    private BigDecimal valuationPrice;

    @Column(name = "valuation_symbol", length = 20)
    private String valuationSymbol;

    @Column(name = "executed_at")
    private OffsetDateTime executedAt;

    @Column(name = "valued_at")
    private OffsetDateTime valuedAt;

    @Column(name = "accounting_applied_at")
    private OffsetDateTime accountingAppliedAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
    }
}