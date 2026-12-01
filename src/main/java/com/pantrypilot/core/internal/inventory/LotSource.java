package com.pantrypilot.core.internal.inventory;

import com.pantrypilot.core.internal.CoreException;
import com.pantrypilot.shared.InventorySource;
import com.pantrypilot.shared.NotAHouseholdMemberException;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** The core side of {@link InventorySource}: the same views the REST API serves, in shared types. */
@Component
public class LotSource implements InventorySource {

    private final InventoryService inventory;

    public LotSource(InventoryService inventory) {
        this.inventory = inventory;
    }

    @Override
    public List<PantryLot> lots(long householdId, long userId) {
        return membersOnly(() -> inventory.pantry(householdId, userId)).stream()
                .map(l -> new PantryLot(l.lotId(), l.ingredientId(), l.name(), l.quantity(), l.unit(),
                        l.unitPrice(), l.personal()))
                .toList();
    }

    @Override
    public List<Change> history(long householdId, long userId, int limit) {
        return membersOnly(() -> inventory.history(householdId, userId, limit)).stream()
                .map(t -> new Change(t.id(), t.userId(), t.kind().name(), t.dishName(), t.servings(), t.at(),
                        t.undoneByTxnId(), t.entries().stream()
                                .map(e -> new ChangeLine(e.lotId(), e.name(), e.type().name(), e.delta(), e.unit()))
                                .toList()))
                .toList();
    }

    private static <T> T membersOnly(Supplier<T> read) {
        try {
            return read.get();
        } catch (CoreException e) {
            if (e.kind() == CoreException.Kind.FORBIDDEN || e.kind() == CoreException.Kind.NOT_FOUND) {
                throw new NotAHouseholdMemberException(e.getMessage());
            }
            throw e;
        }
    }
}
