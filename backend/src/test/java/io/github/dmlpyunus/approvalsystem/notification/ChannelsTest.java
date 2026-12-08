package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

/**
 * Which channels keep a message, and which have a real sender to send it. The demo data keeps both channels, for the
 * test boxes; a channel without the demo data is kept only when something is set up to send it.
 */
class ChannelsTest {

	final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(Channels.class);

	@Test
	void theDemoDataKeepsBothChannelsThoughNothingSendsThem() {
		context.withPropertyValues("app.demo.enabled=true").run(started -> {
			Channels channels = started.getBean(Channels.class);

			assertThat(channels.keeps(Channel.EMAIL)).isTrue();
			assertThat(channels.keeps(Channel.SMS)).isTrue();
			assertThat(channels.sends(Channel.EMAIL)).isFalse();
			assertThat(channels.sends(Channel.SMS)).isFalse();
		});
	}

	@Test
	void withoutTheDemoDataAndWithoutSendersNeitherChannelIsKept() {
		context.withPropertyValues("app.demo.enabled=false").run(started -> {
			Channels channels = started.getBean(Channels.class);

			assertThat(channels.keeps(Channel.EMAIL)).isFalse();
			assertThat(channels.keeps(Channel.SMS)).isFalse();
			assertThat(channels.sends(Channel.EMAIL)).isFalse();
			assertThat(channels.sends(Channel.SMS)).isFalse();
		});
	}

	@Test
	void aBlankMailHostIsNoSender() {
		for (String host : List.of("", "   ")) {
			context.withPropertyValues("app.demo.enabled=false", "app.notifications.mail.host=" + host).run(started -> {
				Channels channels = started.getBean(Channels.class);

				assertThat(channels.sends(Channel.EMAIL)).as("host '%s'", host).isFalse();
				assertThat(channels.keeps(Channel.EMAIL)).as("host '%s'", host).isFalse();
			});
		}
	}

	@Test
	void aMailHostMakesEmailASenderAndLeavesSmsAlone() {
		context.withPropertyValues("app.demo.enabled=false", "app.notifications.mail.host=smtp.example.com")
			.run(started -> {
				Channels channels = started.getBean(Channels.class);

				assertThat(channels.sends(Channel.EMAIL)).isTrue();
				assertThat(channels.keeps(Channel.EMAIL)).isTrue();
				assertThat(channels.sends(Channel.SMS)).isFalse();
				assertThat(channels.keeps(Channel.SMS)).isFalse();
			});
	}

	@Test
	void anSmsSenderMakesSmsASenderAndLeavesEmailAlone() {
		context.withPropertyValues("app.demo.enabled=false")
			.withBean(SmsSender.class, () -> (phoneNumber, text) -> {
			})
			.run(started -> {
				Channels channels = started.getBean(Channels.class);

				assertThat(channels.sends(Channel.SMS)).isTrue();
				assertThat(channels.keeps(Channel.SMS)).isTrue();
				assertThat(channels.sends(Channel.EMAIL)).isFalse();
				assertThat(channels.keeps(Channel.EMAIL)).isFalse();
			});
	}

	@Test
	void theDemoDataAndSendersTogetherKeepAndSend() {
		context.withPropertyValues("app.demo.enabled=true", "app.notifications.mail.host=smtp.example.com")
			.withBean(SmsSender.class, () -> (phoneNumber, text) -> {
			})
			.run(started -> {
				Channels channels = started.getBean(Channels.class);

				// the test boxes and the real senders can be on at once
				for (Channel channel : Channel.values()) {
					assertThat(channels.keeps(channel)).as("keeps %s", channel).isTrue();
					assertThat(channels.sends(channel)).as("sends %s", channel).isTrue();
				}
			});
	}

	@Test
	void theDemoDataKeepsSmsThoughOnlyEmailHasASender() {
		context.withPropertyValues("app.demo.enabled=true", "app.notifications.mail.host=smtp.example.com").run(started -> {
			Channels channels = started.getBean(Channels.class);

			assertThat(channels.keeps(Channel.EMAIL)).isTrue();
			assertThat(channels.keeps(Channel.SMS)).isTrue();
			assertThat(channels.sends(Channel.EMAIL)).isTrue();
			assertThat(channels.sends(Channel.SMS)).isFalse();
		});
	}

	@Test
	void theTestBoxesAreThereWithTheDemoDataAndWhateverIsSetUp() {
		context.withPropertyValues("app.demo.enabled=true")
			.run(started -> assertThat(started.getBean(Channels.class).testBoxes()).isTrue());
		context.withPropertyValues("app.demo.enabled=true", "app.notifications.mail.host=smtp.example.com")
			.withBean(SmsSender.class, () -> (phoneNumber, text) -> {
			})
			.run(started -> assertThat(started.getBean(Channels.class).testBoxes()).isTrue());
	}

	@Test
	void theTestBoxesAreNotThereWithoutTheDemoDataThoughSendersAre() {
		context.withPropertyValues("app.demo.enabled=false")
			.run(started -> assertThat(started.getBean(Channels.class).testBoxes()).isFalse());
		context.withPropertyValues("app.demo.enabled=false", "app.notifications.mail.host=smtp.example.com")
			.withBean(SmsSender.class, () -> (phoneNumber, text) -> {
			})
			.run(started -> assertThat(started.getBean(Channels.class).testBoxes()).isFalse());
	}
}
