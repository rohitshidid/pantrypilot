package com.pantrypilot.shared;

/** Thrown by a shared interface when the user may not see the household. */
public class NotAHouseholdMemberException extends RuntimeException {

    public NotAHouseholdMemberException(String message) {
        super(message);
    }
}
