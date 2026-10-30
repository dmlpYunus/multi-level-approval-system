package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class AppUserTest {

	@Test
	void approversNeedAnApprovalLevelOfAtLeastOne() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> AppUser.approver("ayse", "Ayşe Kaya", "ayse@example.com", "+905550000000", 0));
	}
}
