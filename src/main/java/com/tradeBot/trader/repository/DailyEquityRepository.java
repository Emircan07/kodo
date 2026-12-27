package com.tradeBot.trader.repository;

import com.tradeBot.trader.entity.DailyEquityEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

@Transactional(readOnly = true)
public interface DailyEquityRepository extends JpaRepository<DailyEquityEntity, DailyEquityEntity.Key> {

    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO daily_equity (user_id, market, trading_day, equity)
            VALUES (:userId, :market, :tradingDay, :equity)
            ON CONFLICT (user_id, market, trading_day) DO NOTHING
            """, nativeQuery = true)
    void recordIfMissing(@Param("userId") Long userId, @Param("market") String market,
                         @Param("tradingDay") LocalDate tradingDay, @Param("equity") BigDecimal equity);

    @Transactional
    void deleteByUserId(Long userId);
}
