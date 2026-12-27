
package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "positions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PositionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", insertable = false, updatable = false)
    private UserEntity userEntity;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String market = "BINANCE_SPOT";

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(nullable = false, length = 10)
    private String side;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "OPEN";

    @Column(
            name = "entry_price",
            nullable = false,
            precision = 28,
            scale = 12
    )
    private BigDecimal entryPrice;

    @Column(
            nullable = false,
            precision = 28,
            scale = 12
    )
    private BigDecimal quantity;

    @Column(name = "source_order_db_id", unique = true)
    private Long sourceOrderDbId;

    @Column(
            name = "remaining_quantity",
            precision = 28,
            scale = 12
    )
    private BigDecimal remainingQuantity;

    // Realized accounting in the quote asset (USDT for BTCUSDT).
    // Gross proceeds and cost basis are stored separately; quote-asset
    // commissions are deducted when calculating realizedNetPnl.
    @Column(name = "realized_quote_proceeds", precision = 28, scale = 12)
    @Builder.Default
    private BigDecimal realizedQuoteProceeds = BigDecimal.ZERO;

    @Column(name = "realized_cost_basis", precision = 28, scale = 12)
    @Builder.Default
    private BigDecimal realizedCostBasis = BigDecimal.ZERO;

    @Column(name = "realized_gross_pnl", precision = 28, scale = 12)
    @Builder.Default
    private BigDecimal realizedGrossPnl = BigDecimal.ZERO;

    @Column(name = "realized_quote_commission", precision = 28, scale = 12)
    @Builder.Default
    private BigDecimal realizedQuoteCommission = BigDecimal.ZERO;

    @Column(name = "realized_net_pnl", precision = 28, scale = 12)
    @Builder.Default
    private BigDecimal realizedNetPnl = BigDecimal.ZERO;

    // False when a commission was charged in an asset whose quote-currency
    // value has not been resolved. realizedNetPnl is then provisional.
    @Column(name = "commission_accounting_complete", nullable = false)
    @Builder.Default
    private boolean commissionAccountingComplete = true;

    @Column(
            name = "stop_loss_price",
            precision = 28,
            scale = 12
    )
    private BigDecimal stopLossPrice;

    @Column(
            name = "take_profit_price",
            precision = 28,
            scale = 12
    )
    private BigDecimal takeProfitPrice;

    @Column(name = "opened_at", nullable = false)
    private OffsetDateTime openedAt;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    @OneToMany(
            mappedBy = "position",
            fetch = FetchType.LAZY
    )
    @Builder.Default
    private List<OrderEntity> orders = new ArrayList<>();

    @PrePersist
    protected void onCreate() {
        if (openedAt == null) {
            openedAt = OffsetDateTime.now();
        }
    }
}
