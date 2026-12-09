package io.github.dmlpyunus.approvalsystem.trading;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Reads a trader's orders in slices: a busy trader's whole history would grow with every order. */
interface TradeOrderRepository extends JpaRepository<TradeOrder, UUID> {

	boolean existsByTraderId(UUID traderId);

	List<TradeOrder> findByTraderIdAndStatusOrderByCreatedAtDesc(UUID traderId, OrderStatus status);

	List<TradeOrder> findByTraderIdAndStatusNotOrderByCreatedAtDesc(UUID traderId, OrderStatus status, Limit limit);

	/**
	 * Whether the trader has a settled order, one that is no longer waiting for approval, placed before
	 * {@code before}.
	 */
	boolean existsByTraderIdAndSymbolAndSideAndStatusNotAndCreatedAtBefore(UUID traderId, String symbol, OrderSide side,
			OrderStatus status, Instant before);

	List<TradeOrder> findByTraderIdAndCreatedAtBetween(UUID traderId, Instant from, Instant to);
}
