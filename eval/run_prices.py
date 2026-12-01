"""Price-estimate evaluation from the proposal (Section 11): estimates within +/-20% for 80% of dishes.

Fill in actual_price (one serving, before tax and tip), restaurant and source_url in menu-prices.csv
from current menus, then run against a server (sign-in off):
    python3 eval/run_prices.py [http://localhost:8080]
Rows without an actual price are estimated and listed but not scored. Writes results/prices.md.
"""
import csv
import json
import os
import sys
import time
import urllib.parse
import urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"
HERE = os.path.dirname(os.path.abspath(__file__))


def estimate(dish, city):
    query = urllib.parse.urlencode({"dish": dish, "city": city, "servings": 1, "userId": 1})
    with urllib.request.urlopen(f"{BASE}/api/ai/price-estimate?{query}", timeout=120) as resp:
        return json.load(resp)


def main():
    rows = list(csv.DictReader(open(os.path.join(HERE, "menu-prices.csv"))))
    lines = ["| Dish | Estimate | Basis | Samples | Actual | Error | Within 20% |", "|---|---|---|---|---|---|---|"]
    scored = hits = 0
    for row in rows:
        e = estimate(row["dish"], row["city"])
        est = float(e["pricePerServing"])
        actual = float(row["actual_price"]) if row["actual_price"].strip() else None
        if actual:
            error = (est - actual) / actual
            ok = abs(error) <= 0.20
            scored += 1
            hits += ok
            cells = [f"${actual:.2f}", f"{error:+.0%}", "yes" if ok else "no"]
        else:
            cells = ["-", "-", "-"]
        lines.append(f"| {row['dish']} | ${est:.2f} | {e.get('basis')} | {e.get('sampleCount', '')} | " + " | ".join(cells) + " |")
        print(row["dish"], est, e.get("basis"), actual, flush=True)
    summary = (f"{hits} of {scored} dishes within 20% ({hits / scored:.0%}); target 80%."
               if scored else "No actual prices filled in yet, so nothing is scored.")
    out = ["# Price-estimate evaluation", "", f"Run {time.strftime('%Y-%m-%d')} against `{BASE}`. {summary}", ""] + lines
    os.makedirs(os.path.join(HERE, "results"), exist_ok=True)
    open(os.path.join(HERE, "results", "prices.md"), "w").write("\n".join(out) + "\n")


if __name__ == "__main__":
    main()
