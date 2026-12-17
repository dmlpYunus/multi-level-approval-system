<div align="center">

# Multi-Level Approval System

**Riskli işlemler için bir onay kapısı: bir talep, ancak yeterli sayıda doğru kişi onu süresi içinde onayladığında çalışır. Demosu bir borsa alım-satım platformudur.**

[English](README.md) · [Türkçe](README.tr.md)

![Java](https://img.shields.io/badge/Java-25-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![Spring Modulith](https://img.shields.io/badge/Spring%20Modulith-6DB33F?logo=spring&logoColor=white)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?logo=apachekafka&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?logo=postgresql&logoColor=white)
![Angular](https://img.shields.io/badge/Angular-DD0031?logo=angular&logoColor=white)
![Docker](https://img.shields.io/badge/Docker%20Compose-2496ED?logo=docker&logoColor=white)
![License](https://img.shields.io/badge/license-MIT-blue)
[![Backend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml)
[![Frontend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml)
[![End-to-end](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml)

<img src="docs/images/tr/demo.gif" alt="Yan yana iki telefon. Solda bir yatırımcı, iki onay gerektiren bir emir gönderir: 1.000 adet THYAO, ₺60,00'dan alış, toplam ₺60.000. Sağda seviye 5 onaycı Murat Şen talebi bildirimden açar ve onaylar. Ardından telefon seviye 5 onaycı Leyla Koç'a geçer; Leyla Koç iki onaydan birinin verildiğini görür ve o da onaylar. Yatırımcının emri emir geçmişine Gerçekleşti olarak düşer." width="880">

<sub>Hiçbir ekran yenilenmiyor: her biri canlı güncelleniyor.</sub>

</div>

## Bir bakışta

- **2.731 test:** backend'de 1.193, entegrasyon testleri gerçek PostgreSQL ve Kafka ile; web uygulamasında 1.438; uçtan uca 100, gerçek bir tarayıcıda bütün yığına karşı. Hepsini GitHub Actions çalıştırır.
- **Yük testi:** bir Apple M1 üzerinde 1 dk 45 sn'de 3.450 emir, hepsi gerçekleşti; 12.530 HTTP çağrısının hiçbiri başarısız olmadı. Emirden gerçekleşmeye 95. yüzdelik 316 ms ([Testler](#testler)).
- **Hiçbir şey kaybolmaz, hiçbir şey sonradan değişmez:** olaylar transactional outbox üzerinden Kafka'ya gider; uygulama çökse de Kafka kapalı olsa da kaybolmaz. Her adım, veritabanının kimseye değiştirtmediği hash zincirli denetim kaydına yazılır.
- **Güvenlik:** en riskli seviyelerde onay vermek ve her bypass için tek kullanımlık kod (TOTP), imzalı webhook'lar ve AES-GCM ile mühürlenen sırlar.

---

## Bu proje nedir?

**Multi-Level Approval System bir onay kapısıdır.** Bazı işlemler, tek bir kişinin tek başına başlatamayacağı kadar risklidir: çalışmadan önce doğru kişilerin, doğru *sayıda*, belirli bir süre içinde onaylaması gerekir. Bankalar buna *maker-checker* ya da dört göz ilkesi der: bir işlemi talep eden kişi onu asla onaylamaz.

- Her talebin `0` ile `5` arasında bir **önem seviyesi** vardır. Seviyeyi, talebi gönderen sistem kendi kuralına göre belirler.
- Her seviyenin bir **kuralı** vardır: kaç onay gerektiğini, onaycıların ne kadar süresi olduğunu ve onay vermenin tek kullanımlık bir kod gerektirip gerektirmediğini belirler.
- Talep ancak kuralı karşılandığında çalışır. Karşılanmazsa engellenir: **süre dolduğu için hiçbir talep onaylanmaz.**

Onay kapısı, birbirine ters düşen iki hedef için tasarlandı:

| Hedef | Anlamı |
|---|---|
| **Güvenlik** | Dikkatsiz ya da hesabı ele geçirilmiş tek bir kişi riskli bir talebi geçiremez: talep sahibi talebini asla onaylamaz, talep ne kadar riskliyse o kadar çok onaycı gerekir ve en riskli seviyelerde her onay, onaycının telefonundaki bir kodu gerektirir. |
| **Hız** | Geçerli bir talep bekletilmez: onaycılar onu geldiği anda web uygulamasında görür, e-posta ve SMS ile haberdar edilir ve birkaç tıkla karar verir. |

Onay kapısı, koruduğu işlemler hakkında hiçbir şey bilmez. Her sistem bir talebi tek bir HTTP çağrısıyla kapının arkasına koyar; sonucu imzalı bir webhook'tan, Kafka'dan ya da sorarak öğrenir: bkz. [Kendi sisteminizi onay kapısına bağlayın](#kendi-sisteminizi-onay-kapısına-bağlayın). Ödemeler, canlı ortama dağıtımlar, yetki talepleri, toplu duyurular ve fiyat değişiklikleri, kapının korumak için tasarlandığı türden işlemlerdir.

**Bu repo, onay kapısını bir borsa alım-satım platformu demosuyla gösterir.** Alım ya da satım emri tutarına göre bir önem seviyesi alır; büyük emirler (simüle edilmiş) borsaya gönderilmeden önce onaylanmak zorundadır. İki bağlı demo sistemi, bir duyuru sistemi ve bir online mağaza, kendi örnek taleplerini gönderir: bu talepler API'ye yapılan bir çağrıyla aynı yolu izler ve sistemlerin anahtarları HTTP üzerinden de çalışır. Borsa kodu ve iki sistem, onay kapısının yalnızca istemcileridir.

---

## İçindekiler

- [Hızlı başlangıç](#hızlı-başlangıç)
- [Kendi sisteminizi onay kapısına bağlayın](#kendi-sisteminizi-onay-kapısına-bağlayın)
- [Özellikler](#özellikler)
- [Ekran görüntüleri](#ekran-görüntüleri)
- [Onay nasıl işler](#onay-nasıl-işler)
- [Mimari](#mimari)
- [Teknolojiler](#teknolojiler)
- [Tasarım kararları](#tasarım-kararları)
- [Güvenlik](#güvenlik)
- [API](#api)
- [Testler](#testler)
- [Proje yapısı](#proje-yapısı)
- [Yapılandırma](#yapılandırma)
- [Lisans](#lisans)

---

## Hızlı başlangıç

Docker gerekir. Tek komut her şeyi derler ve başlatır: PostgreSQL, Kafka, borsa simülatörü, backend ve web uygulaması.

```bash
git clone https://github.com/dmlpYunus/multi-level-approval-system.git
cd multi-level-approval-system
docker compose up --build --wait
```

İlk çalıştırmada imajlar derlendiği için birkaç dakika sürer. Ardından **http://localhost:4200** adresini açın. Giriş sayfası demo kişilerini iki sekmede listeler, **Kullanıcı** ve **Onaycı / yönetici**: bir kişiye tıkladığınızda o kişi olarak giriş yaparsınız. Web uygulaması varsayılan olarak İngilizce açılır; TR/EN düğmesiyle Türkçeye geçebilirsiniz. Bu README'deki düğme ve sayfa adları Türkçe arayüzdekilerdir. API'yi Swagger UI'da da bulabilirsiniz: **http://localhost:8080/swagger-ui.html**.

`docker compose down` her şeyi durdurur; `docker compose down -v` veritabanını da siler.

Bilgisayarınızda bu portlardan birini (4200, 8080, 5432, 9092 ya da 9876) başka bir program kullanıyorsa `docker compose up` o portu belirten bir hatayla durur. `WEB_PORT`, `BACKEND_PORT`, `DB_PORT`, `KAFKA_PORT` ya da `EXCHANGE_PORT` ile başka bir port seçin: `WEB_PORT=4300 docker compose up --build --wait` web uygulamasını **http://localhost:4300** adresine taşır. Ayarı kalıcı yapmak için `.env.example`'daki gibi bir `.env` dosyasına yazın.

### Demo kullanıcıları

Her demo kullanıcısının şifresi `demo`. API için `POST /api/auth/login` ile giriş yapın, dönen `accessToken` değerini Swagger UI'da **Authorize** penceresine yapıştırın ve API'yi o kullanıcı olarak çağırın.

| Kullanıcı adı | Ad | Rol |
|---|---|---|
| `trader`, `trader2` | Deniz Yılmaz, Selin Arslan | Yatırımcı |
| `requester` | Ayşe Şahin | Talep sahibi; Duyuru sistemi onun adına talep gönderir |
| `requester2` | Burak Aksoy | Talep sahibi; Online mağaza onun adına talep gönderir |
| `approver5`, `approver5b`, `approver5c` | Elif Demir, Murat Şen, Leyla Koç | Onaycı, seviye 5 |
| `approver4` | Mert Kaya | Onaycı, seviye 4 |
| `approver3` | Zeynep Çelik | Onaycı, seviye 3 |
| `approver2` | Can Öztürk | Onaycı, seviye 2 |
| `admin` | Umut Aydın | Yönetici |

Bu onaycılarla 1'den 5'e kadar seviyeler sırasıyla 1, 1, 2, 3 ve 3 onay gerektirir; yetkili onaycı sayıları sırasıyla 6, 6, 5, 4 ve 3'tür.

### Demo sistemleri

Demoyla birlikte iki bağlı sistem gelir. Anahtarları, `demo` şifresi gibi herkese açıktır; bu yüzden yalnızca demo verisi açıkken bulunurlar.

| Sistem | Anahtar | Talep türü | Kod | Seviyeyi nasıl belirler |
|---|---|---|---|---|
| Duyuru sistemi | `mlas_demo_announcements_not_a_secret` | Toplu duyuru · Mass announcement | `announcement` | Alıcı sayısı 1.000.000'u aşarsa seviye 5, 100.000'i aşarsa seviye 4 |
| Online mağaza | `mlas_demo_price_changes_not_a_secret` | Fiyat değişikliği · Price change | `price-change` | %20'nin üzerinde ve en çok %35 indirimde seviye 3 |

Her sistem örnek taleplerini kendi talep sahibi için gönderir: `requester` ve `requester2`. Bekleyen talebi olmayan bir sistem, sıradaki örneğini açılışta ve bir onaycı ya da yönetici her giriş yaptığında gönderir; yöneticinin Bekleyen talepler sayfasındaki **Örnek talep gönder** düğmesi bir örnek daha gönderir. Örneklerin başlıkları ve ayrıntıları Türkçedir ve hiçbir zaman çevrilmez; her ekran bir talep türünü kendi dilinde gösterir. İki sistemin de webhook adresi yoktur.

### Demoyu iki dakikada deneyin

Her tarayıcı sekmesi kendi oturumunu açar; böylece yatırımcı ve bir onaycı yan yana açık olabilir. Yatırımcılar giriş sayfasının Kullanıcı sekmesinde, onaycılar ve yönetici Onaycı / yönetici sekmesindedir.

1. **Emir gönderin.** Kullanıcı sekmesinde **Deniz Yılmaz** satırına tıklayın. Yeni emir altında `THYAO`, Al, `1000` ve `60,00` girin ve **Emri gönder** düğmesine basın. ₺60.000,00 tutarıyla emir seviye 3'tür ve iki onay gerektirir. Emir, Onay bekleyen emirler altında bekler; yatırımcıya ne seviyesi ne de oyları gösterilir.
2. **İki onaycı.** İkinci bir sekmede **Zeynep Çelik** satırına tıklayın. Onay bekleyen talepler, emri (`THYAO Al ₺60.000,00`) Online mağazanın örnek fiyat değişikliğinin yanında gösterir. Emre tıklayın, **Onayla** düğmesine, ardından **Onayı tamamla** düğmesine basın: iki onaydan biri verilmiştir. Çıkış yapın, **Mert Kaya** satırına tıklayın ve emri aynı şekilde onaylayın.
3. **Gerçekleşti.** Yatırımcının sekmesinde emir, sayfa yenilenmeden Emir geçmişine **Gerçekleşti** olarak geçer: ikinci onay emri borsa simülatörüne gönderdi, simülatör de emri gerçekleştirdi.
4. **Üç onaycı, her biri kodla.** Çıkış yapın, **Elif Demir** satırına tıklayın ve Duyuru sisteminden gelen **Planlı bakım duyurusu** talebine tıklayın. Talep seviye 5'tir (Kritik): seviye 5'teki üç onaycının da onayını gerektirir ve onay vermek tek kullanımlık bir kod ister. **Onayla** düğmesine basın, Doğrulama kodu alanının yanında gösterilen demo kodunu yazın ve **Onayı tamamla** düğmesine basın. Aynısını **Murat Şen** ve **Leyla Koç** olarak yapın: üçüncü onay talebi onaylar.

   Seviye 5 on dakika verir. Bu adıma gelmeden on dakika geçtiyse duyurunun süresi dolmuştur. Elif Demir olarak yeniden giriş yaptığınızda Duyuru sistemi sıradaki duyurusunu, seviye 4 ya da 5'te gönderir: bu üç onaycı onu da aynı şekilde onaylar.
5. **Test e-posta kutusu ve telefonu.** Leyla Koç'un üst çubuğunda zarf ve telefon, okumadığı iletileri sayar. E-posta kutusunda, emir ve duyuru dahil, karar vermesi istenen her talep için bir e-posta vardır; telefonda ise duyurunun SMS'i vardır: seviye 4 ve 5, onaycılarına SMS de gönderir. Her ileti, talebini web uygulamasında açar.

Ardından **Umut Aydın** (Yönetici) olarak: Kullanıcılar altında bir kullanıcı ekleyin ve hemen o kişi olarak giriş yapın, Seviye kuralları altında bir seviyenin kuralını değiştirin, Bağlı sistemler altında bir sistem bağlayın ve her değişikliği Denetim kaydında bulun.

### Kaynak koddan çalıştırma

Kodu adım adım izlemek ya da değiştirmek için backend'i ve web uygulamasını kendi makinenizde çalıştırın. Java 25 ve Node.js 22'de 22.22.2 veya üstü, 24'te 24.15 veya üstü, ya da 26 ve sonrası gerekir. 4200 portundaki geliştirme sunucusu her değişiklikte yenilenir ve `/api` çağrılarını 8080 portundaki backend'e iletir.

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

## Kendi sisteminizi onay kapısına bağlayın

Bir sistem, kendi anahtarıyla tek bir HTTP çağrısı yaparak onay ister; sonucu imzalı bir webhook'tan, Kafka'dan ya da sorarak öğrenir. Onay kapısı, onaylaması istenen şeyi hiçbir zaman okumaz: sistem seviyeyi kendi kuralına göre, bir başlık ve etiketli ayrıntılarla gönderir; onaycılar bunları gönderildiği gibi okur.

```mermaid
sequenceDiagram
    participant S as Sisteminiz
    participant G as Onay kapısı
    actor A as Onaycılar

    S->>G: POST /api/requests (sistem anahtarı)
    G-->>S: 201: requestId, status, decideBy
    G-->>A: Onay listesi, e-posta, SMS
    A->>G: Onay (seviye 4 ve 5'te kodla)
    G->>S: Webhook: APPROVED (imzalı)
    S->>G: GET /api/requests/{id}, her an
```

Demo sistemlerinin anahtarları olduğu gibi çalışır; örnekler Duyuru sisteminin anahtarını kullanır. Kendi sisteminizi bir yönetici **Bağlı sistemler** altında bağlar ve sistemin anahtarı bir kez gösterilir.

### Talep gönderin

```bash
curl -s http://localhost:8080/api/requests \
  -H 'Authorization: Bearer mlas_demo_announcements_not_a_secret' \
  -H 'Content-Type: application/json' \
  -d '{
        "id": "maintenance-2026-11-20",
        "level": 5,
        "requestedBy": "requester",
        "title": "Maintenance notice, all users",
        "details": { "Recipients": "1,200,000", "Channel": "App notification" }
      }'
```

Yanıt `201 Created` olur; talebin adresi `Location` başlığındadır:

```json
{"id":"maintenance-2026-11-20","requestId":"4cda2d06-0d80-4903-9705-7a7bc92e82fe","status":"PENDING_APPROVAL","decideBy":"2026-11-18T04:01:43.929250Z"}
```

Talep artık üç yetkili onaycısının listesinde, başlığı ve ayrıntılarıyla durur; onaycılara e-posta ve SMS ile haber verilir.

| Alan | Kural |
|---|---|
| `id` | Sistemin kendi kimliği; sistemin talepleri arasında tekildir: harf, rakam ve `. _ : -` karakterlerinden 1 ile 100 arası, ilki harf ya da rakam. |
| `level` | Sistemin kendi kuralıyla belirlenir: kuralı olan bir seviye, `0` ile `5` arası. Daha yüksek bir seviyenin yanıtı `422`, negatif bir seviyeninki `400` olur. Seviye `0` hemen onaylanır. |
| `requestedBy` | Talebin kimin için olduğu: herhangi bir roldeki etkin bir kullanıcının kullanıcı adı; değilse yanıt `422` olur. Bu kişi talebe karar veremez. |
| `title` | Onaycıların ilk okuduğu metin: 1 ile 120 karakter arası. |
| `details` | Başlığın altındaki etiketli satırlar; isteğe bağlıdır ve gönderildiği sırayla saklanır: en çok 12 satır, her etiket en çok 40, her değer en çok 200 karakter. |

- **Yanıtta seviye, onay sayıları ve onaycılar yoktur**; aşağıdaki durum çağrısında ve webhook'ta da yoktur. Sistem bu yanıtları, adına onay istediği kişiye gösterebilir; o kişi oylamanın gidişatını öğrenmemelidir.
- **Yeniden göndermek güvenlidir.** Aynı içerikle aynı `id` yeni bir talep açmaz: yanıt `200` olur ve var olan talebi döndürür; böylece yanıtı kaybolan bir çağrı yeniden gönderilebilir. Aynı `id` başka bir içerikle `409` alır. Süresi dolan bir talepten sonra yeni bir `id` ile yeniden onay istenir.

### Durumunu sorun ya da iptal edin

```bash
curl -s http://localhost:8080/api/requests/maintenance-2026-11-20 \
  -H 'Authorization: Bearer mlas_demo_announcements_not_a_secret'
```

```json
{"id":"maintenance-2026-11-20","requestId":"4cda2d06-0d80-4903-9705-7a7bc92e82fe","status":"PENDING_APPROVAL","decideBy":"2026-11-18T04:01:43.929250Z"}
```

Talep sonuçlandığında `status` değeri `APPROVED`, `REJECTED`, `EXPIRED` ya da `CANCELLED` olur ve `decideBy` kalkar. Bir sistem yalnızca kendi taleplerini bulur: başka bir sistemin kimliği `404` alır.

```bash
curl -s -X POST http://localhost:8080/api/requests/maintenance-2026-11-20/cancel \
  -H 'Authorization: Bearer mlas_demo_announcements_not_a_secret'
```

Bu çağrı bekleyen bir talebi, talebin sahibi adına iptal eder. Yanıt `204` olur; talep artık beklemiyorsa ya da son tarihi geçmişse `409`.

### Sonucu öğrenin: webhook

Webhook adresiyle bağlanan bir sisteme, taleplerinin her birinin nasıl sonuçlandığı bildirilir. Bir talep onaylandığında, reddedildiğinde, süresi dolduğunda ya da iptal edildiğinde onay kapısı bu adrese POST yapar. Burada `deploy` koduyla bağlanmış bir sistem, `release-42` talebinin onaylandığını öğrenir:

```http
POST /webhook HTTP/1.1
Content-Type: application/json
webhook-id: 8ccc32c1-34a4-48b9-9eec-537caf2a6348
webhook-timestamp: 1794973921
webhook-signature: v1,BPGqOjjcnJJr2DFnPeTmOEbWBZbyPfd6IaymIR3dcsw=

{"event":"APPROVED","requestId":"8ccc32c1-34a4-48b9-9eec-537caf2a6348","type":"deploy","id":"release-42","occurredAt":"2026-11-18T03:52:01.738670Z"}
```

`event` alanı `APPROVED`, `REJECTED`, `EXPIRED` ya da `CANCELLED` olur; `requestId` onay kapısının kimliği, `type` sistemin kodu, `id` ise sistemin kendi kimliğidir. Gövde hiçbir zaman gerekçeyi, kimin karar verdiğini, bypass'ı, seviyeyi ya da onay sayılarını taşımaz.

**İmzayı doğrulayın.** İmza [Standard Webhooks](https://www.standardwebhooks.com/) şemasına uyar: `webhook-signature`, `v1,` ile `webhook-id.webhook-timestamp.body` dizesinin HMAC-SHA256 değerinin Base64 karşılığından oluşur. Anahtar, sistemin imza sırrının (`whsec_…`) `whsec_` öneki atılıp Base64'ten çözülmüş halidir: sırrın metniyle anahtarlanan bir HMAC eşleşmez. Bir Standard Webhooks kütüphanesi, sırrın tamamı verildiğinde imzayı doğrular. Elle, Python'da:

```python
import base64, hashlib, hmac, time

def verify(secret: str, headers, body: bytes, tolerance=5 * 60) -> bool:
    msg_id = headers["webhook-id"]
    timestamp = headers["webhook-timestamp"]
    if abs(time.time() - int(timestamp)) > tolerance:  # çok eski ya da çok yeni: yeniden oynatılmış olabilir
        return False
    key = base64.b64decode(secret.removeprefix("whsec_"))  # anahtar, whsec_ sonrasındaki Base64'ün çözülmüş hali
    signed = msg_id.encode() + b"." + timestamp.encode() + b"." + body
    expected = "v1," + base64.b64encode(hmac.new(key, signed, hashlib.sha256).digest()).decode()
    return any(hmac.compare_digest(expected, s) for s in headers["webhook-signature"].split())
```

`body` olarak, JSON ayrıştırmasından önce, alınan baytları verin.

**Webhook'u almak için 2xx bir durum koduyla yanıt verin.** Bunun dışındaki her şey başarısız bir teslimattır: başka bir durum kodu (yönlendirme dahil), 10 saniye içinde gelmeyen yanıt ya da ulaşılamayan bir adres. Başarısız bir teslimat bir dakika sonra, ardından her seferinde iki katı süre sonra, en az saatte bir, alınana kadar yeniden gönderilir. Çalışmayan bir alıcı başka hiçbir teslimatı bekletmez.

**Teslimat en az bir kez yapılır.** Bir webhook birden çok kez gelebilir. `webhook-id` değeri onay kapısının talep kimliğidir ve her denemede aynıdır; daha önce gördüğünüz birini atın. Her denemenin kendi zaman damgası vardır; deneme, gönderildiği anda sistemin sahip olduğu adrese, o anki sırla imzalanarak gider.

**Adres gizli bilgi taşımaz.** Alıcı onay kapısını imzadan tanır. Webhook adresi sistemler listesinde gösterilir ve denetim kaydında saklanır; bu yüzden kullanıcı adı ya da şifre içeren bir adres reddedilir. Sorgu dizesindeki (query string) bir gizli bilgi ise sıradan bir parametreden ayırt edilemez; o da aynı şekilde gösterilir ve saklanır.

Demo sistemlerinin webhook adresi yoktur. Bir webhook denemek için yönetici olarak Bağlı sistemler altında, alıcınızın adresiyle kendi sisteminizi bağlayın: sistemin anahtarı ve webhook imza sırrı o bir kez gösterilir; anahtar yukarıdaki komutlarla çalışır. Backend bir container'da çalışır; bu yüzden Docker Desktop ile kendi makinenizdeki bir alıcının adresi `http://host.docker.internal:<port>/…` olur. Onay kapısı özel bir adrese çağrı yapmaz: `localhost`, loopback, özel ağ, link-local ya da multicast adresleri ve bunlardan birine çözümlenen adlar, sistem kaydedilirken ya da (ad ise) webhook gönderilirken reddedilir. Bir ad, webhook gönderilirken bağlantıdan önce denetlenir: DNS yanıtı denetim ile bağlantı arasında değişen bir ad yakalanmaz. Kendi makinenizdeki ya da ağınızdaki alıcılar için, bunun gibi, `WEBHOOK_ALLOW_PRIVATE=true` verin.

### Her olayı okuyun: Kafka

Motorun her olayı, talebin konusunun (subject) kimliğiyle anahtarlanarak `approval-events` Kafka topic'ine gider:

- `ApprovalRequested`: seviye, yetkili onaycıların kullanıcı kimlikleri, gereken onay sayısı (quorum), son tarih, başlık ve ayrıntılarla;
- `DecisionRecorded`: bir onaycının kararı ve gerekçesi;
- `ApprovalGranted`, `ApprovalRejected`, `ApprovalExpired` ve `ApprovalCancelled`: talebin nasıl sonuçlandığı;
- `ApprovalReminderDue`: sürenin yarısında ve %90'ında, karar vermemiş onaycılarla.

`__TypeId__` başlığı olayın adını verir. Bir konuya dair olaylar aynı anahtarı, dolayısıyla aynı partition'ı paylaşır; iki sistem aynı kimliği kullanabilir, bu yüzden bir tüketici konuları türleri ve kimlikleriyle ayırt eder. Her olay commit'ten sonra kendi başına yayınlanır; bu yüzden topic olaylar arasında hiçbir sıra vaat etmez, tek bir konuya dair olanlar arasında bile: örneğin bir talebi sonuçlandıran karar ile getirdiği sonuç herhangi bir sırayla gelebilir.

Topic, kuruluşun güvenilen iç servisleri içindir, örneğin bir bildirim ya da raporlama servisi: talep sahibinin görmemesi gereken seviyeleri, onaycıları ve gerekçeleri taşır. Sonucu kendi kullanıcılarına gösteren bir sistem onu, yalnızca sonucu taşıyan webhook'tan ya da durum çağrısından alır. Topic'i izlemek için:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:29092 \
  --topic approval-events --from-beginning --formatter-property print.headers=true
```

Makinenizdeki bir tüketici broker'a `localhost:9092` (`KAFKA_PORT`) üzerinden ulaşır. Topic'e ne ulaştığını [`KafkaExternalizationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/KafkaExternalizationTests.java) denetler.

### Motoru başka bir alanda kullanmak

İkinci giriş yolu uygulamanın içindedir: Java ile, HTTP olmadan. Borsa modülü motordan bu yolla onay ister. Başka herhangi bir alan da aynı şekilde bağlanır; burada masraf talepleriyle:

```java
// 1. Onay isteyin
RequestId request = approvals.submit(
        SubjectRef.of("expense-claim", claimId),
        3,                            // önem seviyesi; alanınız belirler
        requester,
        "Expense claim " + claimId);  // onaycıların listede gördüğü başlık

// 2. Sonuca tepki verin
@ApplicationModuleListener
void on(ApprovalGranted event) {
    if (event.subject().type().equals("expense-claim")) {
        payments.pay(event.subject().id());
    }
}
```

[`ExpenseClaimTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/expenses/ExpenseClaimTests.java) bu kodu çalıştırır: iki onaycı onayladığında masraf ödenir. `submit` metodunun bir başka overload'u etiketli ayrıntıları da alır. Ret, süre dolması ve iptal de aynı yoldan gelir: `ApprovalRejected`, `ApprovalExpired` ve `ApprovalCancelled`. `approval` modülü bir gün başka bir modülün koduna bağımlı hale gelirse, build sırasında çalışan bir test (`ApplicationModules.verify()`) kırılır.

---

## Özellikler

**Onay kapısı**
- **Her sistem için bir API.** Sistem anahtarıyla yapılan tek bir HTTP çağrısı bir talebi kapının arkasına koyar; çağrıyı tekrarlamak güvenlidir. Sonuç imzalı bir webhook olarak, Kafka'da ya da bir durum çağrısıyla döner. ([Kendi sisteminizi onay kapısına bağlayın](#kendi-sisteminizi-onay-kapısına-bağlayın))
- **Her tür talep için tek liste.** Onaycılar emirleri, duyuruları ve fiyat değişikliklerini yan yana, her birini başlığı ve ayrıntılarıyla görür; liste kalan süreye göre sıralı ve geri sayımlıdır, canlı güncellenir. Her talebin yanında kimin için olduğunu görürler: kişinin adını, rolünü ve üyelik tarihini.
- **Her seviye için kurallar.** Yönetici her seviyenin kuralını belirler: kaç onay gerektiğini (bir sayı, yetkili onaycıların çoğunluğu ya da tümü), onaycıların ne kadar süresi olduğunu (1 dakika ile 24 saat arası), onay vermenin kod isteyip istemediğini ve onaycılara SMS gönderilip gönderilmediğini. Değişiklik yeni taleplere uygulanır.
- **Tek kullanımlık doğrulama kodları.** Seviye 4 ve 5'te onay vermek (varsayılan olarak) ve her bypass, kişinin telefonundaki bir TOTP kodunu (RFC 6238) gerektirir; kod sunucuda aynı çağrıda denetlenir. Bir yöneticinin şu değişiklikleri de kod gerektirir ve her biri diğer yöneticilere e-postayla ve SMS ile bildirilir: onaycı ya da yönetici eklemek veya yeniden açmak, şifre ya da kod sıfırlamak, bir seviyenin kuralını değiştirmek, sistem bağlamak, sistemin anahtarını yenilemek ve kapatılmış bir sistemi yeniden açmak. Bir kod bir kez kabul edilir ve ondan sonra sıradaki kod gerekir; art arda beş hatalı kod, kod girişini 5 dakika kapatır ve sonraki her kilit bir öncekinin iki katı sürer (10, 20 dakika...), en çok bir gün; ekran kilidin ne zamana kadar sürdüğünü gösterir. Demoda geçerli kod alanın yanında gösterilir; gerçek kullanımda her onaycı ve yönetici ilk girişte bir authenticator uygulamasını QR koduyla bağlar.
- **Bildirimler.** Uygulamada canlı liste, kısa bildirim ve tarayıcı bildirimi; e-postayla, SMTP üzerinden; SMS ile, bir webhook ya da kendi göndericiniz üzerinden. Hatırlatmalar sürenin yarısında ve %90'ında gider; yöneticilere uyarılar ise bir bypass'tan, düşürülen bir onay sayısından, kimsenin onaylayamadığı bir talepten, başka bir yöneticinin kod isteyen bir değişikliğinden, bir onaycının ya da yöneticinin e-posta adresinin veya telefon numarasının değişmesinden ya da birinin kapatılmasından sonra gider. Demoda her onaycı ve yönetici için bir test e-posta kutusu ve bir test telefonu vardır. ([Bildirimler](#bildirimler))
- **Denetim kaydı.** Her talebin her adımı ve bir yöneticinin yaptığı her değişiklik, veritabanının kimseye değiştirtmediği, hash zincirli tek bir kayıtta durur; yönetici zinciri istediği an doğrular. ([Denetim kaydı](#denetim-kaydı))
- **Yönetim.** Yönetici kullanıcı ekler ve kapatır, sistem bağlar, sistemlerin anahtarlarını yeniler ve sistemleri kapatır, seviyelerin kurallarını değiştirir.

**Demonun rolleri**
- **Yatırımcı.** Alım ve satım emri verir. Sistem her emrin seviyesini tutarına göre belirler; yatırımcı seviyeyi ne seçer ne de görür. Onay bekleyen bir emri, son tarihi geçmediği sürece iptal edebilir; süresi dolan ya da gerçekleşmeyen bir emri yeniden gönderebilir. Her emri canlı izler: onay aşamasında, onaylandı, gerçekleşti.
- **Talep sahibi.** Bağlı sistemlerin kendisi için gönderdiği talepleri Taleplerim'de izler: önce bekleyenler, sonra sonuçlanan son on talep; türü, başlığı, durumu ve son tarihiyle, hiçbir zaman seviye, onay sayısı ya da onaycı olmadan. Liste canlı güncellenir.
- **Onaycı.** Bir talebi karar gerektirdiği anda, son tarihine geri sayımla görür. Bir emrin yanında, arkasında kimin olduğunu görür: sonuçlanmış son on emrini ve olağandışı bir tutar ya da birkaç parçaya bölünmüş bir emir gibi ipuçlarını. İsteğe bağlı bir gerekçeyle, seviye istiyorsa kodla onaylar ya da reddeder. Diğer oyları yalnızca kendi kararından sonra görür; bir karar geçmişi vardır.
- **Yönetici.** Bekleyen her talebi, her yetkili onaycının oyuyla izler; yetkili onaycısı olmayan talep işaretlidir. Bir talebi gerekçe ve kodla tek başına onaylar (bypass), kendi talebini asla; diğer yöneticilere bundan haber verilir. Bir talebi gerekçeyle tek başına reddeder, kendi talebini asla. Kullanıcıları, bağlı sistemleri ve seviye kurallarını yönetir, denetim kaydını inceler, zincirini doğrular ve demoda örnek talep gönderir.

**Platform**
- Baştan sona olay tabanlı: ekranlar canlı bir akışı izler, yalnızca akış kesikken sorgular.
- Kafka kapalı olduğu ya da dinleyici hata verdiği için dinleyicisine ulaşmayan bir olay, ulaşana kadar yeniden iletilir.

---

## Ekran görüntüleri

Bu görüntüleri Playwright demo verisinden çeker; bu yüzden güncel arayüzle eşleşirler. Yeniden çekmek için yığın çalışırken, başlamasının üzerinden on dakika geçmeden `cd e2e && npm run screenshots` komutunu çalıştırın, çünkü talep kartı seviye 5 örneğidir. ffmpeg kuruluysa aynı komut bu sayfanın başındaki GIF'i de kaydeder. Ayrıca deponun sosyal önizleme görselini (`docs/images/social-preview.png`) çizer. [İngilizce README](README.md#screenshots) İngilizce arayüzü gösterir.

| Giriş: demo kişileri, bir tık uzakta | Onaycı: emirler ve sistemlerin talepleri tek listede |
|---|---|
| ![Onaycı / yönetici sekmesinde giriş sayfası: seviye 5'te Elif Demir, Leyla Koç ve Murat Şen, seviye 4'te Mert Kaya, seviye 3'te Zeynep Çelik, seviye 2'de Can Öztürk ve yönetici Umut Aydın; altlarında kullanıcı adı ve şifre formu](docs/images/tr/login.png) | ![Elif Demir'in üç talepli listesi: seviye 5 bir toplu duyuru, seviye 3 bir fiyat değişikliği ve seviye 3 bir emir; emir altında açık: yatırımcının geçmiş emirleri, emrin bilgileri, Reddet ve Onayla düğmeleri](docs/images/tr/approver-queue.png) |

| Bağlı bir sistemin talebi | Doğrulama kodu, yanında demo kodu |
|---|---|
| <img src="docs/images/tr/request-card.png" alt="Planlı bakım duyurusu talebinin kartı: seviye 5, geri sayım, talep sahibi, sistem, 3 / 3 yetkili onaycı onay kuralı, son tarih, doğrulama kodu, sistemin gönderdiği haliyle ayrıntılar, 0 / 3 onay ve karar düğmeleri" width="440"> | <img src="docs/images/tr/code-field.png" alt="Onayla düğmesinden sonra karar paneli: kalan gerekli onay, yanında demo kodu olan Doğrulama kodu alanı, Vazgeç ve Onayı tamamla düğmeleri" width="440"> |

| Test e-posta kutusu | Test telefonu |
|---|---|
| ![Soluklaştırılmış masanın üzerinde Elif Demir'in test e-posta kutusu; Onayınızı bekleyen talep: Planlı bakım duyurusu e-postası açık: göndereni, alıcısı, tarihi, metni, bağlantısı ve Talebi açın düğmesi](docs/images/tr/mailbox.png) | ![Elif Demir'in test telefonu: saat ve tarihiyle bir kilit ekranı ve son tarihi ve bağlantısıyla Planlı bakım duyurusu SMS'i](docs/images/tr/phone-sms.png) |

| Yönetici: kullanıcılar | Yönetici: bağlı sistemler |
|---|---|
| ![Kullanıcılar sayfası: on bir demo hesabı, rolü, seviyesi, e-posta adresi, telefon numarası ve durumuyla](docs/images/tr/admin-users.png) | ![Bağlı sistemler sayfası: Duyuru sistemi ve Online mağaza, talep türleri, kodları ve durumlarıyla](docs/images/tr/admin-systems.png) |

| Yönetici: seviye kuralları | Yatırımcı: emirler ve ilerleyişleri |
|---|---|
| ![Seviye kuralları sayfası: 0'dan 5'e seviyeler; gereken onay, süre, kod, SMS ve Düzenle düğmesi](docs/images/tr/admin-policies.png) | ![Yatırımcının emirleri: yeni emir formu, şerit olarak son 10 emir, birinin adımlarıyla onay bekleyen emirler ve emir geçmişi](docs/images/tr/trader-dashboard.png) |

| Onaycı: kendi kararından sonra | Yönetici: bekleyen talepler ve tüm oylar |
|---|---|
| ![Karar makbuzu: iki onaydan biri kaydedildi, diğer onaycıların kararı bekleniyor; emir Bugünkü kararlarınız altında](docs/images/tr/approval-detail.png) | ![Yöneticinin bekleyen talepleri, emirler ve örnekler; her yetkili onaycının oyu, ret gerekçesi ve bypass](docs/images/tr/admin-pending.png) |

| Yönetici: zinciri doğrulanmış denetim kaydı | Telefonda onaycı |
|---|---|
| ![Denetim kaydı: bütünlük doğrulandı; her talebin her adımı, en yenisi üstte, her kaydın özet değeriyle](docs/images/tr/audit-trail.png) | <img src="docs/images/tr/approver-phone.png" alt="Telefonda bir talep: tutar, talep sahibi, bir risk uyarısı, son beş emri, Reddet ve Onayla düğmeleri" width="260"> |

---

## Onay nasıl işler

### Temel kavramlar

| Terim | Anlamı |
|---|---|
| **Talep** | Çalışmadan önce onay gereken şey: bir emir, bir duyuru, bir fiyat değişikliği. |
| **Önem seviyesi** | `0` ile `5` arası, yani kuralı olan seviyeler. Talebi gönderen sistem belirler. Seviye `0` onaysız geçer. |
| **Onay seviyesi** | Her onaycının bir onay seviyesi vardır. Onay hiyerarşiktir: onaycı, seviyesi kendi seviyesine eşit ya da ondan düşük her talebe karar verebilir. |
| **Kural (policy)** | Bir seviyenin istedikleri: kaç onay gerektiği (quorum), onaycıların ne kadar süresi olduğu (timeout), onay vermenin kod isteyip istemediği ve onaycılara SMS gönderilip gönderilmediği. |
| **Karar** | Bir onaycının bir talep için verdiği onay ya da ret. |
| **Sonuç** | `APPROVED`, `REJECTED`, `EXPIRED` ya da `CANCELLED`. Süresi dolan bir talep asla çalışmaz; yeni bir talep olarak yeniden gönderilebilir. |

### Başlıca kurallar

Kuralların tamamı, örnekleriyle birlikte [`docs/business-rules.md`](docs/business-rules.md) dosyasındadır (İngilizce). Kısaca:

- **Hiyerarşik onaycılar.** Talebin seviyesinde ya da üstünde olan herkes, talep sahibi dışında, yetkili onaycıdır. Gerçek kullanımda onaycının kodlar için bir telefon bağlamış olması da gerekir.
- **Onaylandı:** yeterli onay geldiği anda; talep hemen çalışır.
- **Reddedildi:** onay matematiksel olarak imkânsız hale geldiği anda. Son tarih beklenmez.
- **Yeterli onaycı yok mu?** Gereken onay sayısı, mevcut onaycıların çoğunluğuna düşer, her yöneticiye uyarı gider ve talep, onay sayısı düşürülmüş olarak işaretlenir; işaret talebin sayfasında, yöneticinin bekleyen talepler listesindeki ve onaycının kuyruğundaki satırında görünür. Hiç yetkili onaycı yoksa kararı yalnızca bir yönetici verir. Talep sahibi hiçbir zaman engellenmez.
- **Kodlar.** Kuralı kod isteyen bir seviyede onay vermek, onaycının tek kullanımlık kodunu gerektirir. Reddetmek hiçbir zaman gerektirmez.
- **Süresi dolan talepler asla çalışmaz**, yönetici onayıyla bile. Yeni talep olarak yeniden gönderilebilirler.
- **Talep sahibi oylamayı değil, sonucu görür:** seviyeyi, onay sayılarını, onaycıları ya da gerekçelerini hiçbir zaman görmez.

### Varsayılan kurallar (borsa demosu)

Emir tutarları borsa modülünün kendisine aittir (`trading_level_threshold`). Kurallar, veritabanı migration'larının oluşturduklarıdır (`severity_policy`); yönetici 1'den 5'e kadar seviyelerin kurallarını Seviye kuralları sayfasında değiştirir.

| Seviye | Emir tutarı (₺) | Gereken onay | Süre | Kod | SMS | Demoda |
|---|---|---|---|---|---|---|
| 0 | 1.000'in altı | yok (otomatik geçer) | – | – | – | – |
| 1 | 1.000+ | 1 | 60 dk | – | – | 1 / 6 yetkili onaycı |
| 2 | 10.000+ | 1 | 45 dk | – | – | 1 / 6 |
| 3 | 50.000+ | 2 | 30 dk | – | – | 2 / 5 |
| 4 | 250.000+ | yetkili onaycıların çoğunluğu | 15 dk | ✓ | ✓ | 3 / 4 |
| 5 | 1.000.000+ | tüm yetkili onaycılar | 10 dk | ✓ | ✓ | 3 / 3 |

### Talebin yaşam döngüsü

```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL: gönderildi (seviye ≥ 1)
    [*] --> APPROVED: gönderildi (seviye 0)
    PENDING_APPROVAL --> APPROVED: yeterli onay ya da yönetici bypass'ı
    PENDING_APPROVAL --> REJECTED: onay imkânsız ya da yönetici reddi
    PENDING_APPROVAL --> EXPIRED: son tarih geçti
    PENDING_APPROVAL --> CANCELLED: talep sahibi iptal etti
    APPROVED --> EXECUTED: borsanın gerçekleştirdiği bir emir
    APPROVED --> FAILED: borsanın reddettiği ya da hiç yanıt vermediği bir emir
```

`EXECUTED` ve `FAILED` yalnızca emirlere özgüdür: borsa modülü bu durumları onay kapısının sonucundan sonra ekler.

### Bir emrin uçtan uca akışı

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
    Note over App,K: tutar → seviye 3<br/>emir ve kuralın kopyası<br/>tek transaction'da kaydedilir
    App-->>A: Canlı güncelleme, e-posta
    A->>App: İki onaycı onaylar
    Note over App,K: yeterli onay → APPROVED
    App-->>K: OrderApproved (order-events)
    K-->>E: Okur
    E->>X: TCP üzerinden NEW emri
    X-->>E: FILLED
    E-->>App: OrderExecuted
    App-->>T: Canlı güncelleme: gerçekleşti
```

---

## Mimari

Backend, Spring Modulith ile kurulmuş bir **modüler monolittir**: sınırları zorunlu kılınan modüllere ayrılmış, tek parça deploy edilen bir uygulama. Bir modül diğerini yalnızca onun açık API'si (public API) üzerinden kullanır; olup bitenlerin çoğu diğer modüllere olay olarak ulaşır. Olaylar önce veritabanına kaydedilir (transactional outbox), ardından Kafka'ya yayınlanır; iletilemeyen bir olay iletilene kadar yeniden gönderilir. Web uygulaması değişiklikleri server-sent events ile öğrenir.

Onay motorunun her olayı, konunun kimliğiyle anahtarlanarak `approval-events` Kafka topic'ine yayınlanır. Son tarihi geçen bekleyen talepleri zamanlanmış bir görev süresi dolmuş duruma geçirir; bir başka görev de karar vermemiş onaycılara sürenin yarısında ve %90'ında hatırlatır.

```mermaid
flowchart TB
    UI[Angular web uygulaması] <-->|REST + SSE| API
    SYS[Bağlı sistemler] -->|REST, sistem anahtarı| API

    subgraph Backend [" "]
        API[REST API<br/>Spring Boot backend]
        integration[integration<br/>bağlı sistemler,<br/>webhook'lar]
        trading[trading<br/>emirler,<br/>demo alanı]
        approval[approval<br/>genel onay<br/>motoru]
        policy[policy<br/>seviye kuralları]
        identity[identity<br/>kullanıcılar,<br/>giriş, kodlar]
        secrets[secrets<br/>mühürlü sırlar]
        audit[audit<br/>hash zincirli<br/>kayıt]
        notification[notification<br/>canlı<br/>güncellemeler,<br/>e-posta, SMS]
        execution[execution<br/>emirleri iletir]
        API --> integration
        API --> trading
        API --> approval
        integration --> approval
        trading --> approval
        approval --> policy
        approval --> identity
        integration --> secrets
        identity --> secrets
        approval -.-> integration
        approval -.-> trading
        approval -.-> audit
        approval -.-> notification
        trading -.-> notification
        identity -.-> integration
    end

    Backend --- DB[(PostgreSQL)]
    trading -.->|order-events| Kafka{{Kafka}}
    approval -.->|approval-events| Kafka
    Kafka -.->|order-events| execution
    execution -->|TCP| SIM[Borsa simülatörü]
    integration -->|imzalı webhook'lar| SYS
```

Kutu, Spring Boot backend'idir. Düz oklar çağrı, kesikli oklar olaydır. Borsanın yanıtı `trading` modülüne, `execution` modülünün bir olayı olarak ulaşır. Yöneticilerin `identity`, `policy` ve `integration` modüllerindeki değişiklikleri de `audit` modülüne olay olarak ulaşır.

| Modül | Sorumluluk |
|---|---|
| `approval` | Genel onay motoru: talepler, kararlar, quorum, istenen kodlar, süre dolması ve hatırlatmalar. Emirler, duyurular ya da fiyatlar hakkında hiçbir şey bilmez. |
| `policy` | Önem seviyeleri ve yöneticinin değiştirdiği kuralları. |
| `integration` | Bağlı sistemler: anahtarları, sistem API'si, webhook'lar, Taleplerim ve örnekleriyle demo sistemleri. |
| `identity` | Kullanıcılar, roller, giriş, tek kullanımlık kodlar ve ilk yönetici. |
| `secrets` | Veritabanında tutulan sırları, kodlarınkini ve webhook'larınkini, `ENCRYPTION_KEY` altında AES-GCM ile mühürler. |
| `notification` | Canlı güncellemeler, e-posta ve SMS, hatırlatmalar ve yönetici uyarıları; demonun test e-posta kutusu ve telefonu. |
| `audit` | Her talebin her adımının ve her yönetici değişikliğinin yalnızca eklenebilen, hash zincirli kaydı; aynı transaction'da yazılır. |
| `trading` | Demo alanı: emirler, tutardan gelen seviyeleri ve her emrin arkasındaki kişi. |
| `execution` | Onaylanan emirleri Kafka'dan okur ve TCP ile borsa simülatörüne gönderir. Borsanın yanıt vermediği bir emir, diğerlerini bekletmeden retry topic'leriyle yeniden denenir ve sonunda dead-letter topic'e düşer. |

### Bildirimler

Onaycılara ve yöneticilere, kendilerini ilgilendiren şeyler web uygulamasında, e-postayla ve SMS ile bildirilir. Yatırımcılar ve talep sahipleri kendilerini ilgilendirenleri web uygulamasında izler; onlara e-posta ya da SMS gitmez. İleti yalnızca hesabı açık olan kişiye gider. Web uygulaması kurulum gerektirmez; e-posta ve SMS aşağıdaki gibi kurulduklarında gönderilir.

| Olay | Kime | Uygulamada | Tarayıcı | E-posta | SMS |
|---|---|---|---|---|---|
| Yeni talep | Yetkili onaycılar | Canlı liste ve kısa bildirim | İzin verdilerse | ✓ | SMS'i açık seviyelerde |
| Sürenin %50'si geçti | Karar vermemiş onaycılar | – | – | ✓ | SMS'i açık seviyelerde |
| Sürenin %90'ı geçti | Karar vermemiş onaycılar | – | – | ✓ | ✓ (her seviyede) |
| Bypass | Diğer her yönetici | Kısa bildirim | – | ✓ | ✓ |
| Onay sayısı düşürüldü ya da yetkili onaycı yok | Her yönetici | Kısa bildirim | – | ✓ | – |
| Bir yöneticinin kod isteyen değişikliği, bir onaycının ya da yöneticinin yeni e-posta adresi veya telefon numarası ya da birinin kapatılması | Diğer her yönetici | – | – | ✓ | ✓ |
| Bir onaycının ya da yöneticinin yeni e-posta adresi veya telefon numarası | Kişinin kendisi, önceki adresinde | – | – | Adres değiştiyse eski adrese | Numara değiştiyse eski numaraya |
| Talebe karar verildi ya da talep sonuçlandı | Yetkili onaycılar ve yöneticiler | Canlı güncelleme | – | – | – |
| Talep gönderildi ya da sonuçlandı | Talep sahibi | Taleplerim güncellenir | – | – | – |
| Emir verildi ya da sonuçlandı | Emri veren yatırımcı | Emirler güncellenir | – | – | – |
| Denetim kaydına bir kayıt yazıldı | Her yönetici | Denetim kaydı güncellenir | – | – | – |

Onay gerektirmeyen bir talep (seviye 0) ileti göndermez ve uyarı doğurmaz. Kısa bildirim, ekranda beliren ve talebi açan bir düğmesi olan kısa bir iletidir; yöneticilere giden bir uyarıda bu düğme bekleyen talepleri, bypass'tan sonra ise denetim kaydını açar. Tarayıcı bildirimleri yalnızca sekme açıkken çalışır ve yalnızca sekme görünür değilken gösterilir; onaycı bunları üst çubuğun kullanıcı alanından açar, tarayıcı da o zaman izin ister.

**İletinin içeriği.** Yalnızca talebin türü, başlığı, son tarihi ve talebi web uygulamasında açan bir bağlantı (`APP_URL`): onay düğmesi, ayrıntı, talep sahibi, seviye ve onay sayısı yoktur. Bağlantı imzalı değildir ve açmak için yine giriş gerekir; yöneticilere giden bir uyarıda bağlantı, uyarıyla ilgilenen sayfayı açar. Bir yönetici değişikliğinin uyarısı bir talebe ilişkin değildir: değişikliği, değişikliğin yapıldığı kullanıcının ya da sistemin adını veya seviyenin numarasını, değişikliği yapan yöneticinin adını ve denetim kaydına bir bağlantı içerir; hiçbir zaman şifre, anahtar ya da kod, yeni adres ya da numara içermez. E-postalar düz metindir. İletiler `NOTIFICATION_LANGUAGE` dilinde (`en` ya da `tr`) yazılır, son tarih `NOTIFICATION_TIME_ZONE` saat diliminde gösterilir.

**Test e-posta kutusu ve telefonu.** Demo verisiyle, onaycının ve yöneticinin üst çubuğunda bir e-posta kutusu ve bir telefon bulunur; ikisinde de gösterdikleri iletilerden okunmamış olanların sayısı görünür. Her biri yalnızca o kişinin kendi iletilerini gösterir, başkasınınkini değil (en yeni 50); iletiler gönderilecekleri biçimde, ekranın dilinde yazılır. Kurulum gerektirmezler; gerçek bir gönderici varsa onunla birlikte çalışırlar.

**E-posta.** `MAIL_HOST` ve `MAIL_FROM` verildiğinde e-postalar o SMTP sunucusu üzerinden gider; `MAIL_PORT` verilmezse 587'dir. 465 numaralı port baştan TLS kullanır. Diğer portlar, sunucu destekliyorsa STARTTLS ile TLS'e geçer; `MAIL_USERNAME` verilmişse STARTTLS zorunludur: kullanıcı adı verilmemişse, STARTTLS desteklemeyen bir sunucuya e-posta açık metin olarak gider. `MAIL_USERNAME` verilirse sistem oturum açar ve bunu yalnızca TLS üzerinden yapar: STARTTLS desteklemeyen bir sunucu reddedilir; böylece şifre hiçbir zaman açık metin olarak gitmez. 465 dışında bir portta baştan TLS kullanan bir sunucu (örneğin 2465) desteklenmez. `MAIL_HOST` yoksa e-posta gönderilmez. Örneğin SendGrid ile `MAIL_HOST` değeri `smtp.sendgrid.net`, `MAIL_USERNAME` değeri `apikey`, `MAIL_PASSWORD` ise API anahtarıdır.

**SMS.** `SMS_WEBHOOK_URL` verildiğinde her SMS oraya JSON olarak `POST` edilir: `{"to": "+905551234567", "text": "…"}`. `SMS_WEBHOOK_TOKEN` verilirse çağrı `Authorization: Bearer <token>` başlığını taşır ve alıcı onay kapısını bu token ile tanır. `http` üzerinden token açık metin olarak gider: webhook aynı makinede ya da ağda değilse `https` kullanın. Token `http` üzerinden yerel yazılmamış bir sunucuya gidecekse backend açılışta log'a bir uyarı yazar; yerel sayılanlar `localhost`, loopback ya da özel ağ adresleri ve nokta içermeyen adlardır. 2xx yanıt gönderildi sayılır; başka bir yanıt, 10 saniye içinde gelmeyen yanıt ya da yönlendirme başarısızlıktır ve yanıtın gövdesi hiç okunmaz. Başarısızlığın log satırı da kaydı da sağlayıcının anahtarını taşıyabilen adresi, token'ı, numarayı ve metni anmaz.

**Kendi sağlayıcınız.** Webhook uymuyorsa, `SmsSender` arayüzünü uygulayan kendi bean'iniz SMS'i gönderir. Sınıfı `notification` modülüne, `SmsSender`'ın yanına, `backend/src/main/java/io/github/dmlpyunus/approvalsystem/notification/` klasörüne koyun. `@Primary` ile işaretlenirse webhook'un yerini alır; webhook tanımlı değilse tek gönderici olur. Fırlatılan bir `RuntimeException`, iletinin teslim edilmediğini söyler ve SMS yeniden denenir.

```java
package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary // webhook'un yerini alır
class ProviderSmsSender implements SmsSender {

    @Override
    public void send(String phoneNumber, String text) {
        // sağlayıcıyı burada çağırın; ileti kabul edilmezse hata fırlatın
    }
}
```

**Teslimat.** Her alıcıya ve her kanala bir ileti gider. Başarısız olan ileti 30 saniye sonra yeniden denenir; ardından bir, iki, dört dakika sonra ve böyle devam ederek, aralık en çok on dakika olur. Bu, bir sonraki deneme iletinin işe yarayacağı son andan sonraya düşene kadar sürer: talebin son tarihi ya da yöneticilere giden bir uyarının yazılmasından 24 saat sonrası. O zaman vazgeçilir. Gönderilmiş ileti yeniden gönderilmez; yalnızca denemenin sonucu kaybolduysa, örneğin backend gönderimin ortasında durduysa, deneme on dakika sonra yeniden yapılır ve ileti iki kez ulaşabilir. Hesabı bu arada kapatılan birine giden ileti gönderilmez, atılır; bu arada karara bağlanan ya da alıcısının karar verdiği bir talebin yeni talep iletisi veya hatırlatması da atılır. İlk denemesi ancak iletinin işe yarayacağı sürenin dışında yapılabilen ileti, örneğin backend durmuşken süre dolduysa, o da atılır: talebin son tarihinden sonraki ileti ya da yöneticilere giden bir uyarının yazılmasından 24 saatten fazla sonrası. Yöneticilere giden bir uyarı ise talebe ne olduğundan bağımsız olarak gider. Hata veren ya da yanıt vermeyen bir sağlayıcı ne bir kararı ne de öteki kanalı bekletir.

**Saklananlar.** Bir ileti, gönderilmiş olsun ya da olmasın, `notification_message` tablosunda bir satırdır; alıcısının adı ve adresi, talebin türü, başlığı ve son tarihiyle; bir yönetici değişikliğinin uyarısında ise değişikliği kimin, neye yaptığıyla. Bir iş, bir satırı yazıldıktan `NOTIFICATION_RETENTION` (varsayılan `90d`) sonra, ileti sonuçlanmışsa (artık gönderilmeyi beklemeyen her ileti) siler. Hâlâ gönderilmeyi bekleyen bir ileti ne kadar eski olursa olsun silinmez. Test e-posta kutusunun ve telefonunun iletileri de aynı tablonun satırlarıdır.

Başka bir kanal, örneğin bir sohbet uygulaması, iki yerden birinden bağlanır:

- **Dışarıdan, Kafka ile.** Onay motorunun her olayı `approval-events` topic'ine yayınlanır ([Her olayı okuyun: Kafka](#her-olayı-okuyun-kafka)). `ApprovalRequested` yetkili onaycıların kullanıcı kimliklerini, son tarihi, başlığı ve ayrıntıları taşır; diğer olaylar her kararı ve talebin nasıl sonuçlandığını bildirir; `ApprovalReminderDue` ise sürenin yarısı ve %90'ı geçtiğinde karar vermemiş onaycıların kullanıcı kimliklerini taşır. Bir sohbet servisi bu topic'e abone olup iletilerini, bu uygulamada hiçbir değişiklik gerekmeden gönderebilir.
- **İçeriden, bir dinleyiciyle.** Yeni bir kanal, `notification` modülünde olayları canlı güncellemelere (`LiveMessages`) ve e-posta ile SMS iletilerine (`MessagePlanner`) çeviren dinleyicilerin yanına eklenen bir dinleyici daha demektir.

### Denetim kaydı

Her talebin her adımı, gönderilmesinden her karara ve nasıl sonuçlandığına kadar, ve bir yöneticinin yaptığı her değişiklik, onları yapan transaction'ın içinde tek bir kayda yazılır:

- **Motorun kayıtları:** gönderilen bir talep, seviyesi, gereken ve yetkili onaycı sayıları, son tarihi, başlığı ve ayrıntılarıyla; her karar, gerekçesiyle; onaylandı (bypass ise işaretli); reddedildi; süresi doldu; iptal edildi.
- **Yöneticilerin değişiklikleri:** bir kullanıcı eklendi, değiştirildi, kapatıldı ya da yeniden açıldı; bir şifre ya da kod sıfırlandı; bir seviyenin kuralı değiştirildi; bir sistem bağlandı, değiştirildi, yeni anahtar aldı, kapatıldı ya da yeniden açıldı. Bir değişiklik, önceki ve sonraki değerleri tutar; hiçbir şeyi değiştirmeyen bir değişiklik kayıt yazmaz.
- **Hesap olayları,** hiçbir talebe bağlı olmayan kayıtlar: `ADMIN_CREATED`, ortam değişkenlerinden oluşturulan ilk yönetici, ve `ADMIN_RECOVERED`, sunucudan kurtarılan bir yönetici; ikisinde de işlemi yapan bir kişi yoktur (sayfa "Sistem" gösterir). `PASSWORD_CHANGED`, bir kişinin ilk girişte ya da sonradan kendi şifresini belirlemesi; `CODE_LINKED`, bir kişinin telefon bağlaması; `CODE_LOCKED`, art arda çok fazla yanlış koddan sonra kod girişinin kapanması; son üçünde işlemi yapan, ilgili kişidir. Kilitlenme kaydedilir, uyarı oluşturmaz.

Hiçbir kayıt bir şifre, bir anahtar, bir anahtarın hash'i ya da bir sır tutmaz. Hatırlatma bir adım değildir ve kaydedilmez. Her kayıt bir öncekinin hash'ini saklar; bu yüzden değiştirilen, silinen ya da yeri değiştirilen bir kayıt zinciri o kayıttan itibaren bozar; veritabanı da kayıtları değiştirmeyi ya da silmeyi zaten reddeder. Yönetici zinciri Denetim kaydı sayfasında doğrular: sayfa her hash'i yeniden hesaplar ve doğrulanamayan ilk kaydı gösterir. Kaydın neden Kafka'dan okunmadığı: [ADR 0001](docs/adr/0001-hash-chained-audit-trail.md) (İngilizce).

---

## Teknolojiler

| Teknoloji | Ne için | Neden |
|---|---|---|
| Java 25 | Dil | En güncel uzun süreli destek (LTS) sürümü: record'lar, pattern matching, virtual thread'ler |
| Spring Boot | Backend framework'ü | Olgun ekosistem, güvenlik, transaction yönetimi |
| Spring Modulith | Modül sınırları, olaylar | Zorunlu sınırlar ve hazır transactional outbox |
| Apache Kafka (KRaft) | Olay akışı | Uygulamanın dışındaki sistemler için partition'lı, yeniden okunabilen bir olay kaydı |
| PostgreSQL | Veritabanı | `timestamptz`, `numeric`, güçlü kısıtlar |
| Hibernate / JPA + Flyway | Kalıcılık, şema migration'ları | Optimistic locking, versiyonlanmış şema |
| Angular 21 + PrimeNG 21 | Frontend | Yapılandırılmış framework, zengin veri tabloları. PrimeNG 21 MIT lisanslı son sürümdür; sonraki sürümler ticari lisans anahtarı ister |
| Spring Mail (Jakarta Mail) | E-posta | Düz SMTP; SMTP kabul eden her sağlayıcıyla çalışır |
| springdoc-openapi | API dokümanı | Koddan üretilen Swagger UI |
| JUnit 5 + Testcontainers | Test | Testlerde gerçek PostgreSQL ve Kafka |
| Docker Compose | Yerelde çalıştırma | Her şeyi tek komutla başlatma |
| GitHub Actions | CI | `main`'e yapılan push'larda ve pull request'lerde, build ve test; backend ve frontend kontrolleri klasörleri değişince, uçtan uca testler her seferinde çalışır |

---

## Tasarım kararları

| Karar | Neden |
|---|---|
| Mikroservis değil, modüler monolit | Tek deploy, tek veritabanı: bir adım, olayları ve denetim kaydı birlikte commit edilir. Spring Modulith modül sınırlarını her build'de denetler; bu yüzden bir modül yine de kendi servisine taşınabilir. |
| Olaylar transactional outbox üzerinden | Bir olay, onu doğuran değişiklikle aynı transaction'da saklanır ve commit'ten sonra yayınlanır; uygulama çökse de Kafka kapalı olsa da kaybolmaz. |
| RabbitMQ değil, Kafka | Yeniden okunabilen bir kayıt: bir emre dair olaylar aynı partition'ı paylaşır ve uygulamanın dışındaki sistemler onları sonradan yeniden okuyabilir. Retry topic'leri ve dead-letter topic, yanıt vermeyen bir borsanın diğer emirleri bekletmesini önler. |
| Seviyeyi talebi gönderen sistem belirler | İşleminin neyi riske attığını yalnızca o sistem bilir; borsa modülünün bir emrin tutarını bilmesi gibi. Motor, başlığı ve ayrıntıları onaycılar için saklar ve hiçbir zaman okumaz; böylece hiçbir alanı öğrenmez. |
| Webhook ve durum çağrısı yalnızca sonucu taşır | Sistem bunları adına onay istediği kişiye gösterebilir. Seviye, onay sayıları ve onaycılar o kişiye kime baskı yapacağını söylerdi; bu yüzden onları yalnızca güvenilen iç servisler için Kafka taşır. |
| Tek kullanımlık kodlar TOTP'dir ve sunucuda hesaplanır | Her authenticator uygulaması çalışır, dışarıda hiçbir servis çağrılmaz ve kod kararla aynı çağrıda denetlenir; böylece API onu atlayamaz. |
| Süresi dolan talepler asla çalışmaz | Son tarihini geçen bir talep artık istenmiyor olabilir. Yeniden göndermek yeni bir talep açar: yeni bir son tarih, yeni onaylar. |
| Denetim kaydı Kafka'dan okunmaz, her adımın transaction'ı içinde yazılır | Olaylar Kafka'ya commit'ten sonra ve belirli bir sıra olmadan ulaşır; Kafka'dan okunan bir kayıt bir adımı atlayabilir ya da bir onayı, onu doğuran karardan önce gösterebilir. Kararın tam kaydı: [ADR 0001](docs/adr/0001-hash-chained-audit-trail.md) (İngilizce). |

---

## Güvenlik

| Tehdit | Önlem | Kanıt |
|---|---|---|
| Giriş yapmamış ya da yanlış rolde birinin çağrıları | Kısa ömürlü, imzalı JWT'ler (HS256). Her endpoint çağıranın rolünü denetler: emri yalnızca yatırımcılar verir, kararı yalnızca onaycılar verir, bypass'ı ve yönetimi yalnızca yöneticiler yapar. Yatırımcılar yalnızca kendi emirlerini görür. Kapatılan bir hesabın ve şifresi ya da kodu yönetici tarafından sıfırlanan bir hesabın oturumları ile yeni bir şifre seçen kişinin diğer oturumları hemen sona erer: açık canlı akışları kapatılır, bir sonraki çağrıları reddedilir. Uygulamayı sunan web sunucusu bir içerik güvenliği politikası (betikler yalnızca uygulamanın kendi dosyalarından) gönderir, bir çerçeve içinde gösterilmeyi reddeder, `Server` başlığında sürüm belirtmez ve her `/api` yolunu arka uca iletir. | [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java), [`LiveUpdatesTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/LiveUpdatesTests.java), [`csp.spec.ts`](e2e/tests/csp.spec.ts) |
| Çalınan bir şifre | Kod isteyen bir seviyede (varsayılan olarak 4 ve 5) onay vermek ve her bypass, kişinin telefonundaki tek kullanımlık kodu da gerektirir; kod sunucuda aynı çağrıda denetlenir: API'yi doğrudan çağırmak onu atlamaz. Bir yöneticinin şifresi tek başına onaycı ya da yönetici eklemeye veya yeniden açmaya, şifre ya da kod sıfırlamaya, bir seviyenin kuralını değiştirmeye, sistem bağlamaya, sistemin anahtarını yenilemeye ya da kapatılmış bir sistemi yeniden açmaya yetmez: bu sekiz işlemin her biri yöneticinin kodunu da gerektirir. Bir kullanıcının bilgilerini, bir onaycının seviyesini ya da bir sistemin webhook adresini değiştirmek ve bir kullanıcıyı ya da sistemi kapatmak kod istemez. Şifreler bcrypt hash'leridir ve token'ların süresi dolar. | [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java), [`ApprovalServiceTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalServiceTests.java), [`UserAdministrationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/UserAdministrationTests.java), [`PolicyEditorTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/policy/PolicyEditorTests.java), [`SystemAdministrationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/SystemAdministrationTests.java), [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| Yeniden kullanılan ya da tahmin edilen bir kod | Bir kod bir kez kabul edilir: ondan sonra o kod ve öncekilerin hepsi reddedilir, sıradaki kod gerekir. Art arda beş hatalı kod, kod girişini 5 dakika kapatır; sonraki her kilit bir öncekinin iki katı sürer (10, 20 dakika...), en çok bir gün; bu sürede doğru kod da kabul edilmez. Ret yanıtı kilidin ne zamana kadar sürdüğünü söyler (`lockedUntil`) ve ekran bunu gösterir. | [`OneTimeCodesTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/OneTimeCodesTests.java), [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java) |
| Sızan bir veritabanı | Şifreler bcrypt, sistem anahtarları SHA-256 hash'leridir. Kod sırları ve webhook imza sırları, veritabanının tutmadığı `ENCRYPTION_KEY` altında AES-GCM ile mühürlenir. | [`SecretCipherTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/secrets/SecretCipherTest.java), [`SystemKeyTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/SystemKeyTest.java), [`OneTimeCodesTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/OneTimeCodesTests.java), [`ConnectedSystemsTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/ConnectedSystemsTests.java) |
| Sahte bir webhook | Her webhook, kendi sisteminin sırrıyla (HMAC-SHA256, Standard Webhooks), kimliği, zaman damgası ve gövdesi üzerinden imzalanır; alıcı imzayı ve zaman damgasını denetler. | [`WebhookSignatureTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/WebhookSignatureTest.java), [`WebhookTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/WebhookTests.java) |
| Çalınan bir sistem anahtarı | Her sistem için bir anahtar: yalnızca `/api/requests` yolunu açar, orada da yalnızca o sistemin kendi taleplerini. Yönetici anahtarı yeniler (eski anahtar hemen durur) ya da sistemi kapatır. | [`SystemAdministrationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/SystemAdministrationTests.java), [`RequestApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/RequestApiTests.java), [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| Tek bir kişinin tehlikeli bir talebi geçirmesi | Çok onaycılı quorum. Talep sahipleri kendi taleplerini asla onaylayamaz; bir onaycı kendi talebini listesinde bile bulmaz. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java) |
| İki onaycının aynı anda karar vermesi | Optimistic locking: kararlardan biri kaydedilir; diğeri reddedilir ve onaycısından sayfayı yenileyip yeniden karar vermesi istenir. Hiçbir karar iki kez sayılmaz. | [`ApprovalServiceTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalServiceTests.java) |
| Onaycılara ulaşılamaması | Talebin süresi dolar ve talep engellenir. Asla otomatik onaylanmaz; süresi dolan bir talep yeniden canlandırılamaz. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ExpiryJobTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ExpiryJobTests.java) |
| Yönetici bypass'ının kötüye kullanılması | Zorunlu gerekçe ve yöneticinin kodu, diğer her yöneticiye uyarı ve denetim kaydında işaretli bir kayıt. Yöneticiler kendi taleplerini ne bypass edebilir ne reddedebilir. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java), [`MessagePlannerTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessagePlannerTests.java), [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Bir yönetici değişikliğinin kötüye kullanılması | Yöneticinin kodunu gerektiren, çalınan şifre satırında sayılan her değişiklik diğer her yöneticiye e-postayla ve SMS ile bildirilir: değişikliği kimin yaptığı, hangi değişiklik olduğu ve hangi kullanıcıya, sisteme ya da seviyeye yapıldığı. Kod istemeyen iki değişiklik de bildirilir, çünkü ikisi de bir sonraki uyarının okuyacak kişilere ulaşmasını engelleyebilir: bir onaycının ya da yöneticinin yeni e-posta adresi veya telefon numarası (kişinin kendisi de önceki adresinden ya da numarasından haberdar edilir) ve bir onaycının ya da yöneticinin kapatılması. Kod istemeyen diğer değişiklikler kimseye bildirilmez: bir kullanıcının adı, bir onaycının seviyesi, bir yatırımcının ya da talep sahibinin bilgileri, bir yatırımcıyı ya da talep sahibini eklemek, kapatmak veya yeniden açmak, bir sistemin adı, talep türü ya da webhook adresi ve bir sistemi kapatmak. Denetim kaydı bir yöneticinin yaptığı her değişikliği önceki ve sonraki değerleriyle tutar. | [`MessagePlannerTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessagePlannerTests.java), [`MessageDeliveryTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessageDeliveryTests.java), [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Quorum için yeterli onaycı olmaması | Gereken onay sayısı yetkili onaycıların çoğunluğuna düşer ve her yöneticiye uyarı gider. | [`QuorumTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/QuorumTest.java), [`MessagePlannerTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessagePlannerTests.java) |
| Geçmişin sonradan değiştirilmesi | Her denetim kaydı bir öncekinin hash'ini tutar; herhangi bir değişiklik zinciri bozar. Veritabanı kayıtların değiştirilmesini ve silinmesini de reddeder. | [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Mesajın iki kez iletilmesi | Idempotent tüketiciler: borsa daha önce gördüğü bir emre ilk yanıtını verir, emir zaten sahip olduğu bir sonucu yok sayar. Webhook alıcısı daha önce gördüğü bir `webhook-id` değerini atar. | [`TradeOrderTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/trading/TradeOrderTest.java), [`ExchangeSimulator`](exchange-simulator/ExchangeSimulator.java), [`WebhookTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/WebhookTests.java) |
| Kafka'nın kapalı olması ya da bir dinleyicinin hata vermesi | Olay veritabanında bekler ve yeniden iletilir: ilk kez bir dakika sonra, her başarısız denemeden sonra daha seyrek. | [`EventResubmissionTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/EventResubmissionTests.java) |
| Backend'in bir olayı dinleyicisine iletirken durması | Olay yaklaşık beş dakika sonra başarısız sayılır ve diğerleri gibi yeniden iletilir. | [`EventResubmissionTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/EventResubmissionTests.java) |
| Bir kurulumun geliştirme sırlarıyla kalması | Demo verisi açık değilse backend, geliştirme `JWT_SECRET` ya da `ENCRYPTION_KEY` değeriyle başlamayı reddeder ve hata mesajı değişkenin adını verir. | [`SigningKeyTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/SigningKeyTest.java), [`SecretCipherTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/secrets/SecretCipherTest.java) |
| Demonun herkese açık şifreleri ve anahtarlarının gerçek kullanımda kalması | Demo verisi olmadan, demo hesaplarını tutan bir veritabanı açılışta reddedilir; demo verisiyle de gerçek kullanımdaki bir veritabanı reddedilir. | [`RealModeTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/RealModeTests.java) |
| Arka plan servislerine ağdan erişilmesi | PostgreSQL, Kafka, borsa simülatörü ve backend'in kendi portu yalnızca 127.0.0.1'de açılır. Web portu (`WEB_PORT`) her arayüzde açıktır ve her `/api` yolunu iletir; bu yüzden API'nin tamamına ağdan düz HTTP ile erişilebilir: gerçek kullanım önüne HTTPS koyar, [Gerçek kullanım](#gerçek-kullanım) bölümündeki gibi. | [`docker-compose.yml`](docker-compose.yml) |

---

## API

`/swagger-ui.html` adresindeki Swagger UI her endpoint'i, aldığı gövdeyle, yanıtlarıyla ve reddetme nedenleriyle anlatır; koddan üretilir. Aşağıdaki her endpoint, **Kim** sütunu başka bir şey söylemedikçe bir kullanıcının bearer token'ını ister; `/api/requests` yalnızca sistem anahtarı kabul eder. Tablo başka bir şey söylemedikçe yanıt `200` olur.

| Metot | Endpoint | Kim | Ne yapar |
|---|---|---|---|
| `POST` | `/api/auth/login` | herkes | Giriş yapar; bearer token döndürür |
| `GET` | `/api/auth/me` | her kullanıcı | Kullanıcı bilgilerim |
| `GET` | `/api/config` | herkes | Kurulumun demo verisiyle çalışıp çalışmadığı |
| `GET` | `/api/demo/users` | herkes, yalnızca demo | Giriş sayfasında bir tık uzaktaki kişiler |
| `GET` | `/api/auth/code/demo` | onaycı, yönetici; yalnızca demo | Şimdi kullanacağım tek kullanımlık kod |
| `POST` | `/api/auth/password` | her kullanıcı; yalnızca gerçek kullanım | Kendi şifremi belirler: ilk girişin adımı; sonrasında da her an açık |
| `POST` | `/api/auth/code/setup` | onaycı, yönetici; ilk giriş | Telefonumu bağlamaya başlar: anahtar ve `otpauth` bağlantısı |
| `POST` | `/api/auth/code/confirm` | onaycı, yönetici; ilk giriş | Telefonumu ilk koduyla bağlamayı bitirir |
| `POST` | `/api/requests` | sistem anahtarı | Bir talebi onay kapısının arkasına koyar: `201`, tekrar için `200` |
| `GET` | `/api/requests/{id}` | sistem anahtarı | Bir talebimin durumu |
| `POST` | `/api/requests/{id}/cancel` | sistem anahtarı | Bekleyen bir talebimi iptal eder: `204` |
| `GET` | `/api/my-requests` | talep sahibi | Taleplerim: önce bekleyenler, sonra sonuçlanan son on talep |
| `GET` | `/api/request-types` | talep sahibi, onaycı, yönetici | Her talep türü, sisteminin adıyla |
| `POST` | `/api/orders` | yatırımcı | Emir verir: `201` |
| `GET` | `/api/orders` | yatırımcı | Emirlerim, en yenisi önce |
| `GET` | `/api/orders/{id}` | yatırımcı, onaycı, yönetici | Bir emir ve durumu; yatırımcı yalnızca kendi emrini görür |
| `POST` | `/api/orders/{id}/cancel` | yatırımcı | Onay bekleyen bir emri iptal eder: `204` |
| `GET` | `/api/orders/{id}/requester-context` | onaycı, yönetici | Emrin arkasındaki kişi: sonuçlanmış son on emri ve olağandışı tutar gibi ipuçları |
| `GET` | `/api/approvals/pending` | onaycı | Onay bekleyen talepler, en acil olan önce |
| `GET` | `/api/approvals/decided?since=` | onaycı | Belirli bir andan beri karar verdiğim talepler |
| `GET` | `/api/approvals/{id}` | onaycı, yönetici | Bir talep ve ilerleyişi; oylar, çağıran karar verdikten sonra görünür; onaycı yalnızca karar verebileceği veya karar verdiği talebi bulur, yönetici hepsini bulur |
| `POST` | `/api/approvals/{id}/approve` | onaycı | İsteğe bağlı gerekçeyle ve seviye istiyorsa kodla onaylar: `204` |
| `POST` | `/api/approvals/{id}/reject` | onaycı | İsteğe bağlı gerekçeyle reddeder: `204` |
| `GET` | `/api/approvals?status=` | yönetici | Belirli durumdaki talepler, en çok 200: bekleyenler en acil olan önce, diğerleri en yeni olan önce |
| `POST` | `/api/approvals/{id}/bypass` | yönetici | Gerekçe ve kodla tek başına onaylar: `204` |
| `POST` | `/api/approvals/{id}/admin-reject` | yönetici | Gerekçeyle tek başına reddeder: `204` |
| `GET` | `/api/policies` | onaycı, yönetici | Her önem seviyesi ve kuralı |
| `PUT` | `/api/admin/policies/{level}` | yönetici | `X-One-Time-Code` başlığındaki kodla, 1 ile 5 arasındaki bir seviyenin kuralını değiştirir |
| `GET` | `/api/users` | onaycı, yönetici | Tüm kullanıcılar, görünen adlarına göre |
| `GET` | `/api/admin/users` | yönetici | Tüm kullanıcılar, yöneticinin tuttuğu bilgilerle |
| `POST` | `/api/admin/users` | yönetici | Kullanıcı ekler: `201`; gerçek kullanımda tek kullanımlık bir şifreyle; onaycı ya da yönetici eklemek `X-One-Time-Code` başlığında kod ister |
| `PUT` | `/api/admin/users/{id}` | yönetici | Kullanıcının adını, e-posta adresini, telefon numarasını ya da seviyesini değiştirir |
| `POST` | `/api/admin/users/{id}/close` | yönetici | Hesabı kapatır: `204` |
| `POST` | `/api/admin/users/{id}/reopen` | yönetici | Hesabı yeniden açar: `204`; onaycı ya da yönetici hesabını yeniden açmak `X-One-Time-Code` başlığında kod ister |
| `POST` | `/api/admin/users/{id}/reset-password` | yönetici; yalnızca gerçek kullanım | `X-One-Time-Code` başlığındaki kodla kullanıcıya yeni bir tek kullanımlık şifre verir |
| `POST` | `/api/admin/users/{id}/reset-code` | yönetici; yalnızca gerçek kullanım | `X-One-Time-Code` başlığındaki kodla kullanıcının bağlı telefonunu kaldırır: `204` |
| `GET` | `/api/admin/systems` | yönetici | Tüm bağlı sistemler |
| `POST` | `/api/admin/systems` | yönetici | `X-One-Time-Code` başlığındaki kodla sistem bağlar: `201`; anahtarı ve webhook sırrı yalnızca bu seferlik gösterilir |
| `PUT` | `/api/admin/systems/{id}` | yönetici | Sistemin adını, talep türünün adlarını ya da webhook adresini değiştirir |
| `POST` | `/api/admin/systems/{id}/renew-key` | yönetici | `X-One-Time-Code` başlığındaki kodla yeni bir anahtar ve yeni bir webhook sırrı verir; ikisi de yalnızca bu seferlik gösterilir |
| `POST` | `/api/admin/systems/{id}/close` | yönetici | Sistemi kapatır: `204` |
| `POST` | `/api/admin/systems/{id}/reopen` | yönetici | `X-One-Time-Code` başlığındaki kodla sistemi yeniden açar: `204` |
| `POST` | `/api/admin/sample-requests` | yönetici; yalnızca demo | Bir demo sisteminin sıradaki örneğini göndermesini sağlar: `201` |
| `GET` | `/api/inbox/{email\|sms}` | onaycı, yönetici; yalnızca demo | Test e-posta kutum ya da telefonum: en yeni 50 ileti |
| `GET` | `/api/inbox/unread` | onaycı, yönetici; yalnızca demo | E-postalarımdan ve SMS'lerimden kaçının okunmadığı |
| `POST` | `/api/inbox/email/{id}/read` | onaycı, yönetici; yalnızca demo | E-postalarımdan birini okundu olarak işaretler: `204` |
| `POST` | `/api/inbox/sms/read` | onaycı, yönetici; yalnızca demo | SMS'lerimi okundu olarak işaretler: `204` |
| `GET` | `/api/live` | her kullanıcı | Bana dair değişiklikler, server-sent events olarak |
| `GET` | `/api/audit` | yönetici | Denetim kaydı, en yeni kayıt önce |
| `GET` | `/api/audit/check` | yönetici | Zinciri baştan sona doğrular, her hash'i yeniden hesaplar |

"Yalnızca demo" endpoint'leri yalnızca demo verisiyle vardır; demo verisi olmadan `404` döndürür. "Yalnızca gerçek kullanım" endpoint'leri demo verisi açıkken `409` döndürür. Telefon bağlamak, gerçek kullanımda ilk girişin bir adımıdır; demo kişilerinin telefonları zaten bağlıdır.

---

## Testler

| Katman | Kapsadığı | Araçlar |
|---|---|---|
| Birim | Quorum, süre dolması ve önem seviyesi kuralları, emir durum geçişleri, hash zinciri, kodlar, imzalar, mühürlü sırlar | JUnit 5 |
| Modül | Onay, kimlik, politika ve alım satım modülleri, her biri kendi başına başlatılır | Spring Modulith test desteği |
| Entegrasyon | Gerçek PostgreSQL ve Kafka; sistem API'si ve webhook'lar; e-posta ve SMS teslimatı; yeniden denemeleri ve dead-letter topic'iyle borsa yolu; bir hatadan sonra yeniden iletilen olaylar; demo verisi olmadan gerçek kullanım | Testcontainers |
| Mimari | Modül sınırları, her build'de | `ApplicationModules.verify()` |
| Web uygulaması | Bileşenler, store'lar ve canlı akış | Vitest |
| Uçtan uca | Bütün yığına karşı gerçek bir tarayıcıda her rol: giriş sekmeleri, emirler, sistemlerin örnekleri, kodlar, test e-posta kutusu ve telefonu, yönetici sayfaları; her sayfada axe ile otomatik WCAG 2.2 AA denetimleri; telefon genişliği | Playwright, axe |
| Yük | Aynı anda emir gönderen, iki yatırımcı hesabı üzerinden 50 sanal kullanıcı | k6 |

Backend'de 1.193, web uygulamasında 1.438, uçtan uca pakette 100 test vardır.

```bash
cd backend && ./mvnw verify                 # Docker gerekir, birkaç dakika sürer
cd frontend && npx ng test --watch=false
docker compose up --build --wait            # ardından, http://localhost:4200'e karşı:
cd e2e && npm ci && npx playwright test      # Google Chrome kurulu olmalı
k6 run load/orders.js                       # binlerce emir bırakır; docker compose down -v demoyu sıfırlar
```

GitHub Actions uçtan uca paketi `main`'e yapılan her push'ta ve her pull request'te, backend ve web uygulaması paketlerini ise bu olaylarda, kendi klasörleri değiştiğinde çalıştırır.

**Yük testi.** İki demo yatırımcı hesabı üzerinden 50 sanal kullanıcı, her biri onay gerektirmeyen bir emir gönderip borsa onu gerçekleştirene kadar izliyor; 1 dk 45 sn boyunca, 16 GB belleğe sahip bir Apple M1 ve Docker Desktop 4.99.0 üzerinde: 3.450 emir, hepsi gerçekleşti; 12.530 HTTP çağrısının hiçbiri başarısız olmadı. Emirden gerçekleşmeye, onay motoru, Kafka ve borsa simülatörü üzerinden: medyan 108 ms, 95. yüzdelik 316 ms (100 ms'de bir sorgulanarak izlendi). Emir verme: 95. yüzdelik 46 ms.

---

## Proje yapısı

```
multi-level-approval-system/
├── backend/                  Spring Boot uygulaması (modüler monolit)
│   └── src/main/java/io/github/dmlpyunus/approvalsystem/
│       ├── approval/         Genel onay motoru
│       ├── policy/           Önem seviyeleri ve kuralları
│       ├── integration/      Bağlı sistemler, sistem API'si, webhook'lar, demo sistemleri
│       ├── identity/         Kullanıcılar, giriş, tek kullanımlık kodlar
│       ├── secrets/          ENCRYPTION_KEY ile mühürlenen sırlar
│       ├── notification/     Canlı güncellemeler, e-posta, SMS, test e-posta kutusu ve telefonu
│       ├── audit/            Hash zincirli kayıt
│       ├── trading/          Emirler, demo alanı
│       └── execution/        Onaylanan emirleri borsaya gönderir
├── frontend/                 Angular web uygulaması
├── exchange-simulator/       Simüle edilmiş borsa
├── e2e/                      Uçtan uca testler, README ekran görüntüleri ve GIF (Playwright)
├── load/                     Yük testi (k6)
├── docs/
│   ├── adr/                  Architecture Decision Record'lar
│   ├── business-rules.md
│   └── images/               Ekran görüntüleri ve GIF, İngilizce (Türkçesi tr/ içinde)
├── .github/workflows/        CI: backend, web uygulaması, uçtan uca
├── docker-compose.yml
└── .env.example
```

---

## Yapılandırma

Tüm ayarlar ortam değişkenlerinden okunur; `.env.example` hepsini varsayılan değerleriyle listeler. Şu ayarlarda geçerli olmayan bir değer backend'in başlamasını engeller ve hata mesajı değişkenin adını verir:

- `APP_URL`, `NOTIFICATION_LANGUAGE`, `NOTIFICATION_TIME_ZONE`, `NOTIFICATION_RETENTION` ve `SMS_WEBHOOK_URL`;
- `MAIL_HOST` verildiğinde `MAIL_PORT` ve `MAIL_FROM`;
- `ENCRYPTION_KEY` ve demo verisi olmadan geliştirme `JWT_SECRET` değeri;
- ilk yönetici onlardan oluşturulurken `ADMIN_*` değişkenleri.

| Değişken | Varsayılan | Neyi belirler |
|---|---|---|
| `DEMO_DATA` | `true` | Demo kullanıcıları, sistemleri, örnekleri, ekranda gösterilen kodlar ve test kutuları. `true` veya `false`; başka her değer backend'i durdurur. `false` gerçek kullanımdır: aşağıya bakın |
| `JWT_SECRET` | herkese açık bir geliştirme değeri | Erişim token'larını imzalayan HS256 anahtarı, en az 32 bayt. Geliştirme değeri demo verisi olmadan reddedilir |
| `TOKEN_LIFETIME` | `1h` | Bir erişim token'ının ne kadar geçerli olduğu |
| `ONE_TIME_PASSWORD_LIFETIME` | `72h` | Bir yöneticinin teslim ettiği tek kullanımlık şifrenin, verildiği andan itibaren ne kadar geçerli olduğu; ilk yöneticinin `ADMIN_PASSWORD` değeri sona ermez. Süre dolunca kişi yöneticiden yeni bir şifre ister |
| `ENCRYPTION_KEY` | herkese açık bir geliştirme değeri | Veritabanındaki sırları mühürleyen AES-256 anahtarı: Base64'te 32 bayt (`openssl rand -base64 32`). Geliştirme değeri demo verisi olmadan reddedilir |
| `ADMIN_USERNAME`, `ADMIN_PASSWORD`, `ADMIN_NAME`, `ADMIN_EMAIL`, `ADMIN_PHONE` | verilmemiş | Demo verisi olmadan ilk yönetici; etkin bir yönetici yokken oluşturulur |
| `APP_URL` | `docker-compose.yml`'de `http://localhost:${WEB_PORT}`; makinenizde çalışan backend'de `http://localhost:4200` | Web uygulamasının adresi; e-posta ve SMS'lerdeki bağlantılar bunu açar |
| `NOTIFICATION_LANGUAGE` | `en` | `en` ya da `tr`: e-posta ve SMS'lerin dili |
| `NOTIFICATION_TIME_ZONE` | `UTC` | `Europe/Istanbul` gibi bir saat dilimi kimliği: son tarihlerin gösterildiği dilim |
| `NOTIFICATION_RETENTION` | `90d` | Sıfırdan büyük bir süre, örneğin `90d` ya da `720h`: bir iletinin yazıldığı andan itibaren ne kadar saklanacağı; yalnızca sonuçlanmış (artık gönderilmeyi beklemeyen) iletiler silinir. Hâlâ gönderilmeyi bekleyen ileti ne kadar eski olursa olsun saklanır |
| `MAIL_HOST` | verilmemiş | SMTP sunucusu; verilmemişken e-posta gönderilmez |
| `MAIL_PORT` | `587` | `465` baştan TLS kullanır; diğer portlar, sunucu destekliyorsa STARTTLS ile TLS'e geçer, `MAIL_USERNAME` verilmişse STARTTLS zorunludur |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | verilmemiş | Oturum bilgisi; yalnızca TLS üzerinden kullanılır |
| `MAIL_FROM` | verilmemiş | E-postaların gönderildiği adres, örneğin `Approvals <approvals@example.com>`; `MAIL_HOST` ile birlikte gerekir |
| `SMS_WEBHOOK_URL` | verilmemiş | Her SMS'in `POST` edildiği adres; yerine kendi göndericiniz geçebilir |
| `SMS_WEBHOOK_TOKEN` | verilmemiş | Verilirse `Authorization: Bearer <token>` olarak gönderilir |
| `WEBHOOK_ALLOW_PRIVATE` | `false` | `true`, bağlı sistemlerin webhook'larının özel adreslere, örneğin kendi makinenizdeki ya da ağınızdaki bir alıcıya gitmesine izin verir. `false`, `localhost`, loopback, özel ağ, link-local ve multicast adreslerini ve bunlardan birine çözümlenen her adı reddeder |
| `WEB_PORT`, `BACKEND_PORT` | `4200`, `8080` | `docker-compose.yml`'de web uygulamasının ve API'nin ana makinedeki portları |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | `localhost`, `5432`, `approval`, `approval`, `approval` | PostgreSQL. `docker-compose.yml`'deki backend her zaman kendi `postgres` servisine bağlanır; `DB_PORT` o servisin ana makinedeki portudur |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_PORT` | `localhost:9092`, `9092` | Makinenizde çalışan bir backend için Kafka ve Kafka'nın ana makinede yayınlandığı port |
| `EXCHANGE_HOST`, `EXCHANGE_PORT` | `localhost`, `9876` | Makinenizde çalışan bir backend için borsa simülatörü ve simülatörün ana makinedeki portu |
| `EXCHANGE_FAIL_RATE` | `0` | Simülatörün kaybettiği yanıtların payı, 0 ile 1 arası; backend'in yeniden denemesini göstermek için |
| `PORT`, `FAIL_RATE`, `LATENCY_MS` | `9876`, `0`, `50` | Simülatörü `docker-compose.yml` dışında çalıştırdığınızda kendi ayarları: portu, kaybettiği yanıtların payı ve milisaniye cinsinden gecikmesi |

### Gerçek kullanım

Demo verisi olmadan (`DEMO_DATA=false`) ilk yönetici dışında kimse yoktur ve demodan hiçbir şey bulunmaz: demo kişileri, sistemleri, örnekleri, ekranda gösterilen kodlar ve test kutuları yoktur; bunların endpoint'leri `404` döndürür.

- **Boş bir veritabanı.** Gerçek kullanım boş bir veritabanıyla başlar. Demo verisi olmadan, demo hesaplarını tutan bir veritabanı açılışta reddedilir; demo verisiyle de gerçek kullanımdaki bir veritabanı reddedilir. Demoyu çalıştırmış bir yığın için önce `docker compose down -v` gerekir.
- **Kendi sırlarınız.** `JWT_SECRET` ve `ENCRYPTION_KEY` değerlerini verin: backend geliştirme değerleriyle başlamayı reddeder ve hata mesajı değişkenin adını verir.
- **Önde HTTPS.** Web portu (`WEB_PORT`) her arayüzde açıktır ve her `/api` yolunu iletir; bu yüzden API'nin tamamına ve ona gönderilen şifrelere, token'lara ve kodlara ağdan düz HTTP ile erişilebilir. Önüne TLS'i sonlandıran bir vekil sunucu koyun ve `APP_URL` değerini onun `https` adresi yapın; e-postalardaki ve SMS'lerdeki bağlantılar bu adresi açar. Portu ağdan uzak tutmak için yalnızca `127.0.0.1`'de yayınlayın: `docker-compose.yml`'deki satırını `"127.0.0.1:${WEB_PORT:-4200}:8080"` yapın ve tek giriş yolu aynı makinedeki vekil sunucu olsun.
- **Kendi veritabanı şifreniz.** Verilmezse `DB_PASSWORD` değeri `approval`'dır; bu sayfayı okuyan herkes bunu bilir. İlk açılıştan önce verin: veritabanı şifreyi oluşturulurken alır, bu yüzden daha önce çalışmış bir yığın için önce `docker compose down -v` gerekir.
- **Kafka güven sınırının içindedir.** `order-events` konusuna yazabilen herkes emirlerin yürütülmesini sağlayabilir, çünkü yürütücü orada okuduğu her `OrderApproved` kaydına güvenir; `approval-events` konusunu okuyabilen de seviyeleri, onaycıları ve gerekçeleri görür. Gerçek kullanım Kafka'ya SASL kimlik doğrulaması ve ACL koyar ve portunu ağdan uzak tutar.
- **İlk yönetici.** Etkin bir yönetici yokken backend, beş `ADMIN_*` değişkeninin hepsinden bir yönetici oluşturur; biri eksik ya da geçersizse başlamaz. Kullanıcı adı küçük harf, rakam, nokta, alt çizgi ve tireden oluşur; telefon numarası `+905551234567` gibi uluslararası biçimdedir. Etkin bir yönetici olduktan sonra bu değişkenlere gerek kalmaz.
- **İlk giriş.** `ADMIN_PASSWORD` tek kullanımlık bir şifredir. Yönetici ilk girişte en az 10 karakter, en çok 72 bayt uzunluğunda kendi şifresini belirler ve bir telefon bağlar: authenticator uygulaması bir QR kodunu ya da elle yazılan anahtarı alır, uygulamanın ilk kodu da telefonu bağlar. Yöneticinin eklediği her kişi, yöneticiye bir kez gösterilen ve 72 saat geçerli olan (`ONE_TIME_PASSWORD_LIFETIME`) tek kullanımlık bir şifre alır ve aynı adımları izler.
- **Tek yöneticiyi kurtarmak.** `ADMIN_*` değişkenleri yalnızca etkin bir yönetici yokken işe yarar ve tek yöneticinin şifresini başka bir yönetici sıfırlayamaz. Sunucuda çalıştırılan bir komut sıfırlar: [Tek yöneticiyi kurtarmak](#tek-yöneticiyi-kurtarmak). İkinci bir yönetici hesabı bulundurmak yine de daha basit yoldur.
- **`ENCRYPTION_KEY` değerini koruyun.** Değiştirmek her mühürlü sırrı okunamaz hale getirir: kodlar artık doğrulanamaz, bu yüzden kod isteyen bir onay ve bir bypass `500` döndürür; webhook'lar da artık imzalanamaz. Anahtarı veritabanının yedekleriyle birlikte saklayın: başka bir anahtar altında geri yüklenen bir yedek, kodlarını ve webhook sırlarını aynı şekilde kaybeder.

E-posta ve SMS, `MAIL_*` ve `SMS_*` ayarlandığında [Bildirimler](#bildirimler) bölümündeki gibi gönderilir.

### Tek yöneticiyi kurtarmak

Şifresini unutan bir yönetici, sunucuda çalıştırılan bir komutla yeni bir tek kullanımlık şifre alır; komut `docker-compose.yml`'in klasöründe, yığının veritabanı çalışırken çalıştırılır. Yalnızca `DEMO_DATA=false` iken işe yarar; yığın hangi ortam ve hangi `-p` proje adıyla başlatıldıysa komuta da aynısını verin.

```bash
docker compose run --rm --no-deps backend --spring.profiles.active=recovery --app.recover-admin=<username>
```

Komutu eksiksiz yazın: ikisinden biri diğeri olmadan reddedilir; çıkış kodu `1` olur ve komut daha hiçbir şey yapmadan tek satırlık bir gerekçe verir. Profil web sunucusunu, her işi ve Kafka tüketicisini kapatır; bu yüzden komut ileti göndermez, port açmaz ve kendiliğinden biter.

- **Ne yapar.** Yeni bir tek kullanımlık şifreyi standart çıktıya bir kez yazar; bu şifrenin süresi de diğerleri gibi `ONE_TIME_PASSWORD_LIFETIME` sonunda dolar. Eski şifre geçmez, telefonun bağlantısı kaldırılır ve yöneticinin token'ları biter. Yönetici bir sonraki girişte kendi şifresini belirler ve telefonu yeniden bağlar. Hesabı kapalı olan yönetici de şifre alır; başka bir yönetici açana kadar kapalı kalır.
- **Çıkış kodu.** Şifre yazıldıysa `0`; komut reddettiyse `1` ve standart hataya tek satırlık gerekçe: demo verisi açık ya da bu kullanıcı adına sahip bir yönetici yok.
- **Çalışan backend'e** haber verilmez. Yöneticinin eski token'ı her çağrıda hemen reddedilir; açık canlı akışı ise en geç token'ının süresi dolduğunda kendiliğinden biter.
- **Denetim kaydına** işlemi yapan bir kişi yoktur; `ADMIN_RECOVERED` yazılır.

---

## Lisans

[MIT](LICENSE) © 2026 Yunus Can Dumlupınar
