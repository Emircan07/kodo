// The app is written in Turkish; this file turns it into English. Keys are the Turkish texts exactly as they
// appear in the pages and scripts, {0} {1} mark the values. A text without an entry stays Turkish.
const EN = {
  // Navigation and page frame
  'Kōdo — Piyasa': 'Kōdo — Market', 'Kōdo ana sayfa': 'Kōdo home', 'Borsaları ve izleme listesini aç': 'Open exchanges and watchlist',
  'Spot işlem': 'Spot trading', 'Uygulama sayfaları': 'App pages', 'Sayfalar': 'Pages', 'Piyasa': 'Market', 'Botlar': 'Bots', 'Portföy': 'Portfolio',
  'İşlemler': 'Orders', 'Ayarlar': 'Settings', 'Ara': 'Search', 'Borsa API ayarları': 'Exchange API settings', 'Piyasa bağlanıyor': 'Connecting to market',
  'Borsalar': 'Exchanges', 'İzleme listesine varlık ekle': 'Add to watchlist', 'Binance listesini daralt': 'Collapse the Binance list',
  'Alpaca listesini daralt': 'Collapse the Alpaca list', 'Borsalar panelini kapat': 'Close the exchanges panel', '{0} listesini {1}': '{1} the {0} list',
  'daralt': 'Collapse', 'aç': 'Expand', 'CANLI': 'LIVE', 'Canlı hesap': 'Live account', 'RSI botu': 'RSI bot', 'İşlem geçmişi': 'Order history',

  // Market and chart
  '· Binance Spot · 1 dakikalık mumlar': '· Binance Spot · 1-minute candles', '· Alpaca Paper · IEX · 1 dakikalık mumlar': '· Alpaca Paper · IEX · 1-minute candles',
  'Grafikte seçili aralıktaki değişim': 'Change over the range shown on the chart', 'Canlı fiyat': 'Live price', 'Veri bekleniyor': 'Waiting for data',
  'Piyasa ve emir alanı': 'Market and order area', 'Fiyat hareketi': 'Price', 'Gerçek BTC/USDT fiyat geçmişi': 'Real BTC/USDT price history',
  'Grafik zaman aralığı': 'Chart range', '1 sa': '1h', '3 sa': '3h', '5 sa': '5h', 'Mum fiyat grafiği': 'Candlestick price chart',
  'Fiyat verisi yükleniyor…': 'Loading price data…', 'Mum verisi yükleniyor…': 'Loading candles…', 'Gerçek {0} fiyat geçmişi': 'Real {0} price history',
  'Alpaca Paper · IEX gerçek piyasa verisi': 'Alpaca Paper · real IEX market data', '{0} mum fiyat grafiği': '{0} candlestick price chart',
  'Son fiyat · IEX': 'Last price · IEX', '1 saatlik': '1-hour', '3 saatlik': '3-hour', '5 saatlik': '5-hour', 'Seçili aralıktaki': 'Selected-range', '{0} değişim': '{0} change',
  'Açılış': 'Open', 'Yüksek': 'High', 'Düşük': 'Low', 'Kapanış': 'Close', 'Hacim': 'Volume',
  'Mum verisi biçimi geçersiz.': 'The candle data is not valid.', 'Ağ isteği başarısız.': 'The network request failed.',
  'Mum verisi alınamadı. {0}': 'Could not load candles. {0}', 'Bu parite için mum verisi bulunamadı.': 'No candles found for this pair.',
  'Binance Spot · canlı fiyat': 'Binance Spot · live price', 'Piyasa verisi bekleniyor': 'Waiting for market data', 'Bağlantı kesildi': 'Connection lost',
  'Alpaca Paper bağlantısı kontrol ediliyor…': 'Checking the Alpaca Paper connection…', 'Dashboard alınamadı ({0}).': 'Could not load the dashboard ({0}).',

  // Order form
  'Emir': 'Order', 'BTC / USDT · Piyasa emri': 'BTC / USDT · Market order', 'Alpaca Paper piyasa emri': 'Alpaca Paper market order', 'Binance piyasa emri': 'Binance market order',
  'Alış veya satış': 'Buy or sell', 'Al': 'Buy', 'Sat': 'Sell', 'Harcanacak tutar': 'Amount to spend', 'Satılacak miktar': 'Quantity to sell', 'İşlem miktarı': 'Quantity', 'hisse': 'shares',
  '0,00': '0.00', 'Tümü': 'Max', 'Kullanılabilir': 'Available', 'Yaklaşık miktar': 'Estimated quantity', 'Tahmini maliyet': 'Estimated cost',
  'Tahmini gelir': 'Estimated proceeds', 'Tahmini alınacak': 'Estimated to receive', 'Alış emrini gözden geçir': 'Review buy order', 'Satış emrini gözden geçir': 'Review sell order',
  'Emir piyasa fiyatından gerçekleşir; göndermeden önce onay istenir.': 'Orders fill at the market price; you confirm before anything is sent.',
  'Alpaca Paper bağlantısı gerekli': 'Alpaca Paper connection needed', 'API bağlantısı gerekli': 'API connection needed', 'Alınamadı': 'Unavailable', '{0} hisse': '{0} shares', '{0} hisse × {1} USD': '{0} shares × {1} USD',
  '· nakit bakiyeni aşıyor': '· more than your cash', '· elindeki hisseden fazla': '· more than you hold', '· bakiyeni aşıyor': '· more than your balance',
  'Hesap bilgileri yüklenene kadar bekle.': 'Wait until the account has loaded.', 'İşlemden önce profilinden Alpaca Paper hesabını bağla.': 'Connect your Alpaca Paper account in Settings before trading.',
  'ALIM': 'BUY', 'SATIŞ': 'SELL', 'AL': 'BUY', 'SAT': 'SELL',
  'ALPACA PAPER EMRİ · {0} · {1}\n{2} hisse\nBu emir yalnızca sanal Alpaca Paper hesabına gönderilecek. Devam edilsin mi?': 'ALPACA PAPER ORDER · {0} · {1}\n{2} shares\nThis order goes only to the practice Alpaca Paper account. Continue?',
  'CANLI EMİR · {0} · {1}\n{2} {3}\nGerçek varlıklarla emir gönderilsin mi?': 'LIVE ORDER · {0} · {1}\n{2} {3}\nSend an order with real assets?',
  '{0} · {1} · {2} {3}\nTestnet emri gözden geçirilsin mi?': '{0} · {1} · {2} {3}\nSend this Testnet order?',
  'Önceki emrin sonucu belirsiz. Aynı isteği yeniden göndererek durumunu netleştir.': 'The result of your previous order is unknown. Send the same order again to find out.',
  'Emir gönderiliyor…': 'Sending order…', 'Emir alındı · {0}{1}': 'Order received · {0}{1}', 'durum bekleniyor': 'waiting for status', 'Emir gönderilemedi.': 'The order could not be sent.',
  'Sunucuya ulaşılamadı. Aynı emirle yeniden deneyerek sonucunu kontrol et.': 'Could not reach the app. Send the same order again to check its result.',

  // Account summary and portfolio
  'Hesap ve bot özeti': 'Account and bot summary', 'Toplam varlık': 'Total balance', 'Binance hesabının yaklaşık toplam değeri': 'Approximate total value of your Binance account', 'Botlar ·': 'Bots ·',
  'Her sembolün botu ayrı yönetilir': 'Each symbol has its own bot', 'Borsa ve sembol botlarını yönet': 'Manage a bot for each symbol', 'Botları yönet': 'Manage bots',
  'Varlık dağılımın ve işlem performansın': 'Your holdings and trading performance', 'Toplam portföy değeri': 'Total portfolio value', 'Portföy özeti': 'Portfolio summary',
  'Bot kâr/zararı (gerçekleşen)': 'Bot profit/loss (realized)', 'Tüm bot işlemlerinden': 'From all bot trades', 'Portföydeki varlıklar': 'Assets held', 'Bakiyesi bulunan coin türü': 'Assets with a balance',
  'Varlık dağılımı': 'Holdings', 'Binance coinlerin ve Alpaca Paper hisse pozisyonların; her biri kendi hesabının para biriminde': 'Your Binance coins and Alpaca Paper stock positions, each in its own account currency',
  'Sırala': 'Sort by', 'Değer · yüksekten düşüğe': 'Value · high to low', 'Değer · düşükten yükseğe': 'Value · low to high', 'Ad · A–Z': 'Name · A–Z', 'Bakiye · yüksekten düşüğe': 'Balance · high to low',
  'Yalnızca izleme listemdekiler': 'Only my watchlist', 'Varlık': 'Asset', 'Bakiye': 'Balance', 'Değer': 'Value', 'Hesaptaki payı': 'Share of account', 'Portföy yükleniyor…': 'Loading portfolio…',
  '%{0}': '{0}%', '{0} · satılan pozisyonların maliyetine göre': '{0} · relative to the cost of sold positions', 'Hisse: {0} USD': 'Stocks: {0} USD',
  'Hisse · Alpaca Paper': 'Stock · Alpaca Paper', 'adet': 'shares', 'Fiyat bulunamadı': 'No price found',
  'Binance Spot toplamı · {0} varlık fiyatlanamadı': 'Binance Spot total · assets without a price: {0}', 'Binance Spot toplam değeri': 'Binance Spot total value',
  '{0} coin · {1} hisse pozisyonu': 'Coins: {0} · Stock positions: {1}', '{0} coin · Binance Spot': 'Coins: {0} · Binance Spot',
  '{0}/{1} gösteriliyor · {2} varlık için fiyat yok': 'Showing {0} of {1} · without a price: {2}', '{0}/{1} varlık gösteriliyor': 'Showing {0} of {1} assets',
  '{0}/{1} coin · USDT': '{0} of {1} coins · USDT', '{0}/{1} pozisyon · USD': '{0} of {1} positions · USD', 'Bağlı değil': 'Not connected', 'Yükleniyor': 'Loading', 'Yükleniyor…': 'Loading…',
  'Coin bakiyelerini görmek için Binance API bağlantısını ekle.': 'Add your Binance API keys to see coin balances.', 'Binance’i bağla': 'Connect Binance',
  'İzleme listendeki coinlerden bakiyesi olan yok.': 'No coin on your watchlist has a balance.', 'Binance hesabında bakiyesi bulunan coin yok.': 'No coin in your Binance account has a balance.',
  'Hisse pozisyonlarını görmek için Alpaca Paper hesabını bağla.': 'Connect your Alpaca Paper account to see stock positions.', 'Alpaca’yı bağla': 'Connect Alpaca',
  'Alpaca Paper pozisyonları yükleniyor…': 'Loading Alpaca Paper positions…', 'İzleme listendeki hisselerden pozisyonun yok.': 'You hold no stock from your watchlist.', 'Alpaca Paper hesabında açık pozisyon yok.': 'No open positions in your Alpaca Paper account.',
  'Alpaca bağlantısı kontrol edilemedi.': 'Could not check the Alpaca connection.', 'Alpaca pozisyonları alınamadı.': 'Could not load Alpaca positions.',
  'Paper hesabı bağlı': 'Paper account connected', 'Profilinden bağla': 'Connect in Settings', 'Profilinden Alpaca Paper API’ni bağla.': 'Connect your Alpaca Paper API in Settings.',
  'Profilinden Alpaca Paper hesabını bağla': 'Connect your Alpaca Paper account in Settings', 'Bağlantı kontrol edilemedi': 'Could not check the connection',

  // Bots
  'İzleme listendeki her sembol için ayrı bir RSI botu. Binance ve Alpaca botları aynı anda çalışabilir.': 'A separate RSI bot for each symbol on your watchlist. Binance and Alpaca bots can run at the same time.',
  'Tüm botlar': 'All bots', 'Tümünü başlat': 'Start all', 'Tümünü durdur': 'Stop all', 'Tümünü başlat ({0})': 'Start all ({0})', 'Tümünü durdur ({0})': 'Stop all ({0})',
  'Limitler': 'Limits', 'Acil durdur': 'Emergency stop', 'Günlük zarar (%)': 'Daily loss (%)', 'Günlük alım': 'Buys per day', 'Azami pozisyon (%)': 'Max position (%)', 'Kapalı': 'Off', 'Kaydet': 'Save',
  'Boş bırakılan limit kapalıdır. Limitler yalnızca yeni alımı durdurur; satışlar sürer.': 'An empty limit is off. Limits only block new buys; selling continues.',
  'İzleme listendeki semboller yükleniyor…': 'Loading the symbols on your watchlist…', 'Son RSI': 'Last RSI',
  'RSI henüz hesaplanmadı. Alış {0} altında, satış {1} üstünde.': 'RSI not calculated yet. Buys below {0}, sells above {1}.', 'RSI {0}. Alış {1} altında, satış {2} üstünde.': 'RSI {0}. Buys below {1}, sells above {2}.',
  'Yeniden başlatıldı — yalnızca açık pozisyonu yönetiyor': 'Restarted — only managing the open position', 'Çalışıyor': 'Running', 'Durduruldu': 'Stopped',
  'Alış: {0} altı → {1} üstü · Satış: {2} · Risk: %{3}': 'Buy: below {0} → above {1} · Sell: {2} · Risk: {3}%', 'Otomatik · RSI 30 / 35 / 70 · Risk: %{0}': 'Automatic · RSI 30 / 35 / 70 · Risk: {0}%',
  'Botu durdur': 'Stop bot', 'Botu başlat': 'Start bot', 'başlatılacak': 'start', 'durdurulacak': 'stop', 'başlatılsın': 'Start', 'durdurulsun': 'Stop',
  'Alpaca Paper hesabında {0} için RSI botu {1}. Emirler sanal hesaba gider. Devam edilsin mi?': 'The RSI bot for {0} on your Alpaca Paper account will {1}. Orders go to the practice account. Continue?',
  'Canlı Binance {0} botu gerçek emirler gönderebilir. Başlatılsın mı?': 'The live Binance {0} bot can send real orders. Start it?', 'Binance Testnet {0} RSI botu {1} mu?': '{1} the {0} RSI bot on Binance Testnet?',
  'Bot durumu güncellenemedi.': 'Could not update the bot.', 'Devam et': 'Resume', 'Bot yenilenemedi.': 'Could not resume the bot.', 'Bu botun RSI ayarları': 'RSI settings for this bot',
  'Otomatik · önerilen': 'Automatic · recommended', 'Manuel ayarlar': 'Custom settings', 'Ayar modu': 'Settings mode', 'Aşırı satım RSI': 'Oversold RSI', 'Alış tetik RSI': 'Buy trigger RSI', 'Satış RSI': 'Sell RSI',
  'İşlem başına risk %': 'Risk per trade %', 'EMA50 filtresi': 'EMA50 filter', '{0} mum': 'Candles: {0}', 'Alış teyidi': 'Buy confirmation', 'Ayarları kaydet': 'Save settings', 'Kaydediliyor…': 'Saving…',
  'Ayarlar kaydedilemedi.': 'Could not save the settings.', 'Bu botun ayarları kaydedildi.': 'Settings saved for this bot.', 'Bot listesi yüklenemedi.': 'Could not load the bots.',
  'Bu borsanın izleme listesinde sembol yok. Piyasa sayfasındaki + düğmesiyle sembol ekleyebilirsin.': 'No symbols on the watchlist for this exchange. Add one with the + button on the Market page.',
  '{0} bot başlatılacak: {1}.{2}\nDevam edilsin mi?': 'Bots to start ({0}): {1}.{2}\nContinue?', '\nCANLI Binance botları gerçek emir gönderebilir.': '\nLIVE Binance bots can send real orders.',
  '{0} bot durdurulacak: {1}.\nAçık pozisyonu olan botlar durdurulmaz. Devam edilsin mi?': 'Bots to stop ({0}): {1}.\nBots with an open position are not stopped. Continue?',
  'Botlar başlatılıyor…': 'Starting bots…', 'Botlar durduruluyor…': 'Stopping bots…', 'Sunucuya ulaşılamadı': 'Could not reach the app', 'başlatıldı': 'started', 'durduruldu': 'stopped',
  '{0} bot {1}. Yapılamayanlar — {2}': 'Bots {1}: {0}. Failed — {2}', '{0} bot {1}.': 'Bots {1}: {0}.',
  'Acil durdurma açık. Açık pozisyonlar stop ve hedefle yönetilmeye devam ediyor.': 'Emergency stop is on. Open positions are still managed by their stop and target.', 'Yeni alımlar açık': 'New buys are allowed',
  'Alımları yeniden aç': 'Allow buys again', '{0} · bugün {1} alım · zarar {2}': '{0} · buys today: {1} · loss {2}', 'Hisse': 'Stocks', 'Sunucuya ulaşılamadı.': 'Could not reach the app.', 'İşlem yapılamadı.': 'That did not work.',
  'Limitler yüklenemedi: {0}': 'Could not load the limits: {0}', 'Limitler kaydedildi.': 'Limits saved.', 'Botlar yeniden alım yapabilecek. Devam edilsin mi?': 'Bots will be able to buy again. Continue?',
  'Yeni alımlar açıldı.': 'New buys are allowed again.', 'Yeni alımlar durduruldu.': 'New buys are blocked.', 'Alımlar açılamadı': 'Could not allow buys', 'Acil durdurma yapılamadı': 'Emergency stop failed',

  // Order history
  'Emirlerini tarih aralığına ve işlemi yapana göre bul ·': 'Find orders by date and by who placed them ·', 'Emirler yükleniyor…': 'Loading orders…', 'Geçmişi temizle': 'Clear history', 'Kayıtlar silinmedi.': 'Nothing was deleted.',
  'Tüm geçmişi göster': 'Show full history', 'Başlangıç': 'From', 'Bitiş': 'To', 'İşlemi yapan': 'Placed by', 'Herkes': 'Anyone', 'Kullanıcı': 'You', 'Filtrele': 'Filter', 'Filtreleri sıfırla': 'Reset filters',
  'Yön': 'Side', 'Sembol': 'Symbol', 'Fiyat': 'Price', 'Miktar': 'Quantity', 'Kaynak': 'Source', 'Durum': 'Status', 'Zaman': 'Time', 'Daha eski emirleri yükle': 'Load older orders',
  '{0} emir gösteriliyor · daha eskileri var': 'Orders shown: {0} · there are older ones', '{0} eşleşen emir': 'Matching orders: {0}', 'Seçili filtrelere uygun emir bulunamadı.': 'No orders match these filters.',
  'Geçmiş temizlendikten sonra yeni emir yok.': 'No new orders since you cleared the history.', 'Henüz işlem bulunmuyor.': 'No orders yet.', 'Manuel': 'Manual', 'Beklemede': 'Pending', '{0} öncesindeki emirler gizli.': 'Orders before {0} are hidden.',
  'İşlem geçmişi temizlenemedi. Bağlantını kontrol et.': 'Could not clear the history. Check your connection.', 'İşlem geçmişi görünümden temizlendi.': 'History cleared from view.', 'Geri al': 'Undo',
  'Tarih aralığını kontrol et': 'Check the date range', 'Başlangıç tarihi bitiş tarihinden sonra olamaz.': 'The start date cannot be after the end date.',
  'İşlem geçmişi API’si bulunamadı (HTTP 404). Java backend’i yeniden başlat.': 'The order history was not found (HTTP 404). Restart Kōdo.', 'İşlem geçmişi alınamadı (HTTP {0}).': 'Could not load the order history (HTTP {0}).',
  'Backend bağlantısı kurulamadı. Java uygulamasının çalıştığını kontrol et.': 'Could not reach the app. Check that Kōdo is running.', 'İşlem geçmişi yüklenemedi.': 'Could not load the order history.', 'Geçmiş yüklenemedi': 'History not loaded',
  'Eski emirler alınamadı.': 'Could not load older orders.',

  // Watchlist and search
  'Pencereyi kapat': 'Close window', 'Kapat': 'Close', 'İzleme listen': 'Your watchlist', 'Binance Spot paritelerini ya da Alpaca Paper hisselerini ekle.': 'Add Binance Spot pairs or Alpaca Paper stocks.', 'Varlık piyasası': 'Exchange',
  'Coin veya parite ara': 'Search for a coin or pair', 'Örn. bitcoin, ETH veya btc/usdt': 'E.g. bitcoin, ETH or btc/usdt', 'Piyasa sembolleri': 'Market symbols',
  'Alpaca Paper hesabında işlem gören ABD hisselerini ara ve listene ekle.': 'Search US stocks traded on Alpaca Paper and add them to your list.', 'Binance Spot’ta işlem gören coinleri ve pariteleri ara.': 'Search coins and pairs traded on Binance Spot.',
  'Şirket adı veya sembol ara': 'Search for a company or symbol', 'Örn. Apple veya AAPL': 'E.g. Apple or AAPL', 'Örn. ETH, ETHBTC veya EUR': 'E.g. ETH, ETHBTC or EUR',
  'ABD şirketinin adını veya sembolünü yaz.': 'Type the name or symbol of a US company.', 'Eklemek istediğin coin adını veya sembolünü yaz.': 'Type the name or symbol of a coin to add.', 'Aranıyor…': 'Searching…',
  'İşlem gören ABD hissesi bulunamadı.': 'No tradable US stock found.', 'Eşleşen coin, parite ya da hisse bulunamadı.': 'No matching coin, pair or stock found.', 'Binance’te eşleşme yok. Alpaca hisseleri:': 'No match on Binance. Alpaca stocks:',
  'Arama tamamlanamadı.': 'The search failed.', 'Alpaca hisse verileri alınamadı.': 'Could not load Alpaca stocks.', 'Binance pariteleri alınamadı.': 'Could not load Binance pairs.',
  'Ekle': 'Add', 'Zaten izleme listende': 'Already on your watchlist', 'Liste dolu (20/20)': 'List full (20/20)', '{0}/20 {1} izleniyor.': 'Watching {0} of 20 {1}.', 'parite': 'pairs',
  'USDT paritesi': 'USDT pair', '{0} · {1} fiyatı': '{0} · price in {1}', '{0} listesinden çıkar': 'Remove {0} from the watchlist', 'İzleme listesinden çıkar': 'Remove from watchlist', 'Liste boş. + ile varlık ekle.': 'The list is empty. Add something with +.',
  'İzleme listesi yüklenemedi.': 'Could not load the watchlist.', 'İzleme listesi yüklenemedi': 'Could not load the watchlist', 'İzleme listene bir ABD hissesi ekle.': 'Add a US stock to your watchlist.', 'İzleme listene bir varlık ekle.': 'Add something to your watchlist.',
  'Alpaca Paper · Hisse eklemek için + düğmesine bas.': 'Alpaca Paper · Press + to add a stock.', 'Parite eklenemedi.': 'Could not add it.', 'Parite kaldırılamadı.': 'Could not remove it.', '{0} izleme listene eklendi.': '{0} added to your watchlist.',
  '{0} izleme listesinden çıkarıldı.': '{0} removed from your watchlist.', 'Varlık yeniden eklenemedi.': 'Could not add it back.', 'Geri alma başarısız.': 'Undo failed.',

  // Command menu
  'Komut menüsünü kapat': 'Close the command menu', 'Nereye gitmek istersin?': 'Where do you want to go?', 'Sayfa veya işlem ara…': 'Search pages and actions…', 'Komutlar': 'Commands', 'gezin': 'move', 'kapat': 'close',
  'Grafik ve emir alanı': 'Chart and orders', 'Varlıklar ve performans': 'Holdings and performance', 'RSI botlarını yönet': 'Manage RSI bots', 'Emirleri filtrele': 'Filter orders', 'Coin veya hisse ara': 'Search coins and stocks',
  'Borsa API bağlantıları': 'Exchange API connections', 'Komut bulunamadı.': 'No command found.',

  // Settings page
  'Ayarlar · Kōdo': 'Settings · Kōdo', 'Kōdo uygulamasına dön': 'Back to Kōdo', '← Uygulamaya dön': '← Back to the app', 'Borsa bağlantıların. Anahtarların bu bilgisayarda şifreli saklanır.': 'Your exchange connections. Keys are stored encrypted on this computer.',
  'Binance Spot Testnet anahtarların. Yalnızca deneme bakiyesiyle işlem yapılır; anahtarlar ekranda tekrar gösterilmez.': 'Your Binance Spot Testnet keys. Trades use practice balance only; keys are never shown again.',
  'Bağlantı kontrol ediliyor': 'Checking connection', 'Bağlantı durumu kontrol ediliyor…': 'Checking the connection…', 'Binance bağlantısını kaydet': 'Save Binance connection',
  'Yalnızca sanal paper hesabına erişir. Anahtarlar kaydedilmeden önce paper hesap üzerinden doğrulanır.': 'Reaches only the practice paper account. Keys are checked with Alpaca before they are saved.', 'Sanal işlem': 'Practice trading',
  'Hesap durumu': 'Account status', 'Nakit': 'Cash', 'Alım gücü': 'Buying power', 'Portföy değeri': 'Portfolio value', 'Alpaca Paper hesabını aç': 'Open Alpaca Paper', 'Bağlantıyı kaldır': 'Disconnect', 'Paper hesabını bağla': 'Connect Paper account',
  'İstek tamamlanamadı (HTTP {0}).': 'The request failed (HTTP {0}).', 'Henüz Alpaca Paper hesabı bağlanmadı.': 'No Alpaca Paper account connected yet.',
  'Anahtarlar kayıtlı, Alpaca hesabı şu anda doğrulanamıyor.': 'Keys are saved, but the Alpaca account cannot be checked right now.', 'Alpaca Paper bağlı · {0} sanal hesap{1}': 'Alpaca Paper connected · {0} practice account{1}', '· işlem kısıtlı': '· trading restricted',
  'Testnet API kayıtlı': 'Testnet API saved', 'API bağlı değil': 'API not connected', 'Binance Testnet anahtarları kayıtlı. Güvenlik için anahtar değerleri gösterilmiyor.': 'Binance Testnet keys are saved. They are not shown, for safety.',
  'Henüz Binance API anahtarı kaydedilmedi.': 'No Binance API keys saved yet.', 'Binance bağlantısı kaydediliyor…': 'Saving the Binance connection…', 'Binance hesabı paneli güncelleniyor.': 'Your Binance account is being updated.', 'Doğrulanıyor…': 'Checking…',
  'Alpaca Paper bağlantısı ve kayıtlı anahtarlar kaldırıldı.': 'The Alpaca Paper connection and saved keys were removed.',

  // 404 page
  'Sayfa bulunamadı · Kōdo': 'Page not found · Kōdo', 'Bu sayfa burada yok (404).': 'This page does not exist (404).', 'Bağlantı değişmiş olabilir. Piyasa ekranına dönüp kaldığın yerden devam edebilirsin.': 'The link may have changed. Go back to the market page to carry on.',
  'Piyasaya dön': 'Back to market'
};

// Messages written by the server, some of them stored with a bot. The first entry that fits wins, so general ones come last.
const EN_SERVER = {
  'Kōdo yalnızca bu bilgisayardan ve kendi sayfasından kullanılabilir.': 'Kōdo can only be used from this computer and from its own page.',
  'Test sürecinde canlı Binance işlemleri kapalı. Profilinden ortamı Testnet\'e çevir.': 'Live Binance trading is switched off. Only Testnet can be used.',
  'Test sürecinde canlı işlem kapalı; şimdilik yalnızca Binance Testnet kullanılabilir.': 'Live trading is switched off; only Binance Testnet can be used.',
  'Ortam TESTNET veya LIVE olmalıdır.': 'The environment must be TESTNET or LIVE.', 'API Key ve API Secret boş olamaz.': 'API key and secret cannot be empty.',
  'Borsa ortamını veya API anahtarlarını değiştirmek için botu durdurup pozisyonu kapatın.': 'Stop the bot and close its position before changing the exchange environment or API keys.',
  'Binance API anahtarları başarıyla güncellendi.': 'Binance API keys updated.', 'Oturum açmanız gerekiyor.': 'You need to sign in.', 'Kullanıcı oturumu geçersiz.': 'The user session is not valid.', 'Kullanıcı bulunamadı.': 'User not found.',

  // Alpaca
  'Alpaca Paper emri reddetti (HTTP {0}). Alım gücünü, hisse miktarını ve işlem durumunu kontrol et.': 'Alpaca Paper refused the order (HTTP {0}). Check your buying power, the number of shares and the trading status.',
  'Alpaca Paper pozisyonları alınamadı (HTTP {0}).': 'Could not load Alpaca Paper positions (HTTP {0}).', 'Alpaca bağlantısını değiştirmek için önce çalışan hisse botlarını durdur.': 'Stop your running stock bots before changing the Alpaca connection.',
  'Alpaca bağlantısını değiştirmeden önce açık emirleri iptal et ve pozisyonları kapat.': 'Cancel open orders and close positions before changing the Alpaca connection.',
  'Önce Alpaca Paper hesabını bağla.': 'Connect your Alpaca Paper account first.', 'Önce profilinden Alpaca Paper hesabını bağla.': 'Connect your Alpaca Paper account in Settings first.', 'Önce profilden Alpaca Paper hesabını bağla.': 'Connect your Alpaca Paper account in Settings first.',
  'Hisse sembolü geçersiz.': 'The stock symbol is not valid.', 'Alpaca Paper\'da işlem gören hisse bulunamadı.': 'No such stock is traded on Alpaca Paper.',
  'Alpaca Paper API anahtarı doğrulanamadı. Profilindeki bağlantıyı kontrol et.': 'The Alpaca Paper API key was not accepted. Check the connection in Settings.',
  'Alpaca sembol kataloğu şu anda yoğun. Birkaç dakika sonra tekrar dene.': 'The Alpaca symbol list is busy. Try again in a few minutes.', 'Alpaca hisse kataloğu alınamadı (HTTP {0}).': 'Could not load the Alpaca stock list (HTTP {0}).',
  'İşlem yönü BUY veya SELL olmalıdır.': 'The side must be BUY or SELL.', 'Hisse miktarı geçersiz.': 'The number of shares is not valid.', 'Bu hisse Alpaca Paper\'da işlem görmüyor.': 'This stock is not traded on Alpaca Paper.',
  'Alpaca Paper boş emir yanıtı döndürdü.': 'Alpaca Paper returned an empty order response.', 'Alpaca Paper emir durumu için boş yanıt döndürdü.': 'Alpaca Paper returned an empty order status.', 'Idempotency-Key UUID biçiminde olmalıdır.': 'Idempotency-Key must be a UUID.',
  'Paper hesabında bu satış için yeterli hisse yok; açığa satış kapalı.': 'Your paper account does not hold enough shares for this sale; short selling is off.', 'Paper hesabında bu hisseden satış yapılabilecek miktar yok.': 'Your paper account has no shares of this stock available to sell.',
  'Alpaca paper hesabından geçerli yanıt alınamadı.': 'The Alpaca paper account did not return a valid response.', 'Alpaca paper API anahtarları doğrulanamadı. Paper hesabının API Key ve Secret değerlerini kontrol et.': 'The Alpaca paper API keys were not accepted. Check the API key and secret of your paper account.',
  'Alpaca paper hesabına şu anda bağlanılamıyor. İnternet bağlantısını kontrol et.': 'Cannot connect to the Alpaca paper account right now. Check your internet connection.',
  'Alpaca Paper bağlantısı gerekli.': 'An Alpaca Paper connection is needed.', 'Alpaca Paper hesabında işlem kısıtlı.': 'Trading is restricted on your Alpaca Paper account.',

  // Binance and market data
  'Bağlı servise (örneğin Binance) ulaşılamıyor. İnternet bağlantını ve borsaya erişimini kontrol et.': 'The exchange (for example Binance) cannot be reached. Check your internet connection and access to the exchange.',
  'Binance\'e ulaşılamıyor. İnternet bağlantını ve Binance erişimini kontrol et.': 'Binance cannot be reached. Check your internet connection and access to Binance.',
  'Binance bakiyesi alınamadı. Sürerse profilinden API anahtarlarını kontrol et.': 'Could not load the Binance balance. If this continues, check your API keys in Settings.',
  'Bir istekte en fazla 20 izleme paritesi alınabilir.': 'At most 20 pairs can be requested at once.', 'Binance Spot\'ta işlem gören bir parite seç.': 'Choose a pair traded on Binance Spot.',
  'Binance piyasa listesi alınamadı.': 'Could not load the Binance market list.', 'Binance fiyatları alınamadı.': 'Could not load Binance prices.', 'Binance boş yanıt döndürdü.': 'Binance returned an empty response.',
  'Binance verileri alınamadı. İnternet bağlantısını ve Binance erişimini kontrol edin.': 'Could not load Binance data. Check your internet connection and access to Binance.',
  'Binance mum verisi geçersiz.': 'The Binance candle data is not valid.', 'Binance mum verisi alınamadı.': 'Could not load Binance candles.', 'Binance mum verisi isteği kesildi.': 'The Binance candle request was interrupted.',
  'Binance mum verisi HTTP {0} ile reddedildi.': 'Binance refused the candle request (HTTP {0}).', 'Binance API bağlantısı gerekli.': 'A Binance API connection is needed.', 'Önce profilden Binance API bağlantısı kur.': 'Connect your Binance API in Settings first.',

  // Orders
  'Emir geçmişi en fazla 500 kayıt olarak istenebilir.': 'At most 500 orders can be requested.', 'Tarih aralığı geçersiz: başlangıç tarihi bitişten önce olmalı.': 'The date range is not valid: the start must be before the end.',
  'Emir filtresi geçersiz; Hepsi, Kullanıcı ya da Bot seç.': 'The order filter is not valid; choose Anyone, You or Bot.', 'Canlı emir için açık onay gerekli.': 'A live order needs explicit confirmation.',
  'Emir gönderilemedi. İşlem geçmişini kontrol edin.': 'The order could not be sent. Check the order history.', 'Idempotency-Key farklı bir emir isteği için daha önce kullanılmış.': 'This Idempotency-Key was already used for a different order.',
  'Bu hisse için sonuçlanmamış bir emir var; yeni emir gönderilmedi.': 'This stock already has an unfinished order; no new order was sent.', 'Önce Binance API anahtarlarını kaydedin.': 'Save your Binance API keys first.',
  'İşlem yönü ve tutarı geçerli olmalıdır.': 'The side and amount must be valid.', 'Başka bir bot işlemi sürüyor. Biraz sonra yeniden deneyin.': 'Another bot action is running. Try again shortly.',
  'Manuel işlem için bot durmuş ve bot pozisyonu kapalı olmalıdır.': 'For a manual order the bot must be stopped and its position closed.', 'Seçilen paritenin güncel fiyatı alınamadı.': 'Could not get the current price of this pair.',
  'Yetersiz kullanılabilir {0} bakiyesi.': 'Not enough available {0}.', 'Binance bu emri kabul etmedi; işlem yapılmadı. Yeni bir emir verebilirsin.': 'Binance did not accept this order; nothing was traded. You can place a new one.',
  'Binance emri reddetti: {0}': 'Binance refused the order: {0}',

  // Bots and limits
  'Bu uç kaldırıldı; sembol botlarını kullan.': 'This endpoint was removed; use the symbol bots.', 'BTC/USDT sembol botu çalışırken bu ayarlar değiştirilemez.': 'These settings cannot change while the BTC/USDT bot is running.',
  'RSI değerleri alış eşiği < giriş eşiği < satış eşiği sırasına uymalı.': 'RSI values must follow the order: oversold < buy trigger < sell.', 'Bot başlatılamadı; başlangıç hatası sunucu loguna kaydedildi.': 'The bot could not start; the error is in kodo.log.',
  'İzleme listesinde en fazla 20 varlık olabilir.': 'The watchlist can hold at most 20 assets.', 'İzleme listende en az bir varlık kalmalı.': 'The watchlist must keep at least one asset.',
  'Önce bu sembolün botunu durdur, ardından izleme listesinden çıkar.': 'Stop the bot for this symbol first, then remove it from the watchlist.',
  'Uygulama yeniden başlatıldı; güvenlik için bot otomatik durduruldu.': 'The app was restarted; the bot was stopped for safety.', 'Günlük zarar sınırı %0,01 ile %5 arasında olmalı.': 'The daily loss limit must be between 0.01% and 5%.',
  'Azami pozisyon %0,01 ile %50 arasında olmalı.': 'The maximum position must be between 0.01% and 50%.', 'Günlük alım sınırı 1 ile 20 arasında olmalı.': 'The daily buy limit must be between 1 and 20.',
  'Acil durdurma açık; bot yeni alım yapmıyor.': 'Emergency stop is on; the bot is not buying.', 'Günlük alım sınırı doldu ({0}/{1}). Yeni alım yarın açılır.': 'Daily buy limit reached ({0}/{1}). Buying resumes tomorrow.',
  'Günlük zarar hesaplanamadı; güvenlik için yeni alım yapılmıyor.': 'Today\'s loss could not be calculated; no new buys, for safety.', 'Günlük zarar sınırına ulaşıldı (%{0}). Yeni alım yarın açılır.': 'Daily loss limit reached ({0}%). Buying resumes tomorrow.',
  'RSI için yeterli mum yok ({0}/{1}). Yeni mumlar geldikçe bot değerlendirmeye başlayacak.': 'Not enough candles for RSI ({0}/{1}). The bot starts once more candles arrive.',
  'Son mum {0} dakika önce kapandı (piyasa kapalı ya da işlem az). RSI güncel; yeni mum gelince alım-satım değerlendirilecek.': 'The last candle closed {0} minutes ago (market closed or little trading). RSI is up to date; trading is considered when a new candle arrives.',
  'Emir durumu eşitleniyor; yeni emir gönderilmiyor.': 'Syncing the order status; no new orders are sent.', 'Alpaca Paper emri tamamlanmayı bekliyor.': 'Waiting for the Alpaca Paper order to complete.',
  'Alpaca\'da bu hisse için bekleyen başka bir emir var. Bot kendi hisselerini yönetmeye devam ediyor.': 'Alpaca has another pending order for this stock. The bot keeps managing its own shares.',
  'Kalan {0} adet {1} Binance\'in en küçük emir sınırının altında; satılamadı ve hesabında kaldı. Bot bu pozisyonu kapattı.': 'The remaining {0} {1} is below Binance\'s minimum order size; it could not be sold and stays in your account. The bot closed this position.',
  'Coinlerin bir kısmı Binance\'teki başka bir emirde kilitli; bot yalnızca boştakini satabilir.': 'Some coins are locked in another Binance order; the bot can only sell the free ones.',
  'Hesapta elle alınmış {0} adet {1} var. Bot bunları satmaz ve bu hissede alım yapmaz.': 'Your account holds {0} {1} bought by hand. The bot does not sell them and does not buy this stock.',
  '{0} zamanında yanıt vermedi (zaman aşımı). Bot bir sonraki turda tekrar deneyecek; sürerse internet veya VPN bağlantını kontrol et.': '{0} did not answer in time. The bot tries again on the next round; if this continues, check your internet or VPN.',
  '{0} sunucusuna bağlanılamadı. Bot bir sonraki turda tekrar deneyecek; internet veya VPN bağlantını kontrol et.': 'Could not connect to {0}. The bot tries again on the next round; check your internet or VPN.',
  '{0} API anahtarı reddedildi. Profilindeki bağlantıyı kontrol et.': '{0} refused the API key. Check the connection in Settings.', '{0} çok fazla istek nedeniyle geçici olarak sınırladı. Bot biraz sonra devam edecek.': '{0} is limiting requests for now. The bot continues shortly.',
  '{0} geçici bir sunucu hatası verdi (HTTP {1}). Bot bir sonraki turda tekrar deneyecek.': '{0} had a temporary server error (HTTP {1}). The bot tries again on the next round.',
  'Bot verisi veya emir servisi kullanılamıyor.': 'Bot data or the order service is unavailable.', 'Canlı Binance botunu başlatmak için açık onay gerekli.': 'Starting a live Binance bot needs explicit confirmation.',
  'Bu sembol için bot ayarı bulunamadı.': 'No bot settings found for this symbol.', 'Açık pozisyon veya emir var. Pozisyon yönetimi tamamlandıktan sonra botu durdurabilirsin.': 'There is an open position or order. You can stop the bot once it is closed.',
  'Bu sembol için çalışan bir bot yok.': 'No bot is running for this symbol.', 'Bu bot çalışırken ayarları değiştiremezsin.': 'You cannot change settings while this bot is running.', 'Ayar modu AUTO veya CUSTOM olmalıdır.': 'The settings mode must be AUTO or CUSTOM.',
  'RSI değerleri ve teyit sayısı geçersiz.': 'The RSI values or the confirmation count are not valid.', 'Bot yalnızca izleme listendeki sembollerde çalışabilir.': 'A bot can only run on symbols from your watchlist.',
  'RSI botu şu an Binance Spot USDT paritelerinde çalışır.': 'The RSI bot currently works on Binance Spot USDT pairs.', 'Sembol geçersiz.': 'The symbol is not valid.', 'Desteklenmeyen piyasa.': 'This market is not supported.',

  // General errors and field checks
  'Gönderilen bilgiler eksik ya da hatalı.': 'Some of the information sent is missing or wrong.', 'İstek okunamadı: alanlardan biri beklenmeyen biçimde gönderildi. Sayfayı yenileyip tekrar dene.': 'The request could not be read. Refresh the page and try again.',
  'Bu işlem bu adreste desteklenmiyor. Sayfayı yenileyip tekrar dene.': 'This action is not supported here. Refresh the page and try again.', 'İstek biçimi desteklenmiyor; bilgiler JSON olarak gönderilmeli.': 'The request format is not supported; send JSON.',
  'Beklenmeyen bir hata oluştu. Tekrar dene; sorun sürerse destek ekibine şu kodu ilet: {0}': 'Something went wrong. Try again; if it continues, open an issue on GitHub with this code: {0}',
  'Oturumun sona erdi. Tekrar giriş yap.': 'Your session has ended.', 'Bu işlem için yetkin yok.': 'You are not allowed to do this.', 'İstenen kayıt bulunamadı.': 'Not found.',
  'Bu işlem mevcut durumla çakışıyor. Sayfayı yenileyip tekrar dene.': 'This conflicts with the current state. Refresh the page and try again.', 'Çok fazla istek gönderildi. Biraz bekleyip tekrar dene.': 'Too many requests. Wait a moment and try again.',
  'Bağlı servis şu anda yanıt vermiyor. Biraz sonra tekrar dene.': 'The exchange is not answering right now. Try again shortly.', 'İstek tamamlanamadı (HTTP {0}).': 'The request failed (HTTP {0}).',
  'Geçerli bir e-posta adresi yaz (örnek: ad@alanadi.com).': 'Enter a valid email address (for example name@example.com).',
  'Devam etmek için 18 yaşından büyük olduğunu ve koşulları kabul ettiğini onaylamalısın.': 'To continue, confirm that you are over 18 and accept the terms.',
  'API anahtarı': 'API key', 'API gizli anahtarı': 'API secret', 'Sembol': 'Symbol', 'İşlem yönü': 'Side', 'Mod': 'Mode', 'Tutar': 'Amount', 'Miktar': 'Quantity', 'RSI giriş değeri': 'Buy trigger RSI',
  'RSI aşırı satım değeri': 'Oversold RSI', 'RSI aşırı alım değeri': 'Sell RSI', 'Onay sayısı': 'Confirmation count', 'Alan': 'Field',
  '{0} boş bırakılamaz.': '{0} cannot be empty.', '{0} bilgisi eksik.': '{0} is missing.', '{0} değeri geçersiz: "{1}".': '{0} is not valid: "{1}".', '{0} onaylanmalı.': '{0} must be confirmed.', '{0} biçimi geçersiz.': '{0} has the wrong format.',
  '{0} sıfırdan büyük olmalı.': '{0} must be greater than zero.', '{0} negatif olamaz.': '{0} cannot be negative.', '{0} çok fazla basamak içeriyor.': '{0} has too many digits.', '{0} {1}–{2} karakter olmalı.': '{0} must be {1}–{2} characters.',
  '{0} en az {1} karakter olmalı.': '{0} must be at least {1} characters.', '{0} en fazla {1} karakter olabilir.': '{0} can be at most {1} characters.', '{0} en az {1} olmalı.': '{0} must be at least {1}.', '{0} en fazla {1} olabilir.': '{0} can be at most {1}.', '{0} geçersiz.': '{0} is not valid.'
};

let storedLanguage = null;
try { storedLanguage = localStorage.getItem('language'); } catch { /* fall back to the browser's language */ }
const language = storedLanguage === 'tr' || storedLanguage === 'en' ? storedLanguage : /^tr\b/i.test(navigator.language) ? 'tr' : 'en';
const locale = language === 'tr' ? 'tr-TR' : 'en-GB';

function translated(text) {
  if (language === 'tr') return text;
  const core = text.trim();
  return EN[text] ?? (EN[core] ? text.replace(core, () => EN[core]) : text);
}
// t('Kaydet') or t`${count} emir`: the values go where the translation puts them.
function t(text, ...values) {
  const key = Array.isArray(text) ? text.reduce((joined, part, index) => `${joined}{${index - 1}}${part}`) : text;
  return translated(key).replace(/\{(\d)\}/g, (_, index) => values[index]);
}
const serverPatterns = Object.entries(EN_SERVER).filter(([key]) => key.includes('{0}')).map(([key, text]) => [
  new RegExp(`^${key.replace(/[.*+?^$()|[\]\\]/g, '\\$&').replace(/\{\d\}/g, '(.+)')}$`, 's'), text]);
function serverText(message) {
  if (language === 'tr' || !message) return message;
  if (EN_SERVER[message]) return EN_SERVER[message];
  for (const [pattern, text] of serverPatterns) {
    const match = pattern.exec(message);
    // A value can be a field name to translate or a number written with a decimal comma.
    if (match) return text.replace(/\{(\d)\}/g, (_, index) => {
      const value = match[Number(index) + 1];
      return EN_SERVER[value] ?? value.replace(/^(\d+),(\d+)$/, '$1.$2');
    });
  }
  return message;
}

document.documentElement.lang = language;
if (language === 'en') {
  const texts = document.createTreeWalker(document.documentElement, NodeFilter.SHOW_TEXT);
  while (texts.nextNode()) texts.currentNode.data = translated(texts.currentNode.data);
  for (const name of ['aria-label', 'title', 'placeholder']) {
    document.querySelectorAll(`[${name}]`).forEach(element => element.setAttribute(name, translated(element.getAttribute(name))));
  }
}
document.querySelectorAll('[data-language]').forEach(button => {
  const other = language === 'tr' ? 'en' : 'tr';
  button.textContent = other.toUpperCase();
  button.lang = other;
  button.setAttribute('aria-label', other === 'en' ? 'Switch to English' : 'Türkçeye geç');
  button.title = button.getAttribute('aria-label');
  button.addEventListener('click', () => {
    try { localStorage.setItem('language', other); } catch { return; }
    location.reload();
  });
});
