    package com.tradeBot.trader.config;

    import com.binance.connector.client.SpotClient;
    import com.binance.connector.client.impl.SpotClientImpl;
    import com.binance.connector.client.utils.ProxyAuth;
    import com.tradeBot.trader.entity.UserEntity;
    import org.springframework.stereotype.Component;

    import java.nio.charset.StandardCharsets;
    import java.security.MessageDigest;
    import java.security.NoSuchAlgorithmException;
    import java.util.HexFormat;
    import java.util.Map;
    import java.util.concurrent.ConcurrentHashMap;

    @Component
    public class BinanceClientFactory {

        private static final String TESTNET_URL = "https://testnet.binance.vision";
        private static final String LIVE_URL = "https://api.binance.com";

        /**
         * Keyed by the immutable user id, the environment and a fingerprint of the credentials, never by the
         * mutable username: a renamed account's client must not be handed to whoever takes the old name, and a
         * key rotation must never be answered with a client signed by the previous keys.
         */
        private final Map<String, SpotClient> clientCache =
                new ConcurrentHashMap<>();

        /** Off during the closed beta: no request of any kind reaches Binance's live (real money) API. */
        private boolean liveTradingEnabled = true;

        @org.springframework.beans.factory.annotation.Value("${app.live-trading-enabled:false}")
        public void setLiveTradingEnabled(boolean liveTradingEnabled) {
            this.liveTradingEnabled = liveTradingEnabled;
        }

        public boolean isLiveTradingEnabled() {
            return liveTradingEnabled;
        }

        public SpotClient getClientForUser(UserEntity user) {

            if (user == null) {
                throw new IllegalArgumentException(
                        "User cannot be null."
                );
            }
            if (user.getId() == null) {
                throw new IllegalStateException("User must be persisted before using Binance.");
            }

            String apiKey = user.getBinanceApiKey();
            String apiSecret = user.getBinanceApiSecret();

            if (apiKey == null || apiKey.isBlank()
                    || apiSecret == null || apiSecret.isBlank()) {

                throw new IllegalStateException(
                        "User Binance API credentials are not configured."
                );
            }

            String environment = user.getBinanceEnvironment() == null
                    ? "TESTNET" : user.getBinanceEnvironment().toUpperCase(java.util.Locale.ROOT);
            if (!environment.equals("TESTNET") && !environment.equals("LIVE")) {
                throw new IllegalStateException("Unsupported Binance environment.");
            }
            if ("LIVE".equals(environment) && !liveTradingEnabled) {
                throw new IllegalStateException("Test sürecinde canlı Binance işlemleri kapalı. Profilinden ortamı Testnet'e çevir.");
            }
            String cacheKey = user.getId() + ":" + environment + ":" + credentialFingerprint(apiKey, apiSecret);

            return clientCache.computeIfAbsent(cacheKey, key -> {
                SpotClientImpl client = new SpotClientImpl(
                        apiKey,
                        apiSecret,
                        "LIVE".equals(environment) ? LIVE_URL : TESTNET_URL
                );
                // Routing already goes through the default proxy selector; OkHttp also needs the credentials.
                BinanceProxy.active().filter(BinanceProxy.Settings::hasCredentials).ifPresent(settings ->
                        client.setProxy(new ProxyAuth(settings.proxy(), BinanceProxy.okHttpAuthenticator(settings))));
                return client;
            });
        }

        /** Drops every cached client of this user (all environments and key generations). */
        public void clearCacheForUser(Long userId) {

            if (userId == null) {
                return;
            }

            clientCache.keySet().removeIf(key -> key.startsWith(userId + ":"));
        }

        private static String credentialFingerprint(String apiKey, String apiSecret) {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                digest.update(apiKey.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(apiSecret.getBytes(StandardCharsets.UTF_8));
                return HexFormat.of().formatHex(digest.digest());
            } catch (NoSuchAlgorithmException exception) {
                throw new IllegalStateException("SHA-256 unavailable", exception);
            }
        }
    }
