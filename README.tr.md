<div align="center">

# Multi-Level Approval System

**Kritik istekler için hızlı ve güvenli, çok onaycılı bir onay kapısı. Bir borsa alım-satım platformu üzerinde gösteriliyor.**

[English](README.md) · [Türkçe](README.tr.md)

![Java](https://img.shields.io/badge/Java-25-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![Spring Modulith](https://img.shields.io/badge/Spring%20Modulith-6DB33F?logo=spring&logoColor=white)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?logo=apachekafka&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?logo=postgresql&logoColor=white)
![Angular](https://img.shields.io/badge/Angular-DD0031?logo=angular&logoColor=white)
![Docker](https://img.shields.io/badge/Docker%20Compose-2496ED?logo=docker&logoColor=white)
![License](https://img.shields.io/badge/license-MIT-blue)
[![Backend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml)
[![Frontend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml)
[![End-to-end](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml)

<img src="docs/images/tr/demo.gif" alt="Solda yatırımcı telefondan emir veriyor. Sağda talep onaycıya anında ulaşıyor; onaycı onaylıyor ve yatırımcının emri Gerçekleşti oluyor." width="880">

<sub>Hiçbir sayfa yenilenmiyor; iki ekran da kendiliğinden güncelleniyor.</sub>

</div>

---

## Bu proje nedir?

**Multi-Level Approval System bir onay kapısıdır.** Bazı işlemler, tek bir kişinin başlatamayacağı kadar tehlikelidir: çalışmadan önce doğru kişilerin, doğru *sayıda* ve belirli bir süre içinde onay vermesi gerekir. Bankalar buna *maker-checker* ya da dört göz ilkesi der: isteği yapan kişi onu asla onaylamaz.

- Her isteğin bir **önem seviyesi** vardır. Ölçek ayarlanabilir; demo **0–5** kullanır.
- Her seviyenin bir **kuralı (policy)** vardır. Kural şunları belirler: kimler onaylayabilir, kaç onay gerekir, onaycıların ne kadar süresi var ve süre dolunca ne olur.
- İstek ancak kural karşılandığında çalışır. Karşılanmazsa engellenir. **Süre dolduğunda hiçbir istek otomatik onaylanmaz.**

Kapı, birbirine ters düşen iki hedef için tasarlandı:

| Hedef | Anlamı |
|---|---|
| **Güvenlik** | Dikkatsiz ya da hesabı ele geçirilmiş tek bir kişi riskli bir isteği geçiremez: isteği yapan kişi onu onaylayamaz ve istek ne kadar riskliyse o kadar çok onaycı gerekir. |
| **Hız** | Geçerli bir istek bekletilmez: onaycılar onu web uygulamasında geldiği anda görür ve birkaç tıkla karar verir. |

Onay kapısı, koruduğu işlemin ne olduğunu bilmez. Ödemeler, production deploy'ları, yetki talepleri ya da onaylanan tek bir mesajın saniyeler içinde ülkedeki bütün telefonlara ulaştığı ulusal acil durum uyarı sistemleri, tehlikeli işlemlerini bu kapının arkasına koyabilecek sistemlerdendir.

**Bu repoda kapı, bir borsa alım-satım platformunun içinde gösteriliyor.** Alım veya satım emri tutarına göre bir önem seviyesi alır; büyük emirler (simüle edilmiş) borsaya gönderilmeden önce onaylanmak zorundadır. Borsa kodu, kapının yalnızca bir istemcisidir.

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
- [Lisans](#lisans)

---

## Hızlı başlangıç

Docker yeterli. Tek komut her şeyi derler ve başlatır: PostgreSQL, Kafka, borsa simülatörü, backend ve web uygulaması.

```bash
git clone https://github.com/dmlpYunus/multi-level-approval-system.git
cd multi-level-approval-system
docker compose up --build --wait
```

İlk çalıştırmada imajlar derlendiği için birkaç dakika sürer. Ardından **http://localhost:4200** adresini açın ve yatırımcı, onaycı ya da yönetici olarak tek tıkla giriş yapın. Web uygulaması varsayılan olarak İngilizce açılır; TR/EN düğmesiyle Türkçeye geçebilirsiniz. API'yi Swagger UI'dan da deneyebilirsiniz: **http://localhost:8080/swagger-ui.html**.

`docker compose down` her şeyi durdurur; `docker compose down -v` veritabanını da siler.

Bilgisayarınızda bu portlardan birini (4200, 8080, 5432, 9092 ya da 9876) başka bir program kullanıyorsa `docker compose up` o portu belirten bir hatayla durur. `WEB_PORT`, `BACKEND_PORT`, `DB_PORT`, `KAFKA_PORT` ya da `EXCHANGE_PORT` ile başka bir port seçin: `WEB_PORT=4300 docker compose up --build --wait` web uygulamasını **http://localhost:4300** adresine taşır. Ayarı kalıcı yapmak için `.env.example`'daki gibi bir `.env` dosyasına yazın.

`POST /api/auth/login` ile giriş yapın, dönen `accessToken`'ı **Authorize** düğmesine yapıştırın ve API'yi o kullanıcı olarak çağırın. Tüm demo kullanıcıların şifresi `demo`:

| Kullanıcı adı | İsim | Rol |
|---|---|---|
| `trader`, `trader2` | Deniz Yılmaz, Selin Arslan | Yatırımcı |
| `approver5` | Elif Demir | Onaycı, seviye 5 |
| `approver4` | Mert Kaya | Onaycı, seviye 4 |
| `approver3` | Zeynep Çelik | Onaycı, seviye 3 |
| `approver2` | Can Öztürk | Onaycı, seviye 2 |
| `admin` | Umut Aydın | Yönetici |

Deneyin: `trader` kullanıcısıyla `POST /api/orders` ile `{"symbol":"THYAO","side":"BUY","quantity":1000,"price":60.00}` gönderin (60.000 TL, seviye 3; yatırımcı seviyeyi görmez). Seviyesi 3 veya üstü olan iki onaycıyla giriş yapın, isteği `GET /api/approvals/pending` içinde bulun ve onaylayın. Tekrar `trader` kullanıcısıyla `GET /api/orders/{id}` emrin `EXECUTED` olduğunu gösterir: borsa simülatörü emri gerçekleştirmiştir.

### Kaynak koddan çalıştırma

Kodu adım adım izlemek ya da değiştirmek için backend'i ve web uygulamasını kendi makinenizde çalıştırın. Java 25 ve Node.js 22 veya üstü gerekir. 4200 portundaki geliştirme sunucusu her değişiklikte yenilenir ve `/api` isteklerini 8080 portundaki backend'e iletir.

**PostgreSQL ve Kafka Docker'da.** Tüm yığın çalışıyorsa önce onun backend'ini ve web uygulamasını durdurun, çünkü aynı portları kullanırlar: `docker compose stop backend frontend`.

```bash
docker compose up -d postgres kafka exchange
cd backend && ./mvnw spring-boot:run
# ikinci bir terminalde
cd frontend && npm install && npm start
```

**Docker olmadan.**

1. PostgreSQL'de (18 ile denendi), süper kullanıcı (superuser) olarak şunları çalıştırın:

   ```sql
   CREATE USER approval WITH PASSWORD 'approval';
   CREATE DATABASE approval OWNER approval;
   ```

   Tabloları backend başlarken kendisi oluşturur.
2. `localhost:9092` üzerinde KRaft modunda tek bir Kafka broker'ı başlatın (4.3 ile denendi); [Kafka'nın hızlı başlangıç rehberinde](https://kafka.apache.org/quickstart) anlatıldığı gibi. Topic'ler ilk kullanıldıklarında oluşur.
3. Reponun klasöründen borsa simülatörünü, backend'i ve web uygulamasını, her birini ayrı bir terminalde başlatın:

   ```bash
   java exchange-simulator/ExchangeSimulator.java
   cd backend && ./mvnw spring-boot:run
   cd frontend && npm install && npm start
   ```

Başka bir sunucu, port ya da kullanıcı için backend'i başlatmadan önce ortam değişkenlerini ayarlayın; `.env.example` hepsini varsayılan değerleriyle listeler. Backend testleri kendi PostgreSQL ve Kafka'larını Testcontainers ile başlattığı için Docker gerektirir; web uygulamasının testleri gerektirmez.

---

## Özellikler

**Yatırımcı**
- Alım/satım emri verir. Sistem her emrin önem seviyesini tutarına göre kendisi belirler; yatırımcı seviyeyi ne seçer ne de görür.
- Onay bekleyen emrini iptal edebilir; süresi dolan ya da gerçekleşmeyen emri yeniden gönderebilir.
- Emrin durumunu canlı izler: onay bekliyor → onaylandı → gerçekleşti.

**Onaycı**
- Bir istek karar beklediği anda onu görür: bekleyen istekler canlı güncellenen bir listede, her birinin son tarihine geri sayımla durur.
- Her isteğin arkasında kim olduğunu görür: son emirlerini ve olağandışı tutar ya da parçalara bölünmüş emir gibi ipuçlarını.
- Web uygulamasından, isteğe bağlı bir gerekçeyle onaylar veya reddeder.

**Yönetici**
- Bekleyen her isteği, her yetkili onaycının oyuyla birlikte izler; bir isteği zorunlu gerekçeyle reddeder.
- Her önem seviyesinin kuralını görür: kaç onay gerektiğini ve onaycıların ne kadar süresi olduğunu.
- Değiştirilemez denetim kaydını inceler ve zinciri istediği an doğrular.
- Takılan bir isteği API üzerinden, zorunlu gerekçeyle tek başına onaylayabilir (bypass). Yönetici kendi isteğini bypass edemez.

**Platform**
- Baştan sona olay tabanlı: ekranlar canlı akışı izler, yalnızca akış kesikken kendileri sorar.
- Dinleyicisine ulaşamayan bir olay (Kafka kapalıysa ya da dinleyici hata verdiyse) ulaşana kadar yeniden iletilir.

---

## Ekran görüntüleri

Ekran görüntülerini Playwright demo verisinden çeker, bu yüzden güncel arayüzle eşleşirler. Yığın çalışırken `cd e2e && npm run screenshots` ile yeniden çekebilirsiniz; ffmpeg kuruluysa aynı komut sayfanın başındaki GIF'i de kaydeder.

| Yatırımcı: emirler ve ilerleyişleri | Onaycı: talep ve arkasındaki kişi |
|---|---|
| ![Yatırımcının emirleri: yeni emir formu, son 10 emir şeridi, onay bekleyen emirler ve emir geçmişi](docs/images/tr/trader-dashboard.png) | ![Onaycı masası: kalan süreye göre sıralı talepler, talep sahibinin son emirleri ve olağandışılık ipuçları, karar paneli](docs/images/tr/approver-inbox.png) |

| Onaycı: kendi kararından sonra | Yönetici: bekleyen talepler ve tüm oylar |
|---|---|
| ![Karar makbuzu: iki onaydan biri kaydedildi, oylar artık bu onaycıya görünüyor](docs/images/tr/approval-detail.png) | ![Yönetici masası: bekleyen her talep, her yetkili onaycının oyu, ret ve bypass](docs/images/tr/admin-pending.png) |

| Yönetici: hash zinciri doğrulanmış denetim kaydı | Telefonda onaycı |
|---|---|
| ![Denetim kaydı: her talebin her adımı, en yenisi üstte, her kaydın özet değeriyle](docs/images/tr/audit-trail.png) | <img src="docs/images/tr/approver-phone.png" alt="Telefonda bir talep: tutar, talep sahibi, son emirleri ve karar düğmeleri" width="260"> |

---

## Onay nasıl işler

### Temel kavramlar

| Terim | Anlamı |
|---|---|
| **İstek (Request)** | Çalışmadan önce onay gereken şey, örneğin bir alım-satım emri. |
| **Önem seviyesi** | `0`'dan ayarlanabilir bir üst sınıra kadar (demoda `5`). Hangi kuralın uygulanacağını belirler. Seviye `0` onaysız geçer. |
| **Onay seviyesi** | Her onaycının bir onay seviyesi vardır. Onay hiyerarşiktir: onaycı, seviyesi kendi seviyesine eşit veya daha düşük olan her isteğe karar verebilir. |
| **Kural (Policy)** | Bir seviyenin kuralları: kaç onay gerektiği (quorum) ve onaycıların ne kadar süresi olduğu (timeout). |
| **Karar (Decision)** | Bir onaycının bir istek için verdiği onay/red. |
| **Sonuç** | `APPROVED`, `REJECTED`, `EXPIRED` veya `CANCELLED`. Süresi dolan istekler asla çalışmaz; yeni bir istek olarak yeniden gönderilebilir. |

### Temel kurallar

Kuralların tamamı, örnekleriyle birlikte [`docs/business-rules.md`](docs/business-rules.md) dosyasında. Kısaca:

- **Hiyerarşik onaycılar.** İsteğin seviyesinde veya üstünde olan herkes, isteği oluşturan kişi hariç, onaylayabilir.
- **Onay:** yeterli onay geldiği anda istek onaylanır ve hemen çalışır.
- **Red:** onay matematiksel olarak imkânsız hale geldiği anda istek reddedilir. Sürenin dolması beklenmez.
- **Yeterli onaycı yoksa** gereken onay sayısı, mevcut onaycıların çoğunluğuna düşer. Hiç yetkili onaycı yoksa kararı yönetici verir. İsteği oluşturan kişi asla engellenmez.
- **Süresi dolan istek asla çalışmaz**, yönetici onayıyla bile. Yeniden gönderilebilir.

### Varsayılan kurallar (borsa demosu)

Tutarlar `trading_level_threshold`, kurallar `severity_policy` tablosunda; ikisini de veritabanı migration'ları doldurur.

| Seviye | Emir tutarı (TL) | Gereken onay | Süre |
|---|---|---|---|
| 0 | 1.000'in altı | yok (otomatik geçer) | – |
| 1 | 1.000+ | 1 | 60 dk |
| 2 | 10.000+ | 1 | 45 dk |
| 3 | 50.000+ | 2 | 30 dk |
| 4 | 250.000+ | yetkili onaycıların çoğunluğu | 15 dk |
| 5 | 1.000.000+ | tüm yetkili onaycılar | 10 dk |

### İsteğin yaşam döngüsü

```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL: gönderildi (seviye ≥ 1)
    [*] --> APPROVED: gönderildi (seviye 0)
    PENDING_APPROVAL --> APPROVED: yeterli onay ya da yönetici bypass'ı
    PENDING_APPROVAL --> REJECTED: onay imkânsız ya da yönetici reddi
    PENDING_APPROVAL --> EXPIRED: süre doldu
    PENDING_APPROVAL --> CANCELLED: yatırımcı iptal etti
    APPROVED --> EXECUTED: borsa gerçekleştirdi
    APPROVED --> FAILED: borsa reddetti ya da hiç yanıt vermedi
```

### Uçtan uca akış

```mermaid
---
config:
  sequence:
    messageAlign: left
---
sequenceDiagram
    actor T as Yatırımcı
    actor A as Onaycılar
    participant App as Backend
    participant K as Kafka
    participant E as execution
    participant X as Borsa simülatörü

    T->>App: Emir verir
    Note over App,K: tutar → seviye 4<br/>emir ve kuralın kopyası<br/>tek transaction'da kaydedilir
    App-->>A: Canlı güncelleme
    A->>App: Onaylar
    Note over App,K: yeterli onay → APPROVED
    App-->>K: OrderApproved (order-events)
    K-->>E: Okur
    E->>X: TCP üzerinden NEW emri
    X-->>E: FILLED
    E-->>App: OrderExecuted
    App-->>T: Emir gerçekleşti
```

---

## Mimari

Backend, Spring Modulith ile kurulmuş bir **modüler monolith**: sınırları zorunlu kılınmış modüllere ayrılmış, tek parça deploy edilen bir uygulama. Modüller birbirleriyle sadece olaylar (events) üzerinden konuşur. Olaylar önce veritabanına yazılır (transactional outbox), ardından Kafka'ya yayınlanır; iletilemeyen olay iletilene kadar yeniden gönderilir. Denetim kaydı, bir talebin her adımını, gönderilmesinden her karara ve nasıl sonuçlandığına kadar, o adımı üreten işlemin (transaction) içinde yazar; hatırlatma bir adım değildir ve kaydedilmez. Web uygulaması değişiklikleri server-sent events ile öğrenir. Onay motorunun her olayı, konunun kimliğiyle anahtarlanarak `approval-events` topic'ine yayınlanır; böylece bir emirle ilgili tüm olaylar sırasını korur. Süresi dolan bekleyen istekler zamanlanmış bir görevle kapatılır; bir başka görev de karar vermemiş onaycılara sürenin yarısı ve %90'ı dolduğunda hatırlatır.

```mermaid
flowchart TB
    UI[Angular web uygulaması] <-->|REST + SSE| API

    subgraph Backend [Spring Boot backend]
        API[REST API]
        trading[trading<br/>emirler, demo alanı]
        approval[approval<br/>genel onay motoru]
        policy[policy<br/>önem seviyesi kuralları]
        identity[identity<br/>kullanıcılar, giriş]
        audit[audit<br/>hash zincirli kayıt]
        notification[notification<br/>canlı güncellemeler]
        execution[execution<br/>emirleri borsaya iletir]
        API --> trading
        API --> approval
        trading --> approval
        approval --> policy
        approval --> identity
        approval -.-> trading
        approval -.-> audit
        approval -.-> notification
        trading -.-> notification
    end

    Backend --- DB[(PostgreSQL)]
    trading -.->|order-events| Kafka{{Kafka}}
    approval -.->|approval-events| Kafka
    Kafka -.->|order-events| execution
    execution -->|TCP| SIM[Borsa simülatörü]
```

Düz oklar çağrı, kesikli oklar olaydır. Borsanın yanıtı `trading`'e, `execution`'ın bir olayı olarak ulaşır.

| Modül | Sorumluluk |
|---|---|
| `approval` | Genel onay motoru: istekler, kararlar, quorum, süre dolumu. Borsaya dair hiçbir şey bilmez. |
| `policy` | Önem seviyeleri ve kuralları. |
| `trading` | Demo alanı: emirler ve tutardan önem seviyesi hesaplama. |
| `execution` | Onaylanan emirleri Kafka'dan okur ve TCP ile borsa simülatörüne gönderir. Borsanın yanıt vermediği emri, diğerlerini bekletmeden retry topic'leriyle yeniden dener; sonunda dead-letter topic'e düşer. |
| `notification` | Canlı güncellemeler, e-posta ve SMS, hatırlatmalar ve yönetici uyarıları. |
| `audit` | Her talebin her adımının sadece eklenebilen, hash zincirli kaydı; adımla aynı işlemde yazılır. |
| `identity` | Kullanıcılar, roller, kimlik doğrulama. |

### Bildirimler

Onaycılar ve yöneticiler kendilerini ilgilendiren değişikliği web uygulamasında, e-posta ve SMS ile öğrenir. Yatırımcılara ve talep sahiplerine e-posta ya da SMS gitmez; ileti yalnızca hesabı etkin olan kişiye gider. Web uygulaması için bir kurulum gerekmez; e-posta ve SMS aşağıdaki gibi kurulduklarında gönderilir.

| Olay | Kime | Uygulamada | Tarayıcı | E-posta | SMS |
|---|---|---|---|---|---|
| Yeni talep | Yetkili onaycılar | Canlı liste ve kısa bildirim | İzin verdilerse | ✓ | SMS'i açık seviyelerde |
| Sürenin %50'si geçti | Henüz karar vermemiş onaycılar | – | – | ✓ | SMS'i açık seviyelerde |
| Sürenin %90'ı geçti | Henüz karar vermemiş onaycılar | – | – | ✓ | ✓ (her seviyede) |
| Bypass | Diğer her yönetici | Kısa bildirim | – | ✓ | ✓ |
| Onay sayısı düşürüldü ya da yetkili onaycı yok | Her yönetici | Kısa bildirim | – | ✓ | – |
| Talep sonuçlandı | Yetkili onaycılar ve yöneticiler | Canlı güncelleme | – | – | – |

Kısa bildirim, ekranda birkaç saniye kalan ve talebi açan bir düğmesi olan bir iletidir; yöneticilere giden bir uyarıda bu düğme bekleyen talepleri, bypass'tan sonra ise denetim kaydını açar. Tarayıcı bildirimleri yalnızca sekme açıkken çalışır ve yalnızca sekme görünür değilken gösterilir; onaycı bunları üst çubuğun kullanıcı alanından açar, tarayıcı o zaman izin ister.

**İletinin içeriği.** Yalnızca talebin türü, başlığı, son tarihi ve talebi web uygulamasında açan bir bağlantı (`APP_URL`): onay düğmesi, ayrıntı, talep sahibi, seviye ve onay sayısı yoktur. Bağlantı imzalı değildir ve açmak için yine giriş gerekir; yöneticilere giden uyarılarda bağlantı, uyarıyı ilgilendiren sayfayı açar. E-postalar düz metindir. İletiler `NOTIFICATION_LANGUAGE` dilinde (`en` ya da `tr`) yazılır, son tarih `NOTIFICATION_TIME_ZONE` saat diliminde gösterilir.

**Test e-posta kutusu ve telefonu.** Demo verisiyle, onaycının ve yöneticinin üst çubuğunda bir e-posta kutusu ve bir telefon bulunur; ikisinde de gösterdikleri iletilerden okunmamış olanların sayısı görünür. Her biri yalnızca o kişinin kendi iletilerini (en yeni 50), gönderilecekleri biçimde ve ekranın dilinde gösterir. Kurulum gerektirmez; gerçek bir gönderici varsa onunla birlikte çalışır.

**E-posta.** `MAIL_HOST` ve `MAIL_FROM` verildiğinde e-postalar o SMTP sunucusu üzerinden gider; `MAIL_PORT` verilmezse 587'dir. 465 numaralı port baştan TLS ile konuşur. Diğer portlar, sunucu destekliyorsa STARTTLS ile TLS'e geçer; `MAIL_USERNAME` verilmişse STARTTLS zorunludur. Kullanıcı adı verilmemişse STARTTLS sunmayan bir sunucuya e-posta açık metin olarak gider. `MAIL_USERNAME` verilirse sistem oturum açar ve bunu yalnızca TLS üzerinden yapar: STARTTLS sunmayan bir sunucu reddedilir; böylece şifre hiçbir zaman açık metin olarak gitmez. `MAIL_HOST` yoksa e-posta gönderilmez.

**SMS.** `SMS_WEBHOOK_URL` verildiğinde her SMS oraya JSON olarak `POST` edilir: `{"to": "+905551234567", "text": "…"}`. `SMS_WEBHOOK_TOKEN` verilirse istek `Authorization: Bearer <token>` başlığını taşır ve alıcı kapıyı bu token ile tanır. `http` üzerinden token açık metin olarak gider: webhook aynı makinede ya da ağda değilse `https` kullanın. Token `http` üzerinden yerel yazılmamış bir sunucuya gidecekse backend açılışta log'a bir uyarı yazar; yerel sayılanlar `localhost`, loopback ya da özel ağ adresleri ve nokta içermeyen adlardır. 2xx yanıt gönderildi sayılır; başka bir yanıt, 10 saniye içinde gelmeyen yanıt ya da yönlendirme başarısızlıktır, yanıtın gövdesi de hiç okunmaz. Başarısızlığın log satırı da kaydı da sağlayıcının anahtarını taşıyabilen adresi, token'ı, numarayı ve metni anmaz.

**Kendi sağlayıcınız.** Webhook uymuyorsa, `SmsSender`'ı uygulayan kendi bean'iniz SMS'i gönderir. `@Primary` ile işaretlenirse webhook'un yerini alır; webhook tanımlı değilse tek gönderici olur. Fırlatılan bir `RuntimeException`, iletinin teslim edilmediğini söyler ve SMS yeniden denenir.

```java
@Component
@Primary // webhook'un yerini alır
class ProviderSmsSender implements SmsSender {

    @Override
    public void send(String phoneNumber, String text) {
        // sağlayıcıyı burada çağırın; ileti kabul edilmezse hata fırlatın
    }
}
```

**Teslimat.** Her alıcıya ve her kanala bir ileti gider. Başarısız olan ileti 30 saniye sonra yeniden denenir; ardından bir, iki, dört dakika sonra ve böyle sürerek en çok on dakikalık aralıkla. Bu, bir sonraki deneme iletinin işe yaradığı zamandan sonraya düşene kadar sürer: talebin son tarihi ya da yöneticilere giden bir uyarının yazılmasından 24 saat sonrası. O zaman vazgeçilir. Gönderilmiş ileti yeniden gönderilmez; yalnızca denemenin sonucu kaybolduysa, örneğin backend gönderimin ortasında durduysa, deneme on dakika sonra yeniden yapılır ve ileti iki kez ulaşabilir. Hesabı bu arada kapatılan birine giden ileti gönderilmez, atılır; bu arada karara bağlanan ya da alıcısının karar verdiği bir talebin yeni talep iletisi veya hatırlatması da atılır. Hata veren ya da yanıt vermeyen bir sağlayıcı ne bir kararı ne de öteki kanalı bekletir.

**Webhook'lar ve gizli bilgiler.** Bağlı bir sistemin (kapıya kendi anahtarıyla talep gönderen sistem) taleplerinin nasıl sonuçlandığını o sisteme bildiren webhook'lar imzalanır; başlıklar Standard Webhooks şemasındaki gibidir: `webhook-id`, `webhook-timestamp` ve `webhook-signature`, sistemin imza sırrıyla üretilmiş bir HMAC-SHA256. Alıcı kapıyı bu imzayla tanır. Sağlayıcının anahtarını taşıyabilen SMS webhook adresinin aksine, bağlı bir sistemin webhook adresi gizli bilgi taşımaz: sistemler listesinde gösterilir ve denetim kaydında kalıcı olarak saklanır; bu yüzden kullanıcı adı ya da şifre içeren bir adres reddedilir, sorgu dizesindeki (query string) bir gizli bilgi ise sıradan bir parametreden ayırt edilemez ve aynı şekilde gösterilip saklanır.

Başka bir kanal, örneğin bir mesajlaşma uygulaması, iki yerden bağlanır:

- **Dışarıdan, Kafka ile.** Onay motorunun her olayı `approval-events` topic'ine yayınlanır. `ApprovalRequested` yetkili onaycıların kullanıcı kimliklerini ve son tarihi taşır; ondan sonraki olaylar her kararı ve isteğin nasıl sonuçlandığını bildirir, `ApprovalReminderDue` ise sürenin yarısı ve %90'ı dolduğunda karar vermemiş onaycıların kullanıcı kimliklerini taşır. Topic'e ne ulaştığını bir test denetler ([`KafkaExternalizationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/KafkaExternalizationTests.java)). Bir bildirim servisi bu topic'e abone olup e-posta, SMS ya da mesajlaşma uygulaması üzerinden bildirim gönderebilir; bunun için bu uygulamada hiçbir değişiklik gerekmez.
- **İçeriden, bir dinleyiciyle.** Yeni bir kanal, `notification` modülünde olayları canlı güncellemelere (`LiveMessages`) ve e-posta ile SMS iletilerine (`MessagePlanner`) çeviren dinleyicilerin yanına eklenen bir dinleyici daha demektir.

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

| Karar | Neden |
|---|---|
| Mikroservis değil, modüler monolith | Tek deploy, tek veritabanı: bir adım, olayları ve denetim kaydı birlikte commit edilir. Spring Modulith modül sınırlarını her build'de denetler; bu yüzden bir modül yine de kendi servisine taşınabilir. |
| Olaylar transactional outbox üzerinden | Bir olay, onu doğuran değişiklikle aynı transaction'da saklanır ve commit'ten sonra yayınlanır; uygulama çökse de Kafka kapalı olsa da kaybolmaz. |
| RabbitMQ değil, Kafka | Sıralı ve yeniden okunabilen bir kayıt: bir emre dair olaylar sırasını korur, uygulamanın dışındaki sistemler onları sonradan yeniden okuyabilir. Retry topic'leri ve dead-letter topic, yanıt vermeyen bir borsanın diğer emirleri bekletmesini önler. |
| Süresi dolan istek asla çalışmaz | Son tarihini geçen bir istek artık istenmiyor olabilir. Yeniden göndermek yeni bir istek açar: yeni bir son tarih, yeni onaylar. |
| Denetim kaydı Kafka'dan okunmaz, her adımın transaction'ı içinde yazılır | Olaylar Kafka'ya commit'ten sonra ve belirli bir sıra olmadan ulaşır; Kafka'dan okunan bir kayıt bir adımı atlayabilir ya da bir onayı, onu doğuran karardan önce gösterebilir. Kararın tam kaydı: [ADR 0001](docs/adr/0001-hash-chained-audit-trail.md) (İngilizce). |

---

## Güvenlik

| Tehdit | Önlem | Kanıt |
|---|---|---|
| Giriş yapmamış veya yanlış rolde birinin çağrısı | Kısa ömürlü, imzalı JWT'ler (HS256). Her endpoint çağıranın rolünü kontrol eder: emri sadece yatırımcı verir, kararı sadece onaycı verir, bypass'ı sadece yönetici yapar. Yatırımcı sadece kendi emirlerini görür. | [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| Tek bir kişinin tehlikeli bir isteği geçirmesi | Çok onaycılı quorum. İsteği oluşturan kişi kendi isteğini asla onaylayamaz. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java) |
| Çalınan onaycı şifresi | Şifreler bcrypt ile saklanır, token'ların süresi dolar. | [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| İki onaycının aynı anda karar vermesi | Optimistic locking: kararlardan biri kaydedilir; diğeri reddedilir ve onaycısından sayfayı yenileyip yeniden karar vermesi istenir. Hiçbir karar iki kez sayılmaz. | [`ApprovalServiceTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalServiceTests.java) |
| Onaycılara ulaşılamaması | İstek süresi dolunca engellenir. Asla otomatik onaylanmaz; süresi dolan istek sonradan canlandırılamaz. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ExpiryJobTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ExpiryJobTests.java) |
| Yönetici bypass'ının kötüye kullanılması | Zorunlu gerekçe ve denetim kaydında işaret. Yönetici kendi isteğini bypass edemez. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Quorum için yeterli onaycı olmaması | Gereken onay sayısı, yetkili onaycıların çoğunluğuna düşer ve istekte görünür. | [`QuorumTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/QuorumTest.java) |
| Geçmişin sonradan değiştirilmesi | Her denetim kaydı bir öncekinin hash'ini tutar; herhangi bir değişiklik zinciri bozar. Veritabanı kayıtların değiştirilmesini ve silinmesini de reddeder. | [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Mesajın iki kez iletilmesi | Idempotent tüketiciler: borsa daha önce gördüğü emre ilk cevabını verir, emir zaten aldığı bir sonucu yok sayar. | [`TradeOrderTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/trading/TradeOrderTest.java), [`ExchangeSimulator`](exchange-simulator/ExchangeSimulator.java) |
| Kafka'nın kapalı olması ya da bir dinleyicinin hata vermesi | Olay veritabanında bekler ve yeniden iletilir: ilk kez bir dakika sonra, her başarısız denemeden sonra daha seyrek. | [`EventResubmissionTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/EventResubmissionTests.java) |
| Bir kurulumun geliştirme imza anahtarıyla kalması | Demo verisi açık değilse backend bu anahtarla başlamayı reddeder. | [`SigningKeyTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/SigningKeyTest.java) |
| Arka plan servislerine ağdan erişilmesi | PostgreSQL, Kafka, borsa simülatörü ve API yalnızca 127.0.0.1'de açılır. | [`docker-compose.yml`](docker-compose.yml) |

---

## Motoru başka bir alanda kullanmak

`trading` modülü, motorun yalnızca bir istemcisi. Başka herhangi bir alan da aynı şekilde bağlanır; burada masraf talepleriyle:

```java
// 1. Onay iste
RequestId request = approvals.submit(
        SubjectRef.of("expense-claim", claimId),
        3,                            // önem seviyesi, alanın kendisi belirler
        requester,
        "Expense claim " + claimId);  // onaycıların listesinde gördüğü başlık

// 2. Sonuca tepki ver
@ApplicationModuleListener
void on(ApprovalGranted event) {
    if (event.subject().type().equals("expense-claim")) {
        payments.pay(event.subject().id());
    }
}
```

[`ExpenseClaimTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/expenses/ExpenseClaimTests.java) bu kodu çalıştırır: iki onaycı onayladığında masraf ödenir. Ret, süre dolumu ve iptal de aynı yoldan gelir: `ApprovalRejected`, `ApprovalExpired` ve `ApprovalCancelled`. `approval` modülü bir gün borsa koduna bağımlı hale gelirse, build sırasında çalışan bir test (`ApplicationModules.verify()`) kırılır.

---

## API

Girişin dışındaki her endpoint bir bearer token ister. `/swagger-ui.html` adresindeki Swagger UI her birini isteği ve yanıtıyla anlatır; koddan üretilir.

| Metot | Endpoint | Kim | Ne yapar |
|---|---|---|---|
| `POST` | `/api/auth/login` | herkes | Giriş yapar; bearer token döndürür |
| `GET` | `/api/auth/me` | her kullanıcı | Giriş yapan kullanıcının bilgileri |
| `POST` | `/api/orders` | yatırımcı | Emir verir |
| `GET` | `/api/orders` | yatırımcı | Emirlerim, en yenisi önce |
| `GET` | `/api/orders/{id}` | yatırımcı, yetkili | Bir emir ve durumu; yatırımcı yalnızca kendi emrini görür |
| `POST` | `/api/orders/{id}/cancel` | yatırımcı | Onay bekleyen bir emri iptal eder |
| `GET` | `/api/orders/{id}/requester-context` | yetkili | Emrin arkasındaki kişi: sonuçlanmış son 10 emri ve olağandışı tutar gibi ipuçları |
| `GET` | `/api/approvals/pending` | onaycı | Kararımı bekleyen istekler, en acili önce |
| `GET` | `/api/approvals/decided?since=` | onaycı | Belirli bir andan beri karar verdiğim istekler |
| `GET` | `/api/approvals/{id}` | yetkili | Bir istek ve ilerleyişi; oylar, çağıran karar verdikten sonra görünür |
| `POST` | `/api/approvals/{id}/approve` | onaycı | Onaylar; gerekçe isteğe bağlı |
| `POST` | `/api/approvals/{id}/reject` | onaycı | Reddeder; gerekçe isteğe bağlı |
| `GET` | `/api/approvals?status=` | yönetici | Belirli durumdaki tüm istekler, en acili önce |
| `POST` | `/api/approvals/{id}/bypass` | yönetici | Gerekçeyle tek başına onaylar |
| `POST` | `/api/approvals/{id}/admin-reject` | yönetici | Gerekçeyle tek başına reddeder |
| `GET` | `/api/policies` | yetkili | Her önem seviyesi ve kuralı |
| `GET` | `/api/users` | yetkili | Tüm kullanıcılar, görünen adlarıyla |
| `GET` | `/api/live` | her kullanıcı | Bana dair değişiklikler, server-sent events olarak |
| `GET` | `/api/audit` | yönetici | Denetim kaydı, en yeni kayıt önce |
| `GET` | `/api/audit/check` | yönetici | Zinciri baştan yürür, her hash'i yeniden hesaplar |

Yetkili: onaycılar ve yöneticiler.

---

## Testler

| Katman | Kapsadığı | Araçlar |
|---|---|---|
| Unit | Quorum, süre dolumu ve önem seviyesi kuralları, emir durum geçişleri, hash zinciri | JUnit 5 |
| Modül | Her Spring Modulith modülü kendi başına | Spring Modulith test desteği |
| Entegrasyon | Gerçek PostgreSQL ve Kafka; yeniden denemeleri ve dead-letter topic'iyle borsa yolu; bir hatadan sonra yeniden iletilen olaylar | Testcontainers |
| Mimari | Modül sınırları, her build'de | `ApplicationModules.verify()` |
| Web uygulaması | Bileşenler, store'lar ve canlı akış | Vitest |
| Uçtan uca | Bütün yığına karşı gerçek tarayıcıda her rol; her sayfada axe ile otomatik WCAG 2.2 AA denetimi; telefon genişliği | Playwright, axe |
| Yük | Aynı anda emir gönderen 50 yatırımcı | k6 |

```bash
cd backend && ./mvnw verify                 # Docker gerekir, yaklaşık bir dakika
cd frontend && npx ng test --watch=false
docker compose up --build --wait            # ardından, http://localhost:4200'e karşı:
cd e2e && npm ci && npx playwright test
k6 run load/orders.js                       # binlerce emir bırakır; docker compose down -v demoyu sıfırlar
```

GitHub Actions her push'ta backend, web uygulaması ve uçtan uca test paketlerini çalıştırır.

**Yük testi.** 50 yatırımcı, her biri onay gerektirmeyen bir emir gönderip borsa onu gerçekleştirene kadar izliyor; bir dizüstü bilgisayarda (Apple silicon, Docker Desktop) 1 dk 45 sn: 3.525 emir, hepsi gerçekleşti, başarısız istek yok. Emirden gerçekleşmeye, onay motoru, Kafka ve borsa simülatörü üzerinden: medyan 106 ms, 95. yüzdelik 309 ms (100 ms'de bir sorgulanarak ölçüldü). Emir verme: 95. yüzdelik 25 ms.

---

## Proje yapısı

```
multi-level-approval-system/
├── backend/              Spring Boot uygulaması (modüler monolith)
├── frontend/             Angular web uygulaması
├── exchange-simulator/   Simüle edilmiş borsa
├── e2e/                  Uçtan uca testler, README ekran görüntüleri ve GIF (Playwright)
├── load/                 Yük testi (k6)
├── docs/
│   ├── adr/              Architecture Decision Record'lar
│   ├── business-rules.md
│   └── images/           Ekran görüntüleri ve GIF, İngilizce (Türkçesi tr/ içinde)
├── docker-compose.yml
└── .env.example
```

---

## Yapılandırma

Tüm ayarlar ortam değişkenlerinden okunur; `.env.example` hepsini varsayılan değerleriyle listeler. Yerel demo dışında `JWT_SECRET` ve `ENCRYPTION_KEY` için kendi anahtarlarınızı verin: `DEMO_DATA=false` iken backend geliştirme değerlerini reddeder.

Bildirim ayarları, hepsi isteğe bağlı. Geçersiz bir değer backend'in başlamasını engeller ve hata mesajı değişkenin adını verir.

| Değişken | Varsayılan | Neyi belirler |
|---|---|---|
| `APP_URL` | `docker-compose.yml`'de `http://localhost:${WEB_PORT}`; makinenizde çalışan backend'de `http://localhost:4200` | Web uygulamasının adresi; e-posta ve SMS'lerdeki bağlantılar bunu açar |
| `NOTIFICATION_LANGUAGE` | `en` | `en` ya da `tr`: e-posta ve SMS'lerin dili |
| `NOTIFICATION_TIME_ZONE` | `UTC` | `Europe/Istanbul` gibi bir saat dilimi kimliği: son tarihlerin gösterildiği dilim |
| `MAIL_HOST` | boş | SMTP sunucusu; boşken e-posta gönderilmez |
| `MAIL_PORT` | `587` | `465` baştan TLS ile konuşur; diğer portlar, sunucu destekliyorsa STARTTLS ile TLS'e geçer, `MAIL_USERNAME` verilmişse STARTTLS zorunludur |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | boş | Oturum bilgisi; yalnızca TLS üzerinden kullanılır |
| `MAIL_FROM` | boş | E-postaların gönderildiği adres, örneğin `Approvals <approvals@example.com>`; `MAIL_HOST` ile birlikte gerekir |
| `SMS_WEBHOOK_URL` | boş | Her SMS'in `POST` edildiği adres; yerine kendi göndericiniz geçebilir |
| `SMS_WEBHOOK_TOKEN` | boş | Verilirse `Authorization: Bearer <token>` olarak gönderilir |

---

## Lisans

[MIT](LICENSE) © 2026 Yunus Can Dumlupınar
