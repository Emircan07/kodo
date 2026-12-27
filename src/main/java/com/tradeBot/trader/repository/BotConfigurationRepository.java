package com.tradeBot.trader.repository;

import org.springframework.transaction.annotation.Transactional;

import com.tradeBot.trader.entity.BotConfigurationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

@Transactional(readOnly = true)
public interface BotConfigurationRepository
        extends JpaRepository<BotConfigurationEntity, Long> {

    Optional<BotConfigurationEntity> findByUserIdAndMarketAndSymbol(Long userId, String market, String symbol);

    java.util.List<BotConfigurationEntity> findByEnabledTrue();

    java.util.List<BotConfigurationEntity> findByUserIdAndMarketAndEnabledTrue(Long userId, String market);

    boolean existsByUserIdAndMarketAndSymbolAndEnabledTrue(Long userId, String market, String symbol);

}
