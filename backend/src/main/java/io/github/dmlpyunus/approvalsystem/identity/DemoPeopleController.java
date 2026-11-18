package io.github.dmlpyunus.approvalsystem.identity;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The people the login page offers one click away. Open to everyone, as the login page asks before anyone has logged
 * in, so it exists only with the demo data: without it the path is not mapped and answers 404. It gives a name, a role
 * and an approver's level, and no id, e-mail or phone.
 */
@Tag(name = "Demo", description = "What the login page shows while the demo data is on")
@RestController
@RequestMapping("/api/demo/users")
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class DemoPeopleController {

	private final AppUserRepository users;

	DemoPeopleController(AppUserRepository users) {
		this.users = users;
	}

	/**
	 * The active users by role (trader, requester, approver, admin), the approvers by level from high to low, then by
	 * display name in the order of the Turkish alphabet and by username where the names are alike.
	 */
	@Operation(summary = "The people one click away on the login page",
			description = "Open to everyone, also before login, and it exists only with the demo data: without it the "
					+ "answer is 404. Active users only, with no id, e-mail or phone. Ordered by role (trader, "
					+ "requester, approver, admin), approvers by level from high to low, then by name. The level is "
					+ "null for everyone but an approver.")
	@GetMapping
	@Transactional(readOnly = true)
	List<DemoPerson> people() {
		Collator turkish = Collator.getInstance(Locale.forLanguageTag("tr"));
		return users.findAll().stream()
			.filter(AppUser::active)
			.sorted(Comparator.comparing(AppUser::role)
				.thenComparing(Comparator.comparing(DemoPeopleController::level).reversed())
				.thenComparing(AppUser::displayName, turkish)
				.thenComparing(AppUser::username))
			.map(user -> new DemoPerson(user.username(), user.displayName(), user.role(),
					user.role() == Role.APPROVER ? user.approvalLevel() : null))
			.toList();
	}

	private static int level(AppUser user) {
		return user.role() == Role.APPROVER && user.approvalLevel() != null ? user.approvalLevel() : 0;
	}

	record DemoPerson(String username, String displayName, Role role, Integer level) {
	}
}
