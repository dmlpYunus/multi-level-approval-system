package io.github.dmlpyunus.approvalsystem.trading;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/** The smallest order amount of one severity level. */
@Entity
@Table(name = "trading_level_threshold")
class LevelThreshold {

	@Id
	private int level;

	private BigDecimal minAmount;

	protected LevelThreshold() {
		// for JPA
	}

	int level() {
		return level;
	}

	BigDecimal minAmount() {
		return minAmount;
	}
}
