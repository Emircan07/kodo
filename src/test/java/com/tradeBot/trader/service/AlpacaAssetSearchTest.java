package com.tradeBot.trader.service;

import com.tradeBot.trader.service.AlpacaPaperService.EquityAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlpacaAssetSearchTest {

    private static final List<EquityAsset> CATALOG = List.of(
            asset("T", "AT&T Inc. Common Stock"),
            asset("TTWO", "Take-Two Interactive Software, Inc. Common Stock"),
            asset("TTD", "The Trade Desk, Inc. Class A Common Stock"),
            asset("AAPL", "Apple Inc. Common Stock"),
            asset("APLE", "Apple Hospitality REIT, Inc. Common Shares"),
            asset("BRK.B", "Berkshire Hathaway Inc. Class B"),
            asset("NSRGY", "Nestlé S.A. American Depositary Shares"));

    @ParameterizedTest
    @ValueSource(strings = {"take two", "Take Two", "take-two", "taketwo", "take two interactive", "two interactive", "TTWO", "ttw"})
    void findsTakeTwoWithoutAnExactNameMatch(String query) {
        assertEquals("TTWO", AlpacaPaperService.rankAssets(CATALOG, query, 30).get(0).symbol());
    }

    @Test
    void exactSymbolRanksAboveSymbolPrefixAndNameMatches() {
        List<String> symbols = symbols(AlpacaPaperService.rankAssets(CATALOG, "t", 30));
        assertEquals("T", symbols.get(0));
        assertTrue(symbols.indexOf("TTD") < symbols.indexOf("AAPL") || !symbols.contains("AAPL"));
    }

    @Test
    void companyNamePrefixRanksAboveMatchesInsideTheName() {
        assertEquals(List.of("AAPL", "APLE"), symbols(AlpacaPaperService.rankAssets(CATALOG, "apple", 30)));
    }

    @Test
    void ignoresAccentsAndPunctuationInCompanyNames() {
        assertEquals("NSRGY", AlpacaPaperService.rankAssets(CATALOG, "nestle", 30).get(0).symbol());
        assertEquals("T", AlpacaPaperService.rankAssets(CATALOG, "at t", 30).get(0).symbol());
        assertEquals("BRK.B", AlpacaPaperService.rankAssets(CATALOG, "brk.b", 30).get(0).symbol());
    }

    @Test
    void returnsNothingWhenNoWordMatches() {
        assertTrue(AlpacaPaperService.rankAssets(CATALOG, "take three", 30).isEmpty());
    }

    private static List<String> symbols(List<EquityAsset> assets) {
        return assets.stream().map(EquityAsset::symbol).toList();
    }

    private static EquityAsset asset(String symbol, String name) {
        return new EquityAsset(symbol, name, "NASDAQ", true, "USD");
    }
}
