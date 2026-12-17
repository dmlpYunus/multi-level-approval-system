# Kendi sisteminizi onay kapısına bağlayın

[English](integration.md) · [Türkçe](integration.tr.md)

[README](../README.tr.md#kendi-sisteminizi-onay-kapısına-bağlayın), bir sistemin ilk talebini nasıl gönderdiğini gösterir. Geri kalanı bu sayfada: alanların kuralları, durum çağrısı ve iptal, webhook ve imzasının doğrulanması, Kafka topic'i.

## Talep gönderin

`POST /api/requests` gövdesi şu kurallara uyar; örnek bir çağrı [README'de](../README.tr.md#talep-gönderin) var.

| Alan | Kural |
|---|---|
| `id` | Sistemin kendi kimliği; sistemin talepleri arasında tekildir: harf, rakam ve `. _ : -` karakterlerinden 1 ile 100 arası, ilki harf ya da rakam. |
| `level` | Sistemin kendi kuralıyla belirlenir: kuralı olan bir seviye, `0` ile `5` arası. Daha yüksek bir seviyenin yanıtı `422`, negatif bir seviyeninki `400` olur. Seviye `0` hemen onaylanır. |
| `requestedBy` | Talebin kimin için olduğu: herhangi bir roldeki etkin bir kullanıcının kullanıcı adı; değilse yanıt `422` olur. Bu kişi talebe karar veremez. |
| `title` | Onaycıların ilk okuduğu metin: 1 ile 120 karakter arası. |
| `details` | Başlığın altındaki etiketli satırlar; isteğe bağlıdır ve gönderildiği sırayla saklanır: en çok 12 satır, her etiket en çok 40, her değer en çok 200 karakter. |

- **Yanıtta seviye, onay sayıları ve onaycılar yoktur**; aşağıdaki durum çağrısında ve webhook'ta da yoktur. Sistem bu yanıtları, adına onay istediği kişiye gösterebilir; o kişi oylamanın gidişatını öğrenmemelidir.
- **Yeniden göndermek güvenlidir.** Aynı içerikle aynı `id` yeni bir talep açmaz: yanıt `200` olur ve var olan talebi döndürür; böylece yanıtı kaybolan bir çağrı yeniden gönderilebilir. Aynı `id` başka bir içerikle `409` alır. Süresi dolan bir talepten sonra yeni bir `id` ile yeniden onay istenir.

## Durumunu sorun ya da iptal edin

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

## Sonucu öğrenin: webhook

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

## Her olayı okuyun: Kafka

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

Makinenizdeki bir tüketici broker'a `localhost:9092` (`KAFKA_PORT`) üzerinden ulaşır. Topic'e ne ulaştığını [`KafkaExternalizationTests`](../backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/KafkaExternalizationTests.java) denetler.
