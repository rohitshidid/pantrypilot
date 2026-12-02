package com.pantrypilot.insights.internal;

import java.util.List;

/** Usage-rate math shared by {@link Predictions} and {@link PredictionEvaluation}. */
final class RateModel {
    private RateModel() {}

    enum Method {
        AVERAGE,
        // weight halves every quarter of the window
        RECENT_WEIGHTED
    }

    record Use(double daysAgo, double quantity) {}

    static double dailyRate(List<Use> uses, double observedDays, int windowDays, Method method) {
        double days = Math.max(1, Math.min(observedDays, windowDays));
        if (method == Method.AVERAGE) {
            double total = 0;
            for (Use use : uses) if (use.daysAgo() <= days) total += use.quantity();
            return total / days;
        }
        double halfLife = windowDays / 4.0;
        double decay = Math.log(2) / halfLife;
        double weighted = 0;
        for (Use use : uses) {
            if (use.daysAgo() <= days) weighted += use.quantity() * Math.exp(-decay * Math.max(0, use.daysAgo()));
        }
        // integral of the decay over the observed days
        double weightOfHistory = (1 - Math.exp(-decay * days)) / decay;
        return weighted / weightOfHistory;
    }

    static double daysLeft(double stock, double rate) {
        return rate <= 0 ? Double.POSITIVE_INFINITY : stock / rate;
    }
}
