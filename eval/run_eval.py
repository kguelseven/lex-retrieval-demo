#!/usr/bin/env python3
"""Measures the three search modes against the goldsets in data/.

    python eval/run_eval.py                 # measure and write eval/results.md
    python eval/run_eval.py --validate      # only check that every label exists

There are two goldsets because a single number misrepresents the demo: one measures
what semantic search can do, the other what BM25 can do. Each gets its own tables,
and every question is listed individually rather than hidden behind an average.
"""

import argparse
import json
import math
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
OUTPUT = ROOT / "eval" / "results.md"

# Title, path and intro per set. A missing file is skipped rather than fatal, so a
# half finished state stays measurable. The prose is German, it ends up in the report.
GOLDSETS = [
    (
        "Laienvokabular",
        ROOT / "data" / "goldset.yaml",
        "Fragen, wie sie eine betroffene Person stellt. Kein Wort aus dem Gesetz, "
        "wo es sich vermeiden lässt. Hier zeigt sich, was die semantische Spalte kann.",
    ),
    (
        "Fachbegriffe",
        ROOT / "data" / "goldset-fachbegriffe.yaml",
        "Dieselbe Suche, aber mit den Begriffen des Gesetzes gefragt. Hier zeigt sich, "
        "was die BM25-Spalte kann, die im Laienset systematisch unterfordert ist. Im "
        "Mittel liegt sie auch hier hinter der Semantik, das ist der ehrliche Befund. "
        "Der Punkt sind die Einzelzeilen weiter unten: wo die Frage den Wortlaut des "
        "Absatzes trifft, gewinnt sie deutlich. Genau diese Fälle tippt man in einer "
        "Vorführung ein.",
    ),
]
# Commentary for the fusion section, per set. These numbers come from the parameter
# sweep rather than from this run, which is why they are prose and not a table.
FUSION_NOTES = {
    "Laienvokabular": (
        "Die Fusion ist gewichtet, die BM25-Rangliste zählt nur zu einem Fünftel, und "
        "`rrf-k` steht auf 5 statt auf den üblichen 60. Beides ist gemessen. Mit k=60 und "
        "ohne Gewicht fällt Hybrid unter beide Einzelspalten, und die Arithmetik zeigt "
        "warum: bei einem Pool von 30 liegen die Punkte nur zwischen 1/61 und 1/90. Ein "
        "Absatz, der in beiden Ranglisten zuhinterst steht, schlägt damit einen, der in "
        "einer Rangliste zuvorderst steht. Übereinstimmung sticht Qualität, und hier taugt "
        "eine der beiden Listen im Laienvokabular kaum etwas."
    ),
    "Fachbegriffe": (
        "Hier sind beide Spalten stark, und trotzdem bringt die Fusion fast nichts. Das "
        "ist kein Fehler, sondern die Lage: bei fast jeder Frage weiss bereits eine der "
        "beiden Spalten die Antwort, und RRF kann sie im Wesentlichen nur nicht "
        "verderben. Ein höheres Keyword-Gewicht würde dieses Set spürbar heben, kostet "
        "aber im Laienset mehr als es hier einbringt. Gesetzt ist deshalb der Wert, der "
        "in beiden Sets über der jeweils besseren Einzelspalte bleibt, nicht der, der "
        "eine Zahl maximiert."
    ),
}

MODES = ["bm25", "dense", "hybrid"]
MODE_TITLES = {"bm25": "BM25", "dense": "Semantisch", "hybrid": "Hybrid"}
TOP_K = 10


def fetch(base_url, path, params=None):
    url = f"{base_url}{path}"
    if params:
        url += "?" + urllib.parse.urlencode(params)
    try:
        with urllib.request.urlopen(url, timeout=30) as response:
            return json.load(response)
    except urllib.error.URLError as error:
        sys.exit(f"Cannot reach the API at {url}: {error}. Is `docker compose up` running?")


def load_goldset(path):
    entries = yaml.safe_load(path.read_text(encoding="utf-8")) or []
    for entry in entries:
        for key in ("id", "query", "relevant"):
            if key not in entry:
                sys.exit(f"{path.name}, entry {entry.get('id', '?')} has no '{key}' field.")
    return entries


def load_all():
    """Every goldset that exists on disk, as (title, intro, entries)."""
    sets = [(title, intro, load_goldset(path)) for title, path, intro in GOLDSETS if path.exists()]
    if not sets:
        sys.exit(f"No goldset found, expected at least {GOLDSETS[0][1]}.")
    return sets


def validate(base_url, sets):
    known = set(fetch(base_url, "/api/labels"))
    problems = []
    total = 0
    for title, _, entries in sets:
        total += len(entries)
        for entry in entries:
            for item in entry["relevant"]:
                if item["label"] not in known:
                    problems.append((title, entry["id"], item["label"]))
    if problems:
        print(f"{len(problems)} labels with no match in the corpus:")
        for title, question_id, label in problems:
            print(f"  {title}, {question_id}: {label}")
        return False
    names = ", ".join(f"{title} {len(entries)}" for title, _, entries in sets)
    print(f"All labels from {total} questions exist in the corpus ({len(known)} chunks). Sets: {names}.")
    return True


# --- Metrics ----------------------------------------------------------------


def dcg(gains):
    return sum(gain / math.log2(index + 2) for index, gain in enumerate(gains))


def ndcg_at_k(ranked_labels, grades, k):
    gains = [(2 ** grades.get(label, 0)) - 1 for label in ranked_labels[:k]]
    ideal = sorted(((2 ** grade) - 1 for grade in grades.values()), reverse=True)[:k]
    ideal_dcg = dcg(ideal)
    return dcg(gains) / ideal_dcg if ideal_dcg else 0.0


def recall_at_k(ranked_labels, grades, k):
    relevant = {label for label, grade in grades.items() if grade > 0}
    if not relevant:
        return 0.0
    return len(relevant.intersection(ranked_labels[:k])) / len(relevant)


def reciprocal_rank(ranked_labels, grades):
    for index, label in enumerate(ranked_labels):
        if grades.get(label, 0) > 0:
            return 1.0 / (index + 1)
    return 0.0


# --- Measurement ------------------------------------------------------------


def measure(base_url, entries):
    rows = []
    for entry in entries:
        grades = {item["label"]: int(item.get("grade", 1)) for item in entry["relevant"]}
        response = fetch(base_url, "/api/search", {"q": entry["query"], "mode": "all", "k": TOP_K})
        row = {"id": entry["id"], "query": entry["query"], "modes": {}}
        for mode in MODES:
            hits = response["modes"].get(mode, {}).get("hits", [])
            labels = [hit["label"] for hit in hits]
            row["modes"][mode] = {
                "ndcg": ndcg_at_k(labels, grades, 10),
                "recall": recall_at_k(labels, grades, 5),
                "mrr": reciprocal_rank(labels, grades),
                "took_ms": response["modes"].get(mode, {}).get("tookMs", 0),
                "top": labels[0] if labels else "-",
            }
        rows.append(row)
    return rows


def mean(values):
    return sum(values) / len(values) if values else 0.0


def render_header(stats, sets):
    out = ["# Evaluationsresultate\n"]
    out.append(
        f"Korpus: {stats['chunks']} Chunks aus SR {', '.join(stats['laws'])}. "
        f"Jede Spalte wird gegen dieselben Fragen und dieselben Musterlösungen gemessen.\n"
    )

    out.append("\n## Die drei Metriken\n")
    out.append(
        "Alle drei laufen von 0 bis 1 und beantworten verschiedene Fragen. Sie sind "
        "zwischen den Spalten vergleichbar, weil sie nur die Reihenfolge bewerten und nie "
        "die Scores: dass BM25 intern ganz andere Zahlen liefert als die Kosinusähnlichkeit "
        "der semantischen Spalte, geht in die Metrik nicht ein.\n"
    )
    out.append(
        "\n**nDCG@10** fragt: stehen die richtigen Absätze weit oben? Bewertet werden die "
        "zehn obersten Treffer nach Rang und nach Abstufung. Weiter unten zählt ein Treffer "
        "weniger, und das Goldset unterscheidet dabei zwischen Absätzen, die die Frage "
        "direkt beantworten, und solchen, die nur nützlicher Kontext sind. 1.000 heisst, "
        "die zehn obersten stehen in der bestmöglichen Reihenfolge. Das ist die "
        "aussagekräftigste der drei Zahlen.\n"
    )
    out.append(
        "\n**Recall@5** fragt: wie viel des Gesuchten ist überhaupt dabei? Gezählt wird "
        "nur, welcher Anteil der als relevant markierten Absätze es in die ersten fünf "
        "schafft, die Reihenfolge darin ist egal. Der Wert ist nach oben begrenzt, sobald "
        "eine Frage mehr als fünf richtige Absätze hat.\n"
    )
    out.append(
        "\n**MRR** fragt: wie schnell kommt der erste Treffer? Gezählt wird nur der Rang "
        "des ersten relevanten Absatzes, als Kehrwert. 1.000 heisst, gleich der erste "
        "Treffer sitzt, 0.500 der zweite, 0.250 der vierte. Was danach kommt, zählt nicht.\n"
    )
    out.append(
        "\nDeshalb stehen alle drei nebeneinander. Eine Spalte kann den einen guten Treffer "
        "sofort liefern und den Rest verfehlen, was MRR belohnt und Recall bestraft. Oder "
        "sie sammelt alles Richtige ein, aber in schlechter Reihenfolge, was Recall belohnt "
        "und nDCG bestraft.\n"
    )

    out.append(
        "\n## Zwei Goldsets\n"
    )
    out.append(
        "Ein einzelner Mittelwert würde die BM25-Spalte falsch darstellen: im "
        "Laienvokabular ist sie chancenlos, weil die Frageworte im Gesetz gar nicht "
        "vorkommen, beim Fachbegriff ist genau sie das passende Werkzeug. Die "
        "Gegenüberstellung ist der Punkt der Demo, nicht eine Zahl. Vergleichbar sind "
        "die Spalten immer nur innerhalb eines Sets, denn die beiden Sets stellen "
        "verschiedene Fragen von verschiedenem Schwierigkeitsgrad.\n"
    )
    out.append("\n| Set | Fragen |")
    out.append("|---|---|")
    for title, _, entries in sets:
        out.append(f"| {title} | {len(entries)} |")
    return out


def render(rows, title, intro, fusion_note=None):
    out = []
    out.append(f"\n---\n\n# {title}\n")
    out.append(f"{intro} {len(rows)} Fragen.\n")

    out.append("\n## Aggregat\n")
    out.append("| Modus | nDCG@10 | Recall@5 | MRR | Median Latenz |")
    out.append("|---|---|---|---|---|")
    for mode in MODES:
        values = [row["modes"][mode] for row in rows]
        latencies = sorted(value["took_ms"] for value in values)
        median = latencies[len(latencies) // 2] if latencies else 0
        out.append(
            f"| {MODE_TITLES[mode]} | {mean([v['ndcg'] for v in values]):.3f} "
            f"| {mean([v['recall'] for v in values]):.3f} "
            f"| {mean([v['mrr'] for v in values]):.3f} | {median} ms |"
        )

    out.append("\n## Jede Frage einzeln\n")
    out.append("nDCG@10 pro Spalte. Die Mittelwerte oben verstecken genau das, was hier sichtbar wird.\n")
    out.append("| Frage | BM25 | Semantisch | Hybrid |")
    out.append("|---|---|---|---|")
    for row in rows:
        cells = " | ".join(f"{row['modes'][mode]['ndcg']:.3f}" for mode in MODES)
        out.append(f"| {row['id']}: {row['query']} | {cells} |")

    out.append("\n## Ausreisser\n")
    out.append(
        "Die grössten Abstände zwischen den beiden Einzelverfahren. "
        "Positiv heisst, die semantische Spalte gewinnt.\n"
    )
    gaps = sorted(rows, key=lambda row: row["modes"]["dense"]["ndcg"] - row["modes"]["bm25"]["ndcg"])
    extremes = gaps[:3] + gaps[-3:] if len(gaps) > 6 else gaps
    out.append("| Frage | Semantisch minus BM25 | Erster Treffer BM25 | Erster Treffer Semantisch |")
    out.append("|---|---|---|---|")
    for row in extremes:
        delta = row["modes"]["dense"]["ndcg"] - row["modes"]["bm25"]["ndcg"]
        out.append(
            f"| {row['id']}: {row['query']} | {delta:+.3f} "
            f"| `{row['modes']['bm25']['top']}` | `{row['modes']['dense']['top']}` |"
        )

    out.append("\n## Fusion\n")
    out.append(
        "Was die Fusion gegenüber der reinen semantischen Spalte bringt, Frage für Frage. "
        "Der Mittelwert oben sagt nur, dass Hybrid vorne liegt, nicht wie dünn das ist.\n"
    )
    deltas = [(row, row["modes"]["hybrid"]["ndcg"] - row["modes"]["dense"]["ndcg"]) for row in rows]
    moved = [(row, delta) for row, delta in deltas if abs(delta) > 1e-9]
    better = [1 for _, delta in moved if delta > 0]
    worse = [1 for _, delta in moved if delta < 0]
    out.append(
        f"{len(better)} Fragen gewinnen, {len(worse)} verlieren, {len(rows) - len(moved)} bleiben gleich.\n"
    )
    if moved:
        out.append("| Frage | Semantisch | Hybrid | Differenz |")
        out.append("|---|---|---|---|")
        for row, delta in sorted(moved, key=lambda item: item[1], reverse=True):
            out.append(
                f"| {row['id']}: {row['query']} | {row['modes']['dense']['ndcg']:.3f} "
                f"| {row['modes']['hybrid']['ndcg']:.3f} | {delta:+.3f} |"
            )
    if fusion_note:
        out.append("\n" + fusion_note + "\n")

    empty = [row["id"] for row in rows if row["modes"]["bm25"]["top"] == "-"]
    if empty:
        out.append(
            f"\nOhne jeden BM25-Treffer: {', '.join(empty)}. "
            "Kein Wort der Frage kommt im Gesetzestext vor.\n"
        )
    return "\n".join(out) + "\n"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--validate", action="store_true", help="only check labels, do not measure")
    args = parser.parse_args()

    sets = load_all()
    if args.validate:
        sys.exit(0 if validate(args.base_url, sets) else 1)

    if not validate(args.base_url, sets):
        sys.exit("A goldset points at labels that do not exist. Fix those before measuring.")

    stats = fetch(args.base_url, "/api/stats")
    document = render_header(stats, sets)
    measured = 0
    for title, intro, entries in sets:
        rows = measure(args.base_url, entries)
        measured += len(rows)
        document.append(render(rows, title, intro, FUSION_NOTES.get(title)))
    OUTPUT.write_text("\n".join(document) + "\n", encoding="utf-8")
    print(f"Measured {measured} questions from {len(sets)} sets, written to {OUTPUT}")


if __name__ == "__main__":
    main()
