package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.integration.SystemAdministration.AddedSystem;
import io.github.dmlpyunus.approvalsystem.integration.SystemAdministration.RenewedKey;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Everything here is for admins. */
@Tag(name = "System administration", description = "Admins connect, change, renew the key of, close and reopen the "
		+ "systems that send requests to the gate. A refusal is a 409 whose problem detail names its reason: "
		+ "CODE_TAKEN, or DEMO_DATA for a system of the demo itself; and a webhook address that is a private one is a "
		+ "400 whose reason is WEBHOOK_PRIVATE. Connecting a system, renewing a key and opening a "
		+ "closed system again ask for the admin's one-time code in the X-One-Time-Code header: a code that is not "
		+ "accepted is a 403 or a 429 whose problem detail names it as its violation, CODE_REFUSED, CODE_USED or "
		+ "CODE_LOCKED, which says in lockedUntil when code entry opens again.")
@RestController
@RequestMapping("/api/admin/systems")
@PreAuthorize("hasRole('ADMIN')")
class SystemAdminController {

	private final SystemAdministration administration;

	SystemAdminController(SystemAdministration administration) {
		this.administration = administration;
	}

	@Operation(summary = "Admin: every connected system, by name",
			description = "Closed systems too. Each has the details an admin keeps (name, request type in Turkish and "
					+ "in English, code, webhook address), active, which says whether the system is open, when it "
					+ "was connected, and demo, which says whether the system is one of the demo itself, to stay "
					+ "as shipped while the demo data is on. No key, no hash of one and no secret is in it.")
	@GetMapping
	List<SystemAdminView> adminSystems() {
		return administration.all();
	}

	@Operation(summary = "Admin: connect a system",
			description = "The name (at most 60 characters, not only spaces), the request type in Turkish, in English "
					+ "or both (at most 60 characters each; a blank one counts as not given) and the code "
					+ "(2 to 40 characters: lower-case letters, digits and hyphens, the first a letter) are needed "
					+ "(400 otherwise), and the code trade-order is reserved (400). The webhook address is optional: "
					+ "an http or https address with a host, and without a user name or a password, which would never "
					+ "be sent (400 otherwise). Unless WEBHOOK_ALLOW_PRIVATE allows it, a host that is localhost or a "
					+ "loopback, private, link-local or multicast IP address is refused: 400 with the reason "
					+ "WEBHOOK_PRIVATE; a name that resolves to one is refused when the webhook is sent. A code that "
					+ "is taken, "
					+ "also by a closed system, is a 409, also when two admins add it at the same moment. The answer "
					+ "holds the system, its key (mlas_...) and its webhook secret (whsec_...): the only time either "
					+ "is shown. The gate keeps the hash of the key and the secret sealed, and the audit trail never "
					+ "holds either. The change goes into the audit trail with the values the system began with. "
					+ CodeVerifier.HEADER_DESCRIPTION + " A code that is accepted is used up even when the system is then "
					+ "refused: a 409 because the same code was taken at the same moment.")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	AddedSystem connect(@AuthenticationPrincipal Jwt caller, @Valid @RequestBody NewSystem body,
			@Parameter(description = "The admin's one-time code")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String oneTimeCode) {
		return administration.add(adminOf(caller), body, oneTimeCode);
	}

	@Operation(summary = "Admin: change a system's name, its request type's names or its webhook address",
			description = "Gives the system a new name, a request type name in Turkish and in English, and a webhook "
					+ "address, within the limits of connecting one (400, and WEBHOOK_PRIVATE for a private address). "
					+ "A request type name that is left out is "
					+ "taken away, as long as the other is given; a webhook address that is left out takes the "
					+ "system's webhook away. The code never changes: a body that says otherwise is not read for "
					+ "it. With the demo data on, the systems of the demo itself stay as shipped (409), the systems "
					+ "an admin adds do not. A system that is not there is not found (404). The change goes into "
					+ "the audit trail with its values before and after; saving what the system has already "
					+ "records nothing.")
	@PutMapping("/{id}")
	SystemAdminView changeSystem(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody SystemChange body) {
		return administration.change(adminOf(caller), id, body);
	}

	@Operation(summary = "Admin: give a system a new key",
			description = "Gives the system a new key and a new webhook secret together. They are in this answer, the "
					+ "only time they are shown. The old key is refused from this moment on every call, and a webhook "
					+ "that is delivered from now on is signed with the new secret. The code and the requests of the "
					+ "system stay as they are. A closed system can be given a new key too, and it is refused until "
					+ "the system is opened again. With the demo data on, the systems of the demo itself stay as "
					+ "shipped (409), and a system that is not there is not found (404). The change goes into the "
					+ "audit trail, without the key, its hash or the secret. " + CodeVerifier.HEADER_DESCRIPTION)
	@PostMapping("/{id}/renew-key")
	RenewedKey renewKey(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Parameter(description = "The admin's one-time code")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String oneTimeCode) {
		return administration.renewKey(adminOf(caller), id, oneTimeCode);
	}

	@Operation(summary = "Admin: close a system",
			description = "The system's key is refused on every call from now on: it can send no request, ask after "
					+ "none and cancel none. Its requests that wait go on, and their outcomes still reach its webhook. "
					+ "It keeps its code: no other system gets it. Closing a system that is closed already changes "
					+ "nothing. With the demo data on, the systems of the demo itself stay as shipped (409), and a "
					+ "system that is not there is not found (404). The change goes into the audit trail.")
	@PostMapping("/{id}/close")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void closeSystem(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		administration.close(adminOf(caller), id);
	}

	@Operation(summary = "Admin: open a system again",
			description = "The system's key, the one it has, is accepted again, and the system goes on with the same "
					+ "code. Opening a system that is open already changes nothing, and asks for no code: a code sent "
					+ "with it is not checked, so it is neither used up nor counted (one of more than 32 characters is "
					+ "a 400 all the same). With the demo data on, the systems of the demo itself stay as shipped "
					+ "(409), and a system that is not there is not found (404). The change goes into the audit trail, "
					+ "and the other admins are told of it. " + CodeVerifier.HEADER_DESCRIPTION)
	@PostMapping("/{id}/reopen")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void reopenSystem(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Parameter(description = "The admin's one-time code")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String oneTimeCode) {
		administration.reopen(adminOf(caller), id, oneTimeCode);
	}

	private static UUID adminOf(Jwt caller) {
		return UUID.fromString(caller.getSubject());
	}
}
