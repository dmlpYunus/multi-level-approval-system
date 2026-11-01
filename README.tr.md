<div align="center">

# Multi-Level Approval System

**Kritik istekler için hızlı ve güvenli, çok onaycılı bir onay kapısı. Bir borsa alım-satım platformu üzerinde gösteriliyor.**

[English](README.md) · [Türkçe](README.tr.md)

</div>

> [!NOTE]
> 🚧 **Aktif geliştirme aşamasında.** Bu README önce yazıldı ve projenin spesifikasyonu olarak kullanılıyor. *Planlandı* olarak işaretlenen bölümler henüz tamamlanmadı.

---

## Bu proje nedir?

Bazı işlemler, tek bir kişinin başlatamayacağı kadar tehlikelidir. Çalışmadan önce doğru kişilerin, doğru *sayıda* ve belirli bir süre içinde onay vermesi gerekir.

**Multi-Level Approval System** tam olarak bu kapıdır:

- Her isteğin bir **önem seviyesi** vardır. Ölçek ayarlanabilir (ulusal bir uyarı sistemi 0–10 kullanabilir); demo **0–5** kullanır.
- Her seviyenin bir **kuralı (policy)** vardır. Kural şunları belirler: kimler onaylayabilir, kaç onay gerekir, onaycıların ne kadar süresi var ve süre dolunca ne olur.
- İstek ancak kural karşılandığında çalışır. Karşılanmazsa engellenir. **Süre dolduğunda hiçbir istek otomatik onaylanmaz.**

Onay motoru belirli bir iş alanına bağlı değildir. Bu repoda bir **borsa alım-satım platformu** üzerinde gösteriliyor: alım veya satım emri tutarına göre bir önem seviyesi alır ve büyük emirler (simüle edilmiş) borsaya gönderilmeden önce onaylanmak zorundadır. Aynı motor ödemeleri, production deploy'larını, yetki taleplerini ya da kamuya yönelik uyarı mesajlarını da koruyabilir.

### Motivasyon

Fikir, **ulusal acil durum uyarı sistemlerinden** (cell broadcast) geliyor. *"İstanbul'da deprem"* gibi bir mesaj saniyeler içinde ülkedeki tüm telefonlara gönderilebilir. Bu da birbirine ters düşen iki zorunluluk doğurur:

| Zorunluluk | Neden önemli |
|---|---|
| **Sahte bir uyarı imkânsız olmalı** | Hesabı ele geçirilmiş ya da dikkatsiz tek bir operatör milyonlarca kişiye ulaşamamalı. Her mesaj birden fazla yetkilinin onayından geçmeli. |
| **Gerçek bir uyarı gecikmemeli** | Acil bir durumda dakikalar önemlidir. Onaycılara anında ulaşılmalı ve hızlı karar verebilmeliler. |

Bu yüzden sistem iki hedef üzerine kurulu: **hız** ve **güvenlik**.

---

## İçindekiler

- [Hızlı başlangıç](#hızlı-başlangıç)
- [Özellikler](#özellikler)
- [Ekran görüntüleri](#ekran-görüntüleri)
- [Onay nasıl işler](#onay-nasıl-işler)
- [Mimari](#mimari)
- [Teknolojiler](#teknolojiler)
- [Tasarım kararları](#tasarım-kararları)
- [Güvenlik](#güvenlik)
- [Motoru başka bir alanda kullanmak](#motoru-başka-bir-alanda-kullanmak)
- [API](#api)
- [Testler](#testler)
- [Proje yapısı](#proje-yapısı)
- [Yapılandırma](#yapılandırma)
- [Yol haritası](#yol-haritası)
- [Lisans](#lisans)

---

## Hızlı başlangıç

Docker yeterli. Tek komut her şeyi derler ve başlatır: PostgreSQL, Kafka, borsa simülatörü, backend ve web uygulaması.

```bash
git clone https://github.com/dmlpYunus/multi-level-approval-system.git
cd multi-level-approval-system
docker compose up --build --wait
```

İlk çalıştırmada imajlar derlendiği için birkaç dakika sürer. Ardından **http://localhost:4200** adresini aç ve trader, onaycı ya da admin olarak tek tıkla giriş yap. Web uygulaması varsayılan olarak İngilizce açılır; TR/EN düğmesiyle Türkçeye geçebilirsin. API Swagger UI'da da duruyor: **http://localhost:8080/swagger-ui.html**.

`docker compose down` her şeyi durdurur; `docker compose down -v` veritabanını da siler.

`POST /api/auth/login` ile giriş yap, dönen `accessToken`'ı **Authorize** düğmesine yapıştır ve API'yi o kullanıcı olarak çağır. Tüm demo kullanıcıların şifresi `demo`:

| Kullanıcı adı | İsim | Rol |
|---|---|---|
| `trader`, `trader2` | Deniz Yılmaz, Selin Arslan | Trader |
| `approver5` | Elif Demir | Onaycı, seviye 5 |
| `approver4` | Mert Kaya | Onaycı, seviye 4 |
| `approver3` | Zeynep Çelik | Onaycı, seviye 3 |
| `approver2` | Can Öztürk | Onaycı, seviye 2 |
| `admin` | Admin | Admin |

Dene: `trader` olarak `POST /api/orders` ile `{"symbol":"THYAO","side":"BUY","quantity":1000,"price":60.00}` gönder (60.000 TL, seviye 3; trader seviyeyi görmez). Seviyesi 3 veya üstü olan iki onaycıyla giriş yap, isteği `GET /api/approvals/pending` içinde bul ve onayla. Tekrar `trader` olarak `GET /api/orders/{id}` emrin `APPROVED` olduğunu gösterir.

### Geliştirme

PostgreSQL ile Kafka'yı Docker'da, backend ile web uygulamasını kendi makinende çalıştır. Java 25 ve Node.js 22 veya üstü gerekiyor.

```bash
docker compose up -d postgres kafka exchange
cd backend && ./mvnw spring-boot:run
# ikinci bir terminalde
cd frontend && npm install && npm start
```

4200 portundaki geliştirme sunucusu her değişiklikte yenilenir ve `/api` isteklerini 8080 portundaki backend'e iletir. Tüm yığın çalışıyorsa önce onun backend'ini ve web uygulamasını durdur, çünkü aynı portları kullanıyorlar: `docker compose stop backend frontend`.

---

## Özellikler

**Trader**
- Alım/satım emri verir. Sistem her emrin önem seviyesini tutarına göre kendisi belirler; trader seviyeyi ne seçer ne de görür.
- Onay bekleyen emrini iptal edebilir.
- Emrin durumunu canlı izler: onay bekliyor → onaylandı → gerçekleşti.
- Her adımda bildirim alır.

**Onaycı**
- Bir istek karar beklediği anda bildirim alır.
- Bekleyen istekleri canlı güncellenen bir listede, her birinin son tarihine geri sayımla görür.
- Web uygulamasından ya da mail veya SMS'teki imzalı linkten onaylar veya reddeder. Yüksek seviyeli kararlarda tek kullanımlık kod istenir.

**Admin**
- Onaycıları, onay seviyelerini ve geçici atamaları yönetir (örneğin bir onaycının izinli olduğu dönem için).
- Her önem seviyesinin kuralını düzenler: gereken onay sayısı, süre, tek kullanımlık kod, SMS.
- Takılan bir isteği tek başına onaylayabilir (bypass). Bu işlem tek kullanımlık kod, zorunlu gerekçe ve diğer tüm adminlere anında bildirimle korunur.
- Değiştirilemez denetim kaydını inceler.

**Platform**
- Baştan sona olay tabanlı. Polling yok.
- Karar süresi (istek → nihai karar) ölçülür ve seviye bazında gösterilir.

---

## Ekran görüntüleri

> *Planlandı.* Ekran görüntüleri aynı demo verisiyle Playwright tarafından otomatik üretilir, böylece her zaman güncel arayüzle eşleşir.

<!--
| Trader paneli | Onaycı gelen kutusu |
|---|---|
| ![](docs/images/trader-dashboard.png) | ![](docs/images/approver-inbox.png) |
-->

---

## Onay nasıl işler

### Temel kavramlar

| Terim | Anlamı |
|---|---|
| **İstek (Request)** | Çalışmadan önce onay gereken şey, örneğin bir alım-satım emri. |
| **Önem seviyesi** | `0`'dan ayarlanabilir bir üst sınıra kadar (demoda `5`). Hangi kuralın uygulanacağını belirler. Seviye `0` onaysız geçer. |
| **Onay seviyesi** | Her onaycının bir onay seviyesi vardır. Onay hiyerarşiktir: onaycı, seviyesi kendi seviyesine eşit veya daha düşük olan her isteğe karar verebilir. |
| **Kural (Policy)** | Bir seviyenin kuralları: gereken onay sayısı (quorum), süre, tek kullanımlık kod, SMS. |
| **Karar (Decision)** | Bir onaycının bir istek için verdiği onay/red. |
| **Sonuç** | `APPROVED`, `REJECTED`, `EXPIRED` veya `CANCELLED`. Süresi dolan istekler asla çalışmaz; yeni bir istek olarak yeniden gönderilebilir. |

### Temel kurallar

Kuralların tamamı, örnekleriyle birlikte [`docs/business-rules.md`](docs/business-rules.md) dosyasında. Kısaca:

- **Hiyerarşik onaycılar.** İsteğin seviyesinde veya üstünde olan herkes, isteği oluşturan kişi hariç, onaylayabilir.
- **Onay:** yeterli onay geldiği anda istek onaylanır ve hemen çalışır.
- **Red:** onay matematiksel olarak imkânsız hale geldiği anda istek reddedilir. Sürenin dolması beklenmez.
- **Yeterli onaycı yoksa** gereken onay sayısı, mevcut onaycıların çoğunluğuna düşer. Hiç uygun onaycı yoksa kararı admin verir. İsteği oluşturan kişi asla engellenmez.
- **Süresi dolan istek asla çalışmaz**, admin onayıyla bile. Yeniden gönderilebilir.
- **Hatırlatmalar** sürenin %50'sinde, %90'ında ise SMS ile gider.

### Varsayılan kurallar (borsa demosu)

> Başlangıç değerleri. Tutarlar ileride ayarlanacak; admin tüm değerleri değiştirebilir.

| Seviye | Emir tutarı (TL) | Gereken onay | Süre | Tek kullanımlık kod | SMS |
|---|---|---|---|---|---|
| 0 | 1.000'in altı | yok (otomatik geçer) | – | – | – |
| 1 | 1.000+ | 1 | 60 dk | – | – |
| 2 | 10.000+ | 1 | 45 dk | – | – |
| 3 | 50.000+ | 2 | 30 dk | – | – |
| 4 | 250.000+ | uygun onaycıların çoğunluğu | 15 dk | ✓ | ✓ |
| 5 | 1.000.000+ | tüm uygun onaycılar | 10 dk | ✓ | ✓ |

Durum diyagramı ve uçtan uca akış için [İngilizce README](README.md#how-approval-works)'ye bakın.

---

## Mimari

Backend, Spring Modulith ile kurulmuş bir **modüler monolith**: sınırları zorunlu kılınmış modüllere ayrılmış, tek parça deploy edilen bir uygulama. Modüller birbirleriyle sadece olaylar (events) üzerinden konuşur. Olaylar önce veritabanına yazılır (transactional outbox), ardından Kafka'ya yayınlanır. Denetim kaydı, motorun her olayını onu üreten işlemin (transaction) içinde yazar; web uygulaması değişiklikleri server-sent events ile öğrenir. Onay motorunun her olayı, konunun kimliğiyle anahtarlanarak `approval-events` topic'ine yayınlanır; böylece bir emirle ilgili tüm olaylar sırasını korur. Süresi dolan bekleyen istekler zamanlanmış bir görevle kapatılır.

| Modül | Sorumluluk |
|---|---|
| `approval` | Genel onay motoru: istekler, kararlar, quorum, süre dolumu. Borsaya dair hiçbir şey bilmez. |
| `policy` | Önem seviyeleri ve kuralları. |
| `trading` | Demo alanı: emirler ve tutardan önem seviyesi hesaplama. |
| `execution` | Onaylanan emirleri Kafka'dan okur ve TCP ile borsa simülatörüne gönderir. Borsanın yanıt vermediği emri, diğerlerini bekletmeden retry topic'leriyle yeniden dener; sonunda dead-letter topic'e düşer. |
| `notification` | Web uygulamasına server-sent events ile canlı güncellemeler. E-posta ve SMS planlandı. |
| `audit` | Her talebin her adımının sadece eklenebilen, hash zincirli kaydı; adımla aynı işlemde yazılır. |
| `identity` | Kullanıcılar, roller, kimlik doğrulama. |

Mimari diyagramı için [İngilizce README](README.md#architecture)'ye bakın.

---

## Teknolojiler

| Teknoloji | Ne için | Neden |
|---|---|---|
| Java 25 | Dil | En güncel uzun süreli destek (LTS) sürümü: record'lar, pattern matching, virtual thread'ler |
| Spring Boot | Backend framework'ü | Olgun ekosistem, güvenlik, transaction yönetimi |
| Spring Modulith | Modül sınırları, olaylar | Zorunlu sınırlar ve hazır transactional outbox |
| Apache Kafka (KRaft) | Olay akışı | Sıralı, tekrar okunabilir olay kaydı; dış sistemler için de bir kaynak |
| PostgreSQL | Veritabanı | `timestamptz`, `numeric`, güçlü kısıtlar |
| Hibernate / JPA + Flyway | Kalıcılık, şema migration'ları | Optimistic locking, versiyonlanmış şema |
| Angular 21 + PrimeNG 21 | Frontend | Yapılandırılmış framework, zengin veri tabloları. PrimeNG 21 MIT lisanslı son sürüm; sonraki sürümler ticari lisans anahtarı istiyor |
| springdoc-openapi | API dokümanı | Koddan üretilen Swagger UI |
| JUnit 5 + Testcontainers | Test | Testlerde gerçek PostgreSQL ve Kafka |
| Docker Compose | Yerelde çalıştırma | Her şeyi tek komutla başlatma |
| GitHub Actions | CI | Her push'ta build ve test |

---

## Tasarım kararları

Her karar, [`docs/adr`](docs/adr) klasöründe bir Architecture Decision Record (ADR) olarak tutulur.

| ADR | Karar |
|---|---|
| 0001 | *Planlandı:* Mikroservis yerine modüler monolith |
| 0002 | *Planlandı:* RabbitMQ yerine Kafka |
| 0003 | *Planlandı:* Spring Modulith ile transactional outbox |
| 0004 | *Planlandı:* Süresi dolan istekler asla çalışmaz ve canlandırılamaz |
| [0005](docs/adr/0005-hash-chained-audit-trail.md) | Hash zincirli denetim kaydı, her adımla aynı işlemde yazılır |

---

## Güvenlik

| Tehdit | Önlem |
|---|---|
| Giriş yapmamış veya yanlış rolde birinin çağrısı | Kısa ömürlü, imzalı JWT'ler (HS256). Her endpoint çağıranın rolünü kontrol eder: emri sadece trader verir, kararı sadece onaycı verir, bypass'ı sadece admin yapar. Trader sadece kendi emirlerini görür. |
| Tek bir kişinin tehlikeli bir isteği geçirmesi | Çok onaycılı quorum. İsteği oluşturan kişi kendi isteğini asla onaylayamaz. |
| Çalınan veya iletilen onay linki | İmzalı, tek kullanımlık, kısa ömürlü token'lar. Ayrıca giriş yapmak zorunlu. |
| Çalınan onaycı şifresi | Yüksek seviyeli kararlarda tek kullanımlık kod. |
| İki onaycının aynı anda karar vermesi | Optimistic locking. Her karar tam olarak bir kez sayılır. |
| Onaycılara ulaşılamaması | İstek süresi dolunca engellenir. Asla otomatik onaylanmaz; süresi dolan istek sonradan canlandırılamaz. |
| Admin bypass'ının kötüye kullanılması | Tek kullanımlık kod, zorunlu gerekçe, diğer tüm adminlere anında bildirim ve denetim kaydında işaret. Admin kendi isteğini bypass edemez. |
| Quorum için yeterli onaycı olmaması | Gereken onay sayısı, uygun onaycıların çoğunluğuna düşer; adminlere bildirim gider. |
| Geçmişin sonradan değiştirilmesi | Her denetim kaydı bir öncekinin hash'ini tutar; herhangi bir değişiklik zinciri bozar. Veritabanı kayıtların değiştirilmesini ve silinmesini de reddeder. |
| Mesajın iki kez iletilmesi | Idempotent tüketiciler. |

---

## Motoru başka bir alanda kullanmak

> *API taslağı, değişebilir.*

`trading` modülü, motorun yalnızca bir istemcisi. Başka herhangi bir alan da aynı şekilde bağlanır:

```java
// 1. Onay iste
ApprovalRequest request = approvals.submit(
        SubjectRef.of("expense-claim", claim.id()),
        SeverityLevel.of(6),
        requester);

// 2. Sonuca tepki ver
@ApplicationModuleListener
void on(ApprovalGranted event) {
    if (event.subject().type().equals("expense-claim")) {
        payments.pay(event.subject().id());
    }
}
```

`approval` modülü bir gün borsa koduna bağımlı hale gelirse, build sırasında çalışan bir test (`ApplicationModules.verify()`) kırılır.

---

## API

> *Planlandı.* Tam ve her zaman güncel API referansı `/swagger-ui.html` adresinde Swagger UI ile sunulur.

| Metot | Endpoint | Açıklama |
|---|---|---|
| `POST` | `/api/orders` | Emir ver |
| `GET` | `/api/orders/{id}` | Emir detayı ve durum geçmişi |
| `GET` | `/api/approvals/pending` | Kararımı bekleyen istekler |
| `GET` | `/api/live` | Bana dair değişiklikler, server-sent events olarak |
| `GET` | `/api/audit` | Yönetici: denetim kaydı, en yeni kayıt önce |
| `GET` | `/api/audit/check` | Yönetici: zinciri baştan yürü, her hash'i yeniden hesapla |
| `POST` | `/api/approvals/{id}/approve` | Onayla |
| `POST` | `/api/approvals/{id}/reject` | Reddet |
| `PUT` | `/api/admin/policies/{level}` | Bir önem seviyesi kuralını güncelle |

---

## Testler

> *Planlandı.*

- **Unit testler:** quorum, süre dolumu ve önem seviyesi kuralları.
- **Modül testleri:** her Spring Modulith modülü izole şekilde test edilir.
- **Entegrasyon testleri:** Testcontainers ile gerçek PostgreSQL ve Kafka.
- **Mimari testi:** modül sınırları her build'de doğrulanır.

```bash
./mvnw verify
```

---

## Proje yapısı

> *Planlandı.*

```
multi-level-approval-system/
├── backend/              Spring Boot uygulaması (modüler monolith)
├── frontend/             Angular web uygulaması
├── exchange-simulator/   Simüle edilmiş borsa
├── docs/
│   ├── adr/              Architecture Decision Record'lar
│   └── images/           Ekran görüntüleri ve GIF'ler
├── docker-compose.yml
└── .env.example
```

---

## Yapılandırma

> *Planlandı.* Tüm ayarlar ortam değişkenlerinden okunur. `.env.example` dosyasına bakın.

---

## Yol haritası

- [x] Önem seviyesi kurallarıyla onay motoru
- [x] Borsa demo alanı, borsa simülatörüne iletime kadar
- [x] Kafka ve outbox ile olay akışı
- [x] Web uygulamasında canlı güncellemeler (server-sent events)
- [ ] Bildirimler (e-posta, SMS)
- [x] Angular web uygulaması
- [x] Hash zincirli denetim kaydı
- [ ] Canlı demo

**Şimdilik kapsam dışı:** FIX protokolü bağlantısı, kısmi gerçekleşme, piyasa verisi akışı, gerçek aracı kurum entegrasyonu.

---

## Lisans

[MIT](LICENSE) © 2026 Yunus Can Dumlupınar
