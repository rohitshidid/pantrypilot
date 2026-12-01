package com.pantrypilot.shared;

import java.util.Optional;

/** Provided by the core module (Prachiti). Used by the AI and insights modules to check who may see what. */
public interface HouseholdAccess {

    /** True when the user belongs to the household. */
    boolean isMember(long householdId, long userId);

    /** The user's display name, empty when there is no such user. */
    Optional<String> displayName(long userId);
}
