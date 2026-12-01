package com.pantrypilot.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pantrypilot.core.internal.household.HouseholdService;
import com.pantrypilot.core.internal.inventory.InventoryService;
import com.pantrypilot.core.internal.inventory.InventoryWriter.InLine;
import com.pantrypilot.shared.CatalogService;
import com.pantrypilot.shared.InventorySource;
import com.pantrypilot.shared.NotAHouseholdMemberException;
import com.pantrypilot.shared.Unit;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** The shared contract insights now reads lots and history through, instead of calling core over HTTP. */
@SpringBootTest
class InventorySourceTest {

    @Autowired InventorySource source;
    @Autowired InventoryService inventory;
    @Autowired HouseholdService households;
    @Autowired CatalogService catalog;

    @Test
    void membersSeeSharedLotsAndTheirOwnPrivateOnes() {
        long admin = households.register("Admin", UUID.randomUUID() + "@example.org").id();
        var home = households.createHousehold("Source test", admin);
        long member = households.register("Member", UUID.randomUUID() + "@example.org").id();
        households.join(home.inviteCode(), member);
        long rice = catalog.resolve("rice").orElseThrow().ingredientId();
        long cheese = catalog.resolve("cheese").orElseThrow().ingredientId();
        inventory.stockIn(home.id(), admin, List.of(
                new InLine(rice, new BigDecimal("500"), Unit.G, new BigDecimal("0.01"), null, null, false),
                new InLine(cheese, BigDecimal.ONE, Unit.COUNT, null, null, null, true)));

        assertThat(source.lots(home.id(), admin)).extracting(InventorySource.PantryLot::ingredientId)
                .containsExactlyInAnyOrder(rice, cheese);
        assertThat(source.lots(home.id(), member)).extracting(InventorySource.PantryLot::ingredientId)
                .containsExactly(rice);

        var change = source.history(home.id(), admin, 10).get(0);
        assertThat(change.kind()).isEqualTo("MANUAL_IN");
        assertThat(change.entries()).extracting(InventorySource.ChangeLine::type).containsOnly("STOCK_IN");
        assertThat(source.history(home.id(), member, 10)).allSatisfy(c ->
                assertThat(c.entries()).extracting(InventorySource.ChangeLine::name).doesNotContain("cheese"));
    }

    @Test
    void outsidersGetTheSharedException() {
        long admin = households.register("Owner", UUID.randomUUID() + "@example.org").id();
        long outsider = households.register("Outsider", UUID.randomUUID() + "@example.org").id();
        long home = households.createHousehold("Closed", admin).id();
        assertThatThrownBy(() -> source.lots(home, outsider)).isInstanceOf(NotAHouseholdMemberException.class);
        assertThatThrownBy(() -> source.history(home, outsider, 5)).isInstanceOf(NotAHouseholdMemberException.class);
    }
}
