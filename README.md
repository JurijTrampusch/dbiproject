# BeatBase: PostgreSQL vs. MongoDB

DBI-Projekt: eine Musik-Streaming-Plattform (User, Artists, Tracks, Playlists), dreimal implementiert
und vermessen:

| Variante | Technik | Modell |
|---|---|---|
| **Relational** | PostgreSQL 16 + Spring Data JPA/Hibernate + Flyway | normalisiert, m:n über `playlist_track` |
| **Mongo embedded** | MongoDB 7 + Spring Data MongoDB (`MongoTemplate`) | ein Dokument = eine Playlist-Detailseite |
| **Mongo referencing** (Bonus) | MongoDB 7, eigene DB `beatbase_ref` | normalisiert, `$lookup` |

Alle drei Varianten implementieren das gemeinsame Interface `PlaylistBenchmarkRepository` und
bekommen **identische Daten** (Datafaker, Seed 42). Ein Integrationstest beweist, dass jede
Operation in allen Varianten dasselbe Ergebnis liefert.

## Schnellstart (Voraussetzungen: JDK 21+, Docker)

```bash
docker compose up -d                       # PostgreSQL (Port 15432) + MongoDB-Replica-Set (Port 37017)
./mvnw -DskipTests package                 # baut target/beatbase.jar (Frontend ist schon eingebaut)
java -jar target/beatbase.jar --mode=seed --db=all --count=1000
java -jar target/beatbase.jar              # → http://localhost:8080 (Frontend + REST-API)
```

Windows-PowerShell: `.\mvnw.cmd` statt `./mvnw`.

## Benchmarks

> **Wichtig für faire Zahlen:** Unter Docker Desktop (Windows/macOS) läuft jeder Zugriff von
> `localhost` in einen Container über eine Port-Weiterleitung. Das kostet pro Round-Trip mehrere
> Millisekunden. Ein JDBC-Batch-Insert von 175.000 Zeilen dauerte so **8,2 s statt 0,27 s**.
> Die offiziellen Messungen laufen deshalb **als Container im selben Docker-Netzwerk**:

```bash
./mvnw -DskipTests package && docker compose build app
docker compose run --rm app --mode=benchmark --all          # CRUD: 100 / 1.000 / 100.000 Playlists, alle Varianten
docker compose run --rm app --mode=benchmark-bonus          # Index-Vergleich + JSON-Schema-Validator
```

Ergebnisse landen in `results/`: `benchmark_<datum>.csv` (Excel), `.md` (Tabelle), `.json` (Frontend).
Eine Interpretation steht in [`docs/ERGEBNISSE.md`](docs/ERGEBNISSE.md).

### Alle CLI-Modi

| Befehl | Zweck |
|---|---|
| `--mode=seed --db=relational --count=1000 [--strategy=jpa\|jdbc]` | DB leeren und seeden (`--db=rel,mongo,mongo-ref` oder `all`) |
| `--mode=benchmark --all` | CRUD-Benchmark, alle Varianten, Skalierungen 100 / 1.000 / 100.000 |
| `--mode=benchmark --scales=100,1000 --variants=rel,mongo --runs=5 --write-runs=3 --label=test` | eigene Konfiguration |
| `--mode=benchmark-index [--scales=10000,100000]` | Bonus B5: Finds mit/ohne Index + `explain()` |
| `--mode=benchmark-schema [--scales=1000,10000,100000]` | Bonus B4: Insert mit/ohne `$jsonSchema` |
| `--mode=aggregation` | Bonus B1: Top-10-Künstler/Land in allen Varianten + Gleichheitsprüfung |
| `--mode=ping [--count=50]` | Latenz (z. B. für Atlas) |

Ohne `--mode` startet der Webserver.

### Messmethode (kurz)

- Seed-Daten werden pro Skalierung **einmal** erzeugt (nicht gemessen) und für alle Varianten verwendet.
- **Globaler Warm-up-Durchgang** (1.000 Playlists, alle Operationen) wird verworfen (JIT, Connection-Pools, Caches).
- Finds/Updates: 1 verworfener Warm-up-Lauf + 5 gemessene Läufe → **Median**. Inserts: 3 Läufe,
  vorher DB leeren. Delete: 3 Läufe, vor jedem weiteren Lauf neu seeden (nicht gemessen).
- `System.nanoTime()` direkt um den Repository-Aufruf, **inklusive Materialisierung** in dieselben DTOs.
- Beide DBs bekommen gleich viel Cache (1 GB `shared_buffers` bzw. WiredTiger-Cache).
- Nach dem Seeden wird in PostgreSQL `ANALYZE` ausgeführt (Statistiken für den Query-Planer).

## Frontend (Bonus B6)

React + Vite + TypeScript, ohne Chart-Bibliothek (eigene SVG-Charts). Es wird mit dem Jar unter
http://localhost:8080 ausgeliefert. Ansichten:

- **Playlists**: Variante wählen, Liste mit Länderfilter, Detailseite, Anlegen, Bearbeiten, Löschen, Neu seeden (mit Zeitmessung)
- **Benchmark**: Variante/Skalierung/Läufe wählen, starten, Fortschritt, Ergebnisse als Balkendiagramm + Tabelle
- **Index & Schema**: Indizes zur Laufzeit umschalten, `explain()`, Validator an/aus, ungültige Dokumente testen
- **Aggregation & Smart Mix**: Top-10-Künstler aller Varianten im Vergleich, Smart Playlist Generator
- **Live**: MongoDB Change Streams per Server-Sent Events (Änderungen/s während eines Benchmarks)

### Screenshots

| | |
|---|---|
| ![Playlists: Liste und Detailseite](docs/screenshots/01-playlists.png) | ![Benchmark: Balkendiagramm 100.000 Playlists](docs/screenshots/02-benchmark.png) |
| **Playlists**: Liste mit Länderfilter und Paging, Detailseite mit Bearbeiten/Löschen | **Benchmark**: CRUD-Ergebnis bei 100.000 Playlists, alle drei Varianten (log. Skala) |
| ![Index-Benchmark](docs/screenshots/03-index-bars.png) | ![explain()-Auswertung des Index-Benchmarks](docs/screenshots/03-index-explain.png) |
| **Index-Benchmark**: ohne Index / Einzel-Indizes / ESR-Compound bei 100.000 Playlists | **`explain("executionStats")`**: COLLSCAN vs. IXSCAN, geprüfte Keys/Docs je Index-Modus |
| ![Index & Schema](docs/screenshots/04-index-schema.png) | ![Smart Playlist Generator](docs/screenshots/05-aggregation-smartmix.png) |
| **Index & Schema**: Index-Modus zur Laufzeit umschalten, `explain()` live | **Smart Playlist Generator**: Genre + Jahrzehnt + Zieldauer → Playlist |
| ![Live-Dashboard](docs/screenshots/06-live.png) | |
| **Live**: Change Streams per Server-Sent Events während eines Seed-Laufs | |

Entwicklung mit Hot-Reload: `cd frontend && npm install && npm run dev` → http://localhost:5173
(leitet `/api` an :8080 weiter). `npm run build` schreibt nach `src/main/resources/static`.

## Tests

```bash
./mvnw test                 # Unit- + Integrationstests (Testcontainers startet eigene PostgreSQL/MongoDB-Container)
./mvnw test -Pbenchmark     # nur die @Tag("benchmark")-Tests (Laufzeiten im Log + target/results)
```

| Test | prüft |
|---|---|
| `SeedDataGeneratorTest` | Determinismus (Seed 42), Mengengerüst, eindeutige Namen |
| `VariantConsistencyTest` | **alle Operationen liefern in allen 3 Varianten identische Ergebnisse**, CRUD-Roundtrip |
| `NPlusOneTest` | JOIN FETCH = 1 SQL-Abfrage, naiv = > 100 Abfragen (Hibernate-Statistik) |
| `RelationalSeederTest` | JPA- und JDBC-Seeder gleichwertig, keine ID-Kollision (pooled-lo) |
| `SchemaValidationTest` | 9 absichtlich ungültige Dokumente → `DataIntegrityViolationException` / `MongoWriteException` (Code 121) |
| `IndexExplainTest` | COLLSCAN ohne Index, IXSCAN mit Index, ESR-Index ohne SORT-Stufe |
| `RestApiTest` | REST-Endpunkte für Frontend und K6 |
| `BenchmarkTest` (`@Tag("benchmark")`) | CRUD-, Index- und Schema-Benchmark mit Testcontainers |

## K6-Lasttests

```bash
docker compose --profile app up -d app                          # App im Docker-Netzwerk starten
docker compose run --rm app --mode=seed --db=all --count=10000
docker compose --profile k6 run --rm k6 run /scripts/read.js    # Finds + Detailseite + Aggregation
docker compose --profile k6 run --rm k6 run /scripts/write.js   # Create → Read → Update → Delete
```

Git Bash unter Windows: `MSYS_NO_PATHCONV=1` voranstellen, sonst wird `/scripts/...` in einen Windows-Pfad umgeschrieben.

Pro Variante ein Szenario, nacheinander (20 VUs bzw. 10 VUs, je 30 s). Die Auswertung (avg, p95, req/s)
wird als Markdown + JSON nach `results/k6_*.md` geschrieben. Parameter: `-e VUS=50 -e DURATION=60 -e VARIANTS=rel,mongo`.

## MongoDB Atlas (Bonus B3)

Gemessen wird wie lokal aus dem App-Container heraus. Die Variable `SPRING_DATA_MONGODB_URI` ersetzt dabei
die lokale MongoDB durch den Atlas-Cluster (PostgreSQL bleibt lokal, wird hier aber nicht gemessen):

```powershell
$env:ATLAS_URI = "mongodb+srv://<user>:<pw>@<cluster>.mongodb.net/beatbase?retryWrites=true&w=majority"
docker compose run --rm -e "SPRING_DATA_MONGODB_URI=$env:ATLAS_URI" app --mode=ping
docker compose run --rm -e "SPRING_DATA_MONGODB_URI=$env:ATLAS_URI" app --mode=benchmark --variants=mongo,mongo-ref --scales=100,1000,10000 --label=atlas
docker compose run --rm app --mode=ping                                                                   # Vergleich lokal
docker compose run --rm app --mode=benchmark --variants=mongo,mongo-ref --scales=100,1000,10000 --label=local
```

Ohne Docker geht es auch mit dem Profil `atlas`: `java -jar target/beatbase.jar --spring.profiles.active=atlas --mode=ping`
(liest `ATLAS_URI`). Die Zugangsdaten kommen nur aus der Umgebungsvariable und stehen nie im Repo. Das Free Tier (M0)
hat 512 MB Speicher, deshalb sind dort höchstens ca. 10.000 Playlists möglich.

## Spring-Profile

| Profil | Wirkung |
|---|---|
| *(keins)* | alle drei Varianten aktiv |
| `relational`, `mongo-embedded`, `mongo-referencing` | nur diese Variante(n), kombinierbar: `--spring.profiles.active=relational,mongo-embedded` |
| `atlas` | MongoDB-URI aus `ATLAS_URI` |

## REST-API (Auszug)

| Methode + Pfad | Beschreibung |
|---|---|
| `GET /api/{rel\|mongo\|mongo-ref}/playlists?country=AT&page=0&size=20` | Liste (Projektion) |
| `GET/PUT/DELETE /api/{v}/playlists/{id}`, `POST /api/{v}/playlists` | CRUD |
| `GET /api/{v}/ops/find-all\|find-filter\|find-projection\|find-sorted\|aggregation` | Benchmark-Operationen (Antwort: Anzahl + DB-Zeit) |
| `POST /api/{v}/ops/seed?count=…\|update-owner?owner=…\|update-all?value=…\|rename-artist?from=…&to=…\|delete-small` | schreibende Operationen |
| `GET /api/{v}/stats/top-artists`, `POST /api/{v}/smart-playlist` | Bonus |
| `POST /api/benchmark/{crud\|index\|schema}`, `GET /api/benchmark/status\|latest` | Benchmarks aus dem Frontend |
| `PUT /api/mongo/indexes?mode=NONE\|SINGLE\|COMPOUND`, `GET /api/mongo/explain` | Index-Bonus |
| `PUT /api/mongo/schema?enabled=true`, `POST /api/mongo/schema/test` | Schema-Bonus |
| `GET /api/live/stream` | Server-Sent Events (Change Streams) |

## Projektstruktur

```
src/main/java/at/beatbase/
├─ core/          gemeinsames Interface, DTOs, Seed-Generator (Datafaker), RepositoryRegistry
├─ relational/    JPA-Entities, Spring-Data-Repositories, RelationalSeeder (JPA + JDBC)
├─ mongo/
│  ├─ embedded/   PlaylistDocument, MongoSeeder, MongoPlaylistRepository, CollectionManager
│  └─ referencing/  users/artists/tracks/playlists + $lookup (Bonus B2)
├─ api/           @RestController (Frontend + K6)
├─ benchmark/     BenchmarkRunner, Measurement, CSV/MD/JSON-Export
├─ bonus/         index (B5), schema (B4), live (Change Streams), smart (Generator)
└─ cli/           --mode=seed|benchmark|…
src/main/resources/db/migration/   Flyway (V1__init_schema.sql)
frontend/   React + Vite        k6/   Lasttests        results/   Messergebnisse        docs/   Doku
```

## Dokumentation

- [`docs/BONUS_VORSCHLAG.md`](docs/BONUS_VORSCHLAG.md): Bonus-Module für die Lehrkraft
- [`docs/JSON_MODELL.md`](docs/JSON_MODELL.md): Embedded- vs. Referencing-Modell, Redundanz, Trade-offs
- [`docs/ERGEBNISSE.md`](docs/ERGEBNISSE.md): Messwerte und Interpretation

## Werkzeuge (optional)

`docker compose --profile tools up -d` → mongo-express auf http://localhost:8081, pgAdmin auf http://localhost:5050
(Login `admin@beatbase.local` / `admin`, Server: Host `postgres`, Port 5432, User/PW `beatbase`).
