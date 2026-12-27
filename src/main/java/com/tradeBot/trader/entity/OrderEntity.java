
package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
        name = "orders",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_orders_user_order",
                        columnNames = {"user_id", "order_id"}
                ),
                @UniqueConstraint(
                        name = "uk_orders_user_client_order",
                        columnNames = {"user_id", "client_order_id"}
                )
        },
        indexes = {
                @Index(
                        name = "idx_orders_user_created",
                        columnList = "user_id, created_at"
                ),
                @Index(
                        name = "idx_orders_user_status_created",
                        columnList = "user_id, status, created_at"
                ),
                @Index(
                        name = "idx_orders_commission_sync",
                        columnList = "user_id, commission_sync_status, created_at"
                ),
                @Index(
                        name = "idx_orders_position_id",
                        columnList = "position_id"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "position_id")
    private PositionEntity position;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String market = "BINANCE_SPOT";

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(name = "order_id", length = 50)
    private String orderId;

    @Column(name = "client_order_id", length = 36)
    private String clientOrderId;

    @Column(nullable = false, length = 10)
    private String side;

    @Column(name = "performed_by", nullable = false, length = 10)
    @Builder.Default
    private String performedBy = "BOT";

    @Column(nullable = false, length = 20)
    private String type;

    @Column(precision = 24, scale = 12)
    private BigDecimal price;

    // Binance tarafından gerçekleşen toplam base asset miktarı.
    @Column(precision = 24, scale = 12)
    private BigDecimal quantity;

    // Emir gönderilirken talep edilen miktar.
    @Column(name = "requested_quantity", precision = 24, scale = 12)
    private BigDecimal requestedQuantity;

    // Gerçekleşen işlemlerin toplam quote asset karşılığı.
    @Column(name = "cumulative_quote_qty", precision = 24, scale = 12)
    private BigDecimal cumulativeQuoteQty;

    // Binance tarafından bildirilen toplam komisyon.
    @Column(name = "commission_amount", precision = 24, scale = 12)
    private BigDecimal commissionAmount;

    @Column(name = "commission_asset", length = 20)
    private String commissionAsset;

    // Komisyon senkronizasyon durumu: PENDING / SYNCED.
    @Column(
            name = "commission_sync_status",
            nullable = false,
            length = 20
    )
    @Builder.Default
    private String commissionSyncStatus = "PENDING";

    // Pozisyona daha önce yansıtılmış gerçekleşen miktar.
    @Column(
            name = "processed_executed_quantity",
            nullable = false,
            precision = 24,
            scale = 12
    )
    @Builder.Default
    private BigDecimal processedExecutedQuantity = BigDecimal.ZERO;

    // Pozisyona daha önce yansıtılmış quote miktarı.
    @Column(
            name = "processed_quote_quantity",
            nullable = false,
            precision = 24,
            scale = 12
    )
    @Builder.Default
    private BigDecimal processedQuoteQuantity = BigDecimal.ZERO;

    // Eski/genel komisyon takip alanı.
    @Column(
            name = "processed_commission_amount",
            nullable = false,
            precision = 24,
            scale = 12
    )
    @Builder.Default
    private BigDecimal processedCommissionAmount = BigDecimal.ZERO;

    // Daha önce işlenen genel komisyonun asset cinsi.
    @Column(name = "processed_commission_asset", length = 20)
    private String processedCommissionAsset;

    // Pozisyona daha önce yansıtılmış USDT komisyonu.
    @Column(
            name = "processed_usdt_commission_amount",
            nullable = false,
            precision = 24,
            scale = 12
    )
    @Builder.Default
    private BigDecimal processedUsdtCommissionAmount = BigDecimal.ZERO;

    // Pozisyona daha önce yansıtılmış BTC komisyonu.
    @Column(
            name = "processed_btc_commission_amount",
            nullable = false,
            precision = 24,
            scale = 12
    )
    @Builder.Default
    private BigDecimal processedBtcCommissionAmount = BigDecimal.ZERO;

    // Unknown-asset fees are not converted to quote currency yet. This flag
    // prevents reconciliation from repeatedly processing the same warning.
    @Column(name = "processed_unsupported_commission", nullable = false)
    @Builder.Default
    private boolean processedUnsupportedCommission = false;

    // Emir gerçekleştiğinde pozisyona uygulanacak stop-loss.
    @Column(
            name = "planned_stop_loss_price",
            precision = 28,
            scale = 12
    )
    private BigDecimal plannedStopLossPrice;

    // Emir gerçekleştiğinde pozisyona uygulanacak take-profit.
    @Column(
            name = "planned_take_profit_price",
            precision = 28,
            scale = 12
    )
    private BigDecimal plannedTakeProfitPrice;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {

        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }

        if (updatedAt == null) {
            updatedAt = OffsetDateTime.now();
        }

        if (processedExecutedQuantity == null) {
            processedExecutedQuantity = BigDecimal.ZERO;
        }

        if (processedQuoteQuantity == null) {
            processedQuoteQuantity = BigDecimal.ZERO;
        }

        if (processedCommissionAmount == null) {
            processedCommissionAmount = BigDecimal.ZERO;
        }

        if (processedBtcCommissionAmount == null) {
            processedBtcCommissionAmount = BigDecimal.ZERO;
        }

        if (processedUsdtCommissionAmount == null) {
            processedUsdtCommissionAmount = BigDecimal.ZERO;
        }

        if (commissionSyncStatus == null) {
            commissionSyncStatus = "PENDING";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
