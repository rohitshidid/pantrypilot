package com.pantrypilot.core.internal.household;

import com.pantrypilot.shared.HouseholdAccess;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The core side of {@link HouseholdAccess}. */
@Component
@Transactional(readOnly = true)
public class MembershipCheck implements HouseholdAccess {

    private final MembershipRepository memberships;
    private final AppUserRepository users;

    public MembershipCheck(MembershipRepository memberships, AppUserRepository users) {
        this.memberships = memberships;
        this.users = users;
    }

    @Override
    public boolean isMember(long householdId, long userId) {
        return memberships.findByHouseholdIdAndUserId(householdId, userId).isPresent();
    }

    @Override
    public Optional<String> displayName(long userId) {
        return users.findById(userId).map(AppUser::getDisplayName);
    }
}
