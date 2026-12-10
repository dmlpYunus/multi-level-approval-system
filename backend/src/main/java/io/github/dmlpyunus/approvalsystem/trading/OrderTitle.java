package io.github.dmlpyunus.approvalsystem.trading;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What an order's request is titled, such as {@code GARAN BUY 1000 @ 60.00}, and how to read the facts back out of a
 * title: the title is stored with the request, the audit trail hashes it and the API shows it, so it is never
 * rewritten; a message that is about an order is written from the facts in it, in the language of its reader.
 * Whatever is not a title this module wrote, such as one of the demo history or of an older version, reads as
 * nothing, and is shown as it is.
 */
public record OrderTitle(String symbol, OrderSide side, int quantity, BigDecimal price) {

	private static final Pattern TITLE = Pattern.compile("(\\S+) (BUY|SELL) (\\d+) @ (\\d+\\.\\d{2})");

	/** The title of an order: the symbol, the side, the quantity and the price with its two decimals. */
	String text() {
		return symbol + " " + side + " " + quantity + " @ " + price.setScale(2).toPlainString();
	}

	/** The facts of {@code title}, or nothing when it is not a title of {@link #text()}. */
	public static Optional<OrderTitle> read(String title) {
		Matcher match = TITLE.matcher(title.strip());
		if (!match.matches()) {
			return Optional.empty();
		}
		try {
			return Optional.of(new OrderTitle(match.group(1), OrderSide.valueOf(match.group(2)),
					Integer.parseInt(match.group(3)), new BigDecimal(match.group(4))));
		} catch (NumberFormatException tooLarge) {
			return Optional.empty();
		}
	}

	/** What the order comes to: the quantity at the price. */
	public BigDecimal amount() {
		return price.multiply(BigDecimal.valueOf(quantity));
	}
}
