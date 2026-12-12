# JOE IPTV Türkiye (Android)

`iptv-master.zip` içindeki Türkiye yayın listelerini (`tr.m3u`, `tr_onetv.m3u`, `tr_gem.m3u`) kullanan Media3 (ExoPlayer) tabanlı Android IPTV oynatıcı projesi.

## Özellikler
- **256 Türkiye Kanalı:** `app/src/main/assets/` altına gömülü `tr.m3u`, `tr_onetv.m3u` ve `tr_gem.m3u` listeleri.
- **Media3 ExoPlayer:** HLS (`.m3u8`) canlı yayın desteği, yönlendirme (redirect) ve özel User-Agent uyumluluğu.
- **Arama ve Kaynak Sekmeleri:** Tümü, Ulusal & Yerel (TR), OneTV ve GEM sekmeleri ile anlık kanal filtreleme.
- **Tam Ekran Modu:** Yatay tam ekran oynatıcı geçişi.
- **GitHub Actions Otomatik APK:** `.github/workflows/build.yml` üzerinden otomatik `app-debug.apk` derlemesi.
