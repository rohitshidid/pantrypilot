package com.pantrypilot.core.internal.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pantrypilot.shared.Unit;
import java.math.BigDecimal;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import java.math.RoundingMode;
import net.jqwik.api.constraints.BigRange;
import net.jqwik.api.constraints.Scale;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/** Property tests: count, grams and millilitres must agree for any quantity and any ingredient weights. */
class UnitConversionProperties {

    static final long ID = 7;

    static IngredientCatalog catalog(BigDecimal gramsEach, BigDecimal gramsPerMl) {
        var ingredient = new Ingredient(Ingredient.SHARED, "testfood", IngredientKind.INGREDIENT, gramsEach, gramsPerMl,
                StorageLocation.PANTRY, null, null, null);
        ReflectionTestUtils.setField(ingredient, "id", ID);
        var ingredients = mock(IngredientRepository.class);
        var aliases = mock(IngredientAliasRepository.class);
        when(ingredients.findByHouseholdIdOrderById(Ingredient.SHARED)).thenReturn(List.of(ingredient));
        when(aliases.findAll()).thenReturn(List.of());
        return new IngredientCatalog(ingredients, aliases, mock(TransactionTemplate.class));
    }

    @Provide
    Arbitrary<BigDecimal> weight() {
        return Arbitraries.bigDecimals().between(new BigDecimal("0.5"), new BigDecimal("2000")).ofScale(1);
    }

    @Provide
    Arbitrary<Unit> unit() {
        return Arbitraries.of(Unit.class);
    }

    @Property
    void aRoundTripReturnsTheSameQuantityWithinRounding(
            @ForAll @Scale(3) @BigRange(min = "0.001", max = "100000") BigDecimal quantity,
            @ForAll("unit") Unit from, @ForAll("unit") Unit to,
            @ForAll("weight") BigDecimal gramsEach, @ForAll("weight") BigDecimal gramsPerMl) {
        var catalog = catalog(gramsEach, gramsPerMl);
        BigDecimal there = catalog.convert(quantity, from, to, ID).orElseThrow();
        BigDecimal back = catalog.convert(there, to, from, ID).orElseThrow();
        // Results in COUNT or ML are rounded to 3 decimals. The middle value's rounding is scaled by
        // grams(to) / grams(from) on the way back, and the final value may be rounded once more.
        BigDecimal scale = grams(to, gramsEach, gramsPerMl).divide(grams(from, gramsEach, gramsPerMl), 10, RoundingMode.HALF_UP);
        BigDecimal tolerance = from == to ? BigDecimal.ZERO : new BigDecimal("0.0005").multiply(scale).add(from == Unit.G ? BigDecimal.ZERO : new BigDecimal("0.0005")).add(new BigDecimal("0.0000001"));
        assertThat(back.subtract(quantity).abs()).isLessThanOrEqualTo(tolerance);
    }

    static BigDecimal grams(Unit unit, BigDecimal gramsEach, BigDecimal gramsPerMl) {
        return switch (unit) {
            case G -> BigDecimal.ONE;
            case COUNT -> gramsEach;
            case ML -> gramsPerMl;
        };
    }

    @Property
    void convertingIsMonotonic(@ForAll @BigRange(min = "0", max = "100000") BigDecimal a,
                               @ForAll @BigRange(min = "0", max = "100000") BigDecimal b,
                               @ForAll("unit") Unit from, @ForAll("unit") Unit to,
                               @ForAll("weight") BigDecimal gramsEach, @ForAll("weight") BigDecimal gramsPerMl) {
        var catalog = catalog(gramsEach, gramsPerMl);
        BigDecimal small = a.min(b);
        BigDecimal large = a.max(b);
        assertThat(catalog.convert(small, from, to, ID).orElseThrow())
                .isLessThanOrEqualTo(catalog.convert(large, from, to, ID).orElseThrow());
    }

    @Property
    void aMissingWeightNeverInventsAnAnswer(@ForAll @Scale(3) @BigRange(min = "0.001", max = "1000") BigDecimal quantity) {
        var catalog = catalog(null, null);
        assertThat(catalog.convert(quantity, Unit.COUNT, Unit.G, ID)).isEmpty();
        assertThat(catalog.convert(quantity, Unit.ML, Unit.COUNT, ID)).isEmpty();
        assertThat(catalog.convert(quantity, Unit.G, Unit.G, ID)).contains(quantity);
    }

    @Property
    void unknownIngredientsAreNotConverted(@ForAll("unit") Unit from, @ForAll("unit") Unit to) {
        var catalog = catalog(BigDecimal.TEN, BigDecimal.ONE);
        var result = catalog.convert(BigDecimal.ONE, from, to, ID + 1);
        if (from == to) assertThat(result).contains(BigDecimal.ONE);
        else assertThat(result).isEmpty();
    }
}
