package com.pantrypilot.insights.internal;

import com.pantrypilot.shared.InventorySource;
import com.pantrypilot.shared.NotAHouseholdMemberException;
import com.pantrypilot.shared.Unit;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Core's membership-checked lots and ledger, read through the shared {@link InventorySource} contract. */
@Component
class HouseholdPantry {
    record Lot(long lotId, long ingredientId, String name, BigDecimal quantity, Unit unit,
               BigDecimal unitPrice, boolean personal) {}

    private static final int HISTORY_LIMIT = 200;

    private final InventorySource source;

    HouseholdPantry(InventorySource source) {
        this.source = source;
    }

    List<Lot> visible(long household, long user) {
        return membersOnly(() -> source.lots(household, user)).stream()
                .map(l -> new Lot(l.lotId(), l.ingredientId(), l.name(), l.quantity(), l.unit(),
                        l.unitPrice(), l.personal()))
                .toList();
    }

    List<Analytics.Transaction> history(long household, long user) {
        return membersOnly(() -> source.history(household, user, HISTORY_LIMIT)).stream()
                .map(t -> new Analytics.Transaction(t.id(), t.userId(), t.kind(), t.dishName(), t.servings(),
                        t.at(), t.undoneByTxnId(), t.entries().stream()
                                .map(e -> new Analytics.Entry(e.lotId(), e.name(), e.type(), e.delta(), e.unit()))
                                .toList()))
                .toList();
    }

    private static <T> T membersOnly(Supplier<T> read) {
        try {
            return read.get();
        } catch (NotAHouseholdMemberException e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Household membership required");
        }
    }
}
