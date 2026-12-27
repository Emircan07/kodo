# Kōdo

Kendi bilgisayarında çalışan bir alım satım botu. **Binance Spot Testnet**'te (kripto) ve **Alpaca Paper**'da (ABD hisseleri) RSI kuralıyla, yalnızca deneme parasıyla alıp satar. Hesap, sunucu ya da abonelik yok.

[English](README.md) | **Türkçe**

> **Yatırım tavsiyesi değildir.** Kōdo öğrenmek ve denemek içindir. Gerçek parayla işlem kapalıdır. Deneme ağındaki sonuçlar, bir stratejinin gerçek piyasada ne kazandıracağını göstermez.

![Botlar sayfası: üstte günlük limitler, altta RSI göstergesiyle BTCUSDT botu](docs/images/bots.tr.png)

## Ne yapar

- **Botlar:** İzleme listendeki her coin ya da hisse için ayrı bir RSI botu. Varsayılan ayarda RSI'ın 30'un altına düşmesini bekler, 35'in üstüne çıkınca alır; 70'in üstünde ya da daha önce stop veya hedef fiyatında satar. Değerleri her bot için değiştirebilirsin. Botlar sen durdurana kadar çalışır.
- **Limitler:** Günlük azami zararı, günlük alım sayısını ve pozisyon büyüklüğünü belirlersin. **Acil durdur** tüm yeni alımları hemen keser; satışlar sürer.
- **Elle emir:** Grafik sayfasından piyasa fiyatıyla alıp satabilirsin; göndermeden önce onay istenir.
- **Portföy ve geçmiş:** Bakiyelerin, gerçekleşen kâr ve zararın ve bütün emirler; hangisini senin, hangisini botun verdiği yazar.

Arayüz Türkçe ve İngilizcedir. Tarayıcının dilini izler; sağ üstteki **TR** / **EN** düğmesiyle değiştirebilirsin.

## Kurulum

PowerShell'i aç ve sırayla çalıştır:

```powershell
winget install OpenJS.NodeJS.LTS
winget install EclipseAdoptium.Temurin.25.JDK
```

Yeni programları görmesi için PowerShell'i kapatıp yeniden aç, sonra:

```powershell
npm install -g https://github.com/Emircan07/kodo/archive/refs/heads/main.tar.gz
kodo
```

Node.js 20 veya üstü ve Java 25 veya üstü zaten kuruluysa ilk iki satırı atla. `kodo` ilk çalıştığında gerekenleri indirip uygulamayı hazırlar, bu birkaç dakika sürer. Sonra uygulama tarayıcında `http://127.0.0.1:8322` adresinde açılır. Sonraki seferlerde `kodo` yazman yeter. Veritabanı içindedir, ayrıca kurmazsın.

- **Güncelleme:** `npm install -g` satırını yeniden çalıştır. Verilerin kalır.
- **Kaldırma:** `npm uninstall -g kodo`. Verilerin kullanıcı klasöründeki `kodo-data` klasöründe kalır.
- **"running scripts is disabled" hatası:** Onun yerine `npm.cmd` ve `kodo.cmd` yaz.
- **macOS ve Linux:** Aynı `npm` satırı ve `kodo` komutu çalışmalı, ama denenmedi.

## Borsayı bağla

**Ayarlar**'ı (dişli simgesi) aç ve anahtarları yapıştır. İkisinden biri yeter.

| Borsa | Anahtar nereden alınır |
|---|---|
| Binance Spot Testnet | [testnet.binance.vision](https://testnet.binance.vision/) adresinde oturum aç ve HMAC anahtarı oluştur. Gerçek Binance hesabının anahtarları burada çalışmaz |
| Alpaca Paper | [alpaca.markets](https://app.alpaca.markets/paper/dashboard/overview) adresinde ücretsiz hesap aç, Paper hesabına geç ve API anahtarı oluştur |

Binance bazı ağlarda engellidir. Grafikte borsaya ulaşılamadığı yazıyorsa `BINANCE_PROXY_URL` ortam değişkenine bir HTTP proxy adresi yaz, örneğin `http://proxy.example:3128`. Bunu yalnızca Binance trafiği kullanır.

## Başlamadan önce bil

- **Botlar ve stoplar yalnızca Kōdo açıkken çalışır.** Stop fiyatını uygulama kendisi izler; borsada bekleyen bir emir değildir. Uygulamayı kapatırsan ya da bilgisayar uyursa açık pozisyon izlenmez.
- **Yeniden başlatınca botlar alım yapmaz**; önce üzerlerindeki **Devam et** düğmesine basman gerekir. Açık pozisyonu yönetmeyi sürdürürler.
- **Varsayılan hedef komisyondan küçük.** Binance'in standart komisyonu alış ve satış için toplam %0,2 kadardır; bot ise %0,14 kadar küçük bir kâr hedefleyebilir. Varsayılan strateji gerçek parayla büyük olasılıkla zarar ederdi. Onu bir başlangıç noktası olarak gör.

## Verilerin

- Her şey bilgisayarında, kullanıcı klasöründeki `kodo-data` klasöründe durur.
- API anahtarları şifreli saklanır, ama onları açan anahtar da aynı klasördedir. Klasörü paylaşma. Yedekleyeceksen Kōdo kapalıyken tamamını kopyala.
- Uygulamada oturum açma yoktur. Yalnızca kendi bilgisayarına yanıt verir ve başka sitelerden gelen istekleri reddeder. İnternete açma.
- Ortak kullanılan bir bilgisayarda, uygulama açıkken oturumu açık olan diğer hesaplar da ona ulaşabilir. İşin bitince kapat.

## Geri bildirim

Hata mı buldun, fikrin mi var? Türkçe ya da İngilizce [bir kayıt aç](https://github.com/Emircan07/kodo/issues).

## Geliştirme

Java 25, Spring Boot, PostgreSQL ve sade HTML, CSS, JavaScript.

```sh
./mvnw test
node --test src/test/js/i18n.test.mjs
node bin/kodo.mjs
```

Testler kendi geçici veritabanını açar. `KODO_DATA` veri klasörünü, `KODO_PORT` portu değiştirir; böylece değişiklikleri kendi verine dokunmadan denersin. Alım satım kuralı `strategy/RsiStrategyService.java` dosyasında, sayfalar `src/main/resources/static` içindedir. Metinler Türkçe yazılır, İngilizceleri `static/js/i18n.js` dosyasındadır; eksik kalan olursa bir test hata verir.

## Lisans

[PolyForm Noncommercial 1.0.0](LICENSE.md). Kōdo'yu ticari olmayan amaçlarla kullanabilir, değiştirebilir ve paylaşabilirsin. Satmak ya da ticari amaçla kullanmak için ayrıca izin gerekir. Her kopyada lisansı ve [NOTICE](NOTICE) satırını koru. Bu bir özettir; geçerli olan İngilizce lisans metnidir.
