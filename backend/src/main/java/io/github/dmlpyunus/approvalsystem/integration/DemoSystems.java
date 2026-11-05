package io.github.dmlpyunus.approvalsystem.integration;

import java.util.List;
import java.util.UUID;

/**
 * Systems created for the local demo: an announcement system, whose requests are mass announcements, and an online
 * shop, whose requests are price changes. Their keys are public, so the systems exist only beside the demo data.
 */
public final class DemoSystems {

	public static final UUID ANNOUNCEMENTS = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
	public static final UUID PRICE_CHANGES = UUID.fromString("00000000-0000-0000-0000-0000000000a2");

	public static final String ANNOUNCEMENTS_KEY = "mlas_demo_announcements_not_a_secret";
	public static final String PRICE_CHANGES_KEY = "mlas_demo_price_changes_not_a_secret";

	/**
	 * Every demo system: the ones that {@code DemoSystemSeeder} creates, with the keys above. A database holds any of
	 * these ids only if the demo data has run on it, and while it is on they stay as shipped.
	 */
	public static final List<UUID> ALL = List.of(ANNOUNCEMENTS, PRICE_CHANGES);

	private DemoSystems() {
	}
}
