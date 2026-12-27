
package com.tradeBot.trader.repository;

import org.springframework.transaction.annotation.Transactional;

import com.tradeBot.trader.entity.PositionEntity;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

@Transactional(readOnly = true)
public interface PositionRepository
        extends JpaRepository<PositionEntity, Long> {

    // All positions belonging to a user.
    List<PositionEntity> findByUserId(Long userId);

    List<PositionEntity> findByUserIdAndMarket(Long userId, String market);

    @Query("""
            SELECT p FROM PositionEntity p
            WHERE p.userId = :userId
              AND p.market = :market
              AND (p.status <> 'CLOSED' OR p.closedAt >= :since)
            """)
    List<PositionEntity> findOpenOrClosedSince(
            @Param("userId") Long userId,
            @Param("market") String market,
            @Param("since") java.time.OffsetDateTime since
    );

    @Query("""
            SELECT SUM(p.realizedNetPnl) AS netPnl, SUM(p.realizedCostBasis) AS costBasis
            FROM PositionEntity p
            WHERE p.userId = :userId
              AND p.market = :market
            """)
    RealizedTotals sumRealized(
            @Param("userId") Long userId,
            @Param("market") String market
    );

    /** Both sums are null when nothing was ever recorded. */
    interface RealizedTotals {
        java.math.BigDecimal getNetPnl();
        java.math.BigDecimal getCostBasis();
    }

    // Positions belonging to a user with a specific status.
    List<PositionEntity> findByUserIdAndStatus(
            Long userId,
            String status
    );

    // Positions belonging to a user and symbol.
    List<PositionEntity> findByUserIdAndSymbol(
            Long userId,
            String symbol
    );

    // User positions ordered by opening date.
    List<PositionEntity> findByUserIdAndStatusOrderByOpenedAtDesc(
            Long userId,
            String status
    );

    // Latest open position for a user and symbol.
    Optional<PositionEntity>
    findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(
            Long userId,
            String symbol,
            String status
    );

    // Latest position belonging to a user.
    Optional<PositionEntity> findFirstByUserIdOrderByOpenedAtDesc(
            Long userId
    );

    // Count positions by user and status.
    long countByUserIdAndStatus(
            Long userId,
            String status
    );

    // Lock a position by its ID before updating it.
    @Transactional
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p
            FROM PositionEntity p
            WHERE p.id = :positionId
            """)
    Optional<PositionEntity> findByIdForUpdate(
            @Param("positionId") Long positionId
    );

    // Lock active positions before updating them.
    @Transactional
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p
            FROM PositionEntity p
            WHERE p.userId = :userId
              AND p.symbol = :symbol
              AND p.status IN ('OPEN', 'PARTIALLY_CLOSED')
            ORDER BY p.openedAt DESC
            """)
    List<PositionEntity> findOpenPositionsForUpdate(
            @Param("userId") Long userId,
            @Param("symbol") String symbol
    );
}
