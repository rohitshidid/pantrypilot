package com.pantrypilot.insights.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

class PredictionEvaluationTest {

    @Test
    void averageRateIsTotalOverObservedDays() {
        var uses = List.of(new RateModel.Use(0.5, 30), new RateModel.Use(5, 40), new RateModel.Use(20, 999));
        assertThat(RateModel.dailyRate(uses, 30, 14, RateModel.Method.AVERAGE)).isCloseTo(5.0, within(1e-9));
        assertThat(RateModel.dailyRate(uses, 0.2, 14, RateModel.Method.AVERAGE)).isCloseTo(30.0, within(1e-9));
    }

    @Test
    void steadyUseGivesTheSameRateEitherWay() {
        var uses = new java.util.ArrayList<RateModel.Use>();
        for (int day = 0; day < 1400; day++) uses.add(new RateModel.Use((day + 0.5) / 100.0, 0.1));
        double average = RateModel.dailyRate(uses, 14, 14, RateModel.Method.AVERAGE);
        double weighted = RateModel.dailyRate(uses, 14, 14, RateModel.Method.RECENT_WEIGHTED);
        assertThat(average).isCloseTo(10.0, within(1e-6));
        assertThat(weighted).isCloseTo(10.0, within(0.05));
    }

    @Test
    void recentWeightingFollowsAHabitChangeFaster() {
        var uses = new java.util.ArrayList<RateModel.Use>();
        for (int day = 0; day < 14; day++) uses.add(new RateModel.Use(day + 0.5, day < 3 ? 20 : 5));
        double average = RateModel.dailyRate(uses, 14, 14, RateModel.Method.AVERAGE);
        double weighted = RateModel.dailyRate(uses, 14, 14, RateModel.Method.RECENT_WEIGHTED);
        assertThat(weighted).isGreaterThan(average);
        assertThat(RateModel.daysLeft(10, 0)).isInfinite();
    }

    @Test
    void bothRateModelsBeatTheSameAsLastTimeBaseline() {
        var results = PredictionEvaluation.run(42, 120, 14, false);
        var average = results.get(0);
        var weighted = results.get(1);
        var baseline = results.get(2);
        assertThat(average.cases()).isEqualTo(baseline.cases()).isPositive();
        assertThat(average.meanError()).isLessThan(baseline.meanError());
        assertThat(weighted.meanError()).isLessThan(baseline.meanError());
        assertThat(average.withinTwoDays()).isGreaterThan(baseline.withinTwoDays());
    }

    @Test
    void theEvaluationIsRepeatableAndPrintsBothTables() {
        assertThat(PredictionEvaluation.run(7, 40, 14, true)).isEqualTo(PredictionEvaluation.run(7, 40, 14, true));
        String report = PredictionEvaluation.markdown(7, 40, PredictionEvaluation.run(7, 40, 14, false),
                PredictionEvaluation.run(7, 40, 14, true));
        assertThat(report).contains("## All checks").contains("after a habit change").contains("Same as last time");
    }

    @Test
    void baselineAssumesTheLastCycleRepeats() {
        assertThat(PredictionEvaluation.baseline(List.of(0, 10, 20), 23)).isEqualTo(7);
        assertThat(PredictionEvaluation.baseline(List.of(0), 3)).isEqualTo(4);
        assertThat(PredictionEvaluation.baseline(List.of(0, 5), 30)).isEqualTo(1);
    }
}
