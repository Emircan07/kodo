package com.tradeBot.trader.repository;

import com.tradeBot.trader.entity.TradeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import java.util.List;

@Transactional(readOnly = true)
public interface TradeRepository
        extends JpaRepository<TradeEntity, Long> {

    List<TradeEntity> findByUserId(Long userId);

    List<TradeEntity> findByPositionId(Long positionId);

    java.util.Optional<TradeEntity> findFirstByUserIdAndSymbolAndBinanceOrderIdAndBinanceTradeId(
            Long userId,
            String symbol,
            String binanceOrderId,
            String binanceTradeId
    );

    List<TradeEntity> findByUserIdOrderByExecutedAtDesc(
            Long userId
    );

    boolean existsByUserIdAndSymbolAndBinanceTradeId(
            Long userId,
            String symbol,
            String binanceTradeId
    );

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
        UPDATE trades
        SET position_id = :positionId,
            session_id = COALESCE(:sessionId, session_id)
        WHERE user_id = :userId
          AND binance_order_id = :orderId
          AND (position_id IS NULL OR position_id = :positionId)
        """, nativeQuery = true)
    int linkTradesToPosition(
            @Param("userId") Long userId,
            @Param("orderId") String orderId,
            @Param("positionId") Long positionId,
            @Param("sessionId") Long sessionId
    );

    @Transactional
    @Modifying
    @Query(value = """
        INSERT INTO trades (
            user_id, position_id, session_id, symbol,
            binance_order_id, binance_trade_id, side,
            price, quantity, quote_quantity,
            commission, commission_asset, executed_at, created_at
        ) VALUES (
            :userId, :positionId, :sessionId, :symbol,
            :orderId, :tradeId, :side,
            :price, :quantity, :quoteQuantity,
            :commission, :commissionAsset, :executedAt, CURRENT_TIMESTAMP
        )
        ON CONFLICT DO NOTHING
        """, nativeQuery = true)
    int insertIfAbsent(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId,
            @Param("positionId") Long positionId,
            @Param("symbol") String symbol,
            @Param("orderId") String orderId,
            @Param("tradeId") String tradeId,
            @Param("side") String side,
            @Param("price") BigDecimal price,
            @Param("quantity") BigDecimal quantity,
            @Param("quoteQuantity") BigDecimal quoteQuantity,
            @Param("commission") BigDecimal commission,
            @Param("commissionAsset") String commissionAsset,
            @Param("executedAt") OffsetDateTime executedAt
    );
}