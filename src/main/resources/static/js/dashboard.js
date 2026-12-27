const $ = (id) => document.getElementById(id);
let dashboard = null;
let candles = [];
let candlesBySymbol = {};
let candlesFetchedAt = {};
let candleRequestId = 0;
let rangeMinutes = 60;
let selectedSide = 'BUY';
let manualTradeSubmitting = false;
let pendingManualTrade = null;
try { pendingManualTrade = JSON.parse(sessionStorage.getItem('pendingManualTrade') || 'null'); } catch { pendingManualTrade = null; }
let hoverPoint = null;
let watchlistByMarket = { BINANCE_SPOT: [], US_STOCKS: [] };
let alpacaAccount = null;
let selectedMarket = sessionStorage.getItem('selectedMarketVenue') || 'BINANCE_SPOT';
let watchlistDialogMarket = selectedMarket;
let alpacaPositions = {};
let selectedSymbolsByMarket = {};
try { selectedSymbolsByMarket = JSON.parse(sessionStorage.getItem('selectedSymbolsByMarket') || '{}'); } catch { selectedSymbolsByMarket = {}; }
let selectedSymbol = selectedSymbolsByMarket[selectedMarket] || (selectedMarket === 'US_STOCKS' ? '' : 'BTCUSDT');
let selectedPrice = 0;
let selectedPriceAt = 0;
let watchlistPricesByMarket = { BINANCE_SPOT: {}, US_STOCKS: {} };
let symbolSearchTimer = null;
let symbolSearchRequest = 0;
let watchlistRequestId = 0;
let watchlistPriceRequestId = 0;
let botListRequestId = 0;
let loadedBots = [];
let botBulkRunning = false;
let commandSelection = 0;
let toastTimer = null;
function createIdempotencyKey() {
  if (crypto.randomUUID) return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40; bytes[8] = (bytes[8] & 0x3f) | 0x80;
  return [...bytes].map((byte, index) => `${[4, 6, 8, 10].includes(index) ? '-' : ''}${byte.toString(16).padStart(2, '0')}`).join('');
}
const commandItems = [
  { label: t('Piyasa'), hint: t('Grafik ve emir alanı'), page: 'market', key: '1' },
  { label: t('Portföy'), hint: t('Varlıklar ve performans'), page: 'portfolio', key: '2' },
  { label: t('Botlar'), hint: t('RSI botlarını yönet'), page: 'bot', key: '3' },
  { label: t('İşlem geçmişi'), hint: t('Emirleri filtrele'), page: 'orders', key: '4' },
  { label: t('İzleme listesine varlık ekle'), hint: t('Coin veya hisse ara'), action: openWatchlistModal },
  { label: t('Ayarlar'), hint: t('Borsa API bağlantıları'), action: () => window.location.assign('/settings.html') }
];

function authHeaders(json = false) {
  return json ? { 'Content-Type': 'application/json' } : {};
}
// Enough decimals that low-priced coins (e.g. 0.00001234) do not collapse to "0,00".
function priceDigits(value) {
  const n = Math.abs(Number(value));
  if (!Number.isFinite(n) || n === 0 || n >= 1) return 2;
  return Math.min(8, Math.max(4, Math.ceil(-Math.log10(n)) + 3));
}
function signed(value, percent = false) { const number = Number(value || 0); const amount = money(Math.abs(number)); return `${number >= 0 ? '+' : '−'}${percent ? t`%${amount}` : amount}`; }
function formatPrice(value) { return money(value, priceDigits(value)); }
function money(value, digits = 2) {
  const n = Number(value);
  return Number.isFinite(n) ? n.toLocaleString(locale, { minimumFractionDigits: digits, maximumFractionDigits: digits }) : '—';
}
const coinMarks = {
  BTC: { text: '₿' },
  ETH: { background: '#38445b', foreground: '#d6def2', shapes: [
    ['path', { d: 'M12 1.8 5.7 12 12 15.7 18.3 12z', fill: '#d6def2' }],
    ['path', { d: 'm5.7 13.2 6.3 9 6.3-9-6.3 3.7z', fill: '#9caed2' }]
  ] },
  BNB: { background: '#4b3d1b', foreground: '#f0ba27', shapes: [
    ['path', { d: 'm12 2.2 2.5 2.5L12 7.2 9.5 4.7zM5.7 8.5l2.5 2.5-2.5 2.5-2.5-2.5zM18.3 8.5l2.5 2.5-2.5 2.5-2.5-2.5zM12 8.5l3.5 3.5-3.5 3.5-3.5-3.5zM12 16.2l2.5 2.5-2.5 2.5-2.5-2.5z', fill: '#f0ba27' }]]
  },
  SOL: { background: '#273c43', foreground: '#b9ecd2', shapes: [
    ['path', { d: 'M6.1 5h12.7l-2.3 2.5H3.8zM8 10.7h12.2l-2.3 2.5H5.7zM5.9 16.4h12.7l-2.3 2.5H3.6z', fill: '#b9ecd2' }]
  ] },
  XRP: { background: '#30383e', foreground: '#d6e2e8', shapes: [
    ['path', { d: 'M5.3 4h3.1l3.6 3.2L15.6 4h3.1l-6.7 6zM5.3 20h3.1l3.6-3.2 3.6 3.2h3.1l-6.7-6z', fill: '#d6e2e8' }]
  ] },
  USDT: { background: '#173f35', foreground: '#55c6a2', shapes: [
    ['path', { d: 'M3 4h18v3h-7v2.2c4.1.2 7 1 7 2s-2.9 1.8-7 2v6h-4v-6c-4.1-.2-7-1-7-2s2.9-1.8 7-2V7H3zm9 8.4c-3.6 0-6-.4-6-.9s2.4-.9 6-.9 6 .4 6 .9-2.4.9-6 .9', fill: '#55c6a2' }]
  ] },
  USDC: { background: '#233a56', foreground: '#8dbaf5', shapes: [
    ['path', { d: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20m0 3a7 7 0 1 1 0 14 7 7 0 0 1 0-14', fill: '#8dbaf5' }],
    ['path', { d: 'M13.5 8.3c-.4-.4-.9-.6-1.5-.6-1 0-1.7.5-1.7 1.3 0 .7.5 1 1.8 1.3 1.9.4 2.7 1.1 2.7 2.6 0 1.3-.9 2.2-2.3 2.5v1.2h-1.3v-1.2c-1-.1-1.9-.6-2.5-1.3l1-.9c.5.6 1.2.9 2 .9 1 0 1.7-.5 1.7-1.2 0-.7-.5-1-1.8-1.3-1.8-.4-2.7-1.1-2.7-2.5 0-1.3.9-2.2 2.3-2.5V5.4h1.3v1.2c.8.1 1.5.5 2.1 1z', fill: '#8dbaf5' }]
  ] },
  ADA: { background: '#293d67', foreground: '#8eafff', shapes: [
    ['circle', { cx: '12', cy: '12', r: '2.1', fill: '#8eafff' }],
    ['circle', { cx: '12', cy: '5', r: '1.1', fill: '#8eafff' }], ['circle', { cx: '12', cy: '19', r: '1.1', fill: '#8eafff' }],
    ['circle', { cx: '5', cy: '12', r: '1.1', fill: '#8eafff' }], ['circle', { cx: '19', cy: '12', r: '1.1', fill: '#8eafff' }],
    ['circle', { cx: '7', cy: '7', r: '.8', fill: '#8eafff' }], ['circle', { cx: '17', cy: '7', r: '.8', fill: '#8eafff' }],
    ['circle', { cx: '7', cy: '17', r: '.8', fill: '#8eafff' }], ['circle', { cx: '17', cy: '17', r: '.8', fill: '#8eafff' }]
  ] },
  DOGE: { background: '#4c451d', foreground: '#d7bf45', text: 'Ð' },
  TRX: { background: '#4c2929', foreground: '#f08787', shapes: [
    ['path', { d: 'M4 4h15l2 3-9 13zm4 3 4 9 6-9zM12 7l7 0-1.5-2z', fill: '#f08787', 'fill-rule': 'evenodd' }]
  ] },
  LTC: { background: '#343a3f', foreground: '#d1d7dc', text: 'Ł' },
  DOT: { background: '#40293c', foreground: '#e2a7d2', shapes: [
    ['circle', { cx: '12', cy: '12', r: '3.4', fill: '#e2a7d2' }],
    ['circle', { cx: '12', cy: '4', r: '1.5', fill: '#e2a7d2' }], ['circle', { cx: '12', cy: '20', r: '1.5', fill: '#e2a7d2' }],
    ['circle', { cx: '4', cy: '12', r: '1.5', fill: '#e2a7d2' }], ['circle', { cx: '20', cy: '12', r: '1.5', fill: '#e2a7d2' }],
    ['circle', { cx: '6.3', cy: '6.3', r: '1', fill: '#e2a7d2' }], ['circle', { cx: '17.7', cy: '6.3', r: '1', fill: '#e2a7d2' }],
    ['circle', { cx: '6.3', cy: '17.7', r: '1', fill: '#e2a7d2' }], ['circle', { cx: '17.7', cy: '17.7', r: '1', fill: '#e2a7d2' }]
  ] },
  LINK: { background: '#253859', foreground: '#8fb3f5', shapes: [
    ['path', { d: 'm12 2 8.2 4.7v9.4L12 21l-8.2-4.9V6.7zm0 3.2L6.6 8.3v6.3l5.4 3.2 5.4-3.2V8.3z', fill: '#8fb3f5', 'fill-rule': 'evenodd' }]
  ] },
  AVAX: { background: '#4a2929', foreground: '#f08a8b', shapes: [
    ['path', { d: 'M12 3 21 20H3zM12 9l5.3 9H6.7z', fill: '#f08a8b', 'fill-rule': 'evenodd' }]
  ] },
  TON: { background: '#233d50', foreground: '#87c9f0', shapes: [
    ['path', { d: 'M12 2 21 7v10l-9 5-9-5V7zm0 3.4L7 8.2v7.6l5 2.9 5-2.9V8.2z', fill: '#87c9f0', 'fill-rule': 'evenodd' }]
  ] },
  BCH: { background: '#234235', foreground: '#8fd1a5', text: '₿' }
};
// Company logos are proxied by our server, so the CSP keeps img-src 'self'; missing logos fall back to letters.
function setEquityIcon(element, symbol) {
  const ticker = String(symbol || '').trim().toUpperCase();
  const large = element.classList.contains('large');
  element.className = `coin-icon coin-logo equity-logo${large ? ' large' : ''}`;
  element.setAttribute('aria-hidden', 'true');
  element.title = ticker;
  element.style.removeProperty('background-color');
  element.style.removeProperty('color');
  if (!ticker) { element.className = `coin-icon coin-logo coin-logo-fallback${large ? ' large' : ''}`; element.textContent = '?'; return; }
  const image = document.createElement('img');
  image.alt = ''; image.decoding = 'async';
  image.addEventListener('error', () => {
    if (!element.contains(image)) return;
    element.className = `coin-icon coin-logo coin-logo-fallback${large ? ' large' : ''}`;
    element.textContent = ticker.slice(0, 3) || '?';
  }, { once: true });
  image.src = `/api/market/us-stocks/logos/${encodeURIComponent(ticker)}`;
  element.replaceChildren(image);
}
function setCoinIcon(element, asset, market = 'BINANCE_SPOT') {
  if (isEquityMarket(market)) { setEquityIcon(element, asset); return; }
  const ticker = String(asset || '').trim().toUpperCase();
  const mark = coinMarks[ticker];
  const large = element.classList.contains('large');
  element.className = `coin-icon coin-logo${large ? ' large' : ''}${ticker === 'BTC' ? ' coin-icon-btc' : ''}${mark ? '' : ' coin-logo-fallback'}`;
  element.setAttribute('aria-hidden', 'true');
  element.title = ticker;
  element.style.removeProperty('background-color');
  element.style.removeProperty('color');
  element.replaceChildren();
  if (!mark) { element.textContent = ticker.slice(0, 3) || '?'; return; }
  if (mark.background) element.style.backgroundColor = mark.background;
  if (mark.foreground) element.style.color = mark.foreground;
  if (mark.text) { element.textContent = mark.text; return; }
  const namespace = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(namespace, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24'); svg.setAttribute('focusable', 'false');
  mark.shapes.forEach(([tag, attributes]) => {
    const shape = document.createElementNS(namespace, tag);
    Object.entries(attributes).forEach(([name, value]) => shape.setAttribute(name, value));
    svg.append(shape);
  });
  element.append(svg);
}
function selectedPair() {
  return watchlistByMarket[selectedMarket]?.find(item => item.symbol === selectedSymbol)
    || { symbol: selectedSymbol, baseAsset: selectedSymbol.replace(/USDT$/, ''), quoteAsset: selectedMarket === 'US_STOCKS' ? 'USD' : 'USDT', market: selectedMarket };
}
function isEquityMarket(market = selectedMarket) { return market === 'US_STOCKS'; }
function pairLabel(pair = selectedPair()) { return isEquityMarket(pair.market) ? pair.symbol : `${pair.baseAsset} / ${pair.quoteAsset}`; }
function candleCacheKey(symbol = selectedSymbol, market = selectedMarket) { return `${market}:${symbol}`; }
function persistSelectedSymbol(market, symbol) {
  if (symbol) selectedSymbolsByMarket[market] = symbol;
  else delete selectedSymbolsByMarket[market];
  sessionStorage.setItem('selectedSymbolsByMarket', JSON.stringify(selectedSymbolsByMarket));
}
function resetChartForSelection(message = t('Mum verisi yükleniyor…')) {
  candleRequestId++;
  candles = [];
  selectedPrice = 0;
  selectedPriceAt = 0;
  $('price').textContent = '—';
  $('price-updated').textContent = t('Veri bekleniyor');
  $('price-change').textContent = '—'; $('price-change').classList.remove('down');
  $('chart-start').textContent = '—';
  $('chart-end').textContent = '—';
  $('chart-empty').textContent = message;
  drawChart();
  updateTradeEstimate();
}
function setActiveExchange(market) {
  selectedMarket = market;
  sessionStorage.setItem('selectedMarketVenue', market);
  document.querySelectorAll('.exchange[data-market]').forEach(button => {
    const active = button.dataset.market === market;
    button.classList.toggle('active', active);
    button.setAttribute('aria-current', String(active));
  });
  $('environment-tag').textContent = isEquityMarket() ? 'ALPACA PAPER' : (dashboard?.binanceEnvironment === 'LIVE' ? t('CANLI') : 'TESTNET');
  $('environment-tag').classList.toggle('live', !isEquityMarket() && dashboard?.binanceEnvironment === 'LIVE');
  const label = isEquityMarket() ? 'Alpaca Paper' : 'Binance Spot';
  $('home-bot-market-label').textContent = label;
}
function updateSelectedMarket() {
  const pair = selectedPair();
  const equity = isEquityMarket(pair.market);
  $('selected-market-base').textContent = equity ? (pair.displayName || pair.symbol) : (pair.baseAsset === 'BTC' ? 'Bitcoin' : pair.baseAsset);
  $('selected-market-quote').textContent = equity ? '' : (pair.quoteAsset === 'USDT' ? 'Tether' : pair.quoteAsset);
  $('market-separator').hidden = equity;
  $('chart-market-caption').textContent = equity ? t('Alpaca Paper · IEX gerçek piyasa verisi') : t`Gerçek ${pairLabel(pair)} fiyat geçmişi`;
  const meta = document.querySelector('.pair-meta');
  meta.replaceChildren();
  const symbol = document.createElement('span'); symbol.id = 'selected-market-symbol'; symbol.textContent = pair.symbol;
  const marketLabel = document.createTextNode(equity ? t(' · Alpaca Paper · IEX · 1 dakikalık mumlar') : t(' · Binance Spot · 1 dakikalık mumlar'));
  meta.append(symbol, marketLabel);
  const chartPair = document.createTextNode(`${pairLabel(pair)} `);
  const connection = document.createElement('i'); connection.className = 'connection-dot';
  $('chart-pair-label').replaceChildren(chartPair, connection);
  $('price-unit').textContent = pair.quoteAsset;
  $('trade-selected-pair').textContent = `${pairLabel(pair)} · ${equity ? t('Alpaca Paper piyasa emri') : t('Binance piyasa emri')}`;
  $('price-chart').setAttribute('aria-label', t`${pair.symbol} mum fiyat grafiği`);
  setCoinIcon($('selected-coin-icon'), pair.baseAsset, pair.market);
  const amountAssetLabel = document.createElement('span');
  amountAssetLabel.textContent = equity ? t('hisse') : (selectedSide === 'BUY' ? pair.quoteAsset : pair.baseAsset);
  $('manual-trade-amount-label').replaceChildren(document.createTextNode(equity ? t('İşlem miktarı ') : (selectedSide === 'BUY' ? t('Harcanacak tutar ') : t('Satılacak miktar '))), amountAssetLabel);
  $('manual-trade-amount').placeholder = equity ? '1' : (selectedSide === 'BUY' ? '0.00' : '0.00000000');
  if (equity && selectedSide === 'SELL') fetchAlpacaPosition(pair.symbol);
  updateTradeEstimate();
}
function updateTradeEstimate() {
  const pair = selectedPair();
  const amount = Number($('manual-trade-amount').value);
  const priced = amount > 0 && selectedPrice > 0;
  const estimate = $('estimated-quantity');
  const breakdown = $('trade-breakdown');
  estimate.classList.remove('over-budget'); breakdown.classList.remove('over-budget'); breakdown.textContent = '';
  if (isEquityMarket(pair.market)) {
    // Plain cash, not Alpaca's margin-inflated buying power, and the cost spelled out per share.
    const cash = Number(alpacaAccount?.account?.cash || 0);
    const held = Number(alpacaPositions[pair.symbol] || 0);
    $('available-balance').textContent = !alpacaAccount?.connected ? t('Alpaca Paper bağlantısı gerekli')
      : selectedSide === 'BUY' ? `${money(cash)} USD` : t`${money(held, 6)} hisse`;
    $('estimated-label').textContent = selectedSide === 'BUY' ? t('Tahmini maliyet') : t('Tahmini gelir');
    if (!priced) { estimate.textContent = '— USD'; return; }
    const total = amount * selectedPrice;
    estimate.textContent = `${money(total)} USD`;
    breakdown.textContent = t`${money(amount, amount % 1 ? 4 : 0)} hisse × ${formatPrice(selectedPrice)} USD`;
    if (alpacaAccount?.connected && (selectedSide === 'BUY' ? total > cash : amount > held)) {
      estimate.classList.add('over-budget'); breakdown.classList.add('over-budget');
      breakdown.textContent += selectedSide === 'BUY' ? t(' · nakit bakiyeni aşıyor') : t(' · elindeki hisseden fazla');
    }
    return;
  }
  const asset = selectedSide === 'BUY' ? pair.quoteAsset : pair.baseAsset;
  const balance = Number(dashboard?.assetBalances?.[asset]
    ?? (asset === 'USDT' ? dashboard?.usdtBalance : asset === 'BTC' ? dashboard?.btcBalance : 0) ?? 0);
  $('available-balance').textContent = !dashboard ? '—' : !dashboard.hasApiKeys ? t('API bağlantısı gerekli')
    : balanceKnown() ? `${money(balance, asset === 'USDT' ? 2 : 8)} ${asset}` : t('Alınamadı');
  // Buying spends the quote asset for coins; selling spends coins for the quote asset. Show both sides.
  $('estimated-label').textContent = selectedSide === 'BUY' ? t('Tahmini alınacak') : t('Tahmini gelir');
  if (!priced) { estimate.textContent = `— ${selectedSide === 'BUY' ? pair.baseAsset : pair.quoteAsset}`; return; }
  estimate.textContent = selectedSide === 'BUY'
    ? `${money(amount / selectedPrice, 8)} ${pair.baseAsset}` : `${money(amount * selectedPrice, 2)} ${pair.quoteAsset}`;
  breakdown.textContent = selectedSide === 'BUY'
    ? `${money(amount, 2)} ${pair.quoteAsset} ÷ ${formatPrice(selectedPrice)} ${pair.quoteAsset}`
    : `${money(amount, 8)} ${pair.baseAsset} × ${formatPrice(selectedPrice)} ${pair.quoteAsset}`;
  if (dashboard?.hasApiKeys && balanceKnown() && amount > balance) {
    estimate.classList.add('over-budget'); breakdown.classList.add('over-budget');
    breakdown.textContent += t(' · bakiyeni aşıyor');
  }
}
function balanceKnown() { return dashboard?.totalBalanceUsdt != null; }
function setEnvironment(environment) {
  if (isEquityMarket()) { setActiveExchange(selectedMarket); return; }
  const live = environment === 'LIVE';
  $('environment-tag').textContent = live ? t('CANLI') : 'TESTNET';
  $('environment-tag').classList.toggle('live', live);
  $('sidebar-environment').textContent = live ? t('Canlı hesap') : 'Testnet';
  setActiveExchange('BINANCE_SPOT');
}
function updatePrice(price) {
  if (!(Number(price) > 0) || !selectedSymbol) return;
  selectedPrice = Number(price);
  selectedPriceAt = Date.now();
  $('price').textContent = formatPrice(price);
  $('price').classList.remove('loading-skeleton');
  watchlistPricesByMarket[selectedMarket][selectedSymbol] = selectedPrice;
  const badge = document.querySelector(`.watch-price[data-symbol="${selectedSymbol}"]`);
  if (badge) badge.textContent = formatPrice(price);
  $('price-source').textContent = isEquityMarket() ? t('Son fiyat · IEX') : t('Canlı fiyat');
  $('price-updated').textContent = new Date(selectedPriceAt).toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  updatePriceChange();
  updateTradeEstimate();
}
const rangeLabels = { 60: t('1 saatlik'), 180: t('3 saatlik'), 300: t('5 saatlik') };
// The pill shows the change over the range the chart is showing, measured from the first visible
// candle's open, so it matches what the user sees instead of a single one-minute tick.
function updatePriceChange() {
  const series = candlesBySymbol[candleCacheKey()] || [];
  const visible = series.slice(-rangeMinutes);
  const current = Number(selectedPrice || visible.at(-1)?.close);
  const reference = Number(visible[0]?.open);
  const change = $('price-change');
  change.title = t`${rangeLabels[rangeMinutes] || t('Seçili aralıktaki')} değişim`;
  if (!(current > 0) || !(reference > 0) || visible.length < 2) {
    change.textContent = '—'; change.classList.remove('down'); change.removeAttribute('aria-label'); return;
  }
  const percent = ((current - reference) / reference) * 100;
  change.textContent = `${percent >= 0 ? '+' : ''}${money(percent, 2)}%`;
  change.classList.toggle('down', percent < 0);
  change.setAttribute('aria-label', `${change.title}: ${change.textContent}`);
}
function watchlistRow(item, compact = false) {
  const row = document.createElement('div');
  row.className = compact ? 'watchlist-modal-row' : 'watch-row';
  const select = document.createElement('button');
  select.type = 'button';
  select.className = compact ? 'watchlist-modal-symbol' : 'watch-item';
  const isSelected = item.symbol === selectedSymbol && item.market === selectedMarket;
  select.classList.toggle('selected', isSelected);
  select.setAttribute('aria-current', String(isSelected));
  const icon = document.createElement('span');
  setCoinIcon(icon, item.baseAsset, item.market);
  const name = document.createElement('span');
  name.className = compact ? 'watchlist-modal-name' : 'watch-name';
  // In the rail the exchange is already the group heading, so a row shows the coin and its quote only.
  const pair = document.createElement('b');
  // In the rail a USDT pair shows its coin only; any other quote is spelled out, so USDT/TRY never reads as plain Tether.
  pair.textContent = isEquityMarket(item.market) ? item.symbol
    : (compact || item.quoteAsset !== 'USDT' ? `${item.baseAsset} / ${item.quoteAsset}` : item.baseAsset);
  const caption = document.createElement('small');
  caption.textContent = isEquityMarket(item.market) ? (item.displayName || 'Alpaca Paper')
    : (compact ? 'Binance Spot' : (item.quoteAsset === 'USDT' ? t('USDT paritesi') : t`${assetDisplayName(item.baseAsset)} · ${item.quoteAsset} fiyatı`));
  name.append(pair, caption);
  select.append(icon, name);
  if (!compact) {
    const price = document.createElement('span');
    price.className = 'watch-price'; price.dataset.symbol = item.symbol;
    const prices = watchlistPricesByMarket[item.market] || {}; price.textContent = prices[item.symbol] ? formatPrice(prices[item.symbol]) : '—';
    select.append(price);
  }
  select.addEventListener('click', () => { if (!compact) setRailOpen(false); selectMarket(item.symbol, item.market); });
  row.append(select);
  const remove = document.createElement('button');
  remove.type = 'button'; remove.className = compact ? 'watchlist-remove' : 'watch-remove';
  remove.setAttribute('aria-label', t`${isEquityMarket(item.market) ? item.symbol : `${item.baseAsset} / ${item.quoteAsset}`} listesinden çıkar`);
  remove.title = t('İzleme listesinden çıkar'); remove.textContent = '×';
  remove.addEventListener('click', event => { event.stopPropagation(); removeWatchlistSymbol(item.symbol, item.market); });
  row.append(remove);
  return row;
}
// The rail holds one collapsible group per exchange, each listing that exchange's watchlist.
const watchlistLoaded = new Set();
let railGroupsOpen = { BINANCE_SPOT: true, US_STOCKS: true };
try { railGroupsOpen = { ...railGroupsOpen, ...JSON.parse(sessionStorage.getItem('railGroupsOpen') || '{}') }; } catch { /* keep defaults */ }
function renderRailLists() {
  document.querySelectorAll('[data-market-list]').forEach(list => {
    const market = list.dataset.marketList;
    const items = watchlistByMarket[market] || [];
    if (items.length) { list.replaceChildren(...items.map(item => watchlistRow(item))); return; }
    const empty = document.createElement('p'); empty.className = 'rail-empty';
    empty.textContent = watchlistLoaded.has(market) ? t('Liste boş. + ile varlık ekle.') : t('Yükleniyor…');
    list.replaceChildren(empty);
  });
  document.querySelectorAll('[data-group-count]').forEach(count => {
    const market = count.dataset.groupCount;
    count.textContent = watchlistLoaded.has(market) ? String((watchlistByMarket[market] || []).length) : '';
  });
}
function setRailGroupOpen(market, open) {
  railGroupsOpen[market] = open;
  try { sessionStorage.setItem('railGroupsOpen', JSON.stringify(railGroupsOpen)); } catch { /* per-tab convenience only */ }
  const toggle = document.querySelector(`[data-group-toggle="${market}"]`);
  const name = isEquityMarket(market) ? 'Alpaca' : 'Binance';
  toggle.setAttribute('aria-expanded', String(open));
  toggle.setAttribute('aria-label', t`${name} listesini ${open ? t('daralt') : t('aç')}`);
  document.querySelector(`[data-market-list="${market}"]`).hidden = !open;
}
async function preloadWatchlist(market) {
  if (watchlistLoaded.has(market)) return;
  try {
    const response = await fetch(`/api/user/watchlist?market=${encodeURIComponent(market)}`, { headers: authHeaders() });
    if (!response.ok) return;
    const payload = await response.json();
    if (market === selectedMarket || watchlistLoaded.has(market)) return;
    watchlistByMarket[market] = Array.isArray(payload) ? payload : [];
    watchlistLoaded.add(market);
    renderRailLists();
  } catch { /* the group stays on its loading line; opening that exchange loads it */ }
}
// On tablet and phone the rail is a drawer opened from the top bar.
function setRailOpen(open) {
  document.body.classList.toggle('rail-open', open);
  $('mobile-watchlist-button').setAttribute('aria-expanded', String(open));
  $('rail-backdrop').hidden = !open;
  if (open) requestAnimationFrame(() => document.querySelector('.watch-rail .exchange.active')?.focus());
}
function renderWatchlist() {
  const watchlist = watchlistByMarket[selectedMarket] || [];
  renderRailLists();
  renderDialogWatchlist();
  const active = watchlist.find(item => item.symbol === selectedSymbol);
  if (!active && watchlist.length) {
    selectedSymbol = watchlist[0].symbol;
    persistSelectedSymbol(selectedMarket, selectedSymbol);
  } else if (!watchlist.length) {
    selectedSymbol = '';
    persistSelectedSymbol(selectedMarket, '');
  }
  updateSelectedMarket();
  const prices = watchlistPricesByMarket[selectedMarket]; if (prices[selectedSymbol]) updatePrice(prices[selectedSymbol]);
}
async function loadWatchlist(market = selectedMarket) {
  const requestedMarket = market;
  const requestId = ++watchlistRequestId;
  try {
    const response = await fetch(`/api/user/watchlist?market=${encodeURIComponent(requestedMarket)}`, { headers: authHeaders() });
    const payload = await response.json().catch(() => []);
    if (!response.ok) throw new Error(serverText(payload.message) || serverText(payload.detail) || t('İzleme listesi yüklenemedi.'));
    if (requestId !== watchlistRequestId || requestedMarket !== selectedMarket) return;
    watchlistByMarket[requestedMarket] = payload;
    watchlistLoaded.add(requestedMarket);
    renderWatchlist();
    if (dashboard) renderPortfolio(dashboard);
    if (document.querySelector('.main-area')?.dataset.currentPage === 'bot') await loadBotInstances();
    const currentWatchlist = watchlistByMarket[requestedMarket] || [];
    if (!currentWatchlist.length && isEquityMarket()) {
      candles = []; selectedPrice = 0; selectedPriceAt = 0; $('price').textContent = '—'; $('price-updated').textContent = t('Veri bekleniyor');
      $('chart-empty').textContent = t('İzleme listene bir ABD hissesi ekle.');
      $('market-status').textContent = t('Alpaca Paper · Hisse eklemek için + düğmesine bas.');
      drawChart();
      await loadAlpacaAccount();
      return;
    }
    await Promise.all([fetchWatchlistPrices(), fetchCandles()]);
    if (isEquityMarket()) await loadAlpacaAccount();
  } catch (error) {
    if (requestId !== watchlistRequestId || requestedMarket !== selectedMarket) return;
    $('market-status').textContent = error.message || t('İzleme listesi yüklenemedi');
  }
}
async function fetchWatchlistPrices() {
  const requestedMarket = selectedMarket;
  const requestedWatchlist = [...(watchlistByMarket[requestedMarket] || [])];
  if (!requestedWatchlist.length) return;
  const prices = watchlistPricesByMarket[requestedMarket];
  const requestId = ++watchlistPriceRequestId;
  try {
    if (isEquityMarket(requestedMarket)) {
      const symbols = requestedWatchlist.map(item => item.symbol).join(',');
      const response = await fetch(`/api/market/us-stocks/prices?symbols=${encodeURIComponent(symbols)}`, { headers: authHeaders() });
      if (!response.ok) return;
      const quotes = await response.json();
      if (requestId !== watchlistPriceRequestId || requestedMarket !== selectedMarket) return;
      quotes.forEach(item => { if (item.price) prices[item.symbol] = Number(item.price); });
      requestedWatchlist.forEach(item => {
        const price = document.querySelector(`.watch-price[data-symbol="${item.symbol}"]`);
        if (price && prices[item.symbol]) price.textContent = formatPrice(prices[item.symbol]);
      });
      if (prices[selectedSymbol]) updatePrice(prices[selectedSymbol]);
      return;
    }
    const query = new URLSearchParams({ symbols: requestedWatchlist.map(item => item.symbol).join(',') });
    const response = await fetch(`/api/market/prices?${query}`, { headers: authHeaders() });
    if (!response.ok) return;
    const quotes = await response.json();
    if (requestId !== watchlistPriceRequestId || requestedMarket !== selectedMarket) return;
    quotes.forEach(item => { if (item.price) prices[item.symbol] = Number(item.price); });
    requestedWatchlist.forEach(item => {
      const price = document.querySelector(`.watch-price[data-symbol="${item.symbol}"]`);
      if (price && prices[item.symbol]) price.textContent = formatPrice(prices[item.symbol]);
    });
    if (prices[selectedSymbol]) updatePrice(prices[selectedSymbol]);
  } catch { /* Keep the last successful watchlist prices. */ }
}
async function selectMarket(symbol, market = selectedMarket) {
  if (market !== selectedMarket) {
    setActiveExchange(market);
    selectedSymbol = symbol;
    persistSelectedSymbol(market, symbol);
    resetChartForSelection();
    renderWatchlist();
    await loadWatchlist(market);
    return;
  }
  if (!(watchlistByMarket[selectedMarket] || []).some(item => item.symbol === symbol)) return;
  navigateToPage('market');
  selectedSymbol = symbol;
  persistSelectedSymbol(selectedMarket, selectedSymbol);
  renderWatchlist();
  candles = candlesBySymbol[candleCacheKey(symbol)] || [];
  $('chart-empty').textContent = t('Mum verisi yükleniyor…');
  drawChart();
  if (watchlistPricesByMarket[selectedMarket][symbol]) updatePrice(watchlistPricesByMarket[selectedMarket][symbol]);
  else { selectedPrice = 0; selectedPriceAt = 0; $('price').textContent = '—'; $('price-updated').textContent = t('Veri bekleniyor'); updatePriceChange(); updateTradeEstimate(); }
  await Promise.all([fetchCandles(), fetchWatchlistPrices()]);
}

async function loadAlpacaAccount() {
  try {
    const response = await fetch('/api/user/alpaca-paper', { headers: authHeaders() });
    alpacaAccount = await response.json();
    const connected = Boolean(alpacaAccount.connected && alpacaAccount.account);
    $('sidebar-alpaca-status').textContent = connected ? t('Paper hesabı bağlı') : t('Profilinden bağla');
    $('exchange-alpaca').classList.toggle('connected', connected);
    if (!connected) $('market-status').textContent = serverText(alpacaAccount.error) || t('Profilinden Alpaca Paper API’ni bağla.');
    updateTradeEstimate();
  } catch { $('sidebar-alpaca-status').textContent = t('Bağlantı kontrol edilemedi'); }
}

async function fetchAlpacaPosition(symbol) {
  if (!symbol || !isEquityMarket() || alpacaPositions[symbol] !== undefined) return;
  try {
    const response = await fetch(`/api/user/alpaca-paper/positions/${encodeURIComponent(symbol)}`, { headers: authHeaders() });
    if (!response.ok) return;
    const position = await response.json();
    alpacaPositions[symbol] = Number(position.quantity || 0);
    updateTradeEstimate();
  } catch { /* Keep the current estimate if position data is unavailable. */ }
}

function botField(labelText, control) {
  const label = document.createElement('label');
  label.className = 'bot-setting-field';
  const labelTextNode = document.createElement('span'); labelTextNode.textContent = labelText;
  label.append(labelTextNode, control);
  return label;
}

// The bot's last RSI drawn on its own thresholds: buy zone below oversold, sell zone above overbought.
function createRsiGauge(bot) {
  const clamp = value => Math.min(100, Math.max(0, Number(value)));
  const oversold = clamp(bot.rsiOversold ?? 30), entry = clamp(bot.rsiEntry ?? 35), overbought = clamp(bot.rsiOverbought ?? 70);
  const current = bot.currentRsi === null || bot.currentRsi === undefined ? null : clamp(bot.currentRsi);
  const gauge = document.createElement('div'); gauge.className = 'rsi-gauge';
  const head = document.createElement('div'); head.className = 'rsi-gauge-head';
  const label = document.createElement('span'); label.textContent = t('Son RSI');
  const value = document.createElement('b'); value.className = 'num'; value.textContent = current === null ? '—' : current.toFixed(1);
  head.append(label, value);
  const track = document.createElement('div'); track.className = 'rsi-track'; track.setAttribute('role', 'img');
  track.setAttribute('aria-label', current === null
    ? t`RSI henüz hesaplanmadı. Alış ${oversold} altında, satış ${overbought} üstünde.`
    : t`RSI ${current.toFixed(1)}. Alış ${oversold} altında, satış ${overbought} üstünde.`);
  const buyZone = document.createElement('span'); buyZone.className = 'rsi-zone buy'; buyZone.style.width = `${oversold}%`;
  const sellZone = document.createElement('span'); sellZone.className = 'rsi-zone sell'; sellZone.style.width = `${100 - overbought}%`;
  const entryMark = document.createElement('span'); entryMark.className = 'rsi-mark'; entryMark.style.left = `${entry}%`;
  track.append(buyZone, sellZone, entryMark);
  if (current !== null) { const now = document.createElement('span'); now.className = 'rsi-now'; now.style.left = `${current}%`; track.append(now); }
  const scale = document.createElement('div'); scale.className = 'rsi-scale'; scale.setAttribute('aria-hidden', 'true');
  [0, oversold, overbought, 100].forEach(tick => { const t = document.createElement('span'); t.textContent = String(tick); t.style.left = `${tick}%`; scale.append(t); });
  gauge.append(head, track, scale);
  return gauge;
}

function createBotCard(bot) {
  const card = document.createElement('article'); card.className = 'bot-instance-card';
  const header = document.createElement('header'); header.className = 'bot-instance-header';
  const identity = document.createElement('div'); identity.className = 'bot-instance-identity';
  const title = document.createElement('h3'); title.textContent = bot.displayName ? `${bot.symbol} · ${bot.displayName}` : bot.symbol;
  const subtitle = document.createElement('p'); subtitle.textContent = bot.market === 'US_STOCKS' ? 'Alpaca Paper · IEX · USD' : 'Binance Spot · USDT';
  identity.append(title, subtitle);
  const winding = bot.status === 'RUNNING' && bot.entriesBlocked;
  const state = document.createElement('span');
  state.className = `bot-instance-state${winding ? ' winding' : bot.status === 'RUNNING' ? ' running' : ''}`;
  state.textContent = winding ? t('Yeniden başlatıldı — yalnızca açık pozisyonu yönetiyor')
    : bot.status === 'RUNNING' ? t('Çalışıyor') : t('Durduruldu');
  header.append(identity, state);

  const details = document.createElement('div'); details.className = 'bot-instance-details';
  const rsi = createRsiGauge(bot);
  const rule = document.createElement('span'); rule.textContent = bot.mode === 'CUSTOM'
    ? t`Alış: ${bot.rsiOversold} altı → ${bot.rsiEntry} üstü · Satış: ${bot.rsiOverbought} · Risk: %${bot.riskPercent}`
    : t`Otomatik · RSI 30 / 35 / 70 · Risk: %${bot.riskPercent}`;
  details.append(rsi, rule);

  const actions = document.createElement('div'); actions.className = 'bot-instance-actions';
  const toggle = document.createElement('button'); toggle.type = 'button';
  toggle.className = bot.status === 'RUNNING' ? 'button button-quiet' : 'button button-subtle';
  toggle.textContent = bot.status === 'RUNNING' ? t('Botu durdur') : t('Botu başlat');
  toggle.addEventListener('click', async () => {
    const start = bot.status !== 'RUNNING';
    const live = start && bot.market === 'BINANCE_SPOT' && dashboard?.binanceEnvironment === 'LIVE';
    const prompt = bot.market === 'US_STOCKS'
      ? t`Alpaca Paper hesabında ${bot.symbol} için RSI botu ${start ? t('başlatılacak') : t('durdurulacak')}. Emirler sanal hesaba gider. Devam edilsin mi?`
      : live ? t`Canlı Binance ${bot.symbol} botu gerçek emirler gönderebilir. Başlatılsın mı?`
        : t`Binance Testnet ${bot.symbol} RSI botu ${start ? t('başlatılsın') : t('durdurulsun')} mu?`;
    if (!window.confirm(prompt)) return;
    toggle.disabled = true;
    try {
      const response = await fetch(`/api/bot/instances/${encodeURIComponent(bot.market)}/${encodeURIComponent(bot.symbol)}/${start ? 'start' : 'stop'}`,
        { method: 'POST', headers: authHeaders(true), body: JSON.stringify({ confirmLiveTrading: live }) });
      const result = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(serverText(result.message) || serverText(result.detail) || t('Bot durumu güncellenemedi.'));
      }
      await loadBotInstances();
    } catch (error) { message.textContent = error.message; message.classList.add('error'); }
    finally { toggle.disabled = false; }
  });
  actions.append(toggle);

  if (winding) {
    const renew = document.createElement('button'); renew.type = 'button'; renew.className = 'button button-subtle';
    renew.textContent = t('Devam et');
    renew.addEventListener('click', async () => {
      renew.disabled = true;
      try {
        const response = await fetch(`/api/bot/instances/${encodeURIComponent(bot.market)}/${encodeURIComponent(bot.symbol)}/renew`,
          { method: 'POST', headers: authHeaders() });
        const result = await response.json().catch(() => ({}));
        if (!response.ok) {
          throw new Error(serverText(result.message) || t('Bot yenilenemedi.'));
        }
        await loadBotInstances();
      } catch (error) { message.textContent = error.message; message.classList.add('error'); }
      finally { renew.disabled = false; }
    });
    actions.append(renew);
  }

  const settings = document.createElement('details'); settings.className = 'bot-instance-settings';
  const summary = document.createElement('summary'); summary.textContent = t('Bu botun RSI ayarları');
  settings.append(summary);
  const form = document.createElement('form'); form.className = 'bot-settings-form';
  const mode = document.createElement('select');
  [['AUTO', t('Otomatik · önerilen')], ['CUSTOM', t('Manuel ayarlar')]].forEach(([value, label]) => mode.add(new Option(label, value)));
  mode.value = bot.mode;
  form.append(botField(t('Ayar modu'), mode));
  const custom = document.createElement('div'); custom.className = 'bot-custom-settings';
  const oversold = document.createElement('input'); oversold.type = 'number'; oversold.min = '1'; oversold.max = '49'; oversold.step = '0.5'; oversold.value = bot.rsiOversold;
  const entry = document.createElement('input'); entry.type = 'number'; entry.min = '2'; entry.max = '98'; entry.step = '0.5'; entry.value = bot.rsiEntry;
  const overbought = document.createElement('input'); overbought.type = 'number'; overbought.min = '3'; overbought.max = '99'; overbought.step = '0.5'; overbought.value = bot.rsiOverbought;
  const risk = document.createElement('input'); risk.type = 'number'; risk.min = '0.1'; risk.max = '5'; risk.step = '0.1'; risk.value = bot.riskPercent;
  custom.append(botField(t('Aşırı satım RSI'), oversold), botField(t('Alış tetik RSI'), entry), botField(t('Satış RSI'), overbought), botField(t('İşlem başına risk %'), risk));
  const options = document.createElement('div'); options.className = 'bot-settings-options';
  const emaLabel = document.createElement('label'); emaLabel.className = 'bot-ema-toggle';
  const ema = document.createElement('input'); ema.type = 'checkbox'; ema.checked = bot.ema50Enabled;
  const emaText = document.createElement('span'); emaText.textContent = t('EMA50 filtresi'); emaLabel.append(ema, emaText);
  const confirmation = document.createElement('select');
  for (let count = 1; count <= 5; count++) confirmation.add(new Option(t`${count} mum`, String(count)));
  confirmation.value = String(bot.confirmationCount);
  options.append(emaLabel, botField(t('Alış teyidi'), confirmation));
  custom.append(options);
  form.append(custom);
  const footer = document.createElement('div'); footer.className = 'bot-settings-footer';
  const saveMessage = document.createElement('span'); saveMessage.setAttribute('role', 'status');
  const save = document.createElement('button'); save.type = 'submit'; save.className = 'button button-subtle'; save.textContent = t('Ayarları kaydet');
  footer.append(saveMessage, save); form.append(footer); settings.append(form);
  const syncMode = () => {
    const isCustom = mode.value === 'CUSTOM'; custom.hidden = !isCustom;
    [oversold, entry, overbought, risk, ema, confirmation].forEach(input => { input.disabled = bot.status === 'RUNNING' || !isCustom; });
    save.disabled = bot.status === 'RUNNING';
  };
  mode.addEventListener('change', syncMode); syncMode();
  form.addEventListener('submit', async event => {
    event.preventDefault();
    const body = { mode: mode.value, rsiOversold: Number(oversold.value), rsiEntry: Number(entry.value),
      rsiOverbought: Number(overbought.value), ema50Enabled: ema.checked, confirmationCount: Number(confirmation.value), riskPercent: Number(risk.value) };
    save.disabled = true; saveMessage.textContent = t('Kaydediliyor…');
    try {
      const response = await fetch(`/api/bot/instances/${encodeURIComponent(bot.market)}/${encodeURIComponent(bot.symbol)}/settings`,
        { method: 'PUT', headers: authHeaders(true), body: JSON.stringify(body) });
      const result = await response.json().catch(() => ({}));
      if (!response.ok) throw new Error(serverText(result.message) || serverText(result.detail) || t('Ayarlar kaydedilemedi.'));
      saveMessage.textContent = t('Bu botun ayarları kaydedildi.');
      await loadBotInstances();
    } catch (error) { saveMessage.textContent = error.message; saveMessage.classList.add('error'); }
    finally { save.disabled = bot.status === 'RUNNING'; }
  });

  const message = document.createElement('p'); message.className = 'bot-instance-error';
  message.textContent = serverText(bot.error) || '';
  card.append(header, details, actions, settings, message);
  return card;
}

const BOT_MARKETS = ['BINANCE_SPOT', 'US_STOCKS'];
// Bots run independently on every market, so the bot page lists each market's watchlist
// instead of following the exchange selected on the market page.
async function loadBotInstances() {
  const requestId = ++botListRequestId;
  const responses = await Promise.allSettled(BOT_MARKETS.map(market => fetch(`/api/bot/instances?market=${encodeURIComponent(market)}`, { headers: authHeaders() })
    .then(async response => {
      const bots = await response.json().catch(() => []);
      if (!response.ok) throw new Error(serverText(bots.message) || t('Bot listesi yüklenemedi.'));
      return bots;
    })));
  if (requestId !== botListRequestId || responses.some(result => result.status === 'fulfilled' && result.value === null)) return;
  loadedBots = responses.flatMap(result => result.status === 'fulfilled' && Array.isArray(result.value) ? result.value : []);
  updateBotBulkButtons();
  const nodes = BOT_MARKETS.flatMap((market, index) => {
    const title = document.createElement('h3'); title.className = 'bot-market-group-title';
    title.textContent = isEquityMarket(market) ? 'Alpaca Paper' : 'Binance Spot';
    const result = responses[index];
    if (result.status === 'rejected') {
      const state = document.createElement('p'); state.className = 'bot-instances-state error';
      state.textContent = result.reason?.message || t('Bot listesi yüklenemedi.');
      return [title, state];
    }
    if (!result.value.length) {
      const empty = document.createElement('p'); empty.className = 'bot-instances-state';
      empty.textContent = t('Bu borsanın izleme listesinde sembol yok. Piyasa sayfasındaki + düğmesiyle sembol ekleyebilirsin.');
      return [title, empty];
    }
    return [title, ...result.value.map(createBotCard)];
  });
  $('bot-instances').replaceChildren(...nodes);
}

function updateBotBulkButtons() {
  const stopped = loadedBots.filter(bot => bot.status !== 'RUNNING').length;
  const running = loadedBots.filter(bot => bot.status === 'RUNNING').length;
  $('bots-start-all').disabled = botBulkRunning || stopped === 0;
  $('bots-stop-all').disabled = botBulkRunning || running === 0;
  $('bots-start-all').textContent = stopped ? t`Tümünü başlat (${stopped})` : t('Tümünü başlat');
  $('bots-stop-all').textContent = running ? t`Tümünü durdur (${running})` : t('Tümünü durdur');
}
// Starts or stops every bot one by one through the same per-bot endpoints, so LIVE
// confirmation and open-order checks still apply to each bot.
async function runBotsInBulk(start) {
  if (botBulkRunning) return;
  const targets = loadedBots.filter(bot => start ? bot.status !== 'RUNNING' : bot.status === 'RUNNING');
  if (!targets.length) return;
  const live = start && dashboard?.binanceEnvironment === 'LIVE' && targets.some(bot => bot.market === 'BINANCE_SPOT');
  const names = targets.map(bot => bot.symbol).join(', ');
  const prompt = start
    ? t`${targets.length} bot başlatılacak: ${names}.${live ? t('\nCANLI Binance botları gerçek emir gönderebilir.') : ''}\nDevam edilsin mi?`
    : t`${targets.length} bot durdurulacak: ${names}.\nAçık pozisyonu olan botlar durdurulmaz. Devam edilsin mi?`;
  if (!window.confirm(prompt)) return;
  const status = $('bot-bulk-message');
  status.classList.remove('error'); status.textContent = start ? t('Botlar başlatılıyor…') : t('Botlar durduruluyor…');
  botBulkRunning = true; updateBotBulkButtons();
  let done = 0; const failures = [];
  try {
    for (const bot of targets) {
      const response = await fetch(`/api/bot/instances/${encodeURIComponent(bot.market)}/${encodeURIComponent(bot.symbol)}/${start ? 'start' : 'stop'}`,
        { method: 'POST', headers: authHeaders(true), body: JSON.stringify({ confirmLiveTrading: start && bot.market === 'BINANCE_SPOT' && live }) })
        .catch(() => null);
      const result = response ? await response.json().catch(() => ({})) : {};
      if (response?.ok) { done++; continue; }
      const reason = response ? (serverText(result.message) || serverText(result.detail) || `HTTP ${response.status}`) : t('Sunucuya ulaşılamadı');
      failures.push(`${bot.symbol}: ${reason}`);
    }
    const verb = start ? t('başlatıldı') : t('durduruldu');
    status.textContent = failures.length ? t`${done} bot ${verb}. Yapılamayanlar — ${failures.join(' · ')}` : t`${done} bot ${verb}.`;
    status.classList.toggle('error', failures.length > 0);
  } finally {
    botBulkRunning = false;
    await loadBotInstances();
    updateBotBulkButtons();
  }
}
$('bots-start-all').addEventListener('click', () => runBotsInBulk(true));
$('bots-stop-all').addEventListener('click', () => runBotsInBulk(false));

// The timed refresh rebuilds every card, which would close an open settings panel and drop what was typed.
function botEditing() {
  const list = $('bot-instances');
  return Boolean(list.querySelector('details[open]')) || (list.contains(document.activeElement) && document.activeElement.matches('input, select'));
}
function refreshBotPage() {
  if (document.querySelector('.main-area')?.dataset.currentPage !== 'bot') return;
  if (!botEditing()) loadBotInstances();
  loadBotLimits();
}

let botEntriesPaused = false;
let botLimitsEdited = false;
let botLimitsChange = 0;
function renderBotLimits(view) {
  botEntriesPaused = view.entriesPaused;
  $('bot-limits-state').textContent = botEntriesPaused
    ? t('Acil durdurma açık. Açık pozisyonlar stop ve hedefle yönetilmeye devam ediyor.') : t('Yeni alımlar açık');
  $('bot-limits-state').classList.toggle('paused', botEntriesPaused);
  $('bot-pause').textContent = botEntriesPaused ? t('Alımları yeniden aç') : t('Acil durdur');
  $('bot-pause').classList.toggle('button-danger', !botEntriesPaused);
  if (!botLimitsEdited) {
    $('limit-daily-loss').value = view.dailyLossPercent ?? '';
    $('limit-daily-entries').value = view.dailyMaxEntries ?? '';
    $('limit-position').value = view.maxPositionPercent ?? '';
  }
  // Enabled only once the stored values are shown, so saving can never clear limits the user did not see.
  $('bot-limits-fields').disabled = false;
  $('bot-limits-markets').replaceChildren(...view.markets.map(status => {
    const item = document.createElement('li');
    const loss = status.lossPercent === null ? '—' : t`%${money(status.lossPercent)}`;
    item.textContent = t`${isEquityMarket(status.market) ? t('Hisse') : 'Binance'} · bugün ${status.entriesToday} alım · zarar ${loss}`;
    if (status.blockReason && !view.entriesPaused) {
      const reason = document.createElement('span'); reason.className = 'blocked'; reason.textContent = ` · ${serverText(status.blockReason)}`;
      item.append(reason);
    }
    return item;
  }));
}
async function requestBotLimits(path = '', method = 'GET', body) {
  const response = await fetch(`/api/bot/limits${path}`, { method, headers: authHeaders(body !== undefined),
    body: body === undefined ? undefined : JSON.stringify(body) }).catch(() => null);
  if (!response) throw new Error(t('Sunucuya ulaşılamadı.'));
  const result = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(serverText(result.message) || serverText(result.detail) || t('İşlem yapılamadı.'));
  return result;
}
function showBotLimitsMessage(text, error = false) {
  $('bot-limits-message').textContent = text; $('bot-limits-message').classList.toggle('error', error);
}
async function loadBotLimits() {
  const change = botLimitsChange;
  try {
    const view = await requestBotLimits();
    // A pause or save that happened meanwhile already drew a newer state.
    if (view && change === botLimitsChange) renderBotLimits(view);
  } catch (error) {
    if ($('bot-limits-fields').disabled) $('bot-limits-state').textContent = t`Limitler yüklenemedi: ${error.message}`;
  }
}
$('bot-limits-form').addEventListener('input', () => { botLimitsEdited = true; });
$('bot-limits-form').addEventListener('submit', async event => {
  event.preventDefault();
  const value = id => $(id).value === '' ? null : Number($(id).value);
  const body = { dailyLossPercent: value('limit-daily-loss'), dailyMaxEntries: value('limit-daily-entries'), maxPositionPercent: value('limit-position') };
  $('bot-limits-fields').disabled = true; showBotLimitsMessage(t('Kaydediliyor…'));
  botLimitsChange++;
  try {
    const view = await requestBotLimits('', 'PUT', body);
    if (!view) return;
    botLimitsEdited = false; renderBotLimits(view); showBotLimitsMessage(t('Limitler kaydedildi.'));
  } catch (error) { showBotLimitsMessage(error.message, true); }
  finally { $('bot-limits-fields').disabled = false; }
});
$('bot-pause').addEventListener('click', async () => {
  const resume = botEntriesPaused;
  if (resume && !window.confirm(t('Botlar yeniden alım yapabilecek. Devam edilsin mi?'))) return;
  $('bot-pause').disabled = true;
  botLimitsChange++;
  try {
    const view = await requestBotLimits(resume ? '/resume' : '/pause', 'POST');
    if (view) { renderBotLimits(view); showBotLimitsMessage(resume ? t('Yeni alımlar açıldı.') : t('Yeni alımlar durduruldu.')); }
  } catch (error) { showBotLimitsMessage(`${resume ? t('Alımlar açılamadı') : t('Acil durdurma yapılamadı')}: ${error.message}`, true); }
  finally { $('bot-pause').disabled = false; }
});

const pageLabels = { market: t('Spot işlem'), portfolio: t('Portföy'), bot: t('RSI botu'), orders: t('İşlem geçmişi') };
function navigateToPage(page) {
  if (!pageLabels[page]) return;
  document.querySelectorAll('[data-app-page]').forEach(region => region.classList.toggle('hidden', region.dataset.appPage !== page));
  document.querySelectorAll('.nav-link[data-page]').forEach(button => {
    const active = button.dataset.page === page;
    button.classList.toggle('current', active);
    if (active) button.setAttribute('aria-current', 'page'); else button.removeAttribute('aria-current');
  });
  const contentGrid = document.querySelector('.page-content-grid');
  contentGrid.classList.toggle('page-single', page === 'bot');
  $('breadcrumb-page').textContent = pageLabels[page];
  document.querySelector('.main-area').dataset.currentPage = page;
  if (page === 'market') requestAnimationFrame(drawChart);
  if (page === 'orders') fetchOrderHistory();
  if (page === 'bot') { loadBotInstances(); loadBotLimits(); }
  if (page === 'portfolio') loadAlpacaHoldings();
}
function renderCommandResults(query = '') {
  const results = $('command-results');
  const normalized = query.trim().toLocaleLowerCase(locale);
  const filtered = commandItems.filter(item => `${item.label} ${item.hint}`.toLocaleLowerCase(locale).includes(normalized));
  commandSelection = Math.min(commandSelection, Math.max(filtered.length - 1, 0));
  results.replaceChildren(...filtered.map((item, index) => {
    const button = document.createElement('button');
    button.type = 'button'; button.className = 'command-option'; button.setAttribute('role', 'option');
    button.setAttribute('aria-selected', String(index === commandSelection));
    const label = document.createElement('span'); label.className = 'command-option-label'; label.textContent = item.label;
    const hint = document.createElement('small'); hint.textContent = item.hint;
    button.append(label, hint);
    if (item.key) { const key = document.createElement('kbd'); key.textContent = item.key; button.append(key); }
    button.addEventListener('mouseenter', () => { commandSelection = index; updateCommandSelection(); });
    button.addEventListener('click', () => runCommand(item));
    return button;
  }));
  if (!filtered.length) {
    const empty = document.createElement('p'); empty.className = 'command-empty'; empty.textContent = t('Komut bulunamadı.'); results.replaceChildren(empty);
  }
}
function updateCommandSelection() {
  const options = [...$('command-results').querySelectorAll('.command-option')];
  options.forEach((option, index) => option.setAttribute('aria-selected', String(index === commandSelection)));
  options[commandSelection]?.scrollIntoView({ block: 'nearest' });
}
function runCommand(item) {
  $('command-menu').classList.add('hidden'); $('command-trigger').setAttribute('aria-expanded', 'false');
  if (item.page) navigateToPage(item.page); else item.action?.();
}
function closeCommandMenu() {
  $('command-menu').classList.add('hidden'); $('command-trigger').setAttribute('aria-expanded', 'false');
  $('command-trigger').focus();
}
function openCommandMenu() {
  $('command-menu').classList.remove('hidden');
  $('command-trigger').setAttribute('aria-expanded', 'true');
  $('command-search').value = '';
  commandSelection = 0;
  renderCommandResults();
  requestAnimationFrame(() => $('command-search').focus());
}
function showToast(message, actionLabel, action) {
  const toast = $('app-toast');
  $('app-toast-message').textContent = message;
  const button = $('app-toast-action');
  button.hidden = !action;
  button.textContent = actionLabel || '';
  button.onclick = action || null;
  toast.classList.add('visible');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove('visible'), action ? 7000 : 3500);
}
// The dialog lists the watchlist of the market chosen in the dialog, not the one active on the page.
// Every search result stays visible; one already in its market's list keeps a faded, disabled "Ekle"
// button, and a symbol removed a moment ago becomes addable again without searching anew.
function refreshSymbolSearchButtons() {
  document.querySelectorAll('#symbol-search-results [data-search-symbol]').forEach(button => {
    const list = watchlistByMarket[button.dataset.searchMarket] || [];
    const exists = list.some(current => current.symbol === button.dataset.searchSymbol);
    button.textContent = t('Ekle');
    button.disabled = exists || list.length >= 20;
    button.title = exists ? t('Zaten izleme listende') : (list.length >= 20 ? t('Liste dolu (20/20)') : '');
    button.closest('.symbol-search-result')?.classList.toggle('in-list', exists);
  });
}
function renderDialogWatchlist() {
  const items = watchlistByMarket[watchlistDialogMarket] || [];
  $('watchlist-modal-current').replaceChildren(...items.map(item => watchlistRow(item, true)));
  $('watchlist-message').textContent = watchlistLoaded.has(watchlistDialogMarket)
    ? t`${items.length}/20 ${isEquityMarket(watchlistDialogMarket) ? t('hisse') : t('parite')} izleniyor.` : '';
  refreshSymbolSearchButtons();
}
function openWatchlistModal() {
  watchlistDialogMarket = selectedMarket;
  setWatchlistDialogMarket(watchlistDialogMarket);
  $('watchlist-modal').classList.remove('hidden');
  $('symbol-search').focus();
}
function setWatchlistDialogMarket(market) {
  watchlistDialogMarket = market;
  renderDialogWatchlist();
  if (!watchlistLoaded.has(market)) preloadWatchlist(market).then(() => { if (watchlistDialogMarket === market) renderDialogWatchlist(); });
  document.querySelectorAll('[data-watchlist-market]').forEach(button => button.classList.toggle('active', button.dataset.watchlistMarket === market));
  const equity = isEquityMarket(market);
  $('watchlist-modal-description').textContent = equity
    ? t('Alpaca Paper hesabında işlem gören ABD hisselerini ara ve listene ekle.')
    : t('Binance Spot’ta işlem gören coinleri ve pariteleri ara.');
  $('symbol-search-label').textContent = equity ? t('Şirket adı veya sembol ara') : t('Coin veya parite ara');
  $('symbol-search').placeholder = equity ? t('Örn. Apple veya AAPL') : t('Örn. ETH, ETHBTC veya EUR');
  $('symbol-search').value = '';
  $('symbol-search-results').replaceChildren();
  searchMarketSymbols('');
}
function symbolSearchHint(text) {
  const hint = document.createElement('p'); hint.className = 'symbol-search-hint'; hint.textContent = text; return hint;
}
async function fetchSymbolMatches(market, query) {
  const endpoint = isEquityMarket(market) ? '/api/market/us-stocks/symbols' : '/api/market/symbols';
  const response = await fetch(`${endpoint}?q=${encodeURIComponent(query)}&limit=30`, { headers: authHeaders() });
  const payload = await response.json().catch(() => null);
  if (!response.ok || !Array.isArray(payload)) {
    throw new Error(serverText(payload?.message) || serverText(payload?.detail) || payload?.title
      || (isEquityMarket(market) ? t('Alpaca hisse verileri alınamadı.') : t('Binance pariteleri alınamadı.')));
  }
  return payload.filter(item => item && item.symbol);
}
function symbolSearchRow(item, market) {
  const row = document.createElement('div'); row.className = 'symbol-search-result';
  const copy = document.createElement('span');
  copy.textContent = isEquityMarket(market)
    ? [item.symbol, item.name, item.exchange].filter(Boolean).join(' · ')
    : (item.baseAsset && item.quoteAsset ? `${item.baseAsset} / ${item.quoteAsset}` : item.symbol);
  copy.title = copy.textContent;
  const button = document.createElement('button'); button.type = 'button'; button.className = 'button button-subtle';
  button.dataset.searchSymbol = item.symbol; button.dataset.searchMarket = market;
  button.addEventListener('click', async () => {
    button.disabled = true;
    await addWatchlistSymbol(item.symbol, market);
    refreshSymbolSearchButtons();
  });
  row.append(copy, button); return row;
}
async function searchMarketSymbols(query) {
  const results = $('symbol-search-results');
  const requestId = ++symbolSearchRequest;
  const market = watchlistDialogMarket;
  const normalizedQuery = query.trim().toLocaleUpperCase('en-US');
  if (!normalizedQuery) {
    results.replaceChildren(symbolSearchHint(isEquityMarket(market) ? t('ABD şirketinin adını veya sembolünü yaz.') : t('Eklemek istediğin coin adını veya sembolünü yaz.')));
    return;
  }
  // A response is used only if it still answers the latest search on the same tab.
  const stale = () => requestId !== symbolSearchRequest || market !== watchlistDialogMarket;
  results.replaceChildren(symbolSearchHint(t('Aranıyor…')));
  try {
    const matches = await fetchSymbolMatches(market, normalizedQuery);
    if (matches === null || stale()) return;
    if (matches.length) {
      results.replaceChildren(...matches.map(item => symbolSearchRow(item, market)));
      refreshSymbolSearchButtons();
      return;
    }
    if (isEquityMarket(market)) { results.replaceChildren(symbolSearchHint(t('İşlem gören ABD hissesi bulunamadı.'))); return; }
    // No coin matched: company names such as "apple" live in the stock catalog, so look there too.
    let stocks = [];
    try { stocks = await fetchSymbolMatches('US_STOCKS', normalizedQuery) || []; } catch { stocks = []; }
    if (stale()) return;
    if (!stocks.length) { results.replaceChildren(symbolSearchHint(t('Eşleşen coin, parite ya da hisse bulunamadı.'))); return; }
    results.replaceChildren(symbolSearchHint(t('Binance’te eşleşme yok. Alpaca hisseleri:')), ...stocks.map(item => symbolSearchRow(item, 'US_STOCKS')));
    refreshSymbolSearchButtons();
  } catch (error) {
    if (stale()) return;
    results.replaceChildren(symbolSearchHint(error.message || t('Arama tamamlanamadı.')));
  }
}
async function addWatchlistSymbol(symbol, market = watchlistDialogMarket) {
  try {
    const response = await fetch('/api/user/watchlist', {
      method: 'POST', headers: authHeaders(true), body: JSON.stringify({ symbol, market })
    });
    const payload = await response.json().catch(() => []);
    if (!response.ok) throw new Error(serverText(payload.message) || serverText(payload.detail) || t('Parite eklenemedi.'));
    if (market !== selectedMarket) {
      setActiveExchange(market);
      selectedSymbol = symbol;
      persistSelectedSymbol(market, symbol);
      resetChartForSelection();
      watchlistByMarket[market] = Array.isArray(payload) ? payload : [];
      watchlistLoaded.add(market);
      setRailGroupOpen(market, true);
      renderWatchlist();
      $('watchlist-message').textContent = t`${symbol} izleme listene eklendi.`;
      await Promise.all([fetchCandles(), fetchWatchlistPrices()]);
      if (document.querySelector('.main-area')?.dataset.currentPage === 'bot') await loadBotInstances();
      return;
    }
    watchlistByMarket[market] = Array.isArray(payload) ? payload : (watchlistByMarket[market] || []);
    selectedSymbol = symbol;
    if (dashboard) renderPortfolio(dashboard);
    persistSelectedSymbol(market, symbol);
    renderWatchlist(); $('watchlist-message').textContent = t`${symbol} izleme listene eklendi.`;
    candles = candlesBySymbol[candleCacheKey(symbol)] || [];
    $('chart-empty').textContent = t('Mum verisi yükleniyor…');
    drawChart();
    searchMarketSymbols($('symbol-search').value.trim());
    await Promise.all([fetchCandles(), fetchWatchlistPrices()]);
    if (document.querySelector('.main-area')?.dataset.currentPage === 'bot') await loadBotInstances();
  } catch (error) { $('watchlist-message').textContent = error.message || t('Parite eklenemedi.'); }
}
async function removeWatchlistSymbol(symbol, market = selectedMarket) {
  const appliesToCurrentMarket = market === selectedMarket;
  const previousWatchlist = [...(watchlistByMarket[market] || [])];
  const previousSelectedSymbol = selectedSymbol;
  if (appliesToCurrentMarket) {
    watchlistByMarket[market] = (watchlistByMarket[market] || []).filter(item => item.symbol !== symbol);
    if (selectedSymbol === symbol) selectedSymbol = (watchlistByMarket[market] || [])[0]?.symbol || '';
    renderWatchlist();
    if (dashboard) renderPortfolio(dashboard);
  }
  try {
    const response = await fetch(`/api/user/watchlist/${encodeURIComponent(symbol)}?market=${encodeURIComponent(market)}`, { method: 'DELETE', headers: authHeaders() });
    const payload = await response.json().catch(() => []);
    if (!response.ok) throw new Error(serverText(payload.message) || serverText(payload.detail) || t('Parite kaldırılamadı.'));
    if (market !== selectedMarket && Array.isArray(payload)) { watchlistByMarket[market] = payload; renderRailLists(); renderDialogWatchlist(); }
    if (market === selectedMarket) {
      if (Array.isArray(payload)) watchlistByMarket[market] = payload;
      const current = watchlistByMarket[market] || [];
      if (!current.some(item => item.symbol === selectedSymbol)) selectedSymbol = current[0]?.symbol || '';
      persistSelectedSymbol(market, selectedSymbol);
      if (dashboard) renderPortfolio(dashboard);
      renderWatchlist();
      delete watchlistPricesByMarket[market][symbol]; delete candlesBySymbol[candleCacheKey(symbol, market)];
      candles = selectedSymbol ? (candlesBySymbol[candleCacheKey(selectedSymbol)] || []) : [];
      $('chart-empty').textContent = selectedSymbol ? t('Mum verisi yükleniyor…') : t('İzleme listene bir varlık ekle.');
      drawChart();
      await Promise.all([fetchCandles(), fetchWatchlistPrices()]);
      if (document.querySelector('.main-area')?.dataset.currentPage === 'bot') await loadBotInstances();
    }
    $('watchlist-message').textContent = t`${symbol} izleme listesinden çıkarıldı.`;
    showToast(t`${symbol} izleme listesinden çıkarıldı.`, t('Geri al'), async () => {
      try {
        const undoResponse = await fetch('/api/user/watchlist', {
          method: 'POST', headers: authHeaders(true), body: JSON.stringify({ symbol, market })
        });
        const restored = await undoResponse.json().catch(() => []);
        if (!undoResponse.ok) throw new Error(t('Varlık yeniden eklenemedi.'));
        if (market === selectedMarket) {
          watchlistByMarket[market] = restored; selectedSymbol = symbol;
          persistSelectedSymbol(market, symbol);
          renderWatchlist(); if (dashboard) renderPortfolio(dashboard);
          await Promise.all([fetchWatchlistPrices(), fetchCandles()]);
          if (document.querySelector('.main-area')?.dataset.currentPage === 'bot') await loadBotInstances();
        } else if (Array.isArray(restored)) {
          watchlistByMarket[market] = restored; renderRailLists(); renderDialogWatchlist();
        }
        $('app-toast').classList.remove('visible');
        showToast(t`${symbol} izleme listene eklendi.`);
      } catch (error) { showToast(error.message || t('Geri alma başarısız.')); }
    });
  } catch (error) {
    if (appliesToCurrentMarket && market === selectedMarket) {
      watchlistByMarket[market] = previousWatchlist; selectedSymbol = previousSelectedSymbol;
      renderWatchlist(); if (dashboard) renderPortfolio(dashboard);
      candles = candlesBySymbol[candleCacheKey(selectedSymbol)] || candles;
    }
    const message = error.message || t('Parite kaldırılamadı.');
    $('watchlist-message').textContent = message;
    $('market-status').textContent = message;
  }
}
function renderOrders(orders = []) {
  const body = $('orders-body');
  $('orders-count').textContent = ordersHaveMore
    ? t`${orders.length} emir gösteriliyor · daha eskileri var`
    : t`${orders.length} eşleşen emir`;
  $('orders-load-more').hidden = !ordersHaveMore;
  if (!orders.length) {
    const row = document.createElement('tr'); const cell = document.createElement('td');
    const filtered = $('orders-date-from').value || $('orders-date-to').value || $('orders-performed-by').value !== 'ALL';
    cell.colSpan = 7; cell.className = 'table-empty';
    cell.textContent = filtered ? t('Seçili filtrelere uygun emir bulunamadı.')
      : ordersClearedAt() ? t('Geçmiş temizlendikten sonra yeni emir yok.') : t('Henüz işlem bulunmuyor.');
    row.append(cell); body.replaceChildren(row); return;
  }
  body.replaceChildren(...orders.map(order => {
    const row = document.createElement('tr');
    const side = document.createElement('td'); const sideBadge = document.createElement('span');
    sideBadge.className = `side-badge ${order.side === 'BUY' ? 'buy' : 'sell'}`;
    sideBadge.textContent = order.side === 'BUY' ? t('AL') : t('SAT'); side.append(sideBadge); row.append(side);
    const values = [order.symbol || 'BTCUSDT', order.price ? formatPrice(order.price) : '—',
      order.quantity ? money(order.quantity, 6) : '—', order.performedBy === 'USER' ? t('Manuel') : 'Bot',
      order.status || t('Beklemede'), order.createdAt ? new Date(order.createdAt).toLocaleString(locale, { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' }) : '—'];
    values.forEach((value, index) => {
      const cell = document.createElement('td'); cell.textContent = String(value);
      if (index === 4) { const badge = document.createElement('span'); badge.className = 'status-badge'; badge.textContent = String(value); cell.replaceChildren(badge); }
      row.append(cell);
    });
    return row;
  }));
}
// "Geçmişi temizle" hides orders up to that moment in this browser; nothing is deleted on the server.
// The cut-off is the server timestamp of the newest order seen when clearing (sent as the exclusive
// `after` bound), so a client clock that runs ahead cannot hide orders placed after the clear.
function ordersClearState() {
  let raw = '';
  try { raw = localStorage.getItem('ordersClearedAt') || ''; } catch { return null; }
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed.at === 'string') return { at: parsed.at, after: typeof parsed.after === 'string' ? parsed.after : '' };
  } catch { /* legacy value: a bare ISO time from the client clock */ }
  return { at: raw, after: '' };
}
function ordersClearedAt() { return ordersClearState()?.at || ''; }
function setOrdersClearState(state) {
  try {
    if (state) localStorage.setItem('ordersClearedAt', JSON.stringify(state));
    else localStorage.removeItem('ordersClearedAt');
  } catch { /* per-browser convenience */ }
}
function renderOrdersClearedNote() {
  const clearedAt = ordersClearedAt();
  $('orders-cleared-note').hidden = !clearedAt;
  if (clearedAt) $('orders-cleared-text').textContent = t`${new Date(clearedAt).toLocaleString(locale, { day: '2-digit', month: 'long', hour: '2-digit', minute: '2-digit' })} öncesindeki emirler gizli.`;
}
async function clearOrderHistoryView() {
  const previous = ordersClearState();
  $('orders-filter-form').reset();
  let newest = '';
  try {
    const query = new URLSearchParams();
    if (previous?.after) query.set('after', previous.after);
    const response = await fetch(`/api/bot/orders${query.size ? `?${query}` : ''}`, { headers: authHeaders() });
    if (!response.ok) throw new Error();
    const orders = await response.json();
    newest = Array.isArray(orders) && orders.length ? orders[0].createdAt || '' : '';
  } catch { showToast(t('İşlem geçmişi temizlenemedi. Bağlantını kontrol et.')); return; }
  setOrdersClearState({ at: new Date().toISOString(), after: newest || previous?.after || '' });
  await fetchOrderHistory();
  showToast(t('İşlem geçmişi görünümden temizlendi.'), t('Geri al'), () => { setOrdersClearState(previous); $('app-toast').classList.remove('visible'); fetchOrderHistory(); });
}
function localDateStart(value) {
  const [year, month, day] = value.split('-').map(Number);
  return new Date(year, month - 1, day).toISOString();
}
function localDateEndExclusive(value) {
  const [year, month, day] = value.split('-').map(Number);
  return new Date(year, month - 1, day + 1).toISOString();
}
let orderHistoryRequest = 0;
const ORDER_HISTORY_LIMIT = 200;
// Orders shown so far (newest first) and whether the server has older ones beyond them.
let loadedOrders = [];
let ordersHaveMore = false;
const orderKey = order => `${order.createdAt}|${order.symbol}|${order.side}|${order.orderId ?? ''}`;
async function fetchOrderHistory({ silent = false } = {}) {
  const requestId = ++orderHistoryRequest;
  const from = $('orders-date-from').value;
  const to = $('orders-date-to').value;
  if (from && to && from > to) {
    $('orders-count').textContent = t('Tarih aralığını kontrol et');
    const row = document.createElement('tr'); const cell = document.createElement('td');
    cell.colSpan = 7; cell.className = 'table-empty'; cell.textContent = t('Başlangıç tarihi bitiş tarihinden sonra olamaz.');
    row.append(cell); $('orders-body').replaceChildren(row); return;
  }
  const query = orderHistoryQuery();
  renderOrdersClearedNote();
  if (!silent) {
    $('orders-count').textContent = t('Emirler yükleniyor…');
    const row = document.createElement('tr'); const cell = document.createElement('td');
    cell.colSpan = 7; cell.className = 'table-empty'; cell.textContent = t('Emirler yükleniyor…');
    row.append(cell); $('orders-body').replaceChildren(row);
  }
  try {
    const response = await fetch(`/api/bot/orders${query.size ? `?${query}` : ''}`, { headers: authHeaders() });
    const payload = await response.json().catch(() => ({}));
    if (requestId !== orderHistoryRequest) return;
    if (!response.ok) {
      const message = serverText(payload.message) || serverText(payload.detail) || (response.status === 404
        ? t('İşlem geçmişi API’si bulunamadı (HTTP 404). Java backend’i yeniden başlat.')
        : t`İşlem geçmişi alınamadı (HTTP ${response.status}).`);
      throw new Error(message);
    }
    const page = Array.isArray(payload) ? payload : [];
    if (silent && loadedOrders.length > page.length) {
      // A background refresh must not drop the older pages the user already loaded:
      // take the fresh first page and keep the loaded orders that are older than it.
      const oldest = page.at(-1)?.createdAt;
      const fresh = new Set(page.map(orderKey));
      loadedOrders = [...page, ...loadedOrders.filter(order => !fresh.has(orderKey(order)) && (!oldest || order.createdAt < oldest))];
    } else {
      loadedOrders = page;
      ordersHaveMore = page.length >= ORDER_HISTORY_LIMIT;
    }
    renderOrders(loadedOrders);
  } catch (error) {
    if (requestId !== orderHistoryRequest || silent) return;
    const message = error instanceof TypeError
      ? t('Backend bağlantısı kurulamadı. Java uygulamasının çalıştığını kontrol et.')
      : error.message || t('İşlem geçmişi yüklenemedi.');
    $('orders-count').textContent = t('Geçmiş yüklenemedi');
    $('orders-load-more').hidden = true;
    const errorRow = document.createElement('tr'); const errorCell = document.createElement('td');
    errorCell.colSpan = 7; errorCell.className = 'table-empty'; errorCell.textContent = message;
    errorRow.append(errorCell); $('orders-body').replaceChildren(errorRow);
  }
}
function orderHistoryQuery() {
  const from = $('orders-date-from').value;
  const to = $('orders-date-to').value;
  const query = new URLSearchParams();
  if (from) query.set('from', localDateStart(from));
  if (to) query.set('to', localDateEndExclusive(to));
  if ($('orders-performed-by').value !== 'ALL') query.set('performedBy', $('orders-performed-by').value);
  query.set('limit', String(ORDER_HISTORY_LIMIT));
  const clearState = ordersClearState();
  if (clearState?.after) query.set('after', clearState.after);
  else if (clearState?.at && (!query.get('from') || query.get('from') < clearState.at)) query.set('from', clearState.at);
  return query;
}
// Older page: same filters, ending just before the oldest order already shown.
async function loadMoreOrders() {
  const oldest = loadedOrders.at(-1)?.createdAt;
  if (!oldest) return;
  const button = $('orders-load-more'); button.disabled = true; button.textContent = t('Yükleniyor…');
  const requestId = orderHistoryRequest;
  try {
    const query = orderHistoryQuery();
    query.set('to', oldest);
    const response = await fetch(`/api/bot/orders?${query}`, { headers: authHeaders() });
    const page = await response.json().catch(() => []);
    if (requestId !== orderHistoryRequest) return; // filters changed meanwhile
    if (!response.ok || !Array.isArray(page)) throw new Error(serverText(page.message) || t('Eski emirler alınamadı.'));
    const known = new Set(loadedOrders.map(orderKey));
    loadedOrders = [...loadedOrders, ...page.filter(order => !known.has(orderKey(order)))];
    ordersHaveMore = page.length >= ORDER_HISTORY_LIMIT;
    renderOrders(loadedOrders);
  } catch (error) { showToast(error.message || t('Eski emirler alınamadı.')); }
  finally { button.disabled = false; button.textContent = t('Daha eski emirleri yükle'); }
}
// Chart colours come from the CSS tokens so the canvas follows the design system.
function chartToken(name) { return getComputedStyle(document.documentElement).getPropertyValue(name).trim(); }
function drawChart() {
  const canvas = $('price-chart'); const rect = canvas.getBoundingClientRect();
  const colors = { grid: chartToken('--grid'), axis: chartToken('--faint'), up: chartToken('--candle-up'), down: chartToken('--candle-down'),
    cursor: chartToken('--muted'), last: chartToken('--accent'), lastInk: chartToken('--ground') };
  if (rect.width < 10 || rect.height < 10) return;
  const dpr = window.devicePixelRatio || 1;
  canvas.width = Math.round(rect.width * dpr); canvas.height = Math.round(rect.height * dpr);
  const ctx = canvas.getContext('2d'); ctx.scale(dpr, dpr); ctx.clearRect(0, 0, rect.width, rect.height);
  const visible = candles.slice(-rangeMinutes);
  $('chart-empty').classList.toggle('hidden', visible.length > 0);
  if (!visible.length) return;
  const pad = { left: 8, right: 57, top: 16, bottom: 17 };
  const w = rect.width - pad.left - pad.right, h = rect.height - pad.top - pad.bottom;
  const low = Math.min(...visible.map(c => c.low)); const high = Math.max(...visible.map(c => c.high));
  // A pair that barely moves (USDT/TRY ticks 0.01 on ~50) would otherwise stretch one tick over the
  // whole height; keep at least 0.25% of the price on screen so small moves look small.
  const spread = Math.max(high - low, high * 0.0025); const mid = (high + low) / 2;
  const min = Math.min(low, mid - spread / 2) - spread * 0.08; const max = Math.max(high, mid + spread / 2) + spread * 0.08;
  // Axis labels get enough decimals that neighbouring grid lines never print the same number.
  const gridStep = (max - min) / 4;
  const axisDigits = value => Math.max(priceDigits(value), Math.min(8, Math.ceil(-Math.log10(gridStep))));
  const y = value => pad.top + (max - value) / (max - min) * h;
  ctx.font = `12px ${chartToken('--font')}`; ctx.textBaseline = 'middle';
  for (let i = 0; i <= 4; i++) {
    const gy = pad.top + h * i / 4; const value = max - (max - min) * i / 4;
    ctx.strokeStyle = colors.grid; ctx.lineWidth = 1; ctx.beginPath(); ctx.moveTo(pad.left, gy); ctx.lineTo(rect.width - 1, gy); ctx.stroke();
    ctx.fillStyle = colors.axis; ctx.fillText((value >= 1000 && !isEquityMarket() && gridStep >= 1 ? money(value, 0) : money(value, axisDigits(value))), rect.width - pad.right + 8, gy);
  }
  const step = w / visible.length; const bodyWidth = Math.max(2, Math.min(8, step * 0.62));
  // When the whole window moves less than 0.1% (a stablecoin pair ticking 0.01 back and forth),
  // candles collapse into a row of one-tick "T" shapes; a close-price line reads far better.
  const lineMode = high - low < high * 0.001;
  if (lineMode) {
    const points = visible.map((candle, i) => [pad.left + i * step + step / 2, y(candle.close)]);
    const fill = ctx.createLinearGradient(0, pad.top, 0, pad.top + h);
    fill.addColorStop(0, colors.last); fill.addColorStop(1, 'transparent');
    ctx.save(); ctx.globalAlpha = .14; ctx.fillStyle = fill; ctx.beginPath();
    ctx.moveTo(points[0][0], pad.top + h); points.forEach(([px, py]) => ctx.lineTo(px, py)); ctx.lineTo(points.at(-1)[0], pad.top + h);
    ctx.closePath(); ctx.fill(); ctx.restore();
    ctx.strokeStyle = colors.last; ctx.lineWidth = 1.75; ctx.lineJoin = 'round'; ctx.beginPath();
    points.forEach(([px, py], i) => (i ? ctx.lineTo(px, py) : ctx.moveTo(px, py))); ctx.stroke();
  }
  if (!lineMode) visible.forEach((candle, i) => {
    const x = pad.left + i * step + step / 2; const up = candle.close >= candle.open; const color = up ? colors.up : colors.down;
    ctx.strokeStyle = color; ctx.fillStyle = color; ctx.lineWidth = 1;
    ctx.beginPath(); ctx.moveTo(x, y(candle.high)); ctx.lineTo(x, y(candle.low)); ctx.stroke();
    const top = Math.min(y(candle.open), y(candle.close)); const height = Math.max(1.5, Math.abs(y(candle.open) - y(candle.close)));
    ctx.fillRect(x - bodyWidth / 2, top, bodyWidth, height);
  });
  if (hoverPoint && hoverPoint.x >= pad.left && hoverPoint.x <= pad.left + w) {
    const index = Math.min(visible.length - 1, Math.max(0, Math.floor((hoverPoint.x - pad.left) / step)));
    const candle = visible[index]; const x = pad.left + index * step + step / 2;
    ctx.save(); ctx.strokeStyle = colors.cursor; ctx.lineWidth = 1; ctx.setLineDash([3, 4]);
    ctx.beginPath(); ctx.moveTo(x, pad.top); ctx.lineTo(x, rect.height - pad.bottom); ctx.stroke(); ctx.restore();
    const tooltip = $('chart-tooltip');
    const date = new Date(candle.time * 1000).toLocaleString(locale, { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' });
    tooltip.textContent = date + t('\nAçılış  ') + formatPrice(candle.open) + t('\nYüksek  ') + formatPrice(candle.high) + t('\nDüşük    ') + formatPrice(candle.low) + t('\nKapanış ') + formatPrice(candle.close) + t('\nHacim   ') + money(candle.volume, 4) + ' ' + selectedPair().baseAsset;
    tooltip.style.display = 'block';
    tooltip.style.left = Math.min(Math.max(6, hoverPoint.x + 14), rect.width - 190) + 'px';
    tooltip.style.top = Math.min(Math.max(6, hoverPoint.y + 14), rect.height - 145) + 'px';
    tooltip.setAttribute('aria-label', tooltip.textContent.replaceAll('\n', ', '));
  } else {
    $('chart-tooltip').style.display = 'none';
  }
  const latest = visible[visible.length - 1]; const lastY = y(latest.close);
  ctx.setLineDash([3, 4]); ctx.strokeStyle = colors.last; ctx.globalAlpha = .75; ctx.beginPath(); ctx.moveTo(pad.left, lastY); ctx.lineTo(rect.width - pad.right, lastY); ctx.stroke(); ctx.globalAlpha = 1; ctx.setLineDash([]);
  ctx.fillStyle = colors.last; ctx.fillRect(rect.width - pad.right + 2, lastY - 9, pad.right - 4, 18);
  ctx.fillStyle = colors.lastInk; ctx.fillText(latest.close >= 1000 && !isEquityMarket() ? money(latest.close, 0) : formatPrice(latest.close), rect.width - pad.right + 6, lastY);
  $('chart-start').textContent = new Date(visible[0].time * 1000).toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit' });
  $('chart-end').textContent = new Date(latest.time * 1000).toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit' });
}
async function requestCandles(symbol, market = selectedMarket) {
  try {
    const endpoint = isEquityMarket(market) ? `/api/market/us-stocks/${encodeURIComponent(symbol)}/candles?limit=500`
      : `/api/bot/market/candles?${new URLSearchParams({ limit: '500', symbol })}`;
    const response = await fetch(endpoint, { headers: authHeaders() });
    const data = await response.json().catch(() => null);
    if (!response.ok) return { symbol, error: serverText(data?.message) || `HTTP ${response.status}` };
    if (!Array.isArray(data)) return { symbol, error: t('Mum verisi biçimi geçersiz.') };
    const uniqueCandles = new Map();
    data.forEach(candle => {
      const timestamp = Number(candle?.time);
      const values = [candle?.open, candle?.high, candle?.low, candle?.close, candle?.volume].map(Number);
      if (Number.isFinite(timestamp) && values.every(Number.isFinite)) {
        uniqueCandles.set(timestamp, { time: timestamp, open: values[0], high: values[1], low: values[2], close: values[3], volume: values[4] });
      }
    });
    return { symbol, data: [...uniqueCandles.values()].sort((a, b) => a.time - b.time) };
  } catch (error) {
    return { symbol, error: error.message || t('Ağ isteği başarısız.') };
  }
}
function renderSelectedCandles(error = '') {
  candles = candlesBySymbol[candleCacheKey(selectedSymbol)] || [];
  if (candles.length) {
    $('chart-empty').textContent = '';
    drawChart();
    const latest = candles[candles.length - 1];
    if (!watchlistPricesByMarket[selectedMarket][selectedSymbol]) updatePrice(latest.close);
    else updatePriceChange();
    return;
  }
  if (error) $('price').classList.remove('loading-skeleton');
  $('chart-start').textContent = '—';
  $('chart-end').textContent = '—';
  $('chart-empty').textContent = error ? t`Mum verisi alınamadı. ${error}` : t('Bu parite için mum verisi bulunamadı.');
  drawChart();
}
async function fetchCandles() {
  if (!selectedSymbol) return;
  const selectedAtStart = selectedSymbol;
  const marketAtStart = selectedMarket;
  const cacheKey = candleCacheKey(selectedAtStart, marketAtStart);
  if (candlesBySymbol[cacheKey]?.length) {
    candles = candlesBySymbol[cacheKey];
    drawChart();
    updatePriceChange();
  }
  if (candlesFetchedAt[cacheKey] && Date.now() - candlesFetchedAt[cacheKey] < 20000) return;
  const requestId = ++candleRequestId;
  const selectedResult = await requestCandles(selectedAtStart, marketAtStart);
  if (selectedResult.data) {
    candlesBySymbol[cacheKey] = selectedResult.data;
    candlesFetchedAt[cacheKey] = Date.now();
  }
  if (requestId === candleRequestId && selectedAtStart === selectedSymbol && marketAtStart === selectedMarket) {
    renderSelectedCandles(selectedResult.error);
  }
}
// Alpaca Paper holdings for the portfolio: loaded when the portfolio opens, at most every 30 seconds.
let alpacaHoldings = { status: 'idle', rows: [], portfolioValue: 0, loadedAt: 0, message: '' };
async function loadAlpacaHoldings(force = false) {
  if (alpacaHoldings.status === 'loading') return;
  if (!force && alpacaHoldings.status !== 'idle' && Date.now() - alpacaHoldings.loadedAt < 30000) return;
  alpacaHoldings = { ...alpacaHoldings, status: 'loading' };
  if (dashboard) renderPortfolio(dashboard);
  try {
    const connection = await fetch('/api/user/alpaca-paper', { headers: authHeaders() });
    const account = await connection.json().catch(() => ({}));
    if (!connection.ok) throw new Error(serverText(account.message) || t('Alpaca bağlantısı kontrol edilemedi.'));
    if (!account.connected) {
      alpacaHoldings = { status: 'none', rows: [], portfolioValue: 0, loadedAt: Date.now(), message: '' };
    } else {
      if (account.error) throw new Error(serverText(account.error));
      const response = await fetch('/api/user/alpaca-paper/positions', { headers: authHeaders() });
      const positions = await response.json().catch(() => ({}));
      if (!response.ok) throw new Error(serverText(positions.message) || t('Alpaca pozisyonları alınamadı.'));
      alpacaHoldings = { status: 'ok', rows: Array.isArray(positions) ? positions : [],
        portfolioValue: Number(account.account?.portfolioValue || 0), loadedAt: Date.now(), message: '' };
    }
  } catch (error) {
    alpacaHoldings = { status: 'error', rows: [], portfolioValue: 0, loadedAt: Date.now(), message: error.message || t('Alpaca pozisyonları alınamadı.') };
  }
  if (dashboard) renderPortfolio(dashboard);
}
function portfolioGroupRow(title, detail) {
  const row = document.createElement('tr'); row.className = 'asset-group';
  const cell = document.createElement('th'); cell.colSpan = 4; cell.scope = 'colgroup';
  const name = document.createElement('span'); name.textContent = title;
  const meta = document.createElement('small'); meta.textContent = detail;
  cell.append(name, meta); row.append(cell);
  return row;
}
function portfolioStateRow(message, actionLabel) {
  const row = document.createElement('tr'); const cell = document.createElement('td'); cell.colSpan = 4; cell.className = 'table-empty';
  if (!actionLabel) { cell.textContent = message; row.append(cell); return row; }
  const state = document.createElement('div'); state.className = 'portfolio-state';
  const text = document.createElement('p'); text.textContent = message;
  const action = document.createElement('button'); action.type = 'button'; action.className = 'button button-subtle'; action.textContent = actionLabel;
  action.addEventListener('click', () => window.location.assign('/settings.html'));
  state.append(text, action); cell.append(state); row.append(cell);
  return row;
}
function portfolioHoldingRow({ asset, amount, value, market }, total, currency) {
  const equity = isEquityMarket(market);
  const row = document.createElement('tr');
  const assetCell = document.createElement('td'); const assetName = document.createElement('div'); assetName.className = 'asset-name';
  const icon = document.createElement('span'); setCoinIcon(icon, asset, market);
  const copy = document.createElement('span'); copy.className = 'asset-name-copy';
  const title = document.createElement('strong'); title.textContent = equity ? asset : assetDisplayName(asset);
  const ticker = document.createElement('small'); ticker.textContent = equity ? t('Hisse · Alpaca Paper') : asset;
  copy.append(title, ticker); assetName.append(icon, copy); assetCell.append(assetName); row.append(assetCell);
  const amountCell = document.createElement('td');
  amountCell.textContent = `${Number(amount).toLocaleString(locale, { maximumFractionDigits: equity ? 4 : 8 })}${equity ? t(' adet') : ''}`; row.append(amountCell);
  const valueCell = document.createElement('td'); valueCell.textContent = Number.isFinite(value) ? `${money(value)} ${currency}` : t('Fiyat bulunamadı'); row.append(valueCell);
  const allocationCell = document.createElement('td');
  const allocation = Number.isFinite(value) && total > 0 ? Math.max(0, Math.min(100, value / total * 100)) : 0;
  const allocationWrap = document.createElement('span'); allocationWrap.className = 'asset-allocation';
  const track = document.createElement('span'); track.className = 'asset-allocation-track'; const fill = document.createElement('i'); fill.style.width = `${allocation}%`; track.append(fill);
  const share = document.createElement('span'); share.className = 'num'; share.textContent = Number.isFinite(value) && total > 0 ? `${money(allocation, 2)}%` : '—';
  allocationWrap.append(track, share); allocationCell.append(allocationWrap); row.append(allocationCell);
  return row;
}
// Two groups, each in its own currency and against its own account: Binance in USDT, Alpaca Paper in USD.
// "Only my watchlist" filters each group by that exchange's own watchlist.
function renderPortfolio(data) {
  const balances = Object.entries(data.assetBalances || {}).filter(([, amount]) => Number.isFinite(Number(amount)) && Number(amount) > 0);
  const values = data.assetValuesUsdt || {};
  const total = Number(data.totalBalanceUsdt || 0);
  const binanceHoldings = balances.map(([asset, amount]) => {
    let value = Number(values[asset]);
    if (!Number.isFinite(value)) {
      if (asset.toUpperCase() === 'USDT') value = Number(amount);
      else if (asset.toUpperCase() === 'BTC') value = Number(amount) * Number(data.currentPrice || 0);
      else value = NaN;
    }
    return { asset, amount: Number(amount), value, market: 'BINANCE_SPOT' };
  });
  const alpacaRows = alpacaHoldings.status === 'ok'
    ? alpacaHoldings.rows.map(position => ({ asset: position.symbol, amount: Number(position.quantity), value: Number(position.marketValue), market: 'US_STOCKS' }))
    : [];
  const onlyWatched = $('portfolio-watchlist-only').checked;
  // A watched pair puts its coin (the base asset) in view, not the currency it is priced in: watching
  // BTC/USDT and USDT/TRY shows BTC and USDT, not TRY. One row per pair, like the watchlist.
  const binanceWatched = new Set((watchlistByMarket.BINANCE_SPOT || []).map(pair => String(pair.baseAsset || '').toUpperCase()));
  const alpacaWatched = new Set((watchlistByMarket.US_STOCKS || []).map(item => String(item.symbol || '').toUpperCase()));
  const sortBy = $('portfolio-sort').value;
  const comparators = {
    'value-desc': (a, b) => (Number.isFinite(b.value) ? b.value : -1) - (Number.isFinite(a.value) ? a.value : -1),
    'value-asc': (a, b) => (Number.isFinite(a.value) ? a.value : Number.POSITIVE_INFINITY) - (Number.isFinite(b.value) ? b.value : Number.POSITIVE_INFINITY),
    'name-asc': (a, b) => a.asset.localeCompare(b.asset, locale),
    'amount-desc': (a, b) => b.amount - a.amount
  };
  const compare = comparators[sortBy] || comparators['value-desc'];
  const binanceVisible = binanceHoldings.filter(row => !onlyWatched || binanceWatched.has(row.asset.toUpperCase())).sort(compare);
  const alpacaVisible = alpacaRows.filter(row => !onlyWatched || alpacaWatched.has(row.asset.toUpperCase())).sort(compare);

  const unpricedCount = binanceHoldings.filter(row => !Number.isFinite(row.value)).length;
  $('total-balance-label').textContent = unpricedCount
    ? t`Binance Spot toplamı · ${unpricedCount} varlık fiyatlanamadı`
    : t('Binance Spot toplam değeri');
  $('portfolio-holding-count').textContent = String(binanceHoldings.length + alpacaRows.length);
  $('sub-balances').textContent = alpacaHoldings.status === 'ok'
    ? t`${binanceHoldings.length} coin · ${alpacaRows.length} hisse pozisyonu`
    : t`${binanceHoldings.length} coin · Binance Spot`;
  const shown = binanceVisible.length + alpacaVisible.length; const all = binanceHoldings.length + alpacaRows.length;
  $('asset-holdings-caption').textContent = unpricedCount
    ? t`${shown}/${all} gösteriliyor · ${unpricedCount} varlık için fiyat yok`
    : t`${shown}/${all} varlık gösteriliyor`;

  const rows = [];
  rows.push(portfolioGroupRow('Binance Spot', data.hasApiKeys ? t`${binanceVisible.length}/${binanceHoldings.length} coin · USDT` : t('Bağlı değil')));
  if (!data.hasApiKeys) rows.push(portfolioStateRow(t('Coin bakiyelerini görmek için Binance API bağlantısını ekle.'), t('Binance’i bağla')));
  else if (data.balanceError && !balanceKnown()) rows.push(portfolioStateRow(data.balanceError));
  else if (!binanceVisible.length) rows.push(portfolioStateRow(binanceHoldings.length ? t('İzleme listendeki coinlerden bakiyesi olan yok.') : t('Binance hesabında bakiyesi bulunan coin yok.')));
  else rows.push(...binanceVisible.map(row => portfolioHoldingRow(row, total, 'USDT')));

  const alpacaDetail = alpacaHoldings.status === 'ok' ? t`${alpacaVisible.length}/${alpacaRows.length} pozisyon · USD`
    : alpacaHoldings.status === 'none' ? t('Bağlı değil') : alpacaHoldings.status === 'error' ? t('Alınamadı') : t('Yükleniyor');
  rows.push(portfolioGroupRow('Alpaca Paper', alpacaDetail));
  if (alpacaHoldings.status === 'none') rows.push(portfolioStateRow(t('Hisse pozisyonlarını görmek için Alpaca Paper hesabını bağla.'), t('Alpaca’yı bağla')));
  else if (alpacaHoldings.status === 'error') rows.push(portfolioStateRow(alpacaHoldings.message));
  else if (alpacaHoldings.status !== 'ok') rows.push(portfolioStateRow(t('Alpaca Paper pozisyonları yükleniyor…')));
  else if (!alpacaVisible.length) rows.push(portfolioStateRow(alpacaRows.length ? t('İzleme listendeki hisselerden pozisyonun yok.') : t('Alpaca Paper hesabında açık pozisyon yok.')));
  else rows.push(...alpacaVisible.map(row => portfolioHoldingRow(row, alpacaHoldings.portfolioValue, 'USD')));
  $('asset-holdings-body').replaceChildren(...rows);
}
function assetDisplayName(asset) {
  const names = { USDT: 'Tether', BTC: 'Bitcoin', ETH: 'Ethereum', BNB: 'BNB', SOL: 'Solana', XRP: 'XRP', ADA: 'Cardano', DOGE: 'Dogecoin', TRX: 'TRON', LTC: 'Litecoin', DOT: 'Polkadot', LINK: 'Chainlink' };
  return names[asset.toUpperCase()] || asset.toUpperCase();
}
async function fetchDashboard() {
  try {
    const response = await fetch('/api/bot/dashboard', { headers: authHeaders() });
    if (!response.ok) throw new Error(t`Dashboard alınamadı (${response.status}).`);
    const data = await response.json();
    data.balanceError = serverText(data.balanceError);
    // During an outage the last known balances stay on screen, next to the reason.
    if (data.balanceError && dashboard?.username === data.username) {
      for (const field of ['usdtBalance', 'btcBalance', 'totalBalanceUsdt', 'assetBalances', 'assetValuesUsdt']) data[field] = dashboard[field];
    }
    dashboard = data;
    if (pendingManualTrade && pendingManualTrade.owner !== dashboard.username) {
      pendingManualTrade = null; sessionStorage.removeItem('pendingManualTrade');
    }
    $('home-total-balance').classList.remove('loading-skeleton');
    $('total-balance').classList.remove('loading-skeleton');
    setEnvironment(dashboard.binanceEnvironment || 'TESTNET');
    // The headline price comes from the watchlist quotes; the dashboard's BTC price is only a first-paint fallback.
    if (!isEquityMarket() && selectedSymbol === 'BTCUSDT' && !(selectedPrice > 0) && dashboard.currentPrice > 0) updatePrice(dashboard.currentPrice);
    else updateTradeEstimate();
    const totalBalance = !dashboard.hasApiKeys ? t('API bağlantısı gerekli')
      : balanceKnown() ? `${money(dashboard.totalBalanceUsdt)} USDT` : t('Alınamadı');
    $('total-balance').textContent = totalBalance;
    $('home-total-balance').textContent = totalBalance;
    $('home-connect').hidden = dashboard.hasApiKeys;
    renderPortfolio(dashboard);
    const pnl = Number(dashboard.pnlUsdt || 0); $('pnl').textContent = `${pnl >= 0 ? '+' : ''}${money(pnl)} USDT`;
    $('pnl').classList.toggle('price-up', pnl >= 0); $('pnl').classList.toggle('price-down', pnl < 0);
    $('pnl-pct').textContent = t`${signed(dashboard.pnlPercentage, true)} · satılan pozisyonların maliyetine göre`;
    $('pnl-equity').textContent = t`Hisse: ${signed(dashboard.equityPnlUsd)} USD`;
    $('home-bot-status').textContent = t('Borsa ve sembol botlarını yönet');
    $('home-bot-status').classList.remove('running');
    $('market-status').textContent = isEquityMarket()
      ? (alpacaAccount?.connected ? 'Alpaca Paper · IEX' : t('Profilinden Alpaca Paper hesabını bağla'))
      : dashboard.balanceError?.split('. ')[0] || (selectedPrice > 0 ? t('Binance Spot · canlı fiyat') : t('Piyasa verisi bekleniyor'));
  } catch { $('home-total-balance').classList.remove('loading-skeleton'); $('total-balance').classList.remove('loading-skeleton'); $('market-status').textContent = t('Bağlantı kesildi'); }
}
function selectSide(side) {
  selectedSide = side;
  document.querySelectorAll('.side-choice').forEach(button => {
    const selected = button.dataset.side === side; button.classList.toggle('selected', selected); button.setAttribute('aria-pressed', String(selected));
  });
  $('manual-trade-submit').textContent = side === 'BUY' ? t('Alış emrini gözden geçir') : t('Satış emrini gözden geçir');
  $('manual-trade-submit').classList.toggle('button-sell', side === 'SELL'); updateSelectedMarket();
}
async function submitTrade(event) {
  event.preventDefault(); if (manualTradeSubmitting) return;
  if (!dashboard?.username) { $('manual-trade-message').textContent = t('Hesap bilgileri yüklenene kadar bekle.'); return; }
  const amount = Number($('manual-trade-amount').value); if (!Number.isFinite(amount) || amount <= 0) return;
  if (isEquityMarket() && !alpacaAccount?.connected) {
    $('manual-trade-message').textContent = t('İşlemden önce profilinden Alpaca Paper hesabını bağla.');
    return;
  }
  const live = dashboard?.binanceEnvironment === 'LIVE';
  const pair = selectedPair();
  const equity = isEquityMarket();
  const amountAsset = selectedSide === 'BUY' ? pair.quoteAsset : pair.baseAsset;
  const prompt = equity ? t`ALPACA PAPER EMRİ · ${selectedSide === 'BUY' ? t('ALIM') : t('SATIŞ')} · ${pair.symbol}\n${amount} hisse\nBu emir yalnızca sanal Alpaca Paper hesabına gönderilecek. Devam edilsin mi?`
    : live ? t`CANLI EMİR · ${selectedSide === 'BUY' ? t('ALIM') : t('SATIŞ')} · ${pair.symbol}\n${amount} ${amountAsset}\nGerçek varlıklarla emir gönderilsin mi?`
      : t`${selectedSide === 'BUY' ? t('ALIM') : t('SATIŞ')} · ${pair.symbol} · ${amount} ${amountAsset}\nTestnet emri gözden geçirilsin mi?`;
  if (!window.confirm(prompt)) return;
  const requestIdentity = JSON.stringify([dashboard.username, selectedMarket, selectedSymbol, selectedSide, amount]);
  if (pendingManualTrade && pendingManualTrade.identity !== requestIdentity) {
    $('manual-trade-message').textContent = t('Önceki emrin sonucu belirsiz. Aynı isteği yeniden göndererek durumunu netleştir.');
    return;
  }
  if (!pendingManualTrade) {
    pendingManualTrade = { owner: dashboard.username, identity: requestIdentity, key: createIdempotencyKey() };
    sessionStorage.setItem('pendingManualTrade', JSON.stringify(pendingManualTrade));
  }
  manualTradeSubmitting = true; $('manual-trade-submit').disabled = true; $('manual-trade-message').textContent = t('Emir gönderiliyor…');
  try {
    const endpoint = equity ? '/api/user/alpaca-paper/orders' : '/api/bot/manual-trade';
    const order = equity ? { symbol: selectedSymbol, side: selectedSide, quantity: amount }
      : { symbol: selectedSymbol, side: selectedSide, amount, confirmLiveTrading: live };
    const response = await fetch(endpoint, { method: 'POST', headers: { ...authHeaders(true), 'Idempotency-Key': pendingManualTrade.key }, body: JSON.stringify(order) });
    const result = await response.json().catch(() => ({}));
    $('manual-trade-message').textContent = response.ok ? t`Emir alındı · ${result.status || t('durum bekleniyor')}${equity ? ' · Alpaca Paper' : ''}` : serverText(result.message) || t('Emir gönderilemedi.');
    if (response.ok) $('manual-trade-amount').value = '';
    if (response.ok || (response.status < 500 && response.status !== 409)) {
      pendingManualTrade = null; sessionStorage.removeItem('pendingManualTrade');
    }
  } catch { $('manual-trade-message').textContent = t('Sunucuya ulaşılamadı. Aynı emirle yeniden deneyerek sonucunu kontrol et.'); }
  finally {
    manualTradeSubmitting = false; $('manual-trade-submit').disabled = false;
    if (equity) { alpacaPositions[selectedSymbol] = undefined; await Promise.all([loadAlpacaAccount(), fetchAlpacaPosition(selectedSymbol)]); }
    else await fetchDashboard();
    await fetchCandles();
    if (document.querySelector('.main-area')?.dataset.currentPage === 'orders') fetchOrderHistory({ silent: true });
  }
}
document.querySelectorAll('[data-page]').forEach(button => button.addEventListener('click', () => navigateToPage(button.dataset.page)));
document.querySelectorAll('[data-open-page]').forEach(link => link.addEventListener('click', event => { event.preventDefault(); navigateToPage(link.dataset.openPage); }));
document.querySelectorAll('[data-action="toggle-watchlist-modal"]').forEach(button => button.addEventListener('click', () => $('watchlist-modal').classList.add('hidden')));
$('command-trigger').addEventListener('click', openCommandMenu);
$('command-search').addEventListener('input', () => { commandSelection = 0; renderCommandResults($('command-search').value); });
document.querySelector('[data-action="close-command-menu"]').addEventListener('click', closeCommandMenu);
document.addEventListener('keydown', event => {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault(); openCommandMenu(); return;
  }
  if ($('command-menu').classList.contains('hidden')) return;
  const options = [...$('command-results').querySelectorAll('.command-option')];
  if (event.key === 'Escape') closeCommandMenu();
  else if (event.key === 'Tab' && options.length) {
    const focusable = [$('command-search'), ...options];
    const first = focusable[0], last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
    else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
  }
  else if (event.key === 'ArrowDown' && options.length) { event.preventDefault(); commandSelection = (commandSelection + 1) % options.length; updateCommandSelection(); }
  else if (event.key === 'ArrowUp' && options.length) { event.preventDefault(); commandSelection = (commandSelection - 1 + options.length) % options.length; updateCommandSelection(); }
  else if (event.key === 'Enter' && options.length) { event.preventDefault(); options[commandSelection]?.click(); }
  else if (/^[1-4]$/.test(event.key) && !event.ctrlKey && !event.metaKey) {
    const item = commandItems.find(command => command.key === event.key);
    if (item) { event.preventDefault(); runCommand(item); }
  }
});
$('command-shortcut-hint').textContent = /Mac|iPhone|iPad/.test(navigator.platform) ? '⌘ K' : 'Ctrl K';
$('settings-button').addEventListener('click', () => window.location.assign('/settings.html'));
$('add-watchlist-button').addEventListener('click', openWatchlistModal);
$('mobile-watchlist-button').addEventListener('click', () => setRailOpen(!document.body.classList.contains('rail-open')));
$('rail-backdrop').addEventListener('click', () => setRailOpen(false));
document.addEventListener('keydown', event => { if (event.key === 'Escape' && document.body.classList.contains('rail-open')) { setRailOpen(false); $('mobile-watchlist-button').focus(); } });
document.querySelectorAll('[data-group-toggle]').forEach(toggle => {
  setRailGroupOpen(toggle.dataset.groupToggle, railGroupsOpen[toggle.dataset.groupToggle] !== false);
  toggle.addEventListener('click', () => setRailGroupOpen(toggle.dataset.groupToggle, toggle.getAttribute('aria-expanded') !== 'true'));
});
$('symbol-search').addEventListener('input', () => {
  clearTimeout(symbolSearchTimer);
  symbolSearchTimer = setTimeout(() => searchMarketSymbols($('symbol-search').value.trim()), 250);
});
document.querySelectorAll('[data-watchlist-market]').forEach(button => button.addEventListener('click', () => setWatchlistDialogMarket(button.dataset.watchlistMarket)));
document.querySelectorAll('.exchange[data-market]').forEach(button => button.addEventListener('click', async () => {
  const market = button.dataset.market;
  setRailGroupOpen(market, true);
  if (market === selectedMarket) { navigateToPage('market'); return; }
  setActiveExchange(market);
  selectedSymbol = selectedSymbolsByMarket[market] || (isEquityMarket(market) ? '' : 'BTCUSDT');
  resetChartForSelection();
  renderWatchlist();
  $('market-status').textContent = isEquityMarket(market) ? t('Alpaca Paper bağlantısı kontrol ediliyor…') : 'Binance Spot';
  navigateToPage('market');
  await loadWatchlist(market);
}));
$('orders-filter-form').addEventListener('submit', event => { event.preventDefault(); fetchOrderHistory(); });
$('orders-reset-filter').addEventListener('click', () => {
  $('orders-filter-form').reset();
  fetchOrderHistory();
});
$('orders-clear-filter').addEventListener('click', clearOrderHistoryView);
$('orders-load-more').addEventListener('click', loadMoreOrders);
$('orders-show-all').addEventListener('click', () => { setOrdersClearState(null); fetchOrderHistory(); });
document.querySelectorAll('.side-choice').forEach(button => button.addEventListener('click', () => selectSide(button.dataset.side)));
$('manual-trade-amount').addEventListener('input', updateTradeEstimate);
$('manual-trade-form').addEventListener('submit', submitTrade);
$('max-amount').addEventListener('click', () => {
  if (isEquityMarket()) {
    const pair = selectedPair();
    if (selectedSide === 'BUY') $('manual-trade-amount').value = selectedPrice > 0
      ? Math.floor(Number(alpacaAccount?.account?.cash || 0) / selectedPrice) : 0;
    else $('manual-trade-amount').value = alpacaPositions[pair.symbol] || 0;
    updateTradeEstimate();
    return;
  }
  if (!dashboard?.hasApiKeys || !balanceKnown()) return;
  const pair = selectedPair(); const asset = selectedSide === 'BUY' ? pair.quoteAsset : pair.baseAsset;
  $('manual-trade-amount').value = dashboard.assetBalances?.[asset]
    ?? (asset === 'USDT' ? dashboard.usdtBalance : asset === 'BTC' ? dashboard.btcBalance : 0);
  updateTradeEstimate();
});
document.querySelectorAll('[data-range]').forEach(button => button.addEventListener('click', () => {
  rangeMinutes = Number(button.dataset.range); document.querySelectorAll('[data-range]').forEach(b => { b.classList.toggle('active', b === button); b.setAttribute('aria-pressed', String(b === button)); }); drawChart(); updatePriceChange();
}));
$('portfolio-sort').addEventListener('change', () => { if (dashboard) renderPortfolio(dashboard); });
$('portfolio-watchlist-only').addEventListener('change', () => { if (dashboard) renderPortfolio(dashboard); });
new ResizeObserver(drawChart).observe($('price-chart'));
window.addEventListener('resize', drawChart);
$('price-chart').addEventListener('pointermove', event => {
  const rect = $('price-chart').getBoundingClientRect();
  hoverPoint = { x: event.clientX - rect.left, y: event.clientY - rect.top };
  drawChart();
});
$('price-chart').addEventListener('pointerleave', () => { hoverPoint = null; drawChart(); });
document.querySelectorAll('.watch-item').forEach(button => button.addEventListener('click', () => selectMarket(button.dataset.symbol)));
setActiveExchange(selectedMarket);
navigateToPage('market');
fetchDashboard(); loadWatchlist(selectedMarket);
preloadWatchlist(selectedMarket === 'US_STOCKS' ? 'BINANCE_SPOT' : 'US_STOCKS');
setInterval(fetchDashboard, 5000); setInterval(refreshBotPage, 30000); setInterval(fetchCandles, 60000); setInterval(fetchWatchlistPrices, 15000);
setInterval(() => { if (document.querySelector('.main-area')?.dataset.currentPage === 'orders' && !document.hidden) fetchOrderHistory({ silent: true }); }, 15000);
