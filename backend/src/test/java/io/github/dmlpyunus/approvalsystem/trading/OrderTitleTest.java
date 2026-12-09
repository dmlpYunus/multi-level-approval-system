package io.github.dmlpyunus.approvalsystem.trading;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

/** The title an order's request is given, and its facts read back from it. */
class OrderTitleTest {

	@Test
	void aTitleReadsBackToTheFactsItWasWrittenFrom() {
		OrderTitle order = new OrderTitle("GARAN", OrderSide.SELL, 1000, new BigDecimal("60.5").setScale(2));

		assertThat(order.text()).isEqualTo("GARAN SELL 1000 @ 60.50");
		assertThat(OrderTitle.read(order.text())).contains(order);
		assertThat(order.amount()).isEqualByComparingTo("60500");
	}

	@Test
	void whatIsNotATitleOfAnOrderReadsAsNothing() {
		assertThat(OrderTitle.read("AKBNK 100 adet alış")).isEmpty();
		assertThat(OrderTitle.read("GARAN BUY 1000 @ 60")).isEmpty();
		assertThat(OrderTitle.read("GARAN BUY 99999999999 @ 60.00")).isEmpty();
		assertThat(OrderTitle.read("")).isEmpty();
	}
}
