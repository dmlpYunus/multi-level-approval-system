package io.github.dmlpyunus.approvalsystem.trading;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** An order as shown to its trader and to approvers. */
public record OrderView(UUID id, UUID traderId, String symbol, OrderSide side, int quantity, BigDecimal price, BigDecimal amount,
		int level, UUID approvalRequestId, OrderStatus status, Instant createdAt) {
}
