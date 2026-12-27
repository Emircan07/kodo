package com.tradeBot.trader.database;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Migration and constraint tests on the PostgreSQL version that ships with the app. */
class PostgresMigrationAndConstraintTest {

    private static EmbeddedPostgres postgres;
    private String jdbcUrl;

    @BeforeAll
    static void startServer() throws Exception {
        postgres = EmbeddedPostgres.builder().setLocaleConfig("locale", "C").start();
    }

    @AfterAll
    static void stopServer() throws Exception {
        postgres.close();
    }

    @BeforeEach
    void migrateFreshDatabase() throws Exception {
        String name = "test_" + UUID.randomUUID().toString().replace("-", "");
        jdbcUrl = postgres.getJdbcUrl("postgres", "postgres");
        execute("CREATE DATABASE " + name);
        jdbcUrl = postgres.getJdbcUrl("postgres", name);
        Flyway.configure().dataSource(jdbcUrl, "postgres", "").locations("classpath:db/migration").load().migrate();
    }

    @Test
    @DisplayName("All Flyway migrations apply to an empty PostgreSQL schema")
    void allMigrationsApply() throws Exception {
        assertEquals(1, scalarInt("SELECT COUNT(*) FROM users WHERE username = 'local'"));
    }

    @Test
    @DisplayName("Username uniqueness and user foreign keys are enforced")
    void enforcesUserUniquenessAndForeignKeys() throws Exception {
        long userId = insertUser("db_user");

        assertThrows(SQLException.class, () -> execute(
                "INSERT INTO users(username) VALUES ('db_user')"));

        assertThrows(SQLException.class, () -> execute(
                "INSERT INTO positions(user_id,symbol,side,status,entry_price,quantity) " +
                "VALUES (999999,'BTCUSDT','BUY','OPEN',100,1)"));

        assertTrue(userId > 0);
    }

    @Test
    @DisplayName("Only one active position per user and symbol is allowed")
    void preventsDuplicateActivePositions() throws Exception {
        long userId = insertUser("position_user");
        insertPosition(userId, "BTCUSDT", "OPEN");

        assertThrows(SQLException.class,
                () -> insertPosition(userId, "BTCUSDT", "PARTIALLY_CLOSED"));

        // A closed historical position must not block a new active position.
        execute("UPDATE positions SET status='CLOSED', remaining_quantity=0 WHERE user_id=" + userId);
        assertDoesNotThrow(() -> insertPosition(userId, "BTCUSDT", "OPEN"));
    }

    @Test
    @DisplayName("Only one unresolved order per user and symbol is allowed")
    void preventsDuplicateUnresolvedOrders() throws Exception {
        long userId = insertUser("order_user");
        insertOrder(userId, "BTCUSDT", "NEW");

        assertThrows(SQLException.class,
                () -> insertOrder(userId, "BTCUSDT", "PARTIALLY_FILLED"));

        execute("UPDATE orders SET status='FILLED' WHERE user_id=" + userId);
        assertDoesNotThrow(() -> insertOrder(userId, "BTCUSDT", "NEW"));
    }

    @Test
    @DisplayName("People may queue several stock orders for one symbol, bots may not")
    void onlyBotStockOrdersMayNotOverlap() throws Exception {
        long userId = insertUser("stock_user");
        insertStockOrder(userId, "USER");
        assertDoesNotThrow(() -> insertStockOrder(userId, "USER"));

        insertStockOrder(userId, "BOT");
        assertThrows(SQLException.class, () -> insertStockOrder(userId, "BOT"));
    }

    @Test
    @DisplayName("Trade identity is unique per user, symbol and Binance trade ID")
    void preventsDuplicateBinanceTrades() throws Exception {
        long userId = insertUser("trade_user");
        insertTrade(userId, "BTCUSDT", "trade-1");

        assertThrows(SQLException.class,
                () -> insertTrade(userId, "BTCUSDT", "trade-1"));

        // Same Binance trade ID for another symbol/user is allowed by current index scope.
        long otherUser = insertUser("trade_user_2");
        assertDoesNotThrow(() -> insertTrade(otherUser, "ETHUSDT", "trade-1"));
    }

    @Test
    @DisplayName("Commission rows reject duplicate order/trade/asset and non-positive amounts")
    void commissionConstraintsAreEnforced() throws Exception {
        long userId = insertUser("commission_user");
        long orderId = insertOrder(userId, "BTCUSDT", "FILLED");
        insertCommission(orderId, 1001L, "BNB", "0.001");

        assertThrows(SQLException.class,
                () -> insertCommission(orderId, 1001L, "BNB", "0.002"));
        assertThrows(SQLException.class,
                () -> insertCommission(orderId, 1002L, "BNB", "0"));
    }

    @Test
    @DisplayName("Limits are bounded")
    void limitsAreBounded() throws Exception {
        long alice = insertUser("limits_alice");
        execute("INSERT INTO automation_limits(user_id, daily_loss_percent) VALUES (" + alice + ", 2)");
        assertThrows(SQLException.class, () -> execute("UPDATE automation_limits SET daily_loss_percent = 5.01"));
        assertThrows(SQLException.class, () -> execute("UPDATE automation_limits SET daily_max_entries = 21"));
        assertThrows(SQLException.class, () -> execute("UPDATE automation_limits SET max_position_percent = 0"));
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl);
    }

    private void execute(String sql) throws SQLException {
        try (Connection c = connection(); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private int scalarInt(String sql) throws SQLException {
        try (Connection c = connection(); Statement s = c.createStatement();
             var rs = s.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private long insertUser(String name) throws SQLException {
        try (Connection c = connection(); Statement s = c.createStatement();
             var rs = s.executeQuery("INSERT INTO users(username) VALUES ('" + name + "') RETURNING id")) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private void insertPosition(long userId, String symbol, String status) throws SQLException {
        execute("INSERT INTO positions(user_id,symbol,side,status,entry_price,quantity,remaining_quantity) " +
                "VALUES (" + userId + ", '" + symbol + "','BUY','" + status + "',100,1,1)");
    }

    private long insertOrder(long userId, String symbol, String status) throws SQLException {
        try (Connection c = connection(); Statement s = c.createStatement();
             var rs = s.executeQuery("INSERT INTO orders(user_id,symbol,side,type,quantity,status) " +
                     "VALUES (" + userId + ", '" + symbol + "','BUY','MARKET',1,'" + status + "') RETURNING id")) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private void insertStockOrder(long userId, String performedBy) throws SQLException {
        execute("INSERT INTO orders(user_id,market,symbol,side,type,quantity,status,performed_by) " +
                "VALUES (" + userId + ",'US_STOCKS','AAPL','BUY','MARKET',0,'NEW','" + performedBy + "')");
    }

    private void insertTrade(long userId, String symbol, String tradeId) throws SQLException {
        execute("INSERT INTO trades(user_id,symbol,binance_order_id,binance_trade_id,side,price,quantity) " +
                "VALUES (" + userId + ", '" + symbol + "','order-1','" + tradeId + "','BUY',100,1)");
    }

    private void insertCommission(long orderId, long tradeId, String asset, String amount) throws SQLException {
        execute("INSERT INTO commission_records(order_id,trade_id,asset,amount) VALUES (" +
                orderId + ", '" + tradeId + "','" + asset + "'," + amount + ")");
    }
}
