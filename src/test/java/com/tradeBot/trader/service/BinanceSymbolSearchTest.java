package com.tradeBot.trader.service;

import com.tradeBot.trader.service.BinanceMarketCatalogService.MarketSymbol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BinanceSymbolSearchTest {

    private static final List<MarketSymbol> CATALOG = List.of(
            new MarketSymbol("BTCUSDT", "BTC", "USDT"),
            new MarketSymbol("BTCTRY", "BTC", "TRY"),
            new MarketSymbol("BCHUSDT", "BCH", "USDT"),
            new MarketSymbol("ETHBTC", "ETH", "BTC"),
            new MarketSymbol("ETHFIUSDT", "ETHFI", "USDT"),
            new MarketSymbol("ETHUSDT", "ETH", "USDT"),
            new MarketSymbol("SOLUSDT", "SOL", "USDT"),
            new MarketSymbol("DOGEUSDT", "DOGE", "USDT"),
            new MarketSymbol("SHIBUSDT", "SHIB", "USDT"));

    @ParameterizedTest
    @CsvSource({
            "bitcoin, BTCUSDT",
            "bitcoin cash, BCHUSDT",
            "Bitcoin USDT, BTCUSDT",
            "btc/usdt, BTCUSDT",
            "btc usdt, BTCUSDT",
            "btc-usdt, BTCUSDT",
            "btcusdt, BTCUSDT",
            "btc try, BTCTRY",
            "eth, ETHUSDT",
            "ethereum, ETHUSDT",
            "eth btc, ETHBTC",
            "solana, SOLUSDT",
            "doge coin, DOGEUSDT",
            "shiba, SHIBUSDT",
            "shi, SHIBUSDT"
    })
    void findsPairsByTickerPairSeparatorsOrCoinName(String query, String expected) {
        assertEquals(expected, BinanceMarketCatalogService.rankSymbols(CATALOG, query, 50).get(0).symbol());
    }

    @Test
    void exactBaseAssetRanksAboveLongerTickersStartingWithIt() {
        List<String> symbols = symbols(BinanceMarketCatalogService.rankSymbols(CATALOG, "eth", 50));
        assertTrue(symbols.indexOf("ETHUSDT") < symbols.indexOf("ETHFIUSDT"));
        assertTrue(symbols.indexOf("ETHBTC") < symbols.indexOf("ETHFIUSDT"));
    }

    @Test
    void quoteAssetQueryStillListsItsPairs() {
        assertTrue(symbols(BinanceMarketCatalogService.rankSymbols(CATALOG, "try", 50)).contains("BTCTRY"));
    }

    @Test
    void returnsNothingWhenNoWordMatches() {
        assertTrue(BinanceMarketCatalogService.rankSymbols(CATALOG, "cardano xyz", 50).isEmpty());
    }

    private static List<String> symbols(List<MarketSymbol> items) {
        return items.stream().map(MarketSymbol::symbol).toList();
    }
}
