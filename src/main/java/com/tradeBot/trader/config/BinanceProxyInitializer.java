package com.tradeBot.trader.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Installs the Binance egress proxy after the environment is loaded and before any
 * bean is created, so every Binance client, including the WebSocket stream's static OkHttp client,
 * is built with the routing proxy selector already in place.
 */
public class BinanceProxyInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final Logger log = LoggerFactory.getLogger(BinanceProxyInitializer.class);

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        BinanceProxy.parse(context.getEnvironment().getProperty("binance.proxy.url")).ifPresentOrElse(settings -> {
            BinanceProxy.install(settings);
            log.info("Binance traffic is routed through proxy {}", settings);
            if (settings.hasCredentials()) {
                log.warn("The live market data WebSocket cannot send proxy credentials; allow this server's IP "
                        + "on the proxy without a password, or the live stream will not connect.");
            }
        }, () -> log.info("No Binance proxy configured; Binance traffic connects directly."));
    }
}
