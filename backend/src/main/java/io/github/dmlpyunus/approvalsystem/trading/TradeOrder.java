package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** A buy or sell order that has to be approved before it runs. */
@Entity
@Table(name = "trade_order")
class TradeOrder {

	private static final Pattern SYMBOL = Pattern.compile("[A-Z]{3,6}");

	@Id
	private UUID id;

	private UUID traderId;

	private String symbol;

	@Enumerated(EnumType.STRING)
	private OrderSide side;

	private int quantity;

	private BigDecimal price;

	private BigDecimal amount;

	private int level;

	private UUID approvalRequestId;

	@Enumerated(EnumType.STRING)
	private OrderStatus status;

	private Instant createdAt;

	private Instant closedAt;

	@Version
	private Long version;

	protected TradeOrder() {
		// for JPA
	}

	private TradeOrder(UserId trader, String symbol, OrderSide side, int quantity, BigDecimal price, Instant now) {
		this.id = UUID.randomUUID();
		this.traderId = trader.value();
		this.symbol = symbol;
		this.side = side;
		this.quantity = quantity;
		this.price = price;
		this.amount = price.multiply(BigDecimal.valueOf(quantity));
		this.status = OrderStatus.PENDING_APPROVAL;
		this.createdAt = now;
	}

	static TradeOrder place(UserId trader, String symbol, OrderSide side, int quantity, BigDecimal price, Instant now) {
		Objects.requireNonNull(trader, "trader");
		Objects.requireNonNull(side, "side");
		Objects.requireNonNull(now, "now");
		if (symbol == null || !SYMBOL.matcher(symbol).matches()) {
			throw new IllegalArgumentException("The symbol must be 3 to 6 capital letters, such as THYAO");
		}
		if (quantity < 1) {
			throw new IllegalArgumentException("The quantity must be at least 1");
		}
		if (price == null || price.signum() <= 0 || price.stripTrailingZeros().scale() > 2) {
			throw new IllegalArgumentException("The price must be positive, with at most two decimals");
		}
		return new TradeOrder(trader, symbol, side, quantity, price, now);
	}

	/**
	 * An order that was already settled before this system existed, for the demo history.
	 * It has no approval request.
	 */
	static TradeOrder historical(UserId trader, String symbol, OrderSide side, int quantity, BigDecimal price, int level,
			OrderStatus outcome, Instant createdAt, Instant closedAt) {
		if (outcome == OrderStatus.PENDING_APPROVAL) {
			throw new IllegalArgumentException("A historical order is settled");
		}
		TradeOrder order = place(trader, symbol, side, quantity, price, createdAt);
		order.level = level;
		order.status = outcome;
		order.closedAt = Objects.requireNonNull(closedAt, "closedAt");
		return order;
	}

	/** Records the severity level and the approval request that guards this order. */
	void submittedForApproval(int level, RequestId request) {
		this.level = level;
		this.approvalRequestId = request.value();
	}

	boolean approved(Instant at) {
		return settle(OrderStatus.APPROVED, at);
	}

	boolean rejected(Instant at) {
		return settle(OrderStatus.REJECTED, at);
	}

	boolean expired(Instant at) {
		return settle(OrderStatus.EXPIRED, at);
	}

	boolean cancelled(Instant at) {
		return settle(OrderStatus.CANCELLED, at);
	}

	/**
	 * Approval events can be delivered more than once: the same outcome again is ignored, also after the exchange
	 * has answered for an approved order. Returns whether the order settled now.
	 */
	private boolean settle(OrderStatus outcome, Instant at) {
		if (status == outcome || outcome == OrderStatus.APPROVED && answeredByExchange()) {
			return false;
		}
		if (status != OrderStatus.PENDING_APPROVAL) {
			throw new IllegalStateException("Order " + id + " is already " + status + ", cannot become " + outcome);
		}
		status = outcome;
		closedAt = at;
		return true;
	}

	/**
	 * The exchange executed the order. The same answer again is ignored. An order reported as not executed takes it
	 * too: the exchange filled it after all, and its answer came late. Returns whether it changed.
	 */
	boolean executed() {
		if (status == OrderStatus.EXECUTED) {
			return false;
		}
		goesToExchange(OrderStatus.APPROVED, OrderStatus.FAILED);
		status = OrderStatus.EXECUTED;
		return true;
	}

	/**
	 * The exchange did not execute it: it refused the order, or could not be reached however often it was tried.
	 * Ignored once the exchange has answered, so a late report does not undo an execution. Returns whether it changed.
	 */
	boolean notExecuted() {
		if (answeredByExchange()) {
			return false;
		}
		goesToExchange(OrderStatus.APPROVED);
		status = OrderStatus.FAILED;
		return true;
	}

	private boolean answeredByExchange() {
		return status == OrderStatus.EXECUTED || status == OrderStatus.FAILED;
	}

	private void goesToExchange(OrderStatus... allowed) {
		if (!List.of(allowed).contains(status)) {
			throw new IllegalStateException("Order " + id + " is " + status + ", only an approved order goes to the exchange");
		}
	}

	/** When the order stopped waiting for approval; null while it waits. */
	Instant closedAt() {
		return closedAt;
	}

	UUID id() {
		return id;
	}

	UserId trader() {
		return new UserId(traderId);
	}

	String symbol() {
		return symbol;
	}

	OrderSide side() {
		return side;
	}

	int quantity() {
		return quantity;
	}

	BigDecimal price() {
		return price;
	}

	BigDecimal amount() {
		return amount;
	}

	int level() {
		return level;
	}

	RequestId approvalRequest() {
		return approvalRequestId == null ? null : new RequestId(approvalRequestId);
	}

	OrderStatus status() {
		return status;
	}

	Instant createdAt() {
		return createdAt;
	}
}
