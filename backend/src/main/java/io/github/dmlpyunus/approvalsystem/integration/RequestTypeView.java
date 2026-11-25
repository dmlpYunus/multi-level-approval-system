package io.github.dmlpyunus.approvalsystem.integration;

import java.util.Locale;

/**
 * What the requests of a connected system are called, for the people who read them, in Turkish and in English as the
 * system has them: either may be null, not both.
 *
 * @param type the code the system's requests are filed under, such as {@code price-change}
 * @param nameTr what a request of this type is called in Turkish, such as "Fiyat değişikliği", or null
 * @param nameEn what a request of this type is called in English, such as "Price change", or null
 * @param system what the system is called, such as "Online mağaza"; a name, and never translated
 */
public record RequestTypeView(String type, String nameTr, String nameEn, String system) {

	/**
	 * What a request of this type is called for a reader of {@code locale}: Turkish reads the Turkish name, and every
	 * other language reads the English one, as the messages do. A language whose name is missing reads the other, so
	 * that a type is never shown without a name. This is the one place in the backend where that is decided.
	 */
	public String nameIn(Locale locale) {
		boolean turkish = locale.getLanguage().equals("tr");
		String own = turkish ? nameTr : nameEn;
		return own != null ? own : turkish ? nameEn : nameTr;
	}
}
