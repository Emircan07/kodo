package com.tradeBot.trader.repository;

import com.tradeBot.trader.entity.CommissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

@Transactional(readOnly = true)
public interface CommissionRepository
        extends JpaRepository<CommissionEntity, Long> {

    List<CommissionEntity> findByOrder_Id(Long orderId);

    List<CommissionEntity> findByOrder_IdOrderByTradeIdAsc(Long orderId);

    List<CommissionEntity> findByOrder_User_Id(Long userId);

    List<CommissionEntity> findByOrder_User_IdAndValuationStatusAndAccountingProcessedFalse(
            Long userId,
            String valuationStatus
    );

    @Query("""
        SELECT CASE WHEN COUNT(c) > 0 THEN true ELSE false END
        FROM CommissionEntity c
        WHERE c.order.position.id = :positionId
          AND UPPER(c.asset) NOT IN ('BTC', 'USDT')
          AND (c.valuationStatus <> 'VALUED' OR c.accountingAppliedAt IS NULL)
        """)
    boolean existsUnresolvedThirdAssetCommissionForPosition(
            @Param("positionId") Long positionId
    );

    @Transactional
    @Modifying
    @Query(value = """
        INSERT INTO commission_records
            (order_id, trade_id, asset, amount, created_at)
        VALUES
            (:orderId, :tradeId, :asset, :amount, CURRENT_TIMESTAMP)
        ON CONFLICT (order_id, trade_id, asset)
        DO NOTHING
        """, nativeQuery = true)
    int insertIfAbsent(
            @Param("orderId") Long orderId,
            @Param("tradeId") Long tradeId,
            @Param("asset") String asset,
            @Param("amount") BigDecimal amount
    );
}