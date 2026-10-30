package io.github.dmlpyunus.approvalsystem.approval;

import jakarta.persistence.Embeddable;

/**
 * A {@link QuorumRule} applied to the approvers that were eligible when the request was submitted.
 *
 * @param eligible the number of eligible approvers ({@code E})
 * @param required the number of approvals needed ({@code R})
 * @param automatic the request needs no approval at all
 * @param reduced the policy asked for more approvals than there are eligible approvers,
 *        so {@code required} fell back to a majority of them
 */
@Embeddable
public record Quorum(int eligible, int required, boolean automatic, boolean reduced) {

	static Quorum resolve(QuorumRule rule, int eligible) {
		if (eligible < 0) {
			throw new IllegalArgumentException("eligible must not be negative");
		}
		int configured = switch (rule) {
			case QuorumRule.Auto auto -> 0;
			case QuorumRule.Count count -> count.approvals();
			case QuorumRule.Majority majority -> majorityOf(eligible);
			case QuorumRule.All all -> eligible;
		};
		boolean automatic = rule instanceof QuorumRule.Auto;
		boolean reduced = !automatic && eligible > 0 && configured > eligible;
		return new Quorum(eligible, reduced ? majorityOf(eligible) : configured, automatic, reduced);
	}

	/** Nobody is eligible, so only an admin can decide. */
	public boolean adminOnly() {
		return !automatic && eligible == 0;
	}

	private static int majorityOf(int eligible) {
		return eligible / 2 + 1;
	}
}
