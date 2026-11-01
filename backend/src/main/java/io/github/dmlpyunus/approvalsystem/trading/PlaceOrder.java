package io.github.dmlpyunus.approvalsystem.trading;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * A new order. The system sets its severity level from the amount; the trader has no say in it. The limits on
 * quantity and price keep the amount within the 16 digits it is stored with.
 */
public record PlaceOrder(
		@NotBlank String symbol,
		@NotNull OrderSide side,
		@Min(1) @Max(1_000_000_000) int quantity,
		@NotNull @Positive @Digits(integer = 7, fraction = 2) BigDecimal price) {
}
