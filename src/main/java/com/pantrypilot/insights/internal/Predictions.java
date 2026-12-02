package com.pantrypilot.insights.internal;

import com.pantrypilot.shared.CatalogService;
import com.pantrypilot.shared.QuantityService;
import com.pantrypilot.shared.Unit;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Run-out forecast: shared stock divided by the household's usage rate (see {@link RateModel}). */
@Service
class Predictions {
    record Forecast(long ingredientId, String name, Unit unit, BigDecimal available, BigDecimal dailyRate,
                    BigDecimal daysLeft, LocalDate runsOutOn, boolean runsOutSoon) {}

    private record Use(BigDecimal quantity, Unit unit, Instant at) {}

    private final HouseholdPantry pantry;
    private final ReceiptLots receipts;
    private final CatalogService catalog;
    private final QuantityService quantities;
    private final InsightsSettings settings;

    Predictions(HouseholdPantry pantry, ReceiptLots receipts, CatalogService catalog, QuantityService quantities,
                InsightsSettings settings) {
        this.pantry = pantry;
        this.receipts = receipts;
        this.catalog = catalog;
        this.quantities = quantities;
        this.settings = settings;
    }

    /** Soonest run-out first. */
    List<Forecast> forecast(long household, long user) {
        return forecast(household, user, Instant.now());
    }

    List<Forecast> forecast(long household, long user, Instant now) {
        var lots = pantry.visible(household, user);
        var owners = receipts.observe(household, user, lots);
        var history = pantry.history(household, user);
        var rules = settings.prediction(household);
        Instant start = now.minus(rules.windowDays(), ChronoUnit.DAYS);
        Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, List<Use>> used = new LinkedHashMap<>();
        Instant earliest = now;
        for (var txn : history) {
            if (txn.at().isBefore(start)) continue;
            if (txn.at().isBefore(earliest)) earliest = txn.at();
            if (txn.undoneByTxnId() != null) continue;
            for (var entry : txn.entries()) {
                if (!"CONSUME".equals(entry.type())) continue;
                var lot = owners.get(entry.lotId());
                if (lot == null || lot.owner() != null) continue;
                var match = catalog.resolve(entry.name());
                if (match.isEmpty()) continue;
                long id = match.get().ingredientId();
                names.putIfAbsent(id, match.get().canonicalName());
                used.computeIfAbsent(id, k -> new ArrayList<>()).add(new Use(entry.delta().abs(), entry.unit(), txn.at()));
            }
        }
        BigDecimal days = observedDays(earliest, now, rules.windowDays());
        List<Forecast> forecasts = new ArrayList<>();
        for (var ingredient : used.entrySet()) {
            Unit unit = ingredient.getValue().getFirst().unit();
            forecast(ingredient.getKey(), names.get(ingredient.getKey()), unit, ingredient.getValue(), lots, days, now, rules)
                    .ifPresent(forecasts::add);
        }
        forecasts.sort(Comparator.comparing(Forecast::daysLeft, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Forecast::name));
        return forecasts;
    }

    Optional<Forecast> inUnit(Forecast f, Unit unit) {
        var rate = quantities.convert(f.dailyRate(), f.unit(), unit, f.ingredientId());
        var available = quantities.convert(f.available(), f.unit(), unit, f.ingredientId());
        if (rate.isEmpty() || available.isEmpty()) return Optional.empty();
        return Optional.of(new Forecast(f.ingredientId(), f.name(), unit, available.get(), rate.get(),
                f.daysLeft(), f.runsOutOn(), f.runsOutSoon()));
    }

    private Optional<Forecast> forecast(long id, String name, Unit unit, List<Use> uses,
                                        List<HouseholdPantry.Lot> lots, BigDecimal days, Instant now,
                                        InsightsSettings.Prediction rules) {
        List<RateModel.Use> converted = new ArrayList<>();
        for (var use : uses) {
            var amount = quantities.convert(use.quantity(), use.unit(), unit, id);
            if (amount.isEmpty()) return Optional.empty();
            double daysAgo = Duration.between(use.at(), now).toMinutes() / 1440.0;
            converted.add(new RateModel.Use(daysAgo, amount.get().doubleValue()));
        }
        BigDecimal stock = BigDecimal.ZERO;
        for (var lot : lots) {
            if (lot.personal() || lot.ingredientId() != id) continue;
            var amount = quantities.convert(lot.quantity(), lot.unit(), unit, id);
            if (amount.isEmpty()) return Optional.empty();
            stock = stock.add(amount.get());
        }
        BigDecimal rate = BigDecimal.valueOf(RateModel.dailyRate(converted, days.doubleValue(), rules.windowDays(),
                rules.method())).setScale(4, RoundingMode.HALF_UP);
        if (rate.signum() == 0) return Optional.empty();
        BigDecimal daysLeft = stock.divide(rate, 1, RoundingMode.DOWN);
        LocalDate today = LocalDate.ofInstant(now, ZoneId.systemDefault());
        LocalDate runsOut = today.plusDays(daysLeft.setScale(0, RoundingMode.DOWN).longValue());
        boolean soon = daysLeft.compareTo(BigDecimal.valueOf(rules.leadDays())) < 0;
        return Optional.of(new Forecast(id, name, unit, stock, rate, daysLeft, runsOut, soon));
    }

    /** From the first transaction in the window, at least one day. */
    static BigDecimal observedDays(Instant earliest, Instant now, int windowDays) {
        long hours = Math.max(Duration.between(earliest, now).toHours(), 24);
        return BigDecimal.valueOf(Math.min(hours, windowDays * 24L)).divide(BigDecimal.valueOf(24), 4, RoundingMode.HALF_UP);
    }
}
