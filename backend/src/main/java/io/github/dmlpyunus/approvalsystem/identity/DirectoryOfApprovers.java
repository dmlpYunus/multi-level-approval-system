package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.ApproverDirectory;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Answers the approval engine's question: who may approve at this level? Active approvers at or above it who have
 * linked a one-time code. One who has not, a new approver or one whose code was reset, could not give the code that
 * some levels ask for and would only hold the requests up, so new requests do not count them until they link a phone.
 * The requests that wait keep the approvers they were made with.
 */
@Component
@Transactional(readOnly = true)
class DirectoryOfApprovers implements ApproverDirectory {

	private final AppUserRepository users;

	DirectoryOfApprovers(AppUserRepository users) {
		this.users = users;
	}

	@Override
	public Set<UserId> approversAtOrAbove(int level) {
		return users.findActiveApproverIdsWithLinkedCodeAtOrAbove(level).stream().map(UserId::new)
			.collect(Collectors.toSet());
	}
}
