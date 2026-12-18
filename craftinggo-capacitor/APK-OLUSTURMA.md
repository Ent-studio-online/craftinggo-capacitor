# Crafting-GO — Tabletten APK Oluşturma

Bu proje artık Netlify'a bağımlı değil; tüm oyun dosyaları projenin içine gömülü.
Android Studio bir tablette çalışmadığı için APK'yı **GitHub Actions** (ücretsiz bulut
derleme servisi) ile üreteceğiz. Tüm işlem tarayıcıdan, tabletten yapılabilir.

## 1) GitHub hesabı aç (yoksa)
github.com adresine tabletinizin tarayıcısından gidip ücretsiz hesap oluşturun.

## 2) Yeni bir repository (depo) oluştur
- Sağ üstteki "+" simgesine, ardından "New repository" diyin.
- İsim verin (örn. `craftinggo-app`), "Private" seçili kalabilir, "Create repository"
  deyin.

## 3) Proje dosyalarını yükle
- Açılan depo sayfasında "uploading an existing file" bağlantısına dokunun.
- Bu zip'in içindeki **tüm dosya ve klasörleri** (www, android, .github, package.json,
  capacitor.config.json, .gitignore) seçip sürükleyip bırakın ya da tek tek ekleyin.
  (node_modules klasörü zip'te yok — buna gerek yok, derleme sırasında otomatik
  kuruluyor.)
- Alttaki "Commit changes" tuşuna basın.

## 4) Derlemenin otomatik başlamasını bekleyin
- Depo sayfasında üstteki "Actions" sekmesine girin.
- "Crafting-GO APK Build" adında bir çalışma otomatik başlamış olmalı (dosya
  yüklemek bunu tetikler). Yeşil tik olana kadar bekleyin — genelde birkaç dakika
  sürer.
- Başlamadıysa veya tekrar derlemek isterseniz: Actions sekmesinde soldan
  "Crafting-GO APK Build" iş akışını seçip "Run workflow" tuşuna basabilirsiniz.

## 5) APK'yı indirin
- Derleme bittiğinde (yeşil tik), o çalışmanın sayfasına girin.
- En altta "Artifacts" bölümünde "craftinggo-debug-apk" dosyasını göreceksiniz —
  dokunup indirin. İndirilen şey bir .zip; içinde `app-debug.apk` var.

## 6) Tablete kurun
- İndirilen zip'i tabletinizde açıp `app-debug.apk` dosyasına dokunun.
- İlk kurulumda Android "Bilinmeyen kaynaklardan yükleme"ye izin vermenizi
  isteyebilir — ayarlardan izin verip kuruluma devam edin.

## Not — sonraki güncellemeler
Oyunda değişiklik yaptığımda size yine `www/` klasörünün güncel halini vereceğim.
Onu aynı depoda eski `www/` klasörünün üstüne yükleyip "Commit changes" demeniz
yeterli — Actions otomatik olarak yeni bir APK üretir, 4. ve 5. adımları tekrarlarsınız.

## Not — paket adı ve imza
APK'nın paket adı (`com.entstudio.craftinggo`) eskisiyle aynı korundu. Bu derleme
"debug" imzasıyla yapılır; bu, kendi cihazınıza veya arkadaşlarınıza APK olarak
dağıtmak için sorunsuz çalışır. İleride Play Store'a yüklemek isterseniz, o zaman
ayrı bir "release" imzası ayarlamamız gerekir — isterseniz o adımı ayrıca
hazırlarım.
