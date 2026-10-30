package io.github.dmlpyunus.approvalsystem.approval;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** How many approvals a policy asks for, before it is applied to a concrete set of approvers. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
		@JsonSubTypes.Type(value = QuorumRule.Auto.class, name = "AUTO"),
		@JsonSubTypes.Type(value = QuorumRule.Count.class, name = "COUNT"),
		@JsonSubTypes.Type(value = QuorumRule.Majority.class, name = "MAJORITY"),
		@JsonSubTypes.Type(value = QuorumRule.All.class, name = "ALL") })
public sealed interface QuorumRule {

	/** No approval needed: the request passes immediately. */
	record Auto() implements QuorumRule {
	}

	/** At least {@code approvals} approvals. */
	record Count(int approvals) implements QuorumRule {

		public Count {
			if (approvals < 1) {
				throw new IllegalArgumentException("approvals must be at least 1");
			}
		}
	}

	/** More than half of the eligible approvers. */
	record Majority() implements QuorumRule {
	}

	/** Every eligible approver. */
	record All() implements QuorumRule {
	}
}
