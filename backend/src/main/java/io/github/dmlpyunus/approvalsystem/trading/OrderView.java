package io.github.dmlpyunus.approvalsystem.trading;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * An order as shown to approvers and admins, or, through {@link #forTrader()}, to its trader.
 *
 * @param level shown to approvers and admins only
 * @param approvalRequestId shown to approvers and admins only
 * @param decideBy when the order expires if nobody decides; set while it is pending approval
 * @param closedAt when the order stopped waiting for approval; null while it waits
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderView(UUID id, UUID traderId, String symbol, OrderSide side, int quantity, BigDecimal price,
		BigDecimal amount, Integer level, UUID approvalRequestId, OrderStatus status, Instant createdAt, Instant decideBy,
		Instant closedAt) {

	/**
	 * The trader sees neither the level nor the approval request. Knowing the level, and so the thresholds,
	 * would let them split an order to stay below one.
	 */
	public OrderView forTrader() {
		return new OrderView(id, traderId, symbol, side, quantity, price, amount, null, null, status, createdAt, decideBy,
				closedAt);
	}

	/**
	 * An order of the same trader shown beside another: without the approval request, whose id would let an approver
	 * open a request that is not theirs.
	 */
	public OrderView asOther() {
		return new OrderView(id, traderId, symbol, side, quantity, price, amount, level, null, status, createdAt, decideBy,
				closedAt);
	}
}
