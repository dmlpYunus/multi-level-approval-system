package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
class UserDirectory implements UserLookup {

	private final AppUserRepository users;

	UserDirectory(AppUserRepository users) {
		this.users = users;
	}

	@Override
	public Optional<UserSummary> find(UUID id) {
		return users.findById(id).map(UserSummary::of);
	}

	@Override
	public Optional<UserSummary> activeByUsername(String username) {
		return users.findByUsername(username).filter(AppUser::active).map(UserSummary::of);
	}

	@Override
	public List<UserSummary> all() {
		return users.findAll().stream().map(UserSummary::of).sorted(Comparator.comparing(UserSummary::displayName)).toList();
	}
}
