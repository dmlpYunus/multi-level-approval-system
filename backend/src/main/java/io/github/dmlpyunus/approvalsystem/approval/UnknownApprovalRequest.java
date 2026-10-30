package io.github.dmlpyunus.approvalsystem.approval;

public class UnknownApprovalRequest extends RuntimeException {

	UnknownApprovalRequest(RequestId id) {
		super("No approval request with id " + id.value());
	}
}
