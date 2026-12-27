package com.tradeBot.trader.config;

import com.tradeBot.trader.entity.UserEntity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class BinanceClientFactoryTest {

    private final BinanceClientFactory factory = new BinanceClientFactory();

    private static UserEntity user(long id, String username, String key, String secret) {
        return UserEntity.builder().id(id).username(username).binanceEnvironment("LIVE")
                .binanceApiKey(key).binanceApiSecret(secret).build();
    }

    @Test
    void liveClientsAreRefusedWhileLiveTradingIsOff() {
        BinanceClientFactory betaFactory = new BinanceClientFactory();
        betaFactory.setLiveTradingEnabled(false);
        IllegalStateException refused = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> betaFactory.getClientForUser(user(1L, "alice", "KA", "SA")));
        org.junit.jupiter.api.Assertions.assertTrue(refused.getMessage().contains("Testnet"));
        UserEntity testnetUser = user(2L, "bob", "KB", "SB");
        testnetUser.setBinanceEnvironment("TESTNET");
        org.junit.jupiter.api.Assertions.assertNotNull(betaFactory.getClientForUser(testnetUser));
    }

    @Test
    void userWhoTakesARenamedAccountsOldNameNeverGetsItsClient() {
        UserEntity alice = user(1L, "alice", "KA", "SA");
        var aliceClient = factory.getClientForUser(alice);
        alice.setUsername("alice2");

        UserEntity mallory = user(2L, "alice", "KB", "SB");

        assertNotSame(aliceClient, factory.getClientForUser(mallory));
    }

    @Test
    void renameKeepsTheSameUsersClient() {
        UserEntity alice = user(1L, "alice", "KA", "SA");
        var client = factory.getClientForUser(alice);
        alice.setUsername("alice2");

        assertSame(client, factory.getClientForUser(alice));
    }

    @Test
    void rotatedKeysNeverReuseTheOldClient() {
        UserEntity alice = user(1L, "alice", "KA", "SA");
        var oldClient = factory.getClientForUser(alice);
        alice.setBinanceApiKey("KA2");

        assertNotSame(oldClient, factory.getClientForUser(alice));
    }
}
