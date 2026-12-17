# Bildirimler

[English](notifications.md) · [Türkçe](notifications.tr.md)

[README](../README.tr.md#bildirimler), kime neyin, nerede bildirildiğini gösterir. Geri kalanı bu sayfada: bir iletinin içerdikleri, e-posta ve SMS kurulumu, test e-posta kutusu ve telefonu, teslimat ve yeniden denemeler, saklananlar ve başka bir kanalın bağlanması.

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

- **Dışarıdan, Kafka ile.** Onay motorunun her olayı `approval-events` topic'ine yayınlanır ([Her olayı okuyun: Kafka](integration.tr.md#her-olayı-okuyun-kafka)). `ApprovalRequested` yetkili onaycıların kullanıcı kimliklerini, son tarihi, başlığı ve ayrıntıları taşır; diğer olaylar her kararı ve talebin nasıl sonuçlandığını bildirir; `ApprovalReminderDue` ise sürenin yarısı ve %90'ı geçtiğinde karar vermemiş onaycıların kullanıcı kimliklerini taşır. Bir sohbet servisi bu topic'e abone olup iletilerini, bu uygulamada hiçbir değişiklik gerekmeden gönderebilir.
- **İçeriden, bir dinleyiciyle.** Yeni bir kanal, `notification` modülünde olayları canlı güncellemelere (`LiveMessages`) ve e-posta ile SMS iletilerine (`MessagePlanner`) çeviren dinleyicilerin yanına eklenen bir dinleyici daha demektir.
