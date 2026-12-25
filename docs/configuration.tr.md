# Yapılandırma

[English](configuration.md) · [Türkçe](configuration.tr.md)

Backend'in ve `docker-compose.yml` dosyasının her ayarı, demo verisi olmadan gerçek kullanım ve tek yöneticiyi kurtarmak. Demonun bunların hiçbirine ihtiyacı yoktur: bkz. [hızlı başlangıç](../README.tr.md#hızlı-başlangıç).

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

## Gerçek kullanım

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

E-posta ve SMS, `MAIL_*` ve `SMS_*` ayarlandığında [Bildirimler](notifications.tr.md) bölümündeki gibi gönderilir.

## Tek yöneticiyi kurtarmak

Şifresini unutan bir yönetici, sunucuda çalıştırılan bir komutla yeni bir tek kullanımlık şifre alır; komut `docker-compose.yml`'in klasöründe, yığının veritabanı çalışırken çalıştırılır. Yalnızca `DEMO_DATA=false` iken işe yarar; yığın hangi ortam ve hangi `-p` proje adıyla başlatıldıysa komuta da aynısını verin.

```bash
docker compose run --rm --no-deps backend --spring.profiles.active=recovery --app.recover-admin=<username>
```

Komutu eksiksiz yazın: ikisinden biri diğeri olmadan reddedilir; çıkış kodu `1` olur ve komut daha hiçbir şey yapmadan tek satırlık bir gerekçe verir. Profil web sunucusunu, her işi ve Kafka tüketicisini kapatır; bu yüzden komut ileti göndermez, port açmaz ve kendiliğinden biter.

- **Ne yapar.** Yeni bir tek kullanımlık şifreyi standart çıktıya bir kez yazar; bu şifrenin süresi de diğerleri gibi `ONE_TIME_PASSWORD_LIFETIME` sonunda dolar. Eski şifre geçmez, telefonun bağlantısı kaldırılır ve yöneticinin token'ları biter. Yönetici bir sonraki girişte kendi şifresini belirler ve telefonu yeniden bağlar. Hesabı kapalı olan yönetici de şifre alır; başka bir yönetici açana kadar kapalı kalır.
- **Çıkış kodu.** Şifre yazıldıysa `0`; komut reddettiyse `1` ve standart hataya tek satırlık gerekçe: demo verisi açık ya da bu kullanıcı adına sahip bir yönetici yok.
- **Çalışan backend'e** haber verilmez. Yöneticinin eski token'ı her çağrıda hemen reddedilir; açık canlı akışı ise en geç token'ının süresi dolduğunda kendiliğinden biter.
- **Denetim kaydına** işlemi yapan bir kişi yoktur; `ADMIN_RECOVERED` yazılır.
