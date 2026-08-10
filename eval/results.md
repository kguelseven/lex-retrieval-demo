# Evaluationsresultate

Korpus: 325 Chunks aus SR 235.1, 235.11. Jede Spalte wird gegen dieselben Fragen und dieselben Musterlösungen gemessen.


## Die drei Metriken

Alle drei laufen von 0 bis 1 und beantworten verschiedene Fragen. Sie sind zwischen den Spalten vergleichbar, weil sie nur die Reihenfolge bewerten und nie die Scores: dass BM25 intern ganz andere Zahlen liefert als die Kosinusähnlichkeit der semantischen Spalte, geht in die Metrik nicht ein.


**nDCG@10** fragt: stehen die richtigen Absätze weit oben? Bewertet werden die zehn obersten Treffer nach Rang und nach Abstufung. Weiter unten zählt ein Treffer weniger, und das Goldset unterscheidet dabei zwischen Absätzen, die die Frage direkt beantworten, und solchen, die nur nützlicher Kontext sind. 1.000 heisst, die zehn obersten stehen in der bestmöglichen Reihenfolge. Das ist die aussagekräftigste der drei Zahlen.


**Recall@5** fragt: wie viel des Gesuchten ist überhaupt dabei? Gezählt wird nur, welcher Anteil der als relevant markierten Absätze es in die ersten fünf schafft, die Reihenfolge darin ist egal. Der Wert ist nach oben begrenzt, sobald eine Frage mehr als fünf richtige Absätze hat.


**MRR** fragt: wie schnell kommt der erste Treffer? Gezählt wird nur der Rang des ersten relevanten Absatzes, als Kehrwert. 1.000 heisst, gleich der erste Treffer sitzt, 0.500 der zweite, 0.250 der vierte. Was danach kommt, zählt nicht.


Deshalb stehen alle drei nebeneinander. Eine Spalte kann den einen guten Treffer sofort liefern und den Rest verfehlen, was MRR belohnt und Recall bestraft. Oder sie sammelt alles Richtige ein, aber in schlechter Reihenfolge, was Recall belohnt und nDCG bestraft.


## Zwei Goldsets

Ein einzelner Mittelwert würde die BM25-Spalte falsch darstellen: im Laienvokabular ist sie chancenlos, weil die Frageworte im Gesetz gar nicht vorkommen, beim Fachbegriff ist genau sie das passende Werkzeug. Die Gegenüberstellung ist der Punkt der Demo, nicht eine Zahl. Vergleichbar sind die Spalten immer nur innerhalb eines Sets, denn die beiden Sets stellen verschiedene Fragen von verschiedenem Schwierigkeitsgrad.


| Set | Fragen |
|---|---|
| Laienvokabular | 30 |
| Fachbegriffe | 12 |

---

# Laienvokabular

Fragen, wie sie eine betroffene Person stellt. Kein Wort aus dem Gesetz, wo es sich vermeiden lässt. Hier zeigt sich, was die semantische Spalte kann. 30 Fragen.


## Aggregat

| Modus | nDCG@10 | Recall@5 | MRR | Median Latenz |
|---|---|---|---|---|
| BM25 | 0.081 | 0.072 | 0.081 | 5 ms |
| Semantisch | 0.472 | 0.467 | 0.552 | 25 ms |
| Hybrid | 0.481 | 0.467 | 0.568 | 31 ms |

## Jede Frage einzeln

nDCG@10 pro Spalte. Die Mittelwerte oben verstecken genau das, was hier sichtbar wird.

| Frage | BM25 | Semantisch | Hybrid |
|---|---|---|---|
| q01: Wann darf man Daten ins Ausland senden? | 0.000 | 1.000 | 0.964 |
| q02: Darf ich Kundendaten auf einem Server in den USA speichern? | 0.000 | 0.000 | 0.000 |
| q03: Gibt es eine Liste mit Ländern in die man Daten schicken darf? | 0.000 | 0.965 | 0.965 |
| q04: Mein Kunde ist einverstanden, darf ich seine Daten trotzdem in ein unsicheres Land schicken? | 0.000 | 0.797 | 0.797 |
| q05: Muss ich aufzeichnen wer bei uns eine Kundendatei geöffnet hat? | 0.000 | 0.062 | 0.058 |
| q06: Was muss festgehalten werden wenn jemand einen Datensatz ändert? | 0.000 | 0.174 | 0.174 |
| q07: Wie lange muss ich solche Aufzeichnungen aufbewahren? | 0.000 | 0.500 | 0.500 |
| q08: Kann ich von einer Firma erfahren ob sie etwas über mich gespeichert hat? | 0.000 | 0.847 | 0.847 |
| q09: Wie lange darf sich eine Firma Zeit lassen bis sie mir antwortet? | 0.000 | 0.659 | 0.659 |
| q10: Darf eine Firma für eine Auskunft Geld verlangen? | 0.521 | 0.826 | 0.826 |
| q11: Darf mir eine Firma die Antwort einfach verweigern? | 0.210 | 0.398 | 0.422 |
| q12: An wen wende ich mich wenn mehrere Firmen gemeinsam meine Daten verwenden? | 1.000 | 0.631 | 1.000 |
| q13: Kann ich meine Daten mitnehmen wenn ich zu einem anderen Anbieter wechsle? | 0.175 | 0.796 | 0.834 |
| q14: Kann ich verlangen dass eine Firma alles löscht was sie über mich hat? | 0.249 | 0.294 | 0.294 |
| q15: Was kann ich tun wenn über mich etwas Falsches gespeichert ist? | 0.000 | 0.826 | 0.826 |
| q16: Wann muss eine Firma Daten von sich aus wegwerfen? | 0.000 | 0.000 | 0.000 |
| q17: Was passiert wenn meine Daten gestohlen werden? | 0.000 | 0.249 | 0.239 |
| q18: Wir wurden gehackt, muss ich das jemandem sagen? | 0.070 | 0.000 | 0.000 |
| q19: Muss ich die betroffenen Kunden auch selbst benachrichtigen? | 0.000 | 0.413 | 0.394 |
| q20: Muss ich meinen Kunden sagen dass ich etwas über sie sammle? | 0.000 | 0.484 | 0.484 |
| q21: Ich habe die Adressen zugekauft, muss ich die Leute trotzdem benachrichtigen? | 0.000 | 0.259 | 0.259 |
| q22: Ein Computer hat meinen Kreditantrag abgelehnt, muss man mir das sagen? | 0.000 | 0.000 | 0.000 |
| q23: Brauche ich für Angaben zur Gesundheit eine besondere Zustimmung? | 0.000 | 0.945 | 0.945 |
| q24: Darf ich Angaben die ich für den Versand erhoben habe später für Werbung nutzen? | 0.000 | 0.000 | 0.000 |
| q25: Darf ich die Verarbeitung an einen externen Dienstleister abgeben? | 0.104 | 0.605 | 0.605 |
| q26: Muss auch ein kleiner Betrieb aufschreiben was er mit Daten macht? | 0.000 | 0.536 | 0.536 |
| q27: Wann muss ich ein Vorhaben vorher auf Risiken abklopfen? | 0.000 | 0.589 | 0.589 |
| q28: Muss ich bei uns im Betrieb jemanden für Datenschutz benennen? | 0.000 | 0.700 | 0.605 |
| q29: Was muss ich technisch tun damit niemand Unbefugtes an die Daten kommt? | 0.104 | 0.533 | 0.541 |
| q30: Was droht einer Firma die sich nicht an die Regeln hält? | 0.000 | 0.072 | 0.072 |

## Ausreisser

Die grössten Abstände zwischen den beiden Einzelverfahren. Positiv heisst, die semantische Spalte gewinnt.

| Frage | Semantisch minus BM25 | Erster Treffer BM25 | Erster Treffer Semantisch |
|---|---|---|---|
| q12: An wen wende ich mich wenn mehrere Firmen gemeinsam meine Daten verwenden? | -0.369 | `235.11/art_17/abs_1` | `235.11/art_11/abs_1` |
| q18: Wir wurden gehackt, muss ich das jemandem sagen? | -0.070 | `235.1/art_52/abs_2` | `235.11/art_15/abs_3` |
| q02: Darf ich Kundendaten auf einem Server in den USA speichern? | +0.000 | `235.1/art_47/abs_1` | `235.11/art_12/abs_1` |
| q23: Brauche ich für Angaben zur Gesundheit eine besondere Zustimmung? | +0.945 | `235.1/art_25/abs_3` | `235.1/art_6/abs_7` |
| q03: Gibt es eine Liste mit Ländern in die man Daten schicken darf? | +0.965 | `235.1/art_19/abs_5` | `235.11/annex_1/lvl_u1` |
| q01: Wann darf man Daten ins Ausland senden? | +1.000 | `235.1/art_18/abs_1` | `235.1/art_16/abs_1` |

## Fusion

Was die Fusion gegenüber der reinen semantischen Spalte bringt, Frage für Frage. Der Mittelwert oben sagt nur, dass Hybrid vorne liegt, nicht wie dünn das ist.

4 Fragen gewinnen, 5 verlieren, 21 bleiben gleich.

| Frage | Semantisch | Hybrid | Differenz |
|---|---|---|---|
| q12: An wen wende ich mich wenn mehrere Firmen gemeinsam meine Daten verwenden? | 0.631 | 1.000 | +0.369 |
| q13: Kann ich meine Daten mitnehmen wenn ich zu einem anderen Anbieter wechsle? | 0.796 | 0.834 | +0.039 |
| q11: Darf mir eine Firma die Antwort einfach verweigern? | 0.398 | 0.422 | +0.023 |
| q29: Was muss ich technisch tun damit niemand Unbefugtes an die Daten kommt? | 0.533 | 0.541 | +0.009 |
| q05: Muss ich aufzeichnen wer bei uns eine Kundendatei geöffnet hat? | 0.062 | 0.058 | -0.003 |
| q17: Was passiert wenn meine Daten gestohlen werden? | 0.249 | 0.239 | -0.010 |
| q19: Muss ich die betroffenen Kunden auch selbst benachrichtigen? | 0.413 | 0.394 | -0.019 |
| q01: Wann darf man Daten ins Ausland senden? | 1.000 | 0.964 | -0.036 |
| q28: Muss ich bei uns im Betrieb jemanden für Datenschutz benennen? | 0.700 | 0.605 | -0.095 |

Die Fusion ist gewichtet, die BM25-Rangliste zählt nur zu einem Fünftel, und `rrf-k` steht auf 5 statt auf den üblichen 60. Beides ist gemessen. Mit k=60 und ohne Gewicht fällt Hybrid unter beide Einzelspalten, und die Arithmetik zeigt warum: bei einem Pool von 30 liegen die Punkte nur zwischen 1/61 und 1/90. Ein Absatz, der in beiden Ranglisten zuhinterst steht, schlägt damit einen, der in einer Rangliste zuvorderst steht. Übereinstimmung sticht Qualität, und hier taugt eine der beiden Listen im Laienvokabular kaum etwas.


Ohne jeden BM25-Treffer: q06, q22. Kein Wort der Frage kommt im Gesetzestext vor.



---

# Fachbegriffe

Dieselbe Suche, aber mit den Begriffen des Gesetzes gefragt. Hier zeigt sich, was die BM25-Spalte kann, die im Laienset systematisch unterfordert ist. Im Mittel liegt sie auch hier hinter der Semantik, das ist der ehrliche Befund. Der Punkt sind die Einzelzeilen weiter unten: wo die Frage den Wortlaut des Absatzes trifft, gewinnt sie deutlich. Genau diese Fälle tippt man in einer Vorführung ein. 12 Fragen.


## Aggregat

| Modus | nDCG@10 | Recall@5 | MRR | Median Latenz |
|---|---|---|---|---|
| BM25 | 0.797 | 0.764 | 0.903 | 6 ms |
| Semantisch | 0.820 | 0.833 | 0.917 | 32 ms |
| Hybrid | 0.822 | 0.861 | 0.917 | 36 ms |

## Jede Frage einzeln

nDCG@10 pro Spalte. Die Mittelwerte oben verstecken genau das, was hier sichtbar wird.

| Frage | BM25 | Semantisch | Hybrid |
|---|---|---|---|
| f01: Welchen Mindestinhalt hat das Verzeichnis der Bearbeitungstätigkeiten des Verantwortlichen? | 0.622 | 0.709 | 0.709 |
| f02: Ausnahme von der Verzeichnispflicht für Unternehmen mit weniger als 250 Mitarbeitenden | 1.000 | 0.631 | 0.631 |
| f03: Geeignete Garantien für die Bekanntgabe von Personendaten ins Ausland ohne Entscheid des Bundesrates | 0.773 | 0.700 | 0.700 |
| f04: Ausdrückliche Einwilligung der betroffenen Person als Ausnahme für die Bekanntgabe ins Ausland | 0.826 | 0.945 | 0.933 |
| f05: Unter welchen Voraussetzungen darf die Bearbeitung einem Auftragsbearbeiter übertragen werden? | 0.673 | 0.941 | 0.941 |
| f06: Genehmigung des Verantwortlichen für die Übertragung der Bearbeitung an einen Dritten | 1.000 | 1.000 | 1.000 |
| f07: Wann ist eine Datenschutz-Folgenabschätzung wegen hohen Risikos erforderlich? | 0.911 | 1.000 | 1.000 |
| f08: Meldung einer Verletzung der Datensicherheit an den EDÖB und ihr Mindestinhalt | 1.000 | 0.592 | 0.625 |
| f09: Unentgeltlichkeit der Auskunft und Frist von 30 Tagen | 0.278 | 0.772 | 0.772 |
| f10: Verweigerung der Auskunft wegen überwiegender Interessen Dritter | 0.605 | 0.700 | 0.700 |
| f11: Wann ist eine Persönlichkeitsverletzung widerrechtlich und welche Rechtfertigungsgründe gibt es? | 0.879 | 0.907 | 0.907 |
| f12: Verwaltungsmassnahmen des EDÖB, Bearbeitung anpassen unterbrechen oder abbrechen | 1.000 | 0.945 | 0.945 |

## Ausreisser

Die grössten Abstände zwischen den beiden Einzelverfahren. Positiv heisst, die semantische Spalte gewinnt.

| Frage | Semantisch minus BM25 | Erster Treffer BM25 | Erster Treffer Semantisch |
|---|---|---|---|
| f08: Meldung einer Verletzung der Datensicherheit an den EDÖB und ihr Mindestinhalt | -0.408 | `235.1/art_24/abs_2` | `235.11/art_15/abs_1` |
| f02: Ausnahme von der Verzeichnispflicht für Unternehmen mit weniger als 250 Mitarbeitenden | -0.369 | `235.1/art_12/abs_5` | `235.11/art_24/abs_1` |
| f03: Geeignete Garantien für die Bekanntgabe von Personendaten ins Ausland ohne Entscheid des Bundesrates | -0.073 | `235.1/art_16/abs_3` | `235.1/art_16/abs_1` |
| f04: Ausdrückliche Einwilligung der betroffenen Person als Ausnahme für die Bekanntgabe ins Ausland | +0.119 | `235.1/art_17/abs_1` | `235.1/art_17/abs_1` |
| f05: Unter welchen Voraussetzungen darf die Bearbeitung einem Auftragsbearbeiter übertragen werden? | +0.268 | `235.1/art_9/abs_3` | `235.1/art_9/abs_1` |
| f09: Unentgeltlichkeit der Auskunft und Frist von 30 Tagen | +0.493 | `235.11/art_18/abs_1` | `235.1/art_25/abs_7` |

## Fusion

Was die Fusion gegenüber der reinen semantischen Spalte bringt, Frage für Frage. Der Mittelwert oben sagt nur, dass Hybrid vorne liegt, nicht wie dünn das ist.

1 Fragen gewinnen, 1 verlieren, 10 bleiben gleich.

| Frage | Semantisch | Hybrid | Differenz |
|---|---|---|---|
| f08: Meldung einer Verletzung der Datensicherheit an den EDÖB und ihr Mindestinhalt | 0.592 | 0.625 | +0.032 |
| f04: Ausdrückliche Einwilligung der betroffenen Person als Ausnahme für die Bekanntgabe ins Ausland | 0.945 | 0.933 | -0.012 |

Hier sind beide Spalten stark, und trotzdem bringt die Fusion fast nichts. Das ist kein Fehler, sondern die Lage: bei fast jeder Frage weiss bereits eine der beiden Spalten die Antwort, und RRF kann sie im Wesentlichen nur nicht verderben. Ein höheres Keyword-Gewicht würde dieses Set spürbar heben, kostet aber im Laienset mehr als es hier einbringt. Gesetzt ist deshalb der Wert, der in beiden Sets über der jeweils besseren Einzelspalte bleibt, nicht der, der eine Zahl maximiert.


