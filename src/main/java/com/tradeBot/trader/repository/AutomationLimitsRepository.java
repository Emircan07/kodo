package com.tradeBot.trader.repository;

import com.tradeBot.trader.entity.AutomationLimitsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Limits and the pause are written by separate statements, so saving limits can never undo an emergency stop. */
@Transactional(readOnly = true)
public interface AutomationLimitsRepository extends JpaRepository<AutomationLimitsEntity, Long> {

    @Transactional
    @Modifying
    @Query(value = "INSERT INTO automation_limits (user_id) VALUES (:userId) ON CONFLICT (user_id) DO NOTHING",
            nativeQuery = true)
    void createIfMissing(@Param("userId") Long userId);

    @Transactional
    @Modifying
    @Query("""
            UPDATE AutomationLimitsEntity l
            SET l.dailyLossPercent = :dailyLossPercent, l.dailyMaxEntries = :dailyMaxEntries,
                l.maxPositionPercent = :maxPositionPercent
            WHERE l.userId = :userId
            """)
    void setLimits(@Param("userId") Long userId, @Param("dailyLossPercent") BigDecimal dailyLossPercent,
                   @Param("dailyMaxEntries") Integer dailyMaxEntries,
                   @Param("maxPositionPercent") BigDecimal maxPositionPercent);

    @Transactional
    @Modifying
    @Query("""
            UPDATE AutomationLimitsEntity l
            SET l.entriesPaused = :paused, l.pausedAt = :at, l.pausedBy = :actor
            WHERE l.userId = :userId
            """)
    void setPaused(@Param("userId") Long userId, @Param("paused") boolean paused,
                   @Param("at") OffsetDateTime at, @Param("actor") String actor);

    @Transactional
    void deleteByUserId(Long userId);
}
