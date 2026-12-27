import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const source = readFileSync(new URL('../../main/resources/static/js/i18n.js', import.meta.url), 'utf8');
function load(browserLanguage, stored = null) {
  return vm.runInNewContext(`${source}; ({ t, serverText, language })`, {
    navigator: { language: browserLanguage }, localStorage: { getItem: () => stored }, NodeFilter: { SHOW_TEXT: 4 },
    document: { documentElement: {}, createTreeWalker: () => ({ nextNode: () => false }), querySelectorAll: () => [] }
  });
}

test('the browser language decides until one is chosen', () => {
  assert.equal(load('tr-TR').language, 'tr');
  assert.equal(load('de').language, 'en');
  assert.equal(load('tr', 'en').language, 'en');
});

test('values are placed in the translated text', () => {
  const english = load('en');
  assert.equal(english.t`${3} eşleşen emir`, 'Matching orders: 3');
  assert.equal(load('tr').t`${3} eşleşen emir`, '3 eşleşen emir');
  assert.equal(english.t(' · bakiyeni aşıyor'), ' · more than your balance');
});

test('server messages are translated with their values and field names', () => {
  const { serverText } = load('en');
  assert.equal(serverText('API anahtarı 1–512 karakter olmalı.'), 'API key must be 1–512 characters.');
  assert.equal(serverText('RSI giriş değeri en az 1 olmalı.'), 'Buy trigger RSI must be at least 1.');
  assert.equal(serverText('Günlük zarar sınırına ulaşıldı (%2,00). Yeni alım yarın açılır.'), 'Daily loss limit reached (2.00%). Buying resumes tomorrow.');
  assert.equal(serverText('Something new'), 'Something new');
  assert.equal(serverText(undefined), undefined);
});
