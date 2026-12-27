package com.tradeBot.trader.repository;

import org.springframework.transaction.annotation.Transactional;

import com.tradeBot.trader.entity.BotSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

@Transactional(readOnly = true)
public interface BotSessionRepository
        extends JpaRepository<BotSessionEntity, Long> {

    List<BotSessionEntity> findByUserId(Long userId);

    Optional<BotSessionEntity>
    findTopByUserIdOrderByCreatedAtDesc(Long userId);

    List<BotSessionEntity> findByStatus(String status);

    Optional<BotSessionEntity> findTopByUserIdAndStatusOrderByCreatedAtDesc(
            Long userId, String status);

    Optional<BotSessionEntity> findTopByConfigurationIdAndStatusOrderByCreatedAtDesc(Long configurationId, String status);
}
