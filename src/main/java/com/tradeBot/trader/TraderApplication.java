package com.tradeBot.trader;

import com.tradeBot.trader.config.BinanceProxyInitializer;
import com.tradeBot.trader.config.LocalRuntime;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
@ConfigurationPropertiesScan
public class TraderApplication {

    public static void main(String[] args) {
        LocalRuntime runtime = LocalRuntime.start(LocalRuntime.defaultDirectory());
        // Runs after the application context has closed, so the last writes still reach the database.
        SpringApplication.getShutdownHandlers().add(runtime::close);

        SpringApplication application = new SpringApplication(TraderApplication.class);
        application.setDefaultProperties(runtime.properties());
        application.addInitializers(new BinanceProxyInitializer());
        application.run(args);
    }
}
