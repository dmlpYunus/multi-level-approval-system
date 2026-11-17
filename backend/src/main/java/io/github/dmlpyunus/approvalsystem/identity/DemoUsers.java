package io.github.dmlpyunus.approvalsystem.identity;

import java.util.List;
import java.util.UUID;

/**
 * Users created for the local demo. They all log in with {@link #PASSWORD}.
 * Approvers are at levels 5 (three of them), 4, 3 and 2.
 */
public final class DemoUsers {

	public static final String PASSWORD = "demo";

	public static final UUID TRADER = UUID.fromString("00000000-0000-0000-0000-000000000001");
	public static final UUID TRADER_2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
	public static final UUID REQUESTER = UUID.fromString("00000000-0000-0000-0000-000000000021");
	public static final UUID REQUESTER_2 = UUID.fromString("00000000-0000-0000-0000-000000000022");
	public static final UUID APPROVER_LEVEL_5 = UUID.fromString("00000000-0000-0000-0000-000000000015");
	public static final UUID APPROVER_LEVEL_5_B = UUID.fromString("00000000-0000-0000-0000-000000000016");
	public static final UUID APPROVER_LEVEL_5_C = UUID.fromString("00000000-0000-0000-0000-000000000017");
	public static final UUID APPROVER_LEVEL_4 = UUID.fromString("00000000-0000-0000-0000-000000000014");
	public static final UUID APPROVER_LEVEL_3 = UUID.fromString("00000000-0000-0000-0000-000000000013");
	public static final UUID APPROVER_LEVEL_2 = UUID.fromString("00000000-0000-0000-0000-000000000012");
	public static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-000000000099");

	/** Every demo user: a database holds any of these ids only if the demo data has run on it. */
	public static final List<UUID> ALL = List.of(TRADER, TRADER_2, REQUESTER, REQUESTER_2, APPROVER_LEVEL_5,
			APPROVER_LEVEL_5_B, APPROVER_LEVEL_5_C, APPROVER_LEVEL_4, APPROVER_LEVEL_3, APPROVER_LEVEL_2, ADMIN);

	private DemoUsers() {
	}
}
