package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.ApproverDirectory;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.stream.Collectors;

/** Answers the approval engine's question: who may approve at this level? */
@Component
@Transactional(readOnly = true)
class DirectoryOfApprovers implements ApproverDirectory {

	private final AppUserRepository users;

	DirectoryOfApprovers(AppUserRepository users) {
		this.users = users;
	}

	@Override
	public Set<UserId> approversAtOrAbove(int level) {
		return users.findActiveApproverIdsAtOrAbove(level).stream().map(UserId::new).collect(Collectors.toSet());
	}
}
