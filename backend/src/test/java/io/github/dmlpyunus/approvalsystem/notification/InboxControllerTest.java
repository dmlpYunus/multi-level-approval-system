package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.dmlpyunus.approvalsystem.notification.MessageTexts.Rendered;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The test mailbox and phone are mapped only with the demo data, as the demo seeders and the endpoint of the demo codes
 * are, and what they answer is the caller's own messages in the language and zone asked, with the names of the types
 * looked up once for all of them.
 */
class InboxControllerTest {

	static final UUID PERSON = UUID.fromString("00000000-0000-0000-0000-000000000014");
	static final String DEFAULT_FROM = "Multi-Level Approval System <no-reply@example.com>";

	final MessageRepository messages = mock(MessageRepository.class);
	final MessageTexts texts = mock(MessageTexts.class);

	/** Only whether the controller becomes a bean is looked at, so what it is given is never asked. */
	final ApplicationContextRunner context = new ApplicationContextRunner()
		.withBean(Clock.class, Clock::systemUTC)
		.withBean(MessageRepository.class, () -> messages)
		.withBean(MessageTexts.class, () -> texts)
		.withUserConfiguration(InboxController.class);

	@Test
	void isMappedWithTheDemoData() {
		context.withPropertyValues("app.demo.enabled=true")
			.run(started -> assertThat(started).hasSingleBean(InboxController.class));
	}

	@Test
	void isMappedWhenTheSettingIsMissing() {
		context.run(started -> assertThat(started).hasSingleBean(InboxController.class));
	}

	@Test
	void isNotMappedWithoutTheDemoData() {
		context.withPropertyValues("app.demo.enabled=false")
			.run(started -> assertThat(started).doesNotHaveBean(InboxController.class));
	}

	@Test
	void anEmailIsFromTheMailFromTheInstallationSetsToTheNameAndAddressOfTheRecipient() {
		Message mail = message(Channel.EMAIL);
		when(messages.inbox(PERSON, "EMAIL", InboxController.LIMIT)).thenReturn(List.of(mail));
		when(texts.render(List.of(mail), Locale.ENGLISH, ZoneId.of("UTC")))
			.thenReturn(List.of(new Rendered("Awaiting your approval: Bakım", "the text", "/approvals/x")));

		ResponseEntity<List<InboxMessage>> answer = controller("Approvals <approvals@example.com>").list("email", "en", "UTC",
				jwt());

		assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(answer.getBody()).singleElement().satisfies(shown -> {
			assertThat(shown.id()).isEqualTo(mail.id());
			assertThat(shown.at()).isEqualTo(mail.createdAt());
			assertThat(shown.read()).isFalse();
			assertThat(shown.from()).isEqualTo("Approvals <approvals@example.com>");
			assertThat(shown.to()).isEqualTo("Mert Kaya <approver4@example.com>");
			assertThat(shown.subject()).isEqualTo("Awaiting your approval: Bakım");
			assertThat(shown.text()).isEqualTo("the text");
			assertThat(shown.link()).isEqualTo("/approvals/x");
		});
	}

	@Test
	void anEmailIsFromTheDefaultSenderWhenNoMailFromIsSet() {
		Message mail = message(Channel.EMAIL);
		when(messages.inbox(PERSON, "EMAIL", InboxController.LIMIT)).thenReturn(List.of(mail));
		when(texts.render(anyList(), any(), any())).thenReturn(List.of(new Rendered("s", "t", "/l")));

		for (String unset : List.of("", "   ")) {
			assertThat(controller(unset).list("email", "en", "UTC", jwt()).getBody()).singleElement()
				.extracting(InboxMessage::from).as("MAIL_FROM '%s'", unset).isEqualTo(DEFAULT_FROM);
		}
	}

	@Test
	void anSmsHasNoSenderAndNoSubjectAndGoesToThePhoneNumber() {
		Message text = message(Channel.SMS);
		when(messages.inbox(PERSON, "SMS", InboxController.LIMIT)).thenReturn(List.of(text));
		when(texts.render(List.of(text), Locale.forLanguageTag("tr"), ZoneId.of("Europe/Istanbul")))
			.thenReturn(List.of(new Rendered(null, "kısa ileti", "/approvals/x")));

		ResponseEntity<List<InboxMessage>> answer = controller("Approvals <approvals@example.com>").list("sms", "tr",
				"Europe/Istanbul", jwt());

		assertThat(answer.getBody()).singleElement().satisfies(shown -> {
			assertThat(shown.from()).isNull();
			assertThat(shown.subject()).isNull();
			assertThat(shown.to()).isEqualTo("+905550000014");
			assertThat(shown.text()).isEqualTo("kısa ileti");
		});
	}

	@Test
	void theWholeListIsWrittenInOneCallSoTheTypeNamesAreLookedUpOnce() {
		List<Message> list = List.of(message(Channel.EMAIL), message(Channel.EMAIL), message(Channel.EMAIL));
		when(messages.inbox(PERSON, "EMAIL", InboxController.LIMIT)).thenReturn(list);
		when(texts.render(eq(list), any(), any())).thenReturn(List.of(new Rendered("a", "a", "/a"),
				new Rendered("b", "b", "/b"), new Rendered("c", "c", "/c")));

		List<InboxMessage> shown = controller("").list("email", "en", "UTC", jwt()).getBody();

		assertThat(shown).extracting(InboxMessage::subject).containsExactly("a", "b", "c");
		verify(texts, times(1)).render(eq(list), any(), any());
		verify(texts, never()).render(any(Message.class), any(), any());
	}

	@Test
	void anInvalidZoneAndAnInvalidLanguageAreRefusedBeforeAnythingIsRead() {
		assertThatIllegalArgumentException().isThrownBy(() -> controller("").list("email", "en", "Mars/Base", jwt()));
		assertThatIllegalArgumentException().isThrownBy(() -> controller("").list("email", "en", "", jwt()));
		assertThatIllegalArgumentException().isThrownBy(() -> controller("").list("email", "fr", "UTC", jwt()));

		verifyNoInteractions(messages, texts);
	}

	@Test
	void aBoxThatIsNeitherEmailNorSmsIsNotFound() {
		for (String channel : List.of("fax", "EMAIL", "", "push")) {
			assertThat(controller("").list(channel, "en", "UTC", jwt()).getStatusCode()).as(channel)
				.isEqualTo(HttpStatus.NOT_FOUND);
		}

		verifyNoInteractions(messages, texts);
	}

	@Test
	void anEmptyBoxIsAnEmptyListWithoutLookingAnythingUp() {
		when(messages.inbox(PERSON, "EMAIL", InboxController.LIMIT)).thenReturn(List.of());
		when(texts.render(List.of(), Locale.ENGLISH, ZoneId.of("UTC"))).thenReturn(List.of());

		assertThat(controller("").list("email", "en", "UTC", jwt()).getBody()).isEmpty();
	}

	private InboxController controller(String mailFrom) {
		return new InboxController(messages, texts, Clock.systemUTC(), mailFrom);
	}

	private static Jwt jwt() {
		return Jwt.withTokenValue("token").header("alg", "none").subject(PERSON.toString()).build();
	}

	/** A message of approver4, for a request, as the planner writes one. */
	private static Message message(Channel channel) {
		Instant now = Instant.parse("2026-11-06T12:00:00Z");
		String address = channel == Channel.EMAIL ? "approver4@example.com" : "+905550000014";
		return new Message(UUID.randomUUID() + "/NEW_REQUEST", MessageKind.NEW_REQUEST, channel, PERSON, "Mert Kaya",
				address, UUID.randomUUID(), "announcement", "Bakım duyurusu", now.plus(Duration.ofMinutes(15)), now,
				Delivery.NO_SENDER, now.plus(Duration.ofMinutes(15)));
	}
}
