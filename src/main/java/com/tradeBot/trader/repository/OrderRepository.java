
package com.tradeBot.trader.repository;

import org.springframework.transaction.annotation.Transactional;

import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.UserEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
@Transactional(readOnly = true)
public interface OrderRepository extends JpaRepository<OrderEntity, Long>, JpaSpecificationExecutor<OrderEntity> {

    // General queries

    List<OrderEntity> findBySymbolAndStatus(
            String symbol,
            String status
    );

    Optional<OrderEntity> findBySymbolAndOrderId(
            String symbol,
            String orderId
    );

    List<OrderEntity> findBySymbolOrderByCreatedAtDesc(
            String symbol
    );

    List<OrderEntity> findByStatusOrderByCreatedAtDesc(
            String status
    );

    // User-based queries

    List<OrderEntity> findByUserOrderByCreatedAtDesc(
            UserEntity user
    );

    List<OrderEntity> findByUserAndSymbolOrderByCreatedAtDesc(
            UserEntity user,
            String symbol
    );

    Optional<OrderEntity> findByUserAndSymbolAndOrderId(
            UserEntity user,
            String symbol,
            String orderId
    );

    List<OrderEntity> findByUserAndStatusOrderByCreatedAtDesc(
            UserEntity user,
            String status
    );

    Optional<OrderEntity> findByUserAndOrderId(
            UserEntity user,
            String orderId
    );

    long countByUserAndStatus(
            UserEntity user,
            String status
    );

    long countByUserAndMarketAndSideAndPerformedByAndStatusNotAndCreatedAtGreaterThanEqual(
            UserEntity user,
            String market,
            String side,
            String performedBy,
            String excludedStatus,
            java.time.OffsetDateTime since
    );

    // Reconciliation queries

    Optional<OrderEntity> findByUserAndClientOrderId(
            UserEntity user,
            String clientOrderId
    );

    Optional<OrderEntity> findByUserAndSymbolAndClientOrderId(
            UserEntity user,
            String symbol,
            String clientOrderId
    );

    List<OrderEntity> findByUserAndSymbolOrderByCreatedAtAsc(
            UserEntity user,
            String symbol
    );

    List<OrderEntity> findByUserAndStatusInOrderByCreatedAtAsc(
            UserEntity user,
            Collection<String> statuses
    );

    List<OrderEntity> findByUserAndMarketAndStatusInOrderByCreatedAtAsc(
            UserEntity user,
            String market,
            Collection<String> statuses
    );

    /**
     * A fill that is not in a position yet. Exchanges often answer FILLED at once, so an order can be finished
     * while its position, and therefore its stop, does not exist yet. Ended orders count for a day only:
     * one that never fits the ledger must not keep a bot from stopping forever.
     */
    @Query("""
        SELECT COUNT(o) > 0
        FROM OrderEntity o
        WHERE o.user.id = :userId
          AND o.symbol = :symbol
          AND o.performedBy = 'BOT'
          AND COALESCE(o.quantity, 0) <> COALESCE(o.processedExecutedQuantity, 0)
          AND (o.status = 'FILLED'
               OR (o.status IN ('CANCELED', 'EXPIRED', 'EXPIRED_IN_MATCH') AND o.createdAt >= :endedSince))
        """)
    boolean hasUnbookedBotFill(
            @Param("userId") Long userId,
            @Param("symbol") String symbol,
            @Param("endedSince") java.time.OffsetDateTime endedSince
    );

    boolean existsByUser_IdAndSymbolAndStatusIn(
            Long userId,
            String symbol,
            Collection<String> statuses
    );

    @Query("""
        SELECT DISTINCT o
        FROM OrderEntity o
        WHERE o.user.id = :userId
          AND o.performedBy = 'BOT'
          AND o.status IN ('PENDING', 'NEW', 'PARTIALLY_FILLED', 'FILLED',
                           'CANCELED', 'EXPIRED', 'EXPIRED_IN_MATCH')
          AND (
            COALESCE(o.quantity, 0) <> COALESCE(o.processedExecutedQuantity, 0)
            OR COALESCE(o.cumulativeQuoteQty, 0) <> COALESCE(o.processedQuoteQuantity, 0)
            OR COALESCE(o.commissionAmount, 0) > COALESCE(o.processedCommissionAmount, 0)
            OR EXISTS (
                SELECT c.id FROM CommissionEntity c
                WHERE c.order.id = o.id AND c.accountingAppliedAt IS NULL
            )
          )
        ORDER BY o.createdAt ASC
        """)
    List<OrderEntity> findUnprocessedBotOrders(@Param("userId") Long userId);

    List<OrderEntity> findByUserAndSymbolAndStatusOrderByCreatedAtAsc(
            UserEntity user,
            String symbol,
            String status
    );

    boolean existsByUserAndClientOrderId(
            UserEntity user,
            String clientOrderId
    );

    // Orders whose executions or BTC commissions
    // have not been completely processed into positions.
    // (Handled by findByUserAndStatusInOrderByCreatedAtAsc)

    // Orders whose commissions have not been synchronized.
    // This includes completed orders.

    @Query("""
        SELECT o
        FROM OrderEntity o
        WHERE o.user.id = :userId
          AND COALESCE(o.quantity, 0) > 0
          AND o.commissionSyncStatus = 'PENDING'
        ORDER BY o.createdAt ASC
        """)
    List<OrderEntity> findOrdersPendingCommissionSync(
            @Param("userId") Long userId
    );

    // Lock an order while its execution is being applied
    // to a position.

    @Transactional
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT o
        FROM OrderEntity o
        WHERE o.id = :orderId
        """)
    Optional<OrderEntity> findByIdForUpdate(
            @Param("orderId") Long orderId
    );
}
