package com.tradeBot.trader.config;

import java.io.IOException;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Optional egress proxy for Binance traffic only (Binance is not reachable from some networks).
 * Configured with {@code BINANCE_PROXY_URL=http://[user:password@]host:port}; when empty every
 * connection stays direct. Alpaca and other hosts never use this proxy.
 */
public final class BinanceProxy {

    /** Immutable proxy settings; the password never appears in {@link #toString()}. */
    public record Settings(String host, int port, String username, String password) {
        public boolean hasCredentials() {
            return username != null && !username.isEmpty();
        }

        public Proxy proxy() {
            return new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, port));
        }

        @Override
        public String toString() {
            return "http://" + (hasCredentials() ? username + ":***@" : "") + host + ":" + port;
        }
    }

    private static volatile Settings active;

    private BinanceProxy() {
    }

    /** Parses {@code http://[user:password@]host:port}; blank means no proxy. */
    public static Optional<Settings> parse(String url) {
        if (url == null || url.isBlank()) return Optional.empty();
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("BINANCE_PROXY_URL is not a valid URL.");
        }
        if (!"http".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalStateException("BINANCE_PROXY_URL must use http:// (an HTTP CONNECT proxy).");
        }
        if (uri.getHost() == null || uri.getPort() <= 0) {
            throw new IllegalStateException("BINANCE_PROXY_URL needs a host and an explicit port.");
        }
        String username = null;
        String password = null;
        if (uri.getRawUserInfo() != null) {
            String[] parts = uri.getRawUserInfo().split(":", 2);
            username = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            password = parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
        }
        return Optional.of(new Settings(uri.getHost(), uri.getPort(), username, password));
    }

    public static Optional<Settings> active() {
        return Optional.ofNullable(active);
    }

    /**
     * Installs the proxy process-wide, before any client is built: a routing {@link ProxySelector}
     * that sends only Binance hosts through the proxy, and proxy credentials for Java's HTTP stack.
     */
    static void install(Settings settings) {
        active = settings;
        ProxySelector.setDefault(new RoutingProxySelector(settings.proxy(), ProxySelector.getDefault()));
        if (settings.hasCredentials()) {
            // The JDK refuses Basic proxy auth for HTTPS tunnels unless this is cleared.
            System.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
        }
    }

    /**
     * True when a failure looks like the network refusing Binance (TLS cut, connect timeout, unreachable
     * host) rather than an API error; such failures are logged as one readable line with {@link #networkHint()}.
     */
    public static boolean isNetworkFailure(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof javax.net.ssl.SSLException || t instanceof java.net.SocketException
                    || t instanceof java.net.SocketTimeoutException || t instanceof java.net.UnknownHostException
                    || t instanceof java.net.http.HttpTimeoutException) {
                return true;
            }
            String message = t.getMessage();
            if (message != null && t.getClass().getName().startsWith("com.binance.connector")
                    && (message.contains("OKHTTP Error") || message.contains("timeout") || message.contains("SSL"))) {
                return true;
            }
        }
        return false;
    }

    /** What to do about a network-level Binance failure, depending on whether a proxy is configured. */
    public static String networkHint() {
        Settings settings = active;
        return settings == null
                ? "Binance looks blocked or unreachable from this network; set BINANCE_PROXY_URL to a proxy outside it (or use a VPN)."
                : "The Binance proxy " + settings + " did not get through; check that it is running and reachable.";
    }

    /** Innermost cause message, for one-line logs. */
    public static String rootMessage(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return root.getClass().getSimpleName() + (root.getMessage() == null ? "" : ": " + root.getMessage());
    }

    public static boolean isBinanceHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("binance.com") || h.endsWith(".binance.com")
                || h.equals("binance.vision") || h.endsWith(".binance.vision");
    }

    /** Applies the proxy and its credentials to a Java HttpClient that talks to Binance. */
    public static HttpClient.Builder configure(HttpClient.Builder builder) {
        Settings settings = active;
        if (settings == null) return builder;
        builder.proxy(ProxySelector.getDefault());
        if (settings.hasCredentials()) builder.authenticator(javaAuthenticator(settings));
        return builder;
    }

    /** Proxy credentials for OkHttp-based Binance clients (binance-connector's REST client). */
    public static okhttp3.Authenticator okHttpAuthenticator(Settings settings) {
        return (route, response) -> {
            if (response.request().header("Proxy-Authorization") != null) return null; // credentials rejected
            return response.request().newBuilder()
                    .header("Proxy-Authorization", okhttp3.Credentials.basic(settings.username(), settings.password()))
                    .build();
        };
    }

    static Authenticator javaAuthenticator(Settings settings) {
        return new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                if (getRequestorType() != RequestorType.PROXY
                        || !settings.host().equalsIgnoreCase(getRequestingHost())
                        || settings.port() != getRequestingPort()) {
                    return null;
                }
                return new PasswordAuthentication(settings.username(), settings.password().toCharArray());
            }
        };
    }

    /** Sends Binance hosts through the proxy and everything else to the previous selector (normally direct). */
    static final class RoutingProxySelector extends ProxySelector {
        private final Proxy binanceProxy;
        private final ProxySelector fallback;

        RoutingProxySelector(Proxy binanceProxy, ProxySelector fallback) {
            this.binanceProxy = binanceProxy;
            this.fallback = fallback;
        }

        @Override
        public List<Proxy> select(URI uri) {
            if (uri != null && isBinanceHost(uri.getHost())) return List.of(binanceProxy);
            return fallback == null ? List.of(Proxy.NO_PROXY) : fallback.select(uri);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException exception) {
            if (fallback != null && !(uri != null && isBinanceHost(uri.getHost()))) {
                fallback.connectFailed(uri, address, exception);
            }
        }
    }
}
