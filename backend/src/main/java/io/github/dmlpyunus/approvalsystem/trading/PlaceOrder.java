package io.github.dmlpyunus.approvalsystem.trading;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/** A new order. The system sets its severity level from the amount; the trader has no say in it. */
public record PlaceOrder(
		@NotBlank String symbol,
		@NotNull OrderSide side,
		@Min(1) int quantity,
		@NotNull @Positive @Digits(integer = 16, fraction = 2) BigDecimal price) {
}
