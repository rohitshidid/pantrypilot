package com.pantrypilot.insights.internal;

import com.pantrypilot.shared.CatalogService;
import com.pantrypilot.shared.QuantityService;
import com.pantrypilot.shared.Unit;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class ShoppingLists {
    record Rule(long ingredientId, String name, Unit unit, BigDecimal minimum) {}
    enum Reason { BELOW_MINIMUM, PREDICTED_RUN_OUT }
    record Item(String name, Unit unit, BigDecimal minimum, BigDecimal available, BigDecimal needed,
                Reason reason, LocalDate runsOutOn) {}

    private final JdbcClient db;
    private final CatalogService catalog;
    private final QuantityService quantities;
    private final HouseholdPantry pantry;
    private final Predictions predictions;
    private final InsightsSettings settings;

    ShoppingLists(JdbcClient db, CatalogService catalog, QuantityService quantities, HouseholdPantry pantry,
                  Predictions predictions, InsightsSettings settings) {
        this.settings = settings;
        this.db = db;
        this.catalog = catalog;
        this.quantities = quantities;
        this.pantry = pantry;
        this.predictions = predictions;
    }

    void set(long household, long user, String name, Unit unit, BigDecimal minimum) {
        pantry.visible(household, user);
        if (name == null || unit == null || minimum == null || minimum.signum() <= 0
                || minimum.compareTo(new BigDecimal("1000000000")) > 0 || minimum.stripTrailingZeros().scale() > 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide an ingredient, unit and positive minimum");
        }
        var ingredient = catalog.resolve(name).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "\"" + name + "\" is not in the catalog"));
        String update = "update insights_threshold set minimum = ?, unit = ? where household_id = ? and ingredient_id = ?";
        if (db.sql(update).params(minimum, unit.name(), household, ingredient.ingredientId()).update() == 0) {
            try {
                db.sql("insert into insights_threshold (household_id, ingredient_id, name, unit, minimum) values (?,?,?,?,?)")
                        .params(household, ingredient.ingredientId(), ingredient.canonicalName(), unit.name(), minimum).update();
            } catch (DuplicateKeyException concurrentInsert) {
                db.sql(update).params(minimum, unit.name(), household, ingredient.ingredientId()).update();
            }
        }
    }

    List<Rule> rules(long household, long user) {
        pantry.visible(household, user);
        return rules(household);
    }

    private List<Rule> rules(long household) {
        return db.sql("select ingredient_id, name, unit, minimum from insights_threshold where household_id = ? order by name")
                .param(household).query((rs, row) -> new Rule(rs.getLong(1), rs.getString(2),
                        Unit.valueOf(rs.getString(3)), rs.getBigDecimal(4))).list();
    }

    /** Items below their minimum, plus items predicted to run out within the household's lead days. */
    List<Item> shopping(long household, long user) {
        var lots = pantry.visible(household, user);
        var rules = rules(household);
        int cover = settings.prediction(household).coverDays();
        Map<Long, Predictions.Forecast> forecasts = new HashMap<>();
        for (var forecast : predictions.forecast(household, user)) forecasts.put(forecast.ingredientId(), forecast);
        List<Item> list = new ArrayList<>();
        Set<Long> listed = new HashSet<>();
        for (Rule rule : rules) {
            listed.add(rule.ingredientId());
            BigDecimal stock = BigDecimal.ZERO;
            boolean complete = true;
            for (var lot : lots) {
                if (!lot.personal() && lot.ingredientId() == rule.ingredientId()) {
                    var converted = quantities.convert(lot.quantity(), lot.unit(), rule.unit(), rule.ingredientId());
                    if (converted.isPresent()) stock = stock.add(converted.get());
                    else complete = false;
                }
            }
            var forecast = Optional.ofNullable(forecasts.get(rule.ingredientId()))
                    .flatMap(f -> predictions.inUnit(f, rule.unit()));
            LocalDate runsOut = forecast.map(Predictions.Forecast::runsOutOn).orElse(null);
            if (stock.compareTo(rule.minimum()) < 0) {
                list.add(new Item(rule.name(), rule.unit(), rule.minimum(), complete ? stock : null,
                        complete ? rule.minimum().subtract(stock) : null, Reason.BELOW_MINIMUM, runsOut));
            } else if (complete && forecast.isPresent() && forecast.get().runsOutSoon()) {
                list.add(predicted(forecast.get(), rule.minimum(), stock, cover));
            }
        }
        for (var forecast : forecasts.values()) {
            if (!listed.contains(forecast.ingredientId()) && forecast.runsOutSoon()) {
                list.add(predicted(forecast, null, forecast.available(), cover));
            }
        }
        return list;
    }

    private static Item predicted(Predictions.Forecast forecast, BigDecimal minimum, BigDecimal stock, int coverDays) {
        BigDecimal cover = forecast.dailyRate().multiply(BigDecimal.valueOf(coverDays));
        BigDecimal needed = cover.subtract(stock).max(BigDecimal.ZERO).setScale(2, RoundingMode.UP).stripTrailingZeros();
        return new Item(forecast.name(), forecast.unit(), minimum, stock, needed, Reason.PREDICTED_RUN_OUT,
                forecast.runsOutOn());
    }

    void remove(long household, long user, String name) {
        pantry.visible(household, user);
        var ingredient = catalog.resolve(name).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "\"" + name + "\" is not in the catalog"));
        db.sql("delete from insights_threshold where household_id=? and ingredient_id=?")
                .params(household, ingredient.ingredientId()).update();
    }
}
