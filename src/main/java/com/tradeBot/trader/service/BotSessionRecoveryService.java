package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.BotSessionEntity;
import com.tradeBot.trader.entity.BotConfigurationEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.BotSessionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Marks sessions left in a running state by a previous process as interrupted.
 *
 * The service deliberately does not restart trading automatically. Binance orders,
 * balances and local positions must be reconciled before an operator starts the bot
 * again, so a process restart can never silently open new trades.
 *
 * A bot that still holds a position (or has an order in flight) is the exception: stops are watched by
 * this server only, so it stays on to manage the exit, with new entries blocked until the user resumes it.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class BotSessionRecoveryService implements ApplicationRunner {

    private static final String RUNNING = "RUNNING";
    private static final String STARTING = "STARTING";
    private static final String INTERRUPTED = "INTERRUPTED";

    private final BotSessionRepository botSessionRepository;
    private final BotConfigurationRepository botConfigurationRepository;
    private final PositionRepository positionRepository;
    private final OrderRepository orderRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        OffsetDateTime recoveryTime = OffsetDateTime.now();
        List<BotSessionEntity> staleSessions = new ArrayList<>();
        List<BotConfigurationEntity> enabledConfigurations = botConfigurationRepository.findByEnabledTrue();

        staleSessions.addAll(botSessionRepository.findByStatus(RUNNING));
        staleSessions.addAll(botSessionRepository.findByStatus(STARTING));

        if (staleSessions.isEmpty()) {
            log.info("No stale bot sessions found during startup recovery.");
        }

        Set<Long> stillManaging = new HashSet<>();
        for (BotConfigurationEntity configuration : enabledConfigurations) {
            if (hasSomethingToManage(configuration)) {
                stillManaging.add(configuration.getId());
                if (!Boolean.TRUE.equals(configuration.getEntriesBlocked())) {
                    configuration.setEntriesBlocked(true);
                    configuration.setEntriesBlockedReason("RESTART");
                }
                continue;
            }
            configuration.setEnabled(false);
            configuration.setLastError("Uygulama yeniden başlatıldı; güvenlik için bot otomatik durduruldu.");
        }

        staleSessions.removeIf(session -> session.getConfigurationId() != null
                && stillManaging.contains(session.getConfigurationId()));
        for (BotSessionEntity session : staleSessions) {
            session.setStatus(INTERRUPTED);
            session.setStoppedAt(recoveryTime);
            session.setLastHeartbeatAt(recoveryTime);
            session.setErrorMessage(
                    "Application restarted while this session was active. "
                            + "Trading was not resumed automatically; reconcile Binance "
                            + "orders and positions before starting a new session."
            );
        }

        if (!staleSessions.isEmpty()) botSessionRepository.saveAll(staleSessions);
        if (!enabledConfigurations.isEmpty()) botConfigurationRepository.saveAll(enabledConfigurations);

        log.warn(
                "Marked {} stale bot session(s) as INTERRUPTED. "
                        + "{} bot(s) keep managing an open position; none may open a new one.",
                staleSessions.size(), stillManaging.size()
        );
    }

    private boolean hasSomethingToManage(BotConfigurationEntity config) {
        return config.getActiveStopLossPrice() != null && "US_STOCKS".equals(config.getMarket())
                || positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(
                        config.getUserId(), config.getSymbol(), "OPEN").isPresent()
                || positionRepository.findFirstByUserIdAndSymbolAndStatusOrderByOpenedAtDesc(
                        config.getUserId(), config.getSymbol(), "PARTIALLY_CLOSED").isPresent()
                || orderRepository.existsByUser_IdAndSymbolAndStatusIn(
                        config.getUserId(), config.getSymbol(), List.of("PENDING", "NEW", "PARTIALLY_FILLED"))
                || orderRepository.hasUnbookedBotFill(
                        config.getUserId(), config.getSymbol(), OffsetDateTime.now().minusDays(1));
    }
}
