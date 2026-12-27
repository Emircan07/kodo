
package com.tradeBot.trader.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class DistributedStrategyLockService {

    private final DataSource dataSource;

    public <T> T executeWithLock(
            Long userId,
            Supplier<T> action
    ) {

        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException(
                    "Invalid user ID."
            );
        }

        try (Connection connection = dataSource.getConnection()) {

            boolean acquired = false;

            try {

                // Attempt to acquire PostgreSQL session-level lock.
                try (PreparedStatement statement =
                             connection.prepareStatement(
                                     "SELECT pg_try_advisory_lock(?)"
                             )) {

                    statement.setLong(1, userId.longValue());

                    try (ResultSet result = statement.executeQuery()) {

                        if (result.next()) {
                            acquired = result.getBoolean(1);
                        }
                    }
                }

                // Another application instance owns this user's lock.
                if (!acquired) {

                    log.debug(
                            "Strategy lock unavailable for user {}. Evaluation skipped.",
                            userId
                    );

                    return null;
                }

                log.debug(
                        "Strategy lock acquired for user {}.",
                        userId
                );

                return action.get();

            } finally {

                // Release the lock using the same database connection.
                if (acquired) {

                    try (PreparedStatement statement =
                                 connection.prepareStatement(
                                         "SELECT pg_advisory_unlock(?)"
                                 )) {

                        statement.setLong(1, userId.longValue());

                        try (ResultSet result = statement.executeQuery()) {

                            if (result.next()) {

                                boolean unlocked = result.getBoolean(1);

                                if (!unlocked) {
                                    log.error(
                                            "PostgreSQL advisory lock was not released for user {}.",
                                            userId
                                    );

                                    // Do not return a possibly locked session
                                    // to the connection pool.
                                    connection.abort(Runnable::run);

                                } else {

                                    log.debug(
                                            "Strategy lock released for user {}.",
                                            userId
                                    );
                                }
                            }
                        }

                    } catch (SQLException e) {

                        log.error(
                                "Failed to release strategy lock for user {}.",
                                userId,
                                e
                        );

                        // Prevent a session holding the lock from being
                        // reused by the connection pool.
                        try {
                            connection.abort(Runnable::run);
                        } catch (SQLException abortException) {
                            log.error(
                                    "Failed to abort database connection.",
                                    abortException
                            );
                        }
                    }
                }
            }

        } catch (SQLException e) {

            log.error(
                    "Database error while acquiring strategy lock for user {}.",
                    userId,
                    e
            );

            throw new IllegalStateException(
                    "Could not execute distributed strategy lock.",
                    e
            );
        }
    }
}
