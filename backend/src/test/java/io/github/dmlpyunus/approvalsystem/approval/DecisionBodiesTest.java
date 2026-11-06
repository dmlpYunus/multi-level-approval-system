package io.github.dmlpyunus.approvalsystem.approval;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalController.Approval;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalController.Bypass;
import org.junit.jupiter.api.Test;

/**
 * What the bodies of a decision print when they are logged. Spring MVC logs the bodies it reads at DEBUG level, and these
 * hold a one-time code, which must not be written in clear.
 */
class DecisionBodiesTest {

	@Test
	void anApprovalPrintsNotTheCode() {
		String printed = new Approval("Within the usual volume.", "482 913").toString();

		assertThat(printed).doesNotContain("482", "913");
	}

	@Test
	void aBypassPrintsNotTheCode() {
		String printed = new Bypass("Client called the desk", "482913").toString();

		assertThat(printed).doesNotContain("482913", "482", "913");
	}
}
