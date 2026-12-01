# Ergebnisse und Interpretation

Rohdaten: `results/benchmark_2026-11-30_19-18-43_docker.{csv,md,json}` (CRUD),
`results/benchmark_index_*` (Index), `results/benchmark_schema_*` (Validator).
Neu erzeugen mit `docker compose run --rm app --mode=benchmark --all` bzw. `--mode=benchmark-bonus`.

## Messumgebung

| | |
|---|---|
| Hardware | Windows 11, 20 logische Kerne, 32 GB RAM; Docker Desktop (WSL2-VM mit 15,5 GB) |
| Datenbanken | PostgreSQL 16.16 (`shared_buffers=1GB`), MongoDB 7.0.48 als Single-Node-Replica-Set (WiredTiger-Cache 1 GB) |
| App | Java 21 (Temurin), Spring Boot 3.5, Hibernate 6.6, `-Xmx6g`, **als Container im selben Docker-Netzwerk** |
| Methode | Seed-Daten einmal erzeugen; globaler Warm-up (1.000 Playlists) verworfen; Finds/Updates 1 Warm-up + **5 Läufe → Median**; Inserts/Deletes 3 Läufe |
| Daten bei 100.000 Playlists | 20.000 User, 5.000 Artists, 200.000 Tracks, ≈ 1,75 Mio. Playlist-Track-Zuordnungen |

Die Streuung ist klein: Der Variationskoeffizient liegt bei 100.000 Playlists für fast alle
Operationen unter 10 %. Ausnahmen sind Operationen im Bereich weniger Millisekunden und das
Mongo-Delete (ein schneller erster Lauf direkt nach dem Seeden).

### Warum die App im Container läuft (wichtigste Erkenntnis zur Methodik)

Unser erster Versuch lief mit der App auf Windows und den DBs in Docker. Ein reiner JDBC-Batch-Insert
von 175.000 Zeilen dauerte **8.171 ms**. Derselbe Code **im Docker-Netzwerk: 266 ms**.
Die Port-Weiterleitung von Docker Desktop kostet pro Round-Trip mehrere Millisekunden und hätte
PostgreSQL (viele kleine Batch-Round-Trips) gegenüber MongoDB (wenige große `insertMany`-Nachrichten)
massiv benachteiligt. Fazit: **Die Messumgebung kann das Ergebnis stärker beeinflussen als die Datenbank.**

## CRUD-Ergebnisse (Median, ms)

Faktor = Relational / Mongo embedded (**> 1 → Mongo schneller**, < 1 → PostgreSQL schneller).

### 100.000 Playlists

| Operation | Relational | Mongo embedded | Mongo referencing | Faktor |
|---|---:|---:|---:|---:|
| Insert (JPA bzw. insertMany) | 26.003,6 | **7.279,6** | 9.429,0 | 3,57× |
| Insert JDBC-Batch (ohne ORM) | 20.784,2 | – | – | – |
| Find a) alle vollständig | 10.499,8 | **3.226,1** | 19.007,6 | 3,25× |
| Find b) Filter (öffentlich, AT) | 920,9 | **349,6** | 3.092,3 | 2,63× |
| Find c) Filter + Projektion | 172,6 | **61,3** | 2.556,1 | 2,82× |
| Find d) Filter + Projektion + Sort | 161,0 | **79,8** | 2.726,3 | 2,02× |
| Update mit Filter (Owner, 16 Playlists) | **3,66** | 45,3 | 4,95 | 0,08× |
| Update ohne Filter (isPublic, 100.000) | **652,0** | 1.143,2 | 673,1 | 0,57× |
| Update Künstler umbenennen | **2,09** | 238,5 | 2,83 | 0,01× |
| Delete mit Filter (trackCount < 8, 11.477 Playlists) | **299,4** | 347,4 | 564,2 | 0,86× |
| Aggregation Top-10 Künstler/Land (Bonus) | **444,8** | 1.212,4 | 24.392,4 | 0,37× |

### 1.000 Playlists

| Operation | Relational | Mongo embedded | Mongo referencing | Faktor |
|---|---:|---:|---:|---:|
| Insert | 237,5 | **62,0** | 68,2 | 3,83× |
| Insert JDBC-Batch | 182,4 | – | – | – |
| Find a) alle | 61,1 | **28,8** | 121,0 | 2,12× |
| Find a) alle – naiv (N+1) | 276,7 | – | – | – |
| Find b) Filter | 6,41 | **4,13** | 27,4 | 1,55× |
| Find c) Projektion | 3,23 | **1,50** | 19,6 | 2,16× |
| Find d) Projektion + Sort | 2,58 | **1,67** | 20,4 | 1,55× |
| Update mit Filter | **2,12** | 4,66 | 5,07 | 0,46× |
| Update ohne Filter | **7,15** | 9,84 | 10,0 | 0,73× |
| Künstler umbenennen | **1,75** | 10,1 | 2,78 | 0,17× |
| Delete mit Filter | 6,09 | **5,48** | 8,43 | 1,11× |
| Aggregation | **5,45** | 7,91 | 192,6 | 0,69× |

### 100 Playlists

| Operation | Relational | Mongo embedded | Mongo referencing | Faktor |
|---|---:|---:|---:|---:|
| Insert | 83,4 | **14,7** | 25,0 | 5,67× |
| Insert JDBC-Batch | 21,0 | – | – | – |
| Find a) alle | 7,84 | **5,54** | 15,5 | 1,42× |
| Find a) alle – naiv (N+1) | 57,1 | – | – | – |
| Find b) / c) / d) | 2,29 / 1,67 / 1,78 | 2,07 / 1,61 / 2,08 | 4,47 / 3,75 / 4,26 | ≈ 1 |
| Updates (Filter / alle / umbenennen) | **2,58 / 2,44 / 2,61** | 4,73 / 5,06 / 7,15 | 5,06 / 5,30 / 3,08 | 0,4–0,6× |
| Delete | 4,04 | 4,23 | 4,31 | 0,95× |

## Interpretation

### Überblick: Wer gewinnt wo (100.000 Playlists)

| MongoDB embedded gewinnt | PostgreSQL gewinnt |
|---|---|
| Inserts (3,6×) | Updates geteilter Daten: Künstler umbenennen (114×) |
| Ganze Playlists lesen / Detailseite (3,3×) | Selektive Updates über einen Index (Owner, 12×) |
| Filter, Projektion, Sortierung (2–2,8×) | Massen-Update aller Zeilen (1,75×) |
| | Aggregation über Joins (2,7×) |

Das Muster passt zur Modellierung: **Das Embedded-Modell ist auf Lesen ganzer Playlists optimiert.**
Es gewinnt überall dort, wo eine Playlist als Ganzes geschrieben oder gelesen wird. Es verliert dort,
wo die Redundanz greift (geteilte Artist-Daten) oder wo die großen Dokumente angefasst werden müssen.

### 1. Inserts: MongoDB 3,6–5,7× schneller

- **Datenmenge pro Playlist:** Mongo schreibt **1 Dokument**, PostgreSQL 1 `playlist`-Zeile +
  ~17,5 `playlist_track`-Zeilen. Insgesamt sind es bei 100.000 Playlists ≈ 2,1 Mio. Zeilen in 5 Tabellen
  gegenüber 100.000 Dokumenten.
- **Constraints und Indizes:** Jede `playlist_track`-Zeile prüft zwei Fremdschlüssel und pflegt
  2 Indizes (PK + `ix_playlist_track_track`). Ein serverseitiges `INSERT … SELECT` von 175.000
  `playlist_track`-Zeilen dauerte allein schon 1,2 s. **Der Großteil der Zeit liegt in der Datenbank**, nicht im Netzwerk.
- **ORM-Overhead (JPA vs. JDBC):** 100 Playlists: 83 ms vs. 21 ms (4×); 100.000 Playlists: 26,0 s vs. 20,8 s (1,25×).
  Hibernate hat einen hohen **Fixaufwand** (Entity-Objekte, Persistence Context, Cascade, Flush).
  Bei großen Mengen dominieren die DB-seitigen Kosten, dann schrumpft der relative ORM-Anteil.
  Ohne `SEQUENCE` + `batch_size` + `order_inserts` + `reWriteBatchedInserts` wäre JPA ein Vielfaches
  langsamer (jede Zeile ein eigener Round-Trip).
- **Referencing** ist 30 % langsamer als embedded: 325.000 Dokumente in 4 Collections und 5
  zusätzliche Indizes, die mitgepflegt werden müssen.
- Hinweis: MongoDB läuft als Replica-Set (für Change Streams). Jeder Write geht zusätzlich ins Oplog,
  ein Nachteil, den PostgreSQL mit seinem WAL aber genauso hat.

### 2. Find a) alle vollständig: MongoDB 3,3× schneller, Referencing 6× langsamer als embedded

- **SQL:** Der `JOIN FETCH` über 5 Tabellen liefert **1,75 Mio. Ergebniszeilen**, in denen die
  Playlist- und Owner-Spalten pro Track wiederholt werden (Redundanz *auf dem Draht*). Hibernate muss
  daraus ≈ 2 Mio. Entities aufbauen und deduplizieren. Wir haben schon `READ_ONLY`-Hints gesetzt
  (keine Snapshots für Dirty-Checking).
- **Mongo embedded:** 100.000 Dokumente sequenziell lesen. Die Daten liegen schon fertig zusammengesetzt vor.
- **Mongo referencing:** 3 `$lookup` pro Playlist (≈ 19 Index-Lookups pro Dokument). `$lookup` ist
  ein Nested-Loop über Index-Zugriffe, kein Hash-Join wie in PostgreSQL. Ergebnis: **19 s**, also
  langsamer als SQL. *MongoDB normalisiert zu verwenden ist das Schlechteste aus beiden Welten.*
- **N+1:** Die naive JPA-Variante (LAZY nachladen) ist bei 100 Playlists **7,3×** und bei 1.000
  Playlists **4,5×** langsamer als `JOIN FETCH`. `NPlusOneTest` zählt 1 SQL-Abfrage gegenüber über 100.
  Bei 100.000 Playlists haben wir sie nicht mehr gemessen (Hunderttausende Abfragen).

### 3. Find b)–d): Filter, Projektion, Sortierung, MongoDB 2–2,8× schneller

- Keine der beiden DBs hat in der Grundkonfiguration einen Index auf `country`/`is_public`.
  PostgreSQL macht Seq-Scan + Hash-Join, MongoDB einen COLLSCAN.
- **Vorberechnete Felder:** `trackCount` und `totalDurationSec` stehen im Mongo-Dokument. SQL muss sie
  pro Abfrage mit `JOIN playlist_track/track` + `GROUP BY` + `COUNT/SUM` berechnen. Das ist
  der Unterschied bei c) und d).
- **Projektion lohnt sich in beiden DBs:** b) → c) bringt PostgreSQL 921 → 173 ms (5,3×) und MongoDB
  350 → 61 ms (5,7×). Es werden weniger Daten übertragen und es entstehen keine Entities bzw. Track-Listen.
- **Sortierung** ist bei 10.762 Treffern kaum messbar (−12 bis +18 ms, im Rahmen der Streuung).
- **Referencing** muss für den Länderfilter zuerst für *alle* öffentlichen Playlists den Owner per
  `$lookup` holen (≈ 70.000 Lookups) und kann erst danach filtern: 2,5–3,1 s.

### 4. Updates: PostgreSQL gewinnt, und zwar vor allem wegen Redundanz und Indizes

- **Künstler umbenennen (2 ms vs. 239 ms, 114×):** Relational und referencing ändern **eine** Zeile bzw.
  ein Dokument. Embedded muss **558 Playlists** über `arrayFilters` ändern und dafür ohne Index alle
  100.000 Dokumente durchsuchen. Das ist **der Preis der Redundanz**, genau wie in `JSON_MODELL.md` vorhergesagt.
- **Update mit Filter (Owner):** PostgreSQL findet den User über den UNIQUE-Index auf `username` und die
  16 Playlists über `ix_playlist_owner`. Embedded hat ohne Bonus-Index keinen Index auf
  `owner.username`, also COLLSCAN (45 ms). Das ist **eine Index-Frage, keine DB-Frage**. Mit Index
  ist MongoDB hier gleich schnell (siehe Index-Benchmark).
- **Update ohne Filter (alle 100.000):** PostgreSQL schreibt eine neue, *kleine* Zeilenversion
  (MVCC, ca. 100 Byte, HOT-Update möglich, weil `is_public` nicht indiziert ist). MongoDB muss
  die *großen* Dokumente (~3 KB inkl. Track-Array) anfassen, jeweils mit Oplog-Eintrag.
  Referencing mit kleinen Playlist-Dokumenten ist mit 673 ms gleichauf mit PostgreSQL. **Die
  Dokumentgröße bestimmt die Update-Kosten.**
- Methodik: Wir wechseln zwischen `true`/`false`, weil MongoDB Updates überspringt, die nichts ändern
  (`nModified = 0`), PostgreSQL aber trotzdem schreibt.

### 5. Delete mit Filter: etwa gleichauf

PostgreSQL zählt die Tracks pro Playlist über den PK-Index von `playlist_track` und löscht per
`ON DELETE CASCADE` ≈ 70.000 abhängige Zeilen mit. MongoDB filtert per COLLSCAN auf dem vorberechneten
`trackCount` und löscht 11.477 Dokumente (inkl. eingebetteter Tracks, kein Cascade nötig).
Referencing kann `$expr: {$size: …}` nicht indizieren und muss den Ausdruck für jedes Dokument
auswerten (564 ms).

### 6. Kleine Datenmengen (100 Playlists): Fixkosten dominieren

Bei 100 Playlists liegen fast alle Lese- und Update-Operationen bei 1,5–7 ms. Hier messen wir vor allem
den **konstanten Overhead**: Spring-Data-Mapping, Hibernate-Query-Plan-Cache, Treiber-Round-Trip
(~0,15–0,2 ms im Docker-Netzwerk). PostgreSQL ist dort bei Updates leicht vorne, Unterschiede von 1–2 ms
sind aber nicht aussagekräftig. **Erst ab 1.000+ Datensätzen zeigen sich die strukturellen
Unterschiede der Datenmodelle.**

### 7. Aggregation (Bonus B1): PostgreSQL 2,7× schneller als Mongo embedded, 55× schneller als referencing

- PostgreSQL: Hash-Joins + Hash-Aggregation + Window-Funktion. Der Planer ist auf genau so etwas optimiert
  und kann Parallel Query nutzen.
- Mongo embedded: `$unwind` erzeugt ≈ 1,2 Mio. Zwischendokumente (ein Dokument pro Track in öffentlichen Playlists),
  `$group` darüber. Es ist kein Join nötig, aber die Pipeline ist weniger optimiert als der SQL-Executor.
- Mongo referencing: zusätzlich zwei `$lookup` pro (Land, Track)-Gruppe → 24 s.
- **Alle drei liefern exakt dieselbe Top-10 (Test).** Dafür musste PostgreSQL mit `COLLATE "C"`
  binär sortieren wie MongoDB.

### Fazit

1. **Das Datenmodell entscheidet mehr als die Datenbank.** Mongo embedded ist für den Zugriff, für den es
   modelliert wurde (Playlist-Detailseite), 2–3× schneller als PostgreSQL. Mongo referencing (dieselbe DB,
   anderes Modell) ist dagegen bei Joins 1,8–55× langsamer als PostgreSQL.
2. **Embedding tauscht Schreib- gegen Lesekosten.** Inserts und Reads ganzer Aggregate werden schneller,
   Updates geteilter Daten (Künstlername) um zwei Größenordnungen langsamer.
3. **Relationale DBs sind stark bei Ad-hoc-Abfragen, Joins und Aggregationen** sowie bei Updates kleiner
   Zeilen, dank Optimizer, Indizes auf Fremdschlüsseln und normalisierter Speicherung.
4. **ORM kostet**, aber richtig konfiguriert (SEQUENCE, Batching, JOIN FETCH, Projektionen) liegt der
   Overhead bei großen Mengen nur bei ~25 %. Falsch konfiguriert (N+1, IDENTITY) ist es ein Vielfaches.
5. **Messumgebung und Indizes** beeinflussen die Ergebnisse stark. Ohne die Messung im Docker-Netzwerk wäre
   PostgreSQL um den Faktor ~30 benachteiligt gewesen.


## Bonus B5: Index-Vergleich (Mongo embedded)

Rohdaten: `results/benchmark_index_2026-11-30_20-31-48_docker.{md,json}`. Drei Index-Modi:
**none** (nur `_id`), **single** (Einzel-Indizes auf `owner.country`, `isPublic`, `totalDurationSec`,
`trackCount`, `owner.username` und den Multikey-Index `tracks.artist.name`), **compound** (single + ESR-Index
`{owner.country: 1, isPublic: 1, totalDurationSec: -1}`).

### Laufzeiten bei 100.000 Playlists (Median, ms)

| Operation | ohne Index | Einzel-Indizes | + ESR-Compound | Effekt |
|---|---:|---:|---:|---|
| Insert (Bulk) | **6.870,8** | 13.709,2 | 14.185,8 | Indexpflege verdoppelt die Insert-Zeit |
| Find b) Filter (public, AT) | 356,5 | 345,6 | **333,2** | kaum Gewinn, siehe unten |
| Find c) Filter + Projektion | 57,8 | **32,3** | 35,8 | 1,8× |
| Find d) Filter + Projektion + Sort | 65,5 | 208,5 ⚠ | **35,3** | Falle bei Einzel-Indizes, ESR löst sie |
| Playlists mit Künstler X (count) | 210,8 | 1,19 | **0,76** | 277× (Multikey-Index) |
| Update mit Filter (Owner) | 45,1 | 4,31 | **3,92** | 11,5×, jetzt gleichauf mit PostgreSQL (3,66) |
| Update Künstler umbenennen | 220,8 | **17,8** | **17,8** | 12×, bleibt aber 8× langsamer als SQL (2,1) |
| Delete (trackCount < 8) | **144,3** | 801,2 | 906,8 | 5,6× langsamer, weil alle Indizes mitgelöscht werden |

### explain("executionStats") bei 100.000 Playlists

| Abfrage | ohne Index | Einzel-Indizes | ESR-Compound |
|---|---|---|---|
| Find b) | COLLSCAN, 100.000 Docs | IXSCAN `bb_country`, 15.391 Keys/Docs | IXSCAN ESR, **10.762** Keys/Docs = Treffer |
| Find d) | **SORT** → COLLSCAN, 100.000 Docs | IXSCAN `bb_duration`, **100.000** Keys/Docs ⚠ | IXSCAN ESR, 10.762 Keys/Docs, **keine SORT-Stufe** |
| Künstler X | COLLSCAN, 100.000 Docs | IXSCAN `bb_artistName`, 558 | 558 |
| Owner-Update | COLLSCAN, 100.000 Docs | IXSCAN `bb_owner`, 16 | 16 |

### Interpretation

- **Selektive Abfragen profitieren enorm:** Owner-Update (16 Treffer) und Künstler-Suche (558 Treffer)
  werden 11- bis 277-mal schneller. Aus „lies 100.000 Dokumente“ wird „lies 16 Indexeinträge“.
- **Der Multikey-Index auf `tracks.artist.name`** macht auch das teure Umbenennen im Embedded-Modell
  12× schneller (221 → 18 ms). Weil 558 Dokumente umgeschrieben werden müssen, bleibt es aber
  8× langsamer als das relationale 1-Zeilen-Update.
- **Find d) mit Einzel-Indizes wird 3× LANGSAMER (65 → 208 ms).** Der Query-Planer nimmt den Index auf
  `totalDurationSec`, um das Sortieren im Speicher zu vermeiden, und durchläuft dafür **alle 100.000**
  Indexeinträge und Dokumente, um die 10.762 Treffer zu finden. Erst der **ESR-Compound-Index**
  (Equality `country`, `isPublic` → Sort `totalDurationSec`) liest genau die Treffer, schon sortiert:
  `keysExamined = docsExamined = nReturned = 10.762`, keine SORT-Stufe. Mehr Indizes sind also nicht
  automatisch besser, die Reihenfolge der Felder im Compound-Index ist entscheidend.
- **Find b) wird kaum schneller (357 → 333 ms)**, obwohl die DB-seitige Zeit laut `explain` von 44 auf 19 ms fällt.
  Der Rest ist Übertragung und Mapping von 10.762 vollständigen Dokumenten (~30 MB) in Java-Objekte. **Ein Index
  beschleunigt das Finden, nicht das Ausliefern.** Hier hilft eine Projektion (Find c).
- **Indizes kosten beim Schreiben:** Insert doppelt so langsam (vor allem der Multikey-Index mit ~17,5
  Einträgen pro Dokument), Delete 5,6× langsamer (jedes gelöschte Dokument entfernt ~24 Indexeinträge).
  Bei schreiblastigen Workloads muss man jeden Index rechtfertigen können.

## Bonus B4: JSON-Schema-Validator

Rohdaten: `results/benchmark_schema_2026-11-30_20-34-18_docker.md`. Abwechselnde Läufe (aus/an), je 3 Läufe.

| Playlists | ohne Validator | mit Validator | Overhead |
|---:|---:|---:|---:|
| 1.000 | 60,7 ms | 79,3 ms | +31 % |
| 10.000 | 564,2 ms | 777,1 ms | +38 % |
| 100.000 | 6.658,1 ms | 8.677,0 ms | +30 % |

Der Validator prüft **jedes** Dokument inklusive aller ~17,5 Array-Elemente (`tracks[].durationSec > 0`,
Typen, Pflichtfelder) gegen das `$jsonSchema`. Das kostet bei Bulk-Inserts konstant etwa ein Drittel
mehr Zeit. Die Kosten wachsen linear mit der Datenmenge. Zum Vergleich: PostgreSQL prüft
`NOT NULL`/`CHECK`/Fremdschlüssel **immer**, dieser Aufwand ist in den relationalen Insert-Zeiten schon enthalten.
Die 9 Negativtests (`SchemaValidationTest`) zeigen, dass ungültige Dokumente zuverlässig mit Fehlercode 121
abgelehnt werden. Ohne Validator hätte MongoDB z. B. einen Track mit `durationSec = 0` klaglos gespeichert.

## Bonus B3: MongoDB Atlas (Cloud)

Rohdaten: `results/benchmark_2026-12-01_20-34-28_atlas.{csv,md,json}` und zum Vergleich, direkt danach gemessen,
`results/benchmark_2026-12-01_20-44-04_local.{csv,md,json}`. Beide Läufe starten im selben App-Container. Nur die
MongoDB-URI zeigt einmal auf den Atlas-Cluster (Free Tier M0, MongoDB 8.0, 3-Knoten-Replica-Set) und einmal auf die
lokale Instanz (MongoDB 7.0, Single-Node-Replica-Set). Die Zugangsdaten kommen aus einer Umgebungsvariable und stehen nicht im Repo:

```powershell
docker compose run --rm -e "SPRING_DATA_MONGODB_URI=$env:ATLAS_URI" app --mode=ping
docker compose run --rm -e "SPRING_DATA_MONGODB_URI=$env:ATLAS_URI" app --mode=benchmark --variants=mongo,mongo-ref --scales=100,1000,10000 --label=atlas
docker compose run --rm app --mode=benchmark --variants=mongo,mongo-ref --scales=100,1000,10000 --label=local
```

Wegen der Speichergrenze von 512 MB im Free Tier messen wir bis 10.000 Playlists.

### Ergebnisse bei 10.000 Playlists (Median, ms)

| Operation | embedded lokal | embedded Atlas | Faktor | referencing lokal | referencing Atlas | Faktor |
|---|---:|---:|---:|---:|---:|---:|
| Ping (Round-Trip) | 0,13 | 16,0 | 123× | 0,11 | 16,7 | 152× |
| Insert (Bulk) | 607 | 19.330 | **32×** | 583 | 25.905 | **44×** |
| Find a) alle vollständig | 428 | 2.224 | 5,2× | 1.279 | 6.610 | 5,2× |
| Find b) Filter | 34,9 | 260 | 7,5× | 272 | 1.249 | 4,6× |
| Find c) Filter + Projektion | 6,69 | 49,8 | 7,4× | 192 | 891 | 4,6× |
| Find d) + Sortierung | 7,26 | 54,5 | 7,5× | 208 | 868 | 4,2× |
| Aggregation Top-10 | 62,5 | 193 | 3,1× | 1.905 | 8.864 | 4,7× |
| Update mit Filter (Owner) | 7,25 | 42,0 | 5,8× | 3,48 | 43,3 | 12× |
| Update ohne Filter (alle) | 65,8 | 4.498 | **68×** | 63,3 | 744 | 12× |
| Künstler umbenennen | 33,8 | 186 | 5,5× | 1,97 | 20,0 | 10× |
| Delete mit Filter | 14,7 | 77,0 | 5,2× | 33,1 | 124 | 3,8× |

Faktor = Atlas / lokal. Die Werte für 100 und 1.000 Playlists stehen in den Rohdaten und zeigen dasselbe Muster.

### Interpretation

- **Jeder Round-Trip kostet ~16 ms statt 0,1 ms.** Damit hat jede Operation in der Cloud eine Untergrenze. Kleine
  Operationen bestehen fast nur noch aus Latenz: Künstler umbenennen im Referencing-Modell ist **ein** Update auf ein
  Dokument und dauert 20 ms, also ein Round-Trip plus 2–3 ms. Update mit Filter im Referencing-Modell braucht zwei
  Round-Trips (erst die User-ID holen, dann updaten) und landet bei 43 ms. Lokal gewinnt referencing dieses Update,
  in der Cloud liegen beide Modelle gleichauf. **Die Zahl der Round-Trips wird wichtiger als die Arbeit in der Datenbank.**
- **Unsere Erwartung zu Bulk-Inserts war falsch.** Wir dachten, `insertMany` mit wenigen großen Requests leidet
  kaum unter der Latenz. Tatsächlich ist der Insert mit 32–44× der am stärksten betroffene Fall. Gründe:
  1. Atlas ist ein **3-Knoten-Replica-Set** mit Write Concern `majority` (Standard). Jeder Batch ist erst bestätigt,
     wenn ein zweiter Knoten ihn repliziert hat. Lokal ist der einzige Knoten schon die Mehrheit.
  2. Bei 10.000 Playlists müssen ≈ 30 MB über die Upload-Leitung, beim Referencing-Modell zusätzlich die Collections
     `users`, `artists` und `tracks` mit ihren Indizes.
  3. Das Free Tier begrenzt den Schreibdurchsatz (geteilte Hardware, siehe Streuung unten).
- **Update ohne Filter (68×) bestätigt die Dokumentgröße als Kostenfaktor.** Embedded schreibt 10.000 große
  Dokumente (~3 KB inkl. Track-Array) um, die alle ins Oplog und zu den Secondaries repliziert werden. Referencing
  ändert nur kleine Playlist-Dokumente und ist in Atlas **6× schneller** als embedded, lokal sind beide gleich schnell.
  Lokal ist dieser Unterschied unsichtbar, erst die Replikation über ein echtes Netzwerk macht ihn sichtbar.
- **Lesen wird 3–7,5× langsamer.** Find a) überträgt alle 10.000 Dokumente (~30 MB), dort bestimmt die Bandbreite die
  Zeit. Bei der Aggregation läuft die ganze Pipeline auf dem Server und nur das kleine Ergebnis wird übertragen. Ihr
  Faktor von 3,1× (embedded) bzw. 4,7× (referencing, mit `$lookup`) zeigt deshalb vor allem, dass die geteilte
  M0-Hardware langsamer rechnet als unser lokaler Rechner mit 20 Kernen.
- **Embedded bleibt in der Cloud bei allen Lesezugriffen schneller als referencing** (Find c: 50 ms vs. 891 ms). Der
  relative Abstand wird kleiner, weil die feste Latenz von ~16 ms die sehr kurzen Embedded-Zeiten stärker trifft.
- **Streuung:** Die Lesezugriffe sind stabil (Variationskoeffizient 1–5 %). Schreibzugriffe haben einzelne Ausreißer
  von 2–5 s, z. B. Künstler umbenennen embedded: Median 186 ms, Maximum 4.025 ms; Update ohne Filter: 727 bis
  5.489 ms. Das passt zu einem Free Tier auf geteilter Hardware mit Throttling. Deshalb berichten wir den Median, der
  solche Ausreißer abfängt.

**Fazit B3:** In der Cloud zählen die **Zahl der Round-Trips** und die **übertragene Datenmenge** mehr als die
Rechenzeit der Datenbank. Für eine Anwendung heißt das: wenige, gebündelte Requests, Projektionen statt ganzer Dokumente,
und bei Write-lastigen Workloads kleine Dokumente. Das Embedded-Modell bleibt für die Detailseite (ein Dokument, ein
Request) die beste Wahl. Updates an großen eingebetteten Dokumenten werden durch die Replikation aber deutlich teurer.

## Bonus B7: K6-Lasttests (10.000 Playlists, parallele Last)

Rohdaten: `results/k6_read_2026-11-30T19-43-33.md` und `results/k6_write_2026-11-30T19-45-26.md`.
Die App läuft als Container, K6 ebenfalls im Docker-Netzwerk. Pro Variante gibt es ein eigenes Szenario
(nacheinander, je 30 s). Gemessen wird die **HTTP-Gesamtzeit** inklusive Spring MVC und JSON.

### Read-Mix (20 virtuelle User)

| Operation | Variante | avg (ms) | p95 (ms) | Durchsatz (Iterationen/s) |
|---|---|---:|---:|---:|
| Find b) Filter | Relational | 190,2 | 304,9 | 38,9 |
| | **Mongo embedded** | **90,4** | **152,1** | **79,8** |
| | Mongo referencing | 1.059,0 | 2.068,4 | 6,0 |
| Find c) Projektion | Relational | 36,2 | 61,9 | |
| | **Mongo embedded** | **15,2** | **25,7** | |
| | Mongo referencing | 796,6 | 1.290,4 | |
| Aggregation | **Relational** | **81,2** | **111,8** | |
| | Mongo embedded | 222,3 | 262,5 | |
| | Mongo referencing | 6.895,9 | 9.296,2 | |
| Liste + Detailseite | Relational | 86,0 | 185,4 | |
| | **Mongo embedded** | **6,0** | **13,2** | |
| | Mongo referencing | 10,2 | 23,6 | |

- Unter paralleler Last bleibt das Bild aus dem Einzel-Benchmark erhalten. Embedded schafft beim Read-Mix den
  **doppelten Durchsatz** von PostgreSQL. PostgreSQL bleibt bei der Aggregation 2,7× schneller.
- **Liste + Detailseite: 86 ms vs. 6 ms.** Die Listenseite ist relational teuer: Für `trackCount`/`totalDurationSec`
  muss PostgreSQL **alle** Playlists gruppieren und sortieren, bevor `LIMIT 20` greift. Mongo sortiert die
  vorberechneten Felder und liest nur 20 Dokumente. Relational ließe sich das mit einer Subquery
  (erst Playlists sortieren und limitieren, dann aggregieren) oder einer materialisierten Spalte beheben.
  Das ist genau die Denormalisierung, die Mongo von Haus aus macht.
- Referencing bricht unter Last ein (Aggregation p95 9,3 s): Viele parallele `$lookup`-Pipelines konkurrieren
  um dieselben Ressourcen.

### CRUD-Zyklus (10 virtuelle User: Create → Read → Update → Delete)

| Operation | Relational | Mongo embedded | Mongo referencing |
|---|---:|---:|---:|
| Create (10 Zufalls-Tracks) | **9,8** | 50,1 | 30,5 |
| Read (Detailseite per ID) | 1,1 | **1,0** | 1,3 |
| Update (Name, isPublic) | **3,2** | 4,6 | 4,9 |
| Delete | **2,6** | 3,6 | 3,4 |
| Zyklen/s | **84,7** | 64,0 | 71,8 |

(avg in ms, 0 fehlgeschlagene Checks)

- **Einzeloperationen per ID** liegen bei allen Varianten im Bereich von 1–5 ms. Bei Primärschlüssel-Zugriffen
  sind alle drei schnell genug, der Unterschied ist für Benutzer nicht spürbar.
- **Create ist im Embedded-Modell am teuersten (50 ms):** Es gibt keine Track- oder User-Collection. Die
  zufälligen Tracks und der Owner müssen per Aggregation (`$sample`, `$unwind`, `$match` auf `tracks.trackId`)
  aus bestehenden Playlists **zusammengesucht und kopiert** werden. Relational ist das ein
  `ORDER BY random() LIMIT 10` auf `track` plus INSERTs. Das ist der Schreib-Preis eines Modells, das rein für
  die Leseseite optimiert ist.
