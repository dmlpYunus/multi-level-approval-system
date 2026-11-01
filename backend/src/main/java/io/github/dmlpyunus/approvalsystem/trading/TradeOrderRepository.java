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

	List<TradeOrder> findByTraderIdAndCreatedAtBetween(UUID traderId, Instant from, Instant to);
}
