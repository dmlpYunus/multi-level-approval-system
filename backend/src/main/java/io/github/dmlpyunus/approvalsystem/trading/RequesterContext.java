package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.identity.UserSummary;

import java.math.BigDecimal;
import java.util.List;

/**
 * Who is behind an order, as an approver sees it next to the request.
 *
 * @param recent the trader's last ten settled orders, newest first, this one excluded
 * @param averageAmount the average of {@code recent}; null when the trader has no history
 * @param ratio this order's amount divided by {@code averageAmount}; null without history
 * @param otherPending the trader's other orders still waiting for approval, newest first
 */
public record RequesterContext(UserSummary requester, List<OrderView> recent, BigDecimal averageAmount,
		BigDecimal ratio, List<OrderView> otherPending, List<ContextSignal> signals) {
}
