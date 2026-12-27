# Kōdo

A trading bot that runs on your own computer. It buys and sells with an RSI rule on **Binance Spot Testnet** (crypto) and **Alpaca Paper** (US stocks), with practice money only. No account, no server, no subscription.

**English** | [Türkçe](README.tr.md)

> **This is not investment advice.** Kōdo is for learning and experimenting. Real-money trading is switched off. Results on a test network do not show what a strategy would earn in a real market.

![Bots page: daily limits at the top, a BTCUSDT bot with its RSI gauge below](docs/images/bots.png)

## What it does

- **Bots:** A separate RSI bot for every coin or stock on your watchlist. By default it waits for RSI to fall below 30, buys when it climbs back above 35 and sells above 70, or earlier at its stop or target price; you can change the values for each bot. Bots run until you stop them.
- **Limits:** Set a maximum daily loss, a number of buys per day and a position size. **Emergency stop** blocks all new buys at once; selling continues.
- **Manual orders:** Buy or sell at the market price from the chart page, with a confirmation first.
- **Portfolio and history:** Your balances, realized profit and loss, and every order, marked as yours or the bot's.

The interface is in English and Turkish. It follows your browser's language; the **EN** / **TR** button at the top right switches it.

## Install

Open PowerShell and run these one by one:

```powershell
winget install OpenJS.NodeJS.LTS
winget install EclipseAdoptium.Temurin.25.JDK
```

Close PowerShell and open it again so it can see the new programs, then:

```powershell
npm install -g https://github.com/Emircan07/kodo/archive/refs/heads/main.tar.gz
kodo
```

Skip the first two lines if you already have Node.js 20 or newer and Java 25 or newer. The first time you run `kodo` it downloads what it needs and builds the app, which takes a few minutes. The app then opens in your browser at `http://127.0.0.1:8322`. After that, typing `kodo` is enough. The database is included; you do not install one.

- **Update:** Run the `npm install -g` line again. Your data is kept.
- **Uninstall:** `npm uninstall -g kodo`. Your data stays in the `kodo-data` folder in your user folder.
- **"running scripts is disabled" error:** Type `npm.cmd` and `kodo.cmd` instead.
- **macOS and Linux:** The same `npm` line and `kodo` command should work, but this has not been tested.

## Connect an exchange

Open **Settings** (the gear icon) and paste the keys. One of the two is enough.

| Exchange | Where to get the keys |
|---|---|
| Binance Spot Testnet | Sign in at [testnet.binance.vision](https://testnet.binance.vision/) and create an HMAC key. Keys from your real Binance account do not work here |
| Alpaca Paper | Open a free account at [alpaca.markets](https://app.alpaca.markets/paper/dashboard/overview), switch to the Paper account and create an API key |

Binance is blocked on some networks. If the chart says the exchange cannot be reached, set the `BINANCE_PROXY_URL` environment variable to an HTTP proxy, for example `http://proxy.example:3128`. Only Binance traffic uses it.

## Know before you start

- **Bots and stops work only while Kōdo is open.** The app watches the stop price itself; it is not an order waiting at the exchange. If you close the app or the computer sleeps, an open position is left unwatched.
- **After a restart, bots do not buy** until you press **Resume** on them. They still manage an open position.
- **The default target is smaller than the fees.** Binance's standard fee is about 0.2% for a buy and a sell together, while the bot can aim for as little as about 0.14%. With real money the default strategy would probably lose. Treat it as a starting point.

## Your data

- Everything is stored on your computer, in the `kodo-data` folder in your user folder.
- API keys are stored encrypted, but the key that opens them is in the same folder. Do not share the folder. If you back it up, copy all of it while Kōdo is closed.
- The app has no login. It answers only your own computer and rejects requests coming from other websites. Do not expose it to the internet.
- On a shared computer, other accounts that are signed in can open the app while it is running. Close it when you are done.

## Feedback

Found a bug, or have an idea? [Open an issue](https://github.com/Emircan07/kodo/issues), in English or Turkish.

## Development

Java 25, Spring Boot, PostgreSQL, and plain HTML, CSS and JavaScript.

```sh
./mvnw test
node --test src/test/js/i18n.test.mjs
node bin/kodo.mjs
```

The tests start their own temporary database. `KODO_DATA` changes the data folder and `KODO_PORT` the port, so you can try changes without touching your own data. The trading rule is in `strategy/RsiStrategyService.java`, the pages in `src/main/resources/static`. The texts are written in Turkish and their English versions are in `static/js/i18n.js`; a test fails when one is missing.

## License

[PolyForm Noncommercial 1.0.0](LICENSE.md). You may use, change and share Kōdo for noncommercial purposes. Selling it or using it commercially needs separate permission. Keep the license and the [NOTICE](NOTICE) line with every copy.
