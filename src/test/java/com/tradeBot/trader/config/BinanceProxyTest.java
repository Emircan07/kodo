package com.tradeBot.trader.config;

import org.junit.jupiter.api.Test;

import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BinanceProxyTest {

    @Test
    void blankUrlMeansDirect() {
        assertTrue(BinanceProxy.parse("").isEmpty());
        assertTrue(BinanceProxy.parse(null).isEmpty());
    }

    @Test
    void parsesHostPortAndEncodedCredentialsWithoutLeakingThePassword() {
        var settings = BinanceProxy.parse("http://bot:p%40ss@proxy.example:3128").orElseThrow();

        assertEquals("proxy.example", settings.host());
        assertEquals(3128, settings.port());
        assertEquals("bot", settings.username());
        assertEquals("p@ss", settings.password());
        assertFalse(settings.toString().contains("p@ss"));
    }

    @Test
    void rejectsUnsupportedSchemeOrMissingPort() {
        assertThrows(IllegalStateException.class, () -> BinanceProxy.parse("socks5://proxy.example:1080"));
        assertThrows(IllegalStateException.class, () -> BinanceProxy.parse("http://proxy.example"));
    }

    @Test
    void onlyBinanceHostsGoThroughTheProxy() {
        Proxy proxy = new Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy.example", 3128));
        ProxySelector direct = new ProxySelector() {
            @Override public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
            @Override public void connectFailed(URI uri, java.net.SocketAddress sa, java.io.IOException e) { }
        };
        var selector = new BinanceProxy.RoutingProxySelector(proxy, direct);

        assertEquals(List.of(proxy), selector.select(URI.create("https://api.binance.com/api/v3/account")));
        assertEquals(List.of(proxy), selector.select(URI.create("https://data-api.binance.vision/api/v3/klines")));
        assertEquals(List.of(proxy), selector.select(URI.create("wss://stream.binance.com:9443/ws")));
        assertEquals(List.of(Proxy.NO_PROXY), selector.select(URI.create("https://paper-api.alpaca.markets/v2/account")));
        assertEquals(List.of(Proxy.NO_PROXY), selector.select(URI.create("https://paper-api.alpaca.markets/")));
        assertEquals(List.of(Proxy.NO_PROXY), selector.select(URI.create("https://notbinance.com/")));
    }

    @Test
    void credentialsAreOnlyHandedToTheConfiguredProxy() throws Exception {
        var settings = BinanceProxy.parse("http://bot:secret@proxy.example:3128").orElseThrow();
        Authenticator authenticator = BinanceProxy.javaAuthenticator(settings);

        var granted = authenticator.requestPasswordAuthenticationInstance("proxy.example", null, 3128, "http",
                "realm", "basic", null, Authenticator.RequestorType.PROXY);
        var otherHost = authenticator.requestPasswordAuthenticationInstance("evil.example", null, 3128, "http",
                "realm", "basic", null, Authenticator.RequestorType.PROXY);
        var server = authenticator.requestPasswordAuthenticationInstance("proxy.example", null, 3128, "http",
                "realm", "basic", null, Authenticator.RequestorType.SERVER);

        assertEquals("bot", granted.getUserName());
        assertNull(otherHost);
        assertNull(server);
    }

    @Test
    void tlsCutAndTimeoutsAreRecognisedAsNetworkFailures() {
        var wrapped = new IllegalStateException("Could not retrieve balance",
                new java.io.IOException(new javax.net.ssl.SSLException("Unrecognized SSL message, plaintext connection?")));

        assertTrue(BinanceProxy.isNetworkFailure(wrapped));
        assertTrue(BinanceProxy.isNetworkFailure(new java.net.http.HttpConnectTimeoutException("HTTP connect timed out")));
        assertTrue(BinanceProxy.isNetworkFailure(new java.net.SocketException("Connection reset")));
        // The connector drops the cause and keeps only this text.
        assertTrue(BinanceProxy.isNetworkFailure(new com.binance.connector.client.exceptions.BinanceConnectorException(
                "[ResponseHandler] OKHTTP Error: Connection reset")));
        assertFalse(BinanceProxy.isNetworkFailure(new IllegalArgumentException("Invalid symbol")));
        assertEquals("SSLException: Unrecognized SSL message, plaintext connection?", BinanceProxy.rootMessage(wrapped));
    }

    @Test
    void hintPointsToTheProxySettingWhenNoneIsConfigured() {
        assertTrue(BinanceProxy.networkHint().contains("BINANCE_PROXY_URL"));
    }
}
