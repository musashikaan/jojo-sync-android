# JoJo Sync – Android uygulaması (Android Studio'suz, GitHub'da derleme)

Tablette normal **Netflix uygulaması** ile izlenir. JoJo Sync arka planda sunucuya bağlanır
ve Netflix'i, Bluetooth kulaklığın kullandığı medya kontrolüyle otomatik durdurur/oynatır.

## 1) APK'yı GitHub'da derlet

1. github.com → sağ üst **+** → **New repository** → adı `jojo-sync-android` → **Create repository**.
2. **"uploading an existing file"** linkine tıkla.
3. Bilgisayarda `android` klasörünü aç. **İçindeki her şeyi** (`.github`, `app`, `build.gradle.kts`,
   `settings.gradle.kts`, `gradle.properties`, `KURULUM.md`) seçip tarayıcıdaki kutuya sürükle.
   (`android` klasörünün kendisini değil, içindekileri.)
4. **Commit changes**.
5. Üstteki **Actions** sekmesine geç. "APK derle" çalışıyor olmalı (sarı daire). 5-10 dk bekle.
   - Yeşil tik ✓ → üzerine tıkla → sayfanın altında **Artifacts → JoJoSync-apk** → indir.
     Zip'in içinde `app-debug.apk` var.
   - Kırmızı çarpı ✗ → tıkla → kırmızı adımı aç → hata yazısının ekran görüntüsünü Claude'a at.

**Actions'ta hiçbir şey çıkmıyorsa** `.github` klasörü yüklenmemiştir (gizli klasör olduğu için olabilir).
Çözüm: **Actions → "set up a workflow yourself"** → açılan editöre `.github/workflows/build.yml`
dosyasının içeriğini yapıştır → **Commit changes**.

## 2) Önce kendi telefonunda dene

1. APK'yı telefona at (WhatsApp/Drive), aç, "bilinmeyen kaynaklara izin ver" → kur.
2. Aşağıdaki "Uygulamayı ayarla" adımlarını yap.
3. Laptopta eklentiyle aynı odaya bağlan. Telefonda Netflix uygulamasında aynı bölümü aç.
4. Laptopta durdur → telefon da durmalı. Telefonda durdur → laptop durmalı.

## 3) Uygulamayı ayarla (telefon ve tablette aynı)

1. **Android 13+ önemli:** Dosyadan kurulan uygulamalara bildirim erişimi kilitli gelir.
   Uygulamada **"1) Bildirim erişimi ver"** → listede JoJo Sync'e dokun (izin vermeyebilir, sorun değil).
   Sonra *Ayarlar → Uygulamalar → JoJo Sync → sağ üst ⋮ → "Kısıtlanmış ayarlara izin ver"*.
   Tekrar **"1) Bildirim erişimi ver"** → JoJo Sync'i aç.
2. Sunucu adresi (`wss://...onrender.com`), oda kodu (laptoptakiyle aynı), ad → **"2) Bağlan"**.
3. "Odaya bağlı ✓" yazınca Netflix uygulamasını açıp izlemeye başla.
4. Pil tasarrufu kapatıyorsa: *Ayarlar → Uygulamalar → JoJo Sync → Pil → Kısıtlanmamış*.

## Bilinen sınırlar

- **Sarma ve kayma düzeltme**, Netflix'in medya oturumunda konum bildirmesine bağlı. Bildirmiyorsa
  oynat/durdur/takılınca bekleme yine çalışır; sarınca diğeri de elle sarar.
