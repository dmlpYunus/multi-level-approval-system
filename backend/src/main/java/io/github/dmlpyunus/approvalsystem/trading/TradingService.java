package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderPlaced;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Places orders and hands them to the approval engine. */
@Service
@Transactional
public class TradingService {

	/** How the approval engine refers to an order. */
	static final String SUBJECT_TYPE = OrderEvents.ORDER_SUBJECT_TYPE;

	/** How many of a trader's orders that no longer wait for approval {@link #ordersOf} returns, the newest. */
	static final int SETTLED_SHOWN = 10;

	private final TradeOrderRepository orders;
	private final LevelThresholdRepository thresholds;
	private final ApprovalService approvals;
	private final ApplicationEventPublisher publisher;
	private final Clock clock;

	TradingService(TradeOrderRepository orders, LevelThresholdRepository thresholds, ApprovalService approvals,
			ApplicationEventPublisher publisher, Clock clock) {
		this.orders = orders;
		this.thresholds = thresholds;
		this.approvals = approvals;
		this.publisher = publisher;
		this.clock = clock;
	}

	public OrderView placeOrder(UserId trader, PlaceOrder command) {
		TradeOrder order = TradeOrder.place(trader, command.symbol(), command.side(), command.quantity(),
				command.price(), clock.instant());
		int level = levelFor(order.amount());
		orders.save(order);

		RequestId request = approvals.submit(SubjectRef.of(SUBJECT_TYPE, order.id().toString()), level, trader,
				titleOf(order), detailsOf(order));
		order.submittedForApproval(level, request);
		publisher.publishEvent(new OrderPlaced(order.id(), trader));
		return view(order);
	}

	/** What approvers read first, such as {@code GARAN BUY 1000 @ 60.00}; {@link OrderTitle} reads the facts back. */
	private static String titleOf(TradeOrder order) {
		return new OrderTitle(order.symbol(), order.side(), order.quantity(), order.price()).text();
	}

	private static List<Detail> detailsOf(TradeOrder order) {
		return List.of(
				new Detail("Symbol", order.symbol()),
				new Detail("Side", order.side().name()),
				new Detail("Quantity", Integer.toString(order.quantity())),
				new Detail("Price", twoDecimals(order.price())),
				new Detail("Amount", twoDecimals(order.amount())));
	}

	/** A price or amount with two decimals, however it was typed: an order has at most two, so nothing rounds. */
	private static String twoDecimals(BigDecimal value) {
		return value.setScale(2).toPlainString();
	}

	/** Cancels a pending order. The engine checks that {@code trader} placed it. */
	public void cancel(UUID orderId, UserId trader) {
		TradeOrder order = load(orderId);
		if (order.approvalRequest() == null) {
			// an order of the demo history, which never waited for approval
			throw order.trader().equals(trader) ? new OrderNotPending(orderId) : new UnknownOrder(orderId);
		}
		approvals.cancel(order.approvalRequest(), trader);
	}

	@Transactional(readOnly = true)
	public OrderView find(UUID orderId) {
		return view(load(orderId));
	}

	/**
	 * The trader's orders waiting for approval and the last {@value #SETTLED_SHOWN} others, newest first. The two are
	 * read in two queries, and an order may settle between them: both read the database as it was at the first, so such
	 * an order is listed once.
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public List<OrderView> ordersOf(UserId trader) {
		List<TradeOrder> pending = orders.findByTraderIdAndStatusOrderByCreatedAtDesc(trader.value(),
				OrderStatus.PENDING_APPROVAL);
		List<TradeOrder> settled = orders.findByTraderIdAndStatusNotOrderByCreatedAtDesc(trader.value(),
				OrderStatus.PENDING_APPROVAL, Limit.of(SETTLED_SHOWN));
		return Stream.concat(pending.stream(), settled.stream())
			.sorted(Comparator.comparing(TradeOrder::createdAt).reversed())
			.map(this::view)
			.toList();
	}

	/** The severity level the system gives an amount. */
	int levelFor(BigDecimal amount) {
		return severityScale().levelFor(amount);
	}

	private SeverityScale severityScale() {
		return new SeverityScale(thresholds.findAll().stream()
			.collect(Collectors.toMap(LevelThreshold::level, LevelThreshold::minAmount)));
	}

	private TradeOrder load(UUID orderId) {
		return orders.findById(orderId).orElseThrow(() -> new UnknownOrder(orderId));
	}

	OrderView view(TradeOrder order) {
		RequestId request = order.approvalRequest();
		return new OrderView(order.id(), order.trader().value(), order.symbol(), order.side(), order.quantity(),
				order.price(), order.amount(), order.level(), request == null ? null : request.value(), order.status(),
				order.createdAt(), decideBy(request), order.closedAt());
	}

	/** The request's deadline while the engine still waits for decisions. */
	private Instant decideBy(RequestId request) {
		if (request == null) {
			return null;
		}
		ApprovalView approval = approvals.view(request);
		return approval.status() == ApprovalStatus.PENDING_APPROVAL ? approval.deadline() : null;
	}
}
