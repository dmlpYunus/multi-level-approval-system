package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Places orders and hands them to the approval engine. */
@Service
@Transactional
public class TradingService {

	/** How the approval engine refers to an order. */
	static final String SUBJECT_TYPE = "trade-order";

	private final TradeOrderRepository orders;
	private final LevelThresholdRepository thresholds;
	private final ApprovalService approvals;
	private final Clock clock;

	TradingService(TradeOrderRepository orders, LevelThresholdRepository thresholds, ApprovalService approvals,
			Clock clock) {
		this.orders = orders;
		this.thresholds = thresholds;
		this.approvals = approvals;
		this.clock = clock;
	}

	public OrderView placeOrder(UserId trader, PlaceOrder command) {
		TradeOrder order = TradeOrder.place(trader, command.symbol(), command.side(), command.quantity(),
				command.price(), clock.instant());
		int level = severityScale().resolve(order.amount(), command.requestedLevel());
		orders.save(order);

		RequestId request = approvals.submit(SubjectRef.of(SUBJECT_TYPE, order.id().toString()), level, trader);
		order.submittedForApproval(level, request);
		return view(order);
	}

	/** Cancels a pending order. The engine checks that {@code trader} placed it. */
	public void cancel(UUID orderId, UserId trader) {
		TradeOrder order = load(orderId);
		approvals.cancel(order.approvalRequest(), trader);
	}

	@Transactional(readOnly = true)
	public OrderView find(UUID orderId) {
		return view(load(orderId));
	}

	@Transactional(readOnly = true)
	public List<OrderView> ordersOf(UserId trader) {
		return orders.findByTraderIdOrderByCreatedAtDesc(trader.value()).stream().map(TradingService::view).toList();
	}

	private SeverityScale severityScale() {
		return new SeverityScale(thresholds.findAll().stream()
			.collect(Collectors.toMap(LevelThreshold::level, LevelThreshold::minAmount)));
	}

	private TradeOrder load(UUID orderId) {
		return orders.findById(orderId).orElseThrow(() -> new UnknownOrder(orderId));
	}

	private static OrderView view(TradeOrder order) {
		RequestId request = order.approvalRequest();
		return new OrderView(order.id(), order.trader().value(), order.symbol(), order.side(), order.quantity(), order.price(), order.amount(),
				order.level(), request == null ? null : request.value(), order.status(), order.createdAt());
	}
}
