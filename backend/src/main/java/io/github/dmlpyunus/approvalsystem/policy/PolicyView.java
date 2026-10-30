package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;

public record PolicyView(int level, String name, ApprovalPolicy policy) {
}
