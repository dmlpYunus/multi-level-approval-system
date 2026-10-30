package io.github.dmlpyunus.approvalsystem.trading;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface TradeOrderRepository extends JpaRepository<TradeOrder, UUID> {

	List<TradeOrder> findByTraderIdOrderByCreatedAtDesc(UUID traderId);
}
