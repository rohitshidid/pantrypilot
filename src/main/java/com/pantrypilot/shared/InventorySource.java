package com.pantrypilot.shared;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Provided by the core module (Prachiti). Used by the insights module (Vishvak).
 *
 * <p>Lot-level stock and the change history of one household, as one member is
 * allowed to see them. Both methods check membership first and leave out other
 * members' private items, exactly like the core REST API does.
 */
public interface InventorySource {

    /** One purchase still in stock. {@code personal} is true when it is private to the viewer. */
    record PantryLot(long lotId, long ingredientId, String name, BigDecimal quantity, Unit unit,
            BigDecimal unitPrice, boolean personal) {
    }

    /** One line of a change; {@code type} is the ledger entry type (STOCK_IN, CONSUME, DISCARD, ...). */
    record ChangeLine(long lotId, String name, String type, BigDecimal delta, Unit unit) {
    }

    /** One confirmed change; {@code kind} is the transaction kind, {@code undoneByTxnId} is null unless undone. */
    record Change(long id, long userId, String kind, String dishName, Integer servings, Instant at,
            Long undoneByTxnId, List<ChangeLine> entries) {
    }

    /** @throws NotAHouseholdMemberException if the user is not in the household */
    List<PantryLot> lots(long householdId, long userId);

    /**
     * Newest first, at most {@code limit} changes (capped at 200).
     *
     * @throws NotAHouseholdMemberException if the user is not in the household
     */
    List<Change> history(long householdId, long userId, int limit);
}
