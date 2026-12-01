# Bonus-Vorschlag – Projekt „BeatBase“

**Fach:** DBI – Relationale Datenbanken vs. MongoDB
**Team:** Felix Eidler, Jurij Trampusch
**Datum:** 30.11.2026

---

## 1. Projektidee in einem Satz

**BeatBase** ist das Backend einer Musik-Streaming-Plattform: Nutzer erstellen Playlists aus Tracks
von Künstlern. Wir vergleichen dieselbe Domäne in **PostgreSQL (JPA/Hibernate)** und **MongoDB
(Spring Data MongoDB)**. Das Mongo-Modell ist auf die **Playlist-Detailseite** im Frontend optimiert:
ein Dokument enthält eine komplette Playlist mit allen Tracks, Künstlern, Owner und Gesamtdauer.

**Tech-Stack:** Java 21, Spring Boot 3, Maven, PostgreSQL 16 + Flyway, MongoDB 7, Datafaker
(fester Seed 42), JUnit 5 + Testcontainers, K6, Docker Compose.

## 2. Pflichtteil (zur Einordnung, nicht Teil der Verhandlung)

| Bereich | Inhalt |
|---|---|
| Relationales Modell | `User`, `Artist`, `Track`, `Playlist`, `PlaylistTrack` (m:n mit `position`, `addedAt`), LAZY-Fetching + `JOIN FETCH` gegen das N+1-Problem |
| Seeder | skalierbar von 10 bis 100.000 Playlists, gleicher Seed für beide DBs → inhaltlich identische Daten |
| MongoDB | Embedded-Modell `playlists` (Owner, Tracks und Artist eingebettet), Begründung in `docs/JSON_MODELL.md` |
| Benchmarks | Writes (100 / 1.000 / 100.000), 4 Finds (ohne Filter, Filter, Filter+Projektion, Filter+Projektion+Sortierung), 2 Updates, 1 Delete – jeweils relational **und** Mongo |
| Ausgabe | Tabelle in der Konsole + Export nach `results/*.csv` / `*.md`, Interpretation in `docs/ERGEBNISSE.md` |

## 3. Einheitliche Messmethode (gilt für alle Module)

Damit die Zahlen vergleichbar sind, messen wir in allen Modulen gleich:

- **Gleiche Daten:** Datafaker mit `new Random(42)` → beide DBs bekommen exakt dieselben Datensätze.
- **Gleiche Umgebung:** beide DBs im selben Docker-Compose-Setup auf demselben Rechner;
  Hardware und Docker-Ressourcen werden im Report angegeben.
- **Warm-up:** Ein globaler Warm-up-Durchgang (1.000 Playlists) und der erste Lauf jeder Find-/Update-Operation
  werden verworfen (JIT-Kompilierung, Connection-Pool, DB-Caches).
- **Wiederholungen:** 5 gemessene Durchläufe für Finds und Updates, 3 für Inserts und Deletes (dafür muss die DB
  vor jedem Lauf geleert bzw. neu befüllt werden, was bei 100.000 Playlists mehrere Minuten dauert). Wir berichten
  **Median** und Mittelwert sowie Min/Max und Standardabweichung.
- **Zeitmessung:** `System.nanoTime()` bzw. Spring `StopWatch` direkt um die DB-Operation.
  Die Ergebnisse werden vollständig materialisiert (z. B. `size()` auf der Ergebnisliste), damit
  Lazy-Loading bzw. Cursor-Iteration mitgemessen wird.
- **Reproduzierbar:** ein Befehl (`docker compose run --rm app --mode=benchmark --all`) erzeugt alle Zahlen neu.
  Die App läuft dabei als Container im selben Docker-Netzwerk wie die DBs (Begründung in `docs/ERGEBNISSE.md`).

## 4. Geplante Bonus-Module

### Übersicht

| # | Modul | Angestrebte Punkte |
|---|---|---:|
| B1 | Aggregation: Top-10-Künstler pro Land | 0,5 |
| B2 | Referencing-Modell + Vergleich zwischen drei Modellen | 1,0 |
| B3 | Cloud: MongoDB Atlas vs. lokal | 0,5 |
| B4 | JSON-Schema-Validierung | 0,75 |
| B5 | Index-Vergleich inkl. `explain()` | 1,0 |
| B6 | Frontend (React + Vite) | 1,5 |
| B7 | Lasttests mit K6 über REST | _Vorschlag:_ 0,5 |
| B8 | „Etwas Cooles“: Smart Playlist Generator + Live-Dashboard | _Vorschlag:_ 0,5 |
| | **Summe** | **6,25** |

> Die Punkte bei B7 und B8 sind unsere Vorschläge. Wir passen sie gerne an Ihre Einschätzung an.

---

### B1 – Aggregation (0,5 P.)

**Was:** Für jedes Land die 10 Künstler, die am häufigsten in **öffentlichen** Playlists vorkommen.

- **MongoDB:** Aggregation-Pipeline mit `Aggregation.newAggregation(...)`:
  `$match (isPublic)` → `$unwind tracks` → `$group (owner.country, tracks.artist.name)` →
  `$sort` → `$group` pro Land + `$slice` / `$limit 10`
- **SQL:** native Query mit `JOIN`s über `playlist → playlist_track → track → artist` und `users`,
  `GROUP BY`, Window-Funktion `ROW_NUMBER() OVER (PARTITION BY country ...)` für die Top 10.

**Messmethode:** Laufzeit aller Varianten bei 100 / 1.000 / 100.000 Playlists (läuft im CRUD-Benchmark mit). Zusätzlich prüfen
wir automatisch, dass beide Varianten **dasselbe Ergebnis** liefern (JUnit-Test).

**Erwartung/Diskussion:** Im Embedded-Modell muss Mongo nicht joinen, `$unwind` vervielfacht aber
die Dokumente. SQL profitiert von Indizes auf den Fremdschlüsseln.

---

### B2 – Referencing-Modell (1,0 P.)

**Was:** Eigenes Spring-Profil `mongo-referencing` mit normalisierten Collections `users`, `artists`,
`tracks` und `playlists`. Eine Playlist speichert nur noch `ownerId` und eine Liste von
`{trackId, position, addedAt}`. Für die Detailseite wird mit `$lookup` (Aggregation) wieder
zusammengesetzt.

**Messmethode:** **Alle Pflicht-Benchmarks** (Writes, 4 Finds, 2 Updates, 1 Delete) laufen erneut
→ Vergleich **Relational vs. Mongo embedded vs. Mongo referencing** in einer gemeinsamen Tabelle.
Zusätzlich messen wir den Fall, in dem Embedding schlecht abschneidet: **Künstler umbenennen**
(embedded: `updateMulti` mit `arrayFilters` über alle Playlists; referencing: ein einziges Dokument).

**Erkenntnisziel:** Wann lohnt sich Embedding (häufig lesen, selten ändern), wann Referencing
(häufige Updates an geteilten Daten, große oder unbeschränkte Arrays)?

---

### B3 – Cloud: MongoDB Atlas (0,5 P.)

**Was:** Profil `mongo-atlas`, das sich über `spring.data.mongodb.uri` mit einem Atlas-Cluster
(Free Tier M0) verbindet. Die Zugangsdaten stehen nur in einer Umgebungsvariable und **nicht** im Repo.

**Messmethode:** Dieselben Benchmarks gegen Atlas und gegen die lokale Instanz (wegen der
M0-Speichergrenze von 512 MB bis maximal 10.000 Playlists). Zusätzlich messen wir die reine
Round-Trip-Latenz (`ping`-Command).

**Diskussion:** Netzwerklatenz gegenüber Rechenzeit. Wir zeigen, warum viele kleine Requests (z. B.
N+1 oder Einzel-Inserts) in der Cloud besonders teuer sind und Bulk-Operationen deutlich mehr bringen.
Dazu kommen die Grenzen des Free Tiers (geteilte Ressourcen, Throttling).

---

### B4 – JSON-Schema-Validierung (0,75 P.)

**Was:** `$jsonSchema`-Validator für die Collection `playlists`, angelegt über `MongoJsonSchema`
und `CollectionOptions.validator(...)`:

- Pflichtfelder: `name`, `owner`, `createdAt`, `isPublic`, `tracks`
- Typen: `isPublic` ist `bool`, `createdAt` ist `date`, `tracks` ist ein `array`
- Regeln: `tracks[].durationSec > 0`, `trackCount >= 0`, `name` ist nicht leer

**Tests (JUnit + Testcontainers):** Negativtests verletzen das Schema absichtlich (fehlendes Feld,
falscher Typ, `durationSec = 0`) und erwarten eine `DataIntegrityViolationException` bzw.
`MongoWriteException`. Ein Positivtest prüft, dass gültige Dokumente akzeptiert werden.

**Messmethode:** Insert-Laufzeit **mit und ohne Validator** bei 1.000 / 10.000 / 100.000 Playlists →
Overhead der Validierung in Prozent.

---

### B5 – Index-Vergleich (1,0 P.)

**Was:** Indizes auf `owner.country`, `isPublic`, `totalDurationSec`, `trackCount`, `owner.username` und
`tracks.artist.name` (Multikey-Index), außerdem ein zusammengesetzter ESR-Index passend zum Filter-Find. Sie werden
über `IndexOperations` zur Laufzeit umgeschaltet (drei Modi: keine / Einzel-Indizes / + Compound). Als Vergleich
dient PostgreSQL mit den Indizes aus dem Grundschema (Fremdschlüssel-Indizes, UNIQUE auf `username`).

**Messmethode:**
- Finds b)–d), Künstler-Suche, Updates und Delete mit Filter jeweils **in allen drei Index-Modi**
  (Find a) liest ohne Filter alle Dokumente, dort bringt ein Index nichts)
- `explain("executionStats")`: Gewinnerplan (**COLLSCAN vs. IXSCAN**), `totalDocsExamined`,
  `totalKeysExamined`, `executionTimeMillis`, tabellarisch im Report
- Kosten der Indizes: Insert-Laufzeit mit und ohne Indizes (Indizes beschleunigen Reads,
  verlangsamen aber Writes)

---

### B6 – Frontend (1,5 P.)

**Was:** React + Vite (TypeScript), spricht nur mit unserer eigenen REST-API (kein Swagger).

- **Playlists:** Liste mit Paging und Länderfilter sowie eine **Detailseite** mit allen
  Tracks, Künstlern, Gesamtdauer und Owner
- **CRUD-Buttons:** Playlist anlegen, lesen, bearbeiten, löschen
- **Benchmark-Steuerung:** Variante wählen (relational / embedded / referencing),
  Skalierung (100 / 1.000 / 10.000 / 100.000) → Benchmark starten
- **Index & Schema:** Index-Modus (keine / einzeln / compound) und JSON-Schema-Validator umschalten,
  `explain()` ausführen, Schema-Negativtests live auslösen
- **Visualisierung:** Laufzeiten als Balkendiagramm (gruppiert nach Operation, eine Farbe pro DB-Variante)

**Nachweis:** kurze Live-Demo im Prüfungsgespräch und Screenshots im README.

---

### B7 – Lasttests mit K6 (Vorschlag: 0,5 P.)

**Was:** REST-Endpunkte `/api/{rel|mongo}/playlists/...` für jede Benchmark-Operation, dazu
K6-Skripte unter `k6/`: ein Read-Mix (20 virtuelle User) und ein CRUD-Zyklus (10 virtuelle User), je 30 s
pro Variante mit konstanter Last, nacheinander. VUs und Dauer sind per `-e VUS=… -e DURATION=…` einstellbar.

**Messmethode:** Wir werten **p95-Latenz, Durchschnitt und Requests/s** pro Operation und DB aus.
So sehen wir das Verhalten unter **paralleler Last** (Connection-Pool, Locking), was der
Einzel-Benchmark in JUnit nicht zeigt.

---

### B8 – „Etwas Cooles“ (Vorschlag: 0,5 P.)

Wir schlagen zwei kleine, zusammenhängende Features vor:

1. **Smart Playlist Generator:** Der Nutzer wählt Genre, Jahrzehnt und eine Zieldauer. Eine
   Aggregation (`$match` → `$sample` → `$group`) stellt daraus automatisch eine Playlist zusammen
   und speichert sie. Das gleiche Feature bauen wir zum Vergleich auch in SQL.
2. **Live-Dashboard mit Change Streams:** `ReactiveMongoTemplate.changeStream(...)` + Server-Sent
   Events. Das Frontend zeigt live an, wenn Playlists angelegt, geändert oder gelöscht werden
   (z. B. während ein Benchmark oder K6-Test läuft). Dafür startet MongoDB lokal als Single-Node-Replica-Set.

> Falls nur eines der beiden Features gewertet wird, priorisieren wir den **Smart Playlist Generator**.

---

## 5. Reihenfolge und Abgabeumfang

1. Pflichtteil (relational → Mongo embedded → CRUD-Benchmarks)
2. B5 Index-Vergleich und B1 Aggregation (wenig Aufwand, viel Erkenntnisgewinn)
3. B2 Referencing (nutzt die vorhandenen Benchmarks wieder)
4. B4 JSON-Schema und B7 K6
5. B6 Frontend, danach B3 Atlas und B8

Jedes Bonus-Modul liegt in einem **eigenen Package bzw. Spring-Profil** und wird mit Ergebnissen
in `docs/ERGEBNISSE.md` dokumentiert. Nicht freigegebene Module setzen wir nicht um.

## 6. Bitte um Rückmeldung

- Sind die angestrebten Punkte so in Ordnung?
- Wie viele Punkte gibt es für **K6 (B7)** und **„Etwas Cooles“ (B8)**?
- Reicht für B3 (Atlas) wegen der Speichergrenze des Free Tiers eine maximale Skalierung von 10.000 Playlists?

## 7. Stand der Umsetzung

Wir haben den Pflichtteil und alle Module bereits prototypisch umgesetzt. Sie können also direkt
beurteilen, was dahintersteckt (Details im `README.md`):

| # | Modul | Stand | Wo |
|---|---|---|---|
| – | Pflicht: Relational, Mongo embedded, CRUD-Benchmarks | ✔ gemessen (100 / 1.000 / 100.000) | `results/`, `docs/ERGEBNISSE.md` |
| B1 | Aggregation | ✔ SQL, embedded und referencing liefern identische Top-10 (Test) | `topArtistsByCountry` |
| B2 | Referencing-Modell | ✔ alle Benchmarks als Vergleich zwischen drei Modellen | `mongo/referencing` |
| B3 | Atlas | ✔ gemessen (M0, 100 / 1.000 / 10.000), Vergleich mit lokal + Ping | `results/*_atlas.*`, `docs/ERGEBNISSE.md` |
| B4 | JSON-Schema | ✔ Validator, 9 Negativtests, Insert mit/ohne Validator | `bonus/schema` |
| B5 | Index-Vergleich | ✔ 3 Index-Modi, `explain()`-Auswertung | `bonus/index` |
| B6 | Frontend | ✔ React + Vite, 5 Ansichten | `frontend/` |
| B7 | K6 | ✔ Read- und CRUD-Lasttests | `k6/` |
| B8 | Smart Playlist + Live-Dashboard | ✔ beide umgesetzt | `bonus/smart`, `bonus/live` |
