const $ = id => document.getElementById(id);

async function request(url, method = 'GET', body) {
  const response = await fetch(url, body === undefined ? { method }
    : { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  const responseText = await response.text();
  let payload = {};
  try { payload = responseText ? JSON.parse(responseText) : {}; } catch { /* Non-JSON API error */ }
  if (!response.ok) throw new Error(serverText(payload.message) || serverText(payload.detail) || payload.title || t`İstek tamamlanamadı (HTTP ${response.status}).`);
  return payload;
}
function usd(value) {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 2 }).format(Number(value || 0));
}
async function loadAlpacaPaper() {
  const status = $('alpaca-notice');
  try {
    const connection = await request('/api/user/alpaca-paper');
    if (!connection.connected) {
      status.textContent = t('Henüz Alpaca Paper hesabı bağlanmadı.');
      $('alpaca-account').classList.add('hidden');
      $('alpaca-disconnect').hidden = true;
      return;
    }
    $('alpaca-disconnect').hidden = false;
    if (!connection.account) {
      status.textContent = serverText(connection.error) || t('Anahtarlar kayıtlı, Alpaca hesabı şu anda doğrulanamıyor.');
      status.classList.add('error');
      $('alpaca-account').classList.add('hidden');
      return;
    }
    const account = connection.account;
    status.classList.remove('error');
    status.textContent = t`Alpaca Paper bağlı · ${account.currency} sanal hesap${account.tradingBlocked ? t(' · işlem kısıtlı') : ''}`;
    $('alpaca-account-status').textContent = account.status;
    $('alpaca-cash').textContent = usd(account.cash);
    $('alpaca-buying-power').textContent = usd(account.buyingPower);
    $('alpaca-portfolio-value').textContent = usd(account.portfolioValue);
    $('alpaca-account').classList.remove('hidden');
    $('alpaca-api-key').value = '';
    $('alpaca-api-secret').value = '';
  } catch (error) {
    status.textContent = error.message;
    status.classList.add('error');
  }
}
async function loadBinanceSettings() {
  const notice = $('binance-notice');
  try {
    const settings = await request('/api/user/api-keys');
    $('binance-state-pill').textContent = settings.configured ? t('Testnet API kayıtlı') : t('API bağlı değil');
    notice.classList.remove('error');
    notice.textContent = settings.configured
      ? t('Binance Testnet anahtarları kayıtlı. Güvenlik için anahtar değerleri gösterilmiyor.')
      : t('Henüz Binance API anahtarı kaydedilmedi.');
  } catch (error) {
    notice.textContent = error.message;
    notice.classList.add('error');
  }
}
$('binance-form').addEventListener('submit', async event => {
  event.preventDefault();
  const button = $('binance-save'); button.disabled = true; button.textContent = t('Kaydediliyor…');
  $('binance-notice').textContent = t('Binance bağlantısı kaydediliyor…');
  try {
    await request('/api/user/api-keys', 'POST', {
      apiKey: $('binance-api-key').value.trim(),
      apiSecret: $('binance-api-secret').value.trim()
    });
    $('binance-api-key').value = ''; $('binance-api-secret').value = '';
    await loadBinanceSettings();
    $('binance-notice').textContent += t(' Binance hesabı paneli güncelleniyor.');
  } catch (error) {
    $('binance-notice').textContent = error.message;
    $('binance-notice').classList.add('error');
  } finally { button.disabled = false; button.textContent = t('Binance bağlantısını kaydet'); }
});
$('alpaca-form').addEventListener('submit', async event => {
  event.preventDefault();
  const button = $('alpaca-connect');
  button.disabled = true; button.textContent = t('Doğrulanıyor…');
  try {
    await request('/api/user/alpaca-paper', 'PUT', {
      apiKey: $('alpaca-api-key').value.trim(), apiSecret: $('alpaca-api-secret').value.trim()
    });
    $('alpaca-api-key').value = ''; $('alpaca-api-secret').value = '';
    await loadAlpacaPaper();
  } catch (error) {
    $('alpaca-notice').textContent = error.message;
    $('alpaca-notice').classList.add('error');
  } finally { button.disabled = false; button.textContent = t('Paper hesabını bağla'); }
});
$('alpaca-disconnect').addEventListener('click', async () => {
  const button = $('alpaca-disconnect'); button.disabled = true;
  try {
    await request('/api/user/alpaca-paper', 'DELETE');
    $('alpaca-account').classList.add('hidden');
    $('alpaca-notice').classList.remove('error');
    $('alpaca-notice').textContent = t('Alpaca Paper bağlantısı ve kayıtlı anahtarlar kaldırıldı.');
    button.hidden = true;
  } catch (error) { $('alpaca-notice').textContent = error.message; $('alpaca-notice').classList.add('error'); }
  finally { button.disabled = false; }
});

loadBinanceSettings();
loadAlpacaPaper();
