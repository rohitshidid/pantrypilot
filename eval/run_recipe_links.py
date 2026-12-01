"""Recipe-link evaluation from the proposal (Section 11).

Sends every link in recipe-links.csv to a running PantryPilot server, waits for the proposal and
compares the ingredients it matched against the hand labels. Writes results/recipe-links.md.

Run the server first (sign-in off keeps the script simple):
    java -jar target/pantrypilot-0.1.0-SNAPSHOT.jar --pantrypilot.auth.enabled=false
then:
    python3 eval/run_recipe_links.py [http://localhost:8080]
"""
import csv
import json
import os
import sys
import time
import urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"
HERE = os.path.dirname(os.path.abspath(__file__))


def call(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.load(resp)


def run(url, catalog):
    started = time.time()
    job = call("POST", "/api/ai/recipe-links", {"url": url, "householdId": 1, "userId": 1})
    while True:
        job = call("GET", f"/api/ai/jobs/{job['id']}?userId=1")
        if job["status"] in ("SUCCEEDED", "FAILED"):
            break
        if time.time() - started > 600:
            return set(), 0, time.time() - started, "timed out"
        time.sleep(1)
    seconds = time.time() - started
    if job["status"] == "FAILED":
        return set(), 0, seconds, job.get("error") or "failed"
    lines = job["result"]["proposal"]["lines"]
    found = {catalog[line["ingredientId"]] for line in lines if line.get("ingredientId") in catalog}
    return found, len(lines), seconds, ""


def score(expected, found):
    tp = len(expected & found)
    precision = tp / len(found) if found else 0.0
    recall = tp / len(expected) if expected else 0.0
    f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
    return tp, precision, recall, f1


def main():
    catalog = {item["id"]: item["name"] for item in call("GET", "/api/core/catalog?userId=1")}
    rows = list(csv.DictReader(open(os.path.join(HERE, "recipe-links.csv"))))
    results = []
    for row in rows:
        expected = set(row["expected"].split(";"))
        found, line_count, seconds, error = run(row["url"], catalog)
        tp, p, r, f1 = score(expected, found)
        results.append(dict(row, found=found, expected_set=expected, tp=tp, p=p, r=r, f1=f1,
                            lines=line_count, seconds=seconds, error=error))
        print(f"{row['id']} {row['type']:5} F1 {f1:.2f}  P {p:.2f}  R {r:.2f}  {seconds:5.1f}s {error}", flush=True)

    out = ["# Recipe-link evaluation", "",
           f"Run {time.strftime('%Y-%m-%d')} against `{BASE}`. Labels: the canonical catalog ingredients in each",
           "recipe's printed ingredient list (`recipe-links.csv`). Ingredients the catalog does not have are",
           "left out of the labels. Scores compare the set of catalog ingredients in the proposal with the labels.", "",
           "| Type | Links | Micro precision | Micro recall | Micro F1 | Mean F1 | Target | Median time |",
           "|---|---|---|---|---|---|---|---|"]
    targets = {"web": 0.85, "video": 0.70}
    for kind in ("web", "video"):
        group = [x for x in results if x["type"] == kind]
        tp = sum(x["tp"] for x in group)
        found = sum(len(x["found"]) for x in group)
        expected = sum(len(x["expected_set"]) for x in group)
        p = tp / found if found else 0
        r = tp / expected if expected else 0
        f1 = 2 * p * r / (p + r) if p + r else 0
        mean = sum(x["f1"] for x in group) / len(group)
        times = sorted(x["seconds"] for x in group)
        verdict = "met" if f1 >= targets[kind] else "not met"
        out.append(f"| {kind} | {len(group)} | {p:.2f} | {r:.2f} | **{f1:.2f}** | {mean:.2f} | "
                   f"{targets[kind]:.2f} ({verdict}) | {times[len(times) // 2]:.1f} s |")
    out += ["", "## Per link", "", "| Id | F1 | Missed | Extra | Lines | Time | Note |", "|---|---|---|---|---|---|---|"]
    for x in results:
        missed = ", ".join(sorted(x["expected_set"] - x["found"])) or "-"
        extra = ", ".join(sorted(x["found"] - x["expected_set"])) or "-"
        out.append(f"| [{x['id']}]({x['url']}) | {x['f1']:.2f} | {missed} | {extra} | {x['lines']} | "
                   f"{x['seconds']:.1f} s | {x['error'] or ''} |")
    os.makedirs(os.path.join(HERE, "results"), exist_ok=True)
    with open(os.path.join(HERE, "results", "recipe-links.md"), "w") as f:
        f.write("\n".join(out) + "\n")


if __name__ == "__main__":
    main()
