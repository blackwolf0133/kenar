# Kenar · PDF okuma odası

PDF kitaplar için Android okuma uygulaması: altını çiz, kenarına not düş, beğendiğin satırı şık bir alıntı kartına dönüştürüp paylaş. Metin görünümünde yazı boyutunu istediğin gibi ayarla, kitabı Türkçe sesle dinle.

## İndir

**[En son APK'yı indir](update/)**: `update` klasöründeki `Kenar-x.y.z.apk` dosyası.

Uygulama bir kez kurulduktan sonra kendini **uygulama içinden günceller**:

- Ekranlar ve özellikler arka planda kendiliğinden iner, kurulum gerekmez.
- Telefona özel kısımlar değiştiğinde uygulama yeni sürümü indirir, doğrular ve Android'in kurulum ekranını açar.

## Güncelleme kanalı

| Dosya | Ne işe yarar |
|---|---|
| `update/latest.json` | Uygulamanın denetlediği güncelleme bilgisi (sürüm, SHA-256, notlar) |
| `update/Kenar-*.apk` | Son Android sürümü |
| `update/web-*.zip` | Kurulumsuz içerik güncellemesi |
| `src/` | Uygulamanın kaynak kodu ve derleme betikleri |

İndirilen her dosya SHA-256 ile doğrulanır. Bir içerik güncellemesi uygulamayı açtırmazsa uygulama bir önceki sürüme kendiliğinden döner.

> İmza anahtarı (`kenar.jks`) bu repoda **yoktur** ve olmamalıdır. Güncellemeler aynı anahtarla imzalanmak zorundadır.
