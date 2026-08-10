<img src="lexsearch.svg" alt="LexSearch" width="340">

Eine Suchmaske, drei Ergebnisspalten nebeneinander. Die Anwendung hilft dabei,
verschiedene Suchverfahren direkt miteinander zu vergleichen. Dieselbe Frage geht
gleichzeitig an eine Wortsuche, an eine Suche nach Bedeutung und an eine Kombination
aus beiden. Man sieht Zeile für Zeile, wo die Verfahren auseinanderlaufen.

Als Datengrundlage dienen das Schweizer Datenschutzgesetz und die zugehörige
Verordnung. Zu diesen beiden Rechtstexten tauchen in Kundenprojekten immer wieder
Fragen auf, deshalb habe ich sie gleich als Quelle genommen.

<img src="screenshot.png" alt="Screenshot LexSearch">

## Was man sieht

Man tippt eine Frage ein und bekommt drei Ranglisten gleichzeitig:

**BM25** sucht nach Wörtern. Die Spalte findet einen Absatz, wenn die Frage seine
Begriffe enthält. Bei "Meldung einer Verletzung der Datensicherheit an den EDÖB"
liegen die beiden Absätze von Art. 24 DSG zuoberst, die genau das regeln.

**Semantisch** sucht nach Bedeutung. Diese Spalte findet den Absatz auch dann, wenn
die Frage andere Wörter benutzt als das Gesetz. Auf "Gibt es eine Liste mit Ländern
in die man Daten schicken darf" liefert sie den Anhang mit der Überschrift "Staaten,
Gebiete, spezifische Sektoren". Kein einziges Wort stimmt überein. Die Wortsuche
landet bei derselben Frage bei der Informationspflicht und damit daneben.

**Hybrid** führt beide Ranglisten zusammen.

Nebeneinander wird der Unterschied sichtbar. Bei Fragen in Alltagssprache liegt die
semantische Spalte weit vorne. Bei exakten Fachbegriffen holt die Wortsuche auf und
setzt die richtige Stelle oft weiter oben.

Zu jedem Treffer gehört die Fundstelle als Artikel und Absatz, ein Link auf den
Gesetzestext bei Fedlex und der ganze Absatz zum Nachlesen. Markierungen zeigen, ob
ein Absatz nur in einer Spalte auftaucht und auf welchem Rang er in den anderen steht.

## Die richtige Antwort ist eingezeichnet

Für 42 Fragen ist von Hand festgehalten, welche Absätze sie beantworten. Wählt man
eine davon aus den Beispielen, markiert die Anwendung diese Absätze in allen drei
Spalten. Man sieht damit direkt, welche Spalte die richtige Stelle nach oben bringt,
welche sie weiter unten vergräbt und welche sie ganz verfehlt. Was eine Spalte nicht
gefunden hat, steht unter ihr aufgelistet.

## Datengrundlage

Durchsucht werden zwei Schweizer Rechtstexte im Volltext:

| Rechtstext | SR | Absätze |
|---|---|---|
| Bundesgesetz über den Datenschutz (DSG) | 235.1 | 210 |
| Verordnung über den Datenschutz (DSV) | 235.11 | 115 |

Zusammen 325 durchsuchbare Absätze. Die Texte liegen als Akoma-Ntoso-XML im
Repository und stammen von [Fedlex](https://www.fedlex.admin.ch), der
Publikationsplattform des Bundesrechts. Verwendet werden die konsolidierten Fassungen
vom 7. Juli 2025 (DSG) und vom 1. Dezember 2025 (DSV).

Die Anwendung braucht keine Internetverbindung und ruft keine externen Dienste auf.
Alles läuft lokal, auch die Suche nach Bedeutung.

## Starten

```
docker compose up
```

Danach ist die Anwendung unter [localhost:8080](http://localhost:8080) erreichbar.
Beispielfragen zum Anklicken stehen unter dem Suchfeld.

Beim ersten Bauen wird das Sprachmodell von HuggingFace heruntergeladen und ins Image
gelegt, rund 1.1 GB Gewichte plus 17 MB für den Tokenizer. Das dauert je nach Leitung
einen Moment und passiert nur einmal. Auch der erste Start braucht etwas länger, weil
die Gesetzestexte eingelesen und aufbereitet werden. Danach läuft alles offline.

## Wie es gebaut ist

Zwei Container, die Anwendung und eine PostgreSQL. Die Datenbank macht beides,
Volltextsuche mit dem deutschen Wörterbuch und Vektorsuche über pgvector. So bleibt es
bei einem Ort für die Daten und einem Backup.

| Baustein | Umsetzung |
|---|---|
| Einlesen und Suchschnittstelle | Spring Boot mit Java 21, Spring AI für den Zugriff auf die Vektoren |
| Wortsuche | BM25 von Hand über den `tsvector` gerechnet, nicht `ts_rank_cd` |
| Suche nach Bedeutung | multilingual-e5 als ONNX-Modell in der JVM, kein Python daneben |
| Zusammenführung | Reciprocal Rank Fusion über die Ränge, die Parameter gemessen statt aus dem Lehrbuch |
| Aufteilung der Texte | ein Abschnitt pro Absatz, entlang der Struktur des Akoma-Ntoso-XML |
| Frontend | Vue, statisch aus dem Boot-Jar ausgeliefert |

Das Einlesen läuft beim ersten Start von selbst, sobald die Datenbank leer ist. Es gibt
keinen separaten Befehl und keine vorbereitete Datenbank im Repository.

## Wie gut die Suche ist

Die Qualität wird mit `run_eval.py` gemessen. Grundlage sind 42 Fragen in zwei
Gruppen: 30 in Alltagssprache, wie sie eine betroffene Person stellen würde, und 12 in
der Sprache des Gesetzes, wie eine Fachperson suchen würde. Zu jeder Frage ist
festgehalten, welche Absätze sie beantworten und welche nur verwandt sind.

```
python3 eval/run_eval.py
```

Das Ergebnis landet in [eval/results.md](eval/results.md), mit einer Zeile pro Frage
statt nur einem Mittelwert.

## Was das Projekt nicht ist

Es ist kein Rechtsauskunftsdienst und kein Chatbot. Es beantwortet keine Fragen,
sondern zeigt Fundstellen. Die Bewertung, ob ein Absatz auf einen konkreten Fall
zutrifft, bleibt beim Menschen.
