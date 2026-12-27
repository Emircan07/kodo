package com.tradeBot.trader.repository;

import com.tradeBot.trader.entity.UserWatchlistSymbolEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Transactional(readOnly = true)
public interface UserWatchlistSymbolRepository extends JpaRepository<UserWatchlistSymbolEntity, Long> {
    Optional<UserWatchlistSymbolEntity> findByUserIdAndMarketAndSymbol(Long userId, String market, String symbol);
    List<UserWatchlistSymbolEntity> findByUserIdAndMarketOrderByCreatedAtAsc(Long userId, String market);
    long countByUserIdAndMarket(Long userId, String market);

    @Transactional
    void deleteByUserIdAndMarketAndSymbol(Long userId, String market, String symbol);

    @Transactional
    void deleteByUserId(Long userId);
}
