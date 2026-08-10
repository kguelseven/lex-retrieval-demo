<img src="lexsearch.svg" alt="LexSearch" width="340">

Eine Suchmaske, drei Ergebnisspalten nebeneinander: Wortsuche, Suche nach Bedeutung und
die Kombination aus beiden. Dieselbe Frage geht gleichzeitig an alle drei. Ich wollte den
Unterschied nicht erklären müssen, sondern zeigen können.

Als Korpus habe ich das Schweizer Datenschutzgesetz (SR 235.1) und die Verordnung dazu
(SR 235.11) genommen, zusammen 325 Absätze. Zu diesen Texten kommen in Kundenprojekten
immer wieder dieselben Fragen.

Wie das gebaut ist und was ich dabei gemessen habe, steht ausführlich im Blogpost:
[Drei Suchverfahren, eine Frage ans Datenschutzgesetz: LexSearch](https://korhan.org/blog/lexsearch-bm25-semantisch-hybrid-datenschutzgesetz/).

<img src="screenshot.png" alt="Screenshot LexSearch">

## Was man sieht

**BM25** sucht nach Wörtern. Bei "Meldung einer Verletzung der Datensicherheit an den
EDÖB" liegen die beiden Absätze von Art. 24 DSG zuoberst. Kein Wunder, die Frage benutzt
deren Vokabular.

**Semantisch** sucht nach Bedeutung. Auf "Gibt es eine Liste mit Ländern in die man Daten
schicken darf" kommt der Anhang "Staaten, Gebiete, spezifische Sektoren" zurück, ohne ein
einziges übereinstimmendes Wort. Die Wortsuche landet bei derselben Frage bei der
Informationspflicht, also daneben.

**Hybrid** führt beide Ranglisten zusammen. Ungewichtet fällt diese Spalte unter beide
Einzelspalten, deshalb sind die Fusionsparameter hier gemessen und nicht aus einem Paper
übernommen.

Für 42 Fragen habe ich von Hand aufgeschrieben, welche Absätze sie beantworten. Wählt man
eine aus den Beispielen, markiert die Anwendung diese Absätze in allen drei Spalten, und
was eine Spalte verpasst hat, steht unter ihr aufgelistet.

## Starten

```
docker compose up
```

Dann [localhost:8080](http://localhost:8080), Beispielfragen stehen unter dem Suchfeld.
Das erste Bauen holt das Sprachmodell von HuggingFace ins Image, rund 1.1 GB, und der
erste Start liest die Gesetzestexte ein. Danach läuft alles offline, auch die Suche nach
Bedeutung.

## Wie es gebaut ist

Zwei Container, die Anwendung und eine PostgreSQL, die Volltextsuche und Vektorsuche
zugleich übernimmt.

| Baustein | Umsetzung |
|---|---|
| Einlesen und Suchschnittstelle | Spring Boot mit Java 21, Spring AI für den Zugriff auf die Vektoren |
| Wortsuche | BM25 von Hand über den `tsvector` gerechnet, nicht `ts_rank_cd` |
| Suche nach Bedeutung | multilingual-e5 als ONNX-Modell in der JVM, kein Python daneben |
| Zusammenführung | Reciprocal Rank Fusion über die Ränge |
| Aufteilung der Texte | ein Abschnitt pro Absatz, entlang der Struktur des Akoma-Ntoso-XML |
| Frontend | Vue, statisch aus dem Boot-Jar ausgeliefert |

Die Gesetzestexte liegen als Akoma-Ntoso-XML von
[Fedlex](https://www.fedlex.admin.ch) im Repository. Eingelesen werden sie beim ersten
Start von selbst, sobald die Datenbank leer ist.

## Wie gut die Suche ist

```
python3 eval/run_eval.py
```

Gemessen wird gegen die 42 Fragen, getrennt nach Alltagssprache (30) und
Gesetzesvokabular (12), weil dort verschiedene Spalten gewinnen. Das Ergebnis landet in
[eval/results.md](eval/results.md), mit einer Zeile pro Frage statt nur einem Mittelwert.

## Was das Projekt nicht ist

Kein Rechtsauskunftsdienst und kein Chatbot. Es beantwortet keine Fragen, es zeigt
Fundstellen.
