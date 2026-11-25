package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.util.Locale;

/** Which of the two names of a request type a language reads: its own, else the other one. */
class RequestTypeViewTest {

	static final Locale TURKISH = Locale.forLanguageTag("tr");

	private static RequestTypeView type(String nameTr, String nameEn) {
		return new RequestTypeView("price-change", nameTr, nameEn, "Online mağaza");
	}

	@Test
	void aTypeWithBothNamesIsReadInTheLanguageOfTheReader() {
		RequestTypeView both = type("Fiyat değişikliği", "Price change");

		assertThat(both.nameIn(TURKISH)).isEqualTo("Fiyat değişikliği");
		assertThat(both.nameIn(Locale.ENGLISH)).isEqualTo("Price change");
	}

	@Test
	void aTypeWithOnlyATurkishNameIsReadByNameInEveryLanguage() {
		RequestTypeView turkishOnly = type("Fiyat değişikliği", null);

		assertThat(turkishOnly.nameIn(TURKISH)).isEqualTo("Fiyat değişikliği");
		assertThat(turkishOnly.nameIn(Locale.ENGLISH)).isEqualTo("Fiyat değişikliği");
	}

	@Test
	void aTypeWithOnlyAnEnglishNameIsReadByNameInEveryLanguage() {
		RequestTypeView englishOnly = type(null, "Price change");

		assertThat(englishOnly.nameIn(TURKISH)).isEqualTo("Price change");
		assertThat(englishOnly.nameIn(Locale.ENGLISH)).isEqualTo("Price change");
	}

	@Test
	void everyLanguageButTurkishReadsAsEnglish() {
		assertThat(type("Fiyat değişikliği", "Price change").nameIn(Locale.GERMAN)).isEqualTo("Price change");
		assertThat(type("Fiyat değişikliği", null).nameIn(Locale.GERMAN)).isEqualTo("Fiyat değişikliği");
	}
}
