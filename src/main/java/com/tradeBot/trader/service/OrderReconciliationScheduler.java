package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderReconciliationScheduler {

    private final UserRepository userRepository;
    private final OrderExecutionService orderExecutionService;
    private final EquityOrderService equityOrderService;
    private final PositionReconciliationService positionReconciliationService;
    private final DistributedStrategyLockService distributedStrategyLockService;

    /**
     * Reconciles remote Binance and Alpaca order state and local position accounting.
     *
     * These are deliberately isolated operations: a Binance outage or invalid
     * credential must not prevent already-persisted fills and commissions from
     * being applied to the local position ledger.
     */
    @Scheduled(fixedDelay = 30_000)
    public void reconcileAllUsers() {
        List<UserEntity> users = userRepository.findAll();

        if (users.isEmpty()) {
            return;
        }

        int totalSynchronizedOrders = 0;
        int totalSynchronizedPositions = 0;
        int remoteFailures = 0;
        int localFailures = 0;

        for (UserEntity user : users) {
            if (user == null || user.getId() == null) {
                continue;
            }

            /*
             * Use the same per-user PostgreSQL advisory lock as strategy
             * evaluation and bot lifecycle operations. This prevents the
             * scheduled worker from racing a strategy tick that is submitting
             * an order or reconciling the same position. The lock is shared
             * across application instances.
             */
            try {
                ReconciliationCounts counts = distributedStrategyLockService
                        .executeWithLock(user.getId(), () -> reconcileUser(user));

                if (counts == null) {
                    log.debug(
                            "Skipping scheduled reconciliation for user {} because "
                                    + "another operation owns the user lock.",
                            user.getUsername()
                    );
                    continue;
                }

                totalSynchronizedOrders += counts.orders();
                totalSynchronizedPositions += counts.positions();
                remoteFailures += counts.remoteFailures();
                localFailures += counts.localFailures();
            } catch (Exception e) {
                localFailures++;
                log.error(
                        "Could not run reconciliation cycle for user {}.",
                        user.getUsername(),
                        e
                );
            }
        }

        if (totalSynchronizedOrders > 0
                || totalSynchronizedPositions > 0
                || remoteFailures > 0
                || localFailures > 0) {
            log.info(
                    "Reconciliation cycle finished. Orders synchronized: {}, "
                            + "positions synchronized: {}, remote failures: {}, "
                            + "local failures: {}",
                    totalSynchronizedOrders,
                    totalSynchronizedPositions,
                    remoteFailures,
                    localFailures
            );
        }
    }

    private ReconciliationCounts reconcileUser(UserEntity user) {
        int synchronizedOrders = 0;
        int synchronizedPositions = 0;
        int remoteFailures = 0;
        int localFailures = 0;

        if (hasBinanceCredentials(user)) {
            try {
                synchronizedOrders =
                        orderExecutionService.reconcilePendingOrders(user);
            } catch (Exception e) {
                remoteFailures++;
                log.error(
                        "Binance order reconciliation failed for user {}. "
                                + "Local position reconciliation will still run.",
                        user.getUsername(),
                        e
                );
            }
        }

        if (user.getAlpacaPaperApiKey() != null && !user.getAlpacaPaperApiKey().isBlank()
                && user.getAlpacaPaperApiSecret() != null && !user.getAlpacaPaperApiSecret().isBlank()) {
            try {
                synchronizedOrders += equityOrderService.reconcilePending(user);
            } catch (Exception e) {
                remoteFailures++;
                log.error("Alpaca order reconciliation failed for user {}.", user.getUsername(), e);
            }
        }

        try {
            synchronizedPositions =
                    positionReconciliationService.reconcileUserPositions(user);
        } catch (Exception e) {
            localFailures++;
            log.error(
                    "Local position reconciliation failed for user {}. "
                            + "Other users will continue to be processed.",
                    user.getUsername(),
                    e
            );
        }

        return new ReconciliationCounts(
                synchronizedOrders,
                synchronizedPositions,
                remoteFailures,
                localFailures
        );
    }

    private record ReconciliationCounts(
            int orders,
            int positions,
            int remoteFailures,
            int localFailures
    ) { }

    private boolean hasBinanceCredentials(UserEntity user) {
        return user.getBinanceApiKey() != null
                && !user.getBinanceApiKey().isBlank()
                && user.getBinanceApiSecret() != null
                && !user.getBinanceApiSecret().isBlank();
    }
}
