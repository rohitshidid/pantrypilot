package com.pantrypilot.insights.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Offline evaluation of run-out predictions on simulated households, compared with a naive
 * "same as last time" baseline. Run it with:
 *
 * <pre>./mvnw -q compile && java -cp target/classes com.pantrypilot.insights.internal.PredictionEvaluation</pre>
 */
public final class PredictionEvaluation {
    static final int DAYS = 120;
    static final int FIRST_CHECK = 30;
    static final int RESTOCK_DAYS = 10;

    record Result(String method, int cases, double meanError, double withinOneDay, double withinTwoDays,
                  double tooLate) {}

    /** One simulated ingredient: daily use, stock at the end of each day, restock days, and when its habit changed. */
    record Item(double[] used, double[] stockAfter, List<Integer> restocks, int changeDay) {}

    private PredictionEvaluation() {}

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 42;
        int items = args.length > 1 ? Integer.parseInt(args[1]) : 300;
        int window = InsightsSettings.DEFAULT_WINDOW_DAYS;
        System.out.println(markdown(seed, items, run(seed, items, window, false), run(seed, items, window, true)));
    }

    /** {@code afterChange} keeps only the checks in the window right after an item's habit changed. */
    static List<Result> run(long seed, int items, int windowDays, boolean afterChange) {
        var random = new Random(seed);
        List<Item> simulated = new ArrayList<>();
        for (int i = 0; i < items; i++) simulated.add(simulate(random));
        return List.of(
                score("Average rate (default)", simulated, windowDays, RateModel.Method.AVERAGE, afterChange),
                score("Recent-weighted rate", simulated, windowDays, RateModel.Method.RECENT_WEIGHTED, afterChange),
                score("Same as last time (baseline)", simulated, windowDays, null, afterChange));
    }

    /**
     * Usage happens on about 60% of days with a random amount. Half the items change habit once
     * (the rate halves, or grows by half to double) somewhere between day 40 and day 80.
     */
    static Item simulate(Random random) {
        double rate = 1 + random.nextDouble() * 9;
        int changeDay = random.nextBoolean() ? 40 + random.nextInt(41) : Integer.MAX_VALUE;
        double[] factors = {0.5, 0.67, 1.5, 2};
        double factor = factors[random.nextInt(factors.length)];
        double[] used = new double[DAYS];
        for (int day = 0; day < DAYS; day++) {
            double r = day >= changeDay ? rate * factor : rate;
            used[day] = random.nextDouble() < 0.6 ? r / 0.6 * (0.5 + random.nextDouble()) : 0;
        }
        double[] stockAfter = new double[DAYS];
        List<Integer> restocks = new ArrayList<>(List.of(0));
        double stock = rate * RESTOCK_DAYS;
        for (int day = 0; day < DAYS; day++) {
            if (stock < used[day]) {
                double r = day >= changeDay ? rate * factor : rate;
                stock += r * RESTOCK_DAYS * (0.8 + random.nextDouble() * 0.4);
                restocks.add(day);
            }
            stock -= used[day];
            stockAfter[day] = stock;
        }
        return new Item(used, stockAfter, restocks, changeDay);
    }

    /** {@code method} null means the baseline. */
    static Result score(String name, List<Item> items, int windowDays, RateModel.Method method, boolean afterChange) {
        int cases = 0, withinOne = 0, withinTwo = 0, late = 0;
        double errors = 0;
        for (Item item : items) {
            for (int day = FIRST_CHECK; day < DAYS - 30; day += 2) {
                if (afterChange && (day < item.changeDay() || day >= item.changeDay() + windowDays)) continue;
                double stock = item.stockAfter()[day];
                int actual = actualRunOut(item.used(), day, stock);
                if (actual < 0) continue;
                int predicted = method == null ? baseline(item.restocks(), day) : predict(item.used(), day, stock,
                        windowDays, method);
                int error = Math.abs(predicted - actual);
                cases++;
                errors += error;
                if (error <= 1) withinOne++;
                if (error <= 2) withinTwo++;
                if (predicted > actual) late++;
            }
        }
        return new Result(name, cases, errors / cases, 100.0 * withinOne / cases, 100.0 * withinTwo / cases,
                100.0 * late / cases);
    }

    /** Days until the stock left after {@code day} is used up, or -1 if not within 30 days. */
    static int actualRunOut(double[] used, int day, double stock) {
        double left = stock;
        for (int k = 1; k <= 30 && day + k < used.length; k++) {
            left -= used[day + k];
            if (left < 0) return k;
        }
        return -1;
    }

    static int predict(double[] used, int day, double stock, int windowDays, RateModel.Method method) {
        List<RateModel.Use> uses = new ArrayList<>();
        for (int d = Math.max(0, day - windowDays + 1); d <= day; d++) {
            if (used[d] > 0) uses.add(new RateModel.Use(day - d + 0.5, used[d]));
        }
        double rate = RateModel.dailyRate(uses, day + 1, windowDays, method);
        double daysLeft = RateModel.daysLeft(stock, rate);
        return daysLeft > 60 ? 61 : (int) Math.floor(daysLeft) + 1;
    }

    /** The last restock lasts as long as the one before it did. */
    static int baseline(List<Integer> restocks, int day) {
        int last = 0, previous = -1;
        for (int r : restocks) {
            if (r > day) break;
            previous = last;
            last = r;
        }
        int cycle = previous < 0 || previous == last ? 7 : last - previous;
        return Math.max(1, cycle - (day - last));
    }

    static String markdown(long seed, int items, List<Result> all, List<Result> afterChange) {
        var out = new StringBuilder();
        out.append("# Run-out prediction evaluation\n\n")
                .append(String.format(Locale.US, "%d simulated ingredients, %d days each, seed %d. Half change habit "
                        + "once between day 40 and 80. Checked every second day from day %d against the day the stock "
                        + "actually ran out.%n%n## All checks%n%n", items, DAYS, seed, FIRST_CHECK));
        table(out, all);
        out.append(String.format(Locale.US, "%n## The %d days after a habit change%n%n", InsightsSettings.DEFAULT_WINDOW_DAYS));
        table(out, afterChange);
        return out.toString();
    }

    private static void table(StringBuilder out, List<Result> results) {
        out.append("| Method | Checks | Mean error (days) | Within 1 day | Within 2 days | Predicted too late |\n")
                .append("|---|---|---|---|---|---|\n");
        for (Result r : results) {
            out.append(String.format(Locale.US, "| %s | %d | %.2f | %.1f%% | %.1f%% | %.1f%% |%n", r.method(), r.cases(),
                    r.meanError(), r.withinOneDay(), r.withinTwoDays(), r.tooLate()));
        }
    }
}
