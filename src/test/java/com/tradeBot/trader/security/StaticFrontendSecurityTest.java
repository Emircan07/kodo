package com.tradeBot.trader.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaticFrontendSecurityTest {

    @Test
    void pagesAvoidInlineScriptsEventHandlersAndHtmlInjectionSinks() throws Exception {
        for (String page : new String[]{"static/index.html", "static/settings.html"}) {
            String html;
            try (var stream = getClass().getClassLoader().getResourceAsStream(page)) {
                html = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            assertFalse(html.contains("<script>"), page);
            assertFalse(html.matches("(?is).*\\son(click|submit|load)=.*"), page);
        }

        String dashboard;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertFalse(dashboard.contains("innerHTML"));
        assertTrue(dashboard.contains("textContent"));
        assertTrue(dashboard.contains("sessionStorage"));
    }

    @Test
    void dashboardKeepsWatchlistsAndChartsScopedToTheirMarket() throws Exception {
        String dashboard;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertTrue(dashboard.contains("loadWatchlist(market = selectedMarket)"));
        assertTrue(dashboard.contains("requestCandles(symbol, market = selectedMarket)"));
        assertTrue(dashboard.contains("marketAtStart === selectedMarket"));
        assertFalse(dashboard.contains("sessionStorage.getItem('selectedMarketSymbol')"));
    }

    @Test
    void dashboardRendersWatchlistFromThePerMarketStateOnly() throws Exception {
        String dashboard;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        // An undeclared `watchlist` / `watchlistPrices` global drifts from watchlistByMarket,
        // so switching markets or removing a symbol rendered a stale list.
        assertFalse(dashboard.matches("(?s).*(?<!const )(?<![.\\w])watchlist\\s*=[^=].*"));
        assertFalse(dashboard.matches("(?s).*(?<![.\\w])watchlistPrices\\b.*"));
        assertTrue(dashboard.contains("const watchlist = watchlistByMarket[selectedMarket] || [];"));
    }

    @Test
    void selectedMarketHeaderSurvivesRepeatedRenders() throws Exception {
        String dashboard;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        // #selected-market-symbol lives inside .pair-meta, which updateSelectedMarket() rebuilds.
        // Looking it up by id threw on every render after the first, aborting watchlist removes
        // before the DELETE request and market switches before the list reload.
        assertFalse(dashboard.contains("$('selected-market-symbol')"));
        assertTrue(dashboard.contains("symbol.id = 'selected-market-symbol';"));
    }

    @Test
    void botPageListsBotsFromEveryMarketRegardlessOfTheActiveExchange() throws Exception {
        String dashboard;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertTrue(dashboard.contains("const BOT_MARKETS = ['BINANCE_SPOT', 'US_STOCKS'];"));
        assertTrue(dashboard.contains("BOT_MARKETS.map(market => fetch(`/api/bot/instances?market=${encodeURIComponent(market)}`"));
        assertFalse(dashboard.contains("async function loadBotInstances(market = selectedMarket)"));
    }

    @Test
    void exchangesAreCollapsibleGroupsInTheRailEachWithItsOwnWatchlist() throws Exception {
        String dashboard;
        String index;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/index.html")) {
            index = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertFalse(index.contains("exchange-switch"));
        assertTrue(index.contains("data-market-list=\"BINANCE_SPOT\""));
        assertTrue(index.contains("data-market-list=\"US_STOCKS\""));
        assertTrue(index.contains("data-group-toggle=\"BINANCE_SPOT\""));
        assertTrue(dashboard.contains("document.querySelectorAll('[data-market-list]')"));
        assertTrue(dashboard.contains("watchlistPricesByMarket[item.market]"));
    }

    @Test
    void addDialogListsTheWatchlistOfTheMarketChosenInTheDialog() throws Exception {
        String dashboard;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        // Switching the dialog to Alpaca kept listing the Binance watchlist (BTC showed under Alpaca).
        assertTrue(dashboard.contains("function renderDialogWatchlist()"));
        assertTrue(dashboard.contains("const items = watchlistByMarket[watchlistDialogMarket] || [];"));
        assertFalse(dashboard.contains("$('watchlist-modal-current').replaceChildren(...watchlist.map("));
    }

    @Test
    void clearingOrderHistoryHidesOlderOrdersWithoutDeletingThem() throws Exception {
        String dashboard;
        String index;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/index.html")) {
            index = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertTrue(index.contains("id=\"orders-show-all\""));
        assertTrue(dashboard.contains("ordersClearedAt"));
        assertFalse(dashboard.contains("/api/bot/orders`, { method: 'DELETE'"));
    }

    @Test
    void portfolioWatchlistFilterCoversBothExchanges() throws Exception {
        String dashboard;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        // The filter used only the active exchange's watchlist and the table held Binance balances only.
        assertTrue(dashboard.contains("/api/user/alpaca-paper/positions"));
        assertTrue(dashboard.contains("watchlistByMarket.US_STOCKS"));
        assertFalse(dashboard.contains("const currentWatchlist = watchlistByMarket[selectedMarket] || [];"));
    }

    @Test
    void usStocksShowCompanyLogosAndTheBrokerName() throws Exception {
        String dashboard;
        String index;
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/js/dashboard.js")) {
            dashboard = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var stream = getClass().getClassLoader().getResourceAsStream("static/index.html")) {
            index = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertTrue(dashboard.contains("/api/market/us-stocks/logos/"));
        assertTrue(index.contains("<b>Alpaca</b>"));
        assertFalse(index.contains("ABD hisseleri"));
        assertFalse(dashboard.contains("Alpaca Paper · ABD hisse"));
    }

    private static String resource(String path) throws Exception {
        try (var stream = StaticFrontendSecurityTest.class.getClassLoader().getResourceAsStream(path)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void botRefreshDoesNotDiscardOpenSettings() throws Exception {
        String dashboard = resource("static/js/dashboard.js");

        assertTrue(dashboard.contains("if (!botEditing()) loadBotInstances();"));
        assertTrue(dashboard.contains("setInterval(refreshBotPage, 30000);"));
    }
}
