package io.github.dmlpyunus.approvalsystem.integration;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The sample requests of the demo systems, in Turkish, as the systems would send them, and with nothing about a
 * customer or a person in them. Each system has a list of its own and sends it in turn. The levels follow each system's
 * own rule: an announcement to more than 1.000.000 recipients is level 5, and to more than 100.000 level 4; a discount
 * over 20% and up to 35% is level 3.
 */
final class DemoSamples {

	/** One sample: the level the system gives it, its title, and its details in the order they are shown. */
	record Sample(int level, String title, Map<String, String> details) {
	}

	/** The samples one demo system sends, and the username of the person it sends them for. */
	record SystemSamples(UUID system, String requestedBy, List<Sample> samples) {
	}

	static final SystemSamples ANNOUNCEMENTS = new SystemSamples(DemoSystems.ANNOUNCEMENTS, "requester", List.of(
			new Sample(5, "Planlı bakım duyurusu", details(
					"Alıcı sayısı", "1.200.000",
					"Kanal", "Uygulama bildirimi",
					"Gönderim", "Onaylanınca",
					"Metin", "Bu gece 02:00–04:00 arasında planlı bakım nedeniyle uygulamamıza erişilemeyecektir.")),
			new Sample(4, "Yeni sürüm duyurusu", details(
					"Alıcı sayısı", "250.000",
					"Kanal", "Uygulama bildirimi",
					"Gönderim", "Onaylanınca",
					"Metin", "Uygulamamızın yeni sürümü yayında. Güncellemeyi uygulama mağazasından yapabilirsiniz.")),
			new Sample(4, "Hizmet kesintisi duyurusu", details(
					"Alıcı sayısı", "450.000",
					"Kanal", "SMS",
					"Gönderim", "Onaylanınca",
					"Metin", "Ankara bölgesinde bu akşam 18:00–19:00 arasında kartlı ödemelerde kesinti yaşanacaktır."))));

	static final SystemSamples PRICE_CHANGES = new SystemSamples(DemoSystems.PRICE_CHANGES, "requester2", List.of(
			new Sample(3, "Hafta sonu kampanyası", details(
					"İndirim", "%30",
					"Ürün sayısı", "1.200",
					"Kategori", "Elektronik",
					"Başlangıç", "Onaylanınca",
					"Süre", "48 saat")),
			new Sample(3, "Sezon sonu indirimi", details(
					"İndirim", "%25",
					"Ürün sayısı", "5.600",
					"Kategori", "Giyim",
					"Başlangıç", "Onaylanınca",
					"Süre", "7 gün"))));

	/** Both systems, the announcements first: they go first where the two have sent as many. */
	static final List<SystemSamples> ALL = List.of(ANNOUNCEMENTS, PRICE_CHANGES);

	private DemoSamples() {
	}

	/** The details in the order given, label first: a fingerprint and an approver both read them in that order. */
	private static Map<String, String> details(String... labelsAndValues) {
		Map<String, String> details = new LinkedHashMap<>();
		for (int i = 0; i < labelsAndValues.length; i += 2) {
			details.put(labelsAndValues[i], labelsAndValues[i + 1]);
		}
		return Collections.unmodifiableMap(details);
	}
}
