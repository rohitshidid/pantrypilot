# Run-out prediction evaluation

300 simulated ingredients, 120 days each, seed 42. Half change habit once between day 40 and 80. Checked every second day from day 30 against the day the stock actually ran out.

## All checks

| Method | Checks | Mean error (days) | Within 1 day | Within 2 days | Predicted too late |
|---|---|---|---|---|---|
| Average rate (default) | 9000 | 2.09 | 51.9% | 70.4% | 39.2% |
| Recent-weighted rate | 9000 | 2.35 | 49.3% | 67.6% | 40.7% |
| Same as last time (baseline) | 9000 | 3.23 | 32.8% | 49.8% | 36.9% |

## The 14 days after a habit change

| Method | Checks | Mean error (days) | Within 1 day | Within 2 days | Predicted too late |
|---|---|---|---|---|---|
| Average rate (default) | 1067 | 2.80 | 42.5% | 60.0% | 38.3% |
| Recent-weighted rate | 1067 | 2.86 | 43.5% | 61.1% | 41.3% |
| Same as last time (baseline) | 1067 | 4.09 | 26.5% | 42.5% | 31.7% |

