package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class AppUserTest {

	@Test
	void approversNeedAnApprovalLevelOfAtLeastOne() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> AppUser.approver("ayse", "Ayşe Kaya", "ayse@example.com", "+905550000000", 0));
	}

	@Test
	void aRequesterHasNoApprovalLevel() {
		AppUser requester = AppUser.requester("ayse", "Ayşe Şahin", "ayse@example.com", "+905550000000");

		assertThat(requester.role()).isEqualTo(Role.REQUESTER);
		assertThat(requester.approvalLevel()).isNull();
	}
}
