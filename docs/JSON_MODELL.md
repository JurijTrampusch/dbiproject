# JSON-Modell: BeatBase in MongoDB

## 1. Ausgangspunkt: das relationale Modell

```
app_user 1 ──< playlist >── playlist_track ──< track >── 1 artist
   (owner)                 (position, added_at)
```

| Tabelle | Inhalt | bei 100.000 Playlists |
|---|---|---:|
| `app_user` | id, username (UNIQUE), email, country, created_at | 20.000 |
| `artist` | id, name (UNIQUE), genre, country | 5.000 |
| `track` | id, title, duration_sec, release_year, artist_id → artist | 200.000 |
| `playlist` | id, name, description, is_public, created_at, owner_id → app_user | 100.000 |
| `playlist_track` | **m:n mit Zusatzattributen**: playlist_id, track_id, position, added_at | ≈ 1,75 Mio. |

`playlist_track` ist eine eigene JPA-Entity mit `@EmbeddedId` (playlistId + trackId) und `@MapsId`.
Ein einfaches `@ManyToMany` würde nicht reichen, weil die Beziehung eigene Attribute hat (`position`, `added_at`).

## 2. Gewähltes Modell: **Embedded**, optimiert auf die Playlist-Detailseite

Collection `playlists`, **ein Dokument = eine Playlist-Detailseite**:

```json
{
  "_id": { "$oid": "6762c1f0a1b2c3d4e5f60718" },
  "name": "Late Night Electronic",
  "description": "Aut quia et voluptatem ...",
  "isPublic": true,
  "createdAt": { "$date": "2024-06-14T21:03:11Z" },
  "owner": { "userId": 17, "username": "maxi.huber", "country": "AT" },
  "totalDurationSec": 4380,
  "trackCount": 18,
  "tracks": [
    {
      "position": 1,
      "trackId": 501,
      "title": "Neon Rain",
      "durationSec": 241,
      "releaseYear": 2021,
      "artist": { "artistId": 12, "name": "Synthwave Kid", "genre": "Electronic" },
      "addedAt": { "$date": "2024-06-20T08:15:00Z" }
    }
  ]
}
```

Java-Seite: `PlaylistDocument` (Record mit `@Document("playlists")`) mit den eingebetteten Records
`OwnerInfo`, `TrackEntry` und `ArtistInfo` (Package `at.beatbase.mongo.embedded`).

### Warum embedded?

1. **Read-Optimierung (Hauptgrund).** Die Detailseite im Frontend zeigt Name, Owner, alle Tracks mit
   Künstler und die Gesamtdauer. Im Embedded-Modell ist das **ein** `findById`, also ein Dokument
   in einem I/O-Vorgang, ohne Joins. Relational braucht es 4 Joins
   (`playlist ⋈ app_user ⋈ playlist_track ⋈ track ⋈ artist`). In JPA kommt dazu das Risiko
   des N+1-Problems.
2. **Daten, die zusammen gelesen werden, werden zusammen gespeichert.** Eine Playlist hat 5 bis 30 Tracks.
   Das Array ist **beschränkt** (bounded) und klein (ca. 3 KB pro Dokument, weit unter dem 16-MB-Limit).
3. **Vorberechnete Werte.** `trackCount` und `totalDurationSec` werden beim Schreiben berechnet.
   Filter, Projektion und Sortierung (Find c/d, Delete `trackCount < 8`) brauchen deshalb keine Aggregation
   und können einen Index nutzen. Relational muss dafür `GROUP BY` + `SUM()`/`COUNT()` gerechnet werden.
4. **Atomare Writes.** Eine Playlist samt Track-Liste wird mit einem einzigen Dokument-Write
   angelegt oder geändert. Das ist in MongoDB ohne Transaktion atomar.

### Wie wird die m:n-Beziehung abgebildet?

Die m:n-Beziehung Playlist ↔ Track wird **aus Sicht der Playlist aufgelöst**: Das Array `tracks`
enthält pro Eintrag die Attribute der Beziehung (`position`, `addedAt`) **und** eine Kopie der Track-
und Artist-Daten. Die Gegenrichtung („In welchen Playlists ist Track X?“) ist dadurch nicht
direkt modelliert. Sie geht nur über eine Abfrage auf `tracks.trackId` (Multikey-Index).

### Der Preis: Redundanz

| Redundante Information | Wie oft gespeichert (100.000 Playlists) |
|---|---|
| Artist-Name + Genre | in jedem Track-Eintrag: ≈ 1,75 Mio. Kopien statt 5.000 Zeilen |
| Track-Titel, Dauer, Jahr | ≈ 1,75 Mio. Kopien statt 200.000 Zeilen |
| Owner-Username + Land | in jeder Playlist: 100.000 Kopien statt 20.000 Zeilen |

**Folgen:**

- **Updates an geteilten Daten sind teuer.** Einen Künstler umzubenennen ist relational ein `UPDATE` einer
  einzigen Zeile. Embedded betrifft es **jede Playlist**, die einen Track des Künstlers enthält.
  Dafür braucht es `updateMulti` mit `arrayFilters`:
  ```java
  new Update().set("tracks.$[t].artist.name", newName)
              .filterArray(where("t.artist.name").is(oldName));
  ```
  Ohne Index auf `tracks.artist.name` ist das ein COLLSCAN über alle Dokumente.
  Im Benchmark ist das die Operation „Update Künstler umbenennen“.
- **Gefahr von Inkonsistenz.** Wird eine Kopie vergessen, zeigen Playlists unterschiedliche Namen für
  denselben Künstler. Fremdschlüssel oder Constraints gibt es nicht.
- **Speicherbedarf** ist höher (Feldnamen werden in jedem Dokument mitgespeichert, dazu die Kopien).
- **Track-zentrierte Abfragen** (z. B. der Smart Playlist Generator: „alle Rock-Tracks der 90er“)
  sind umständlich. Es gibt keine Track-Collection, die Tracks müssen per `$unwind` + `$group` aus allen
  Playlists herausgelöst und dedupliziert werden.
- **Neue Playlists anlegen**: Owner- und Track-Daten müssen aus bestehenden Dokumenten kopiert werden.

**Abwägung:** Bei einer Streaming-Plattform werden Playlists sehr viel öfter **gelesen** als Künstler
umbenannt. Künstlernamen und Track-Metadaten ändern sich praktisch nie. Die Redundanz ist deshalb ein
bewusster Tausch: schnelle Reads gegen seltene, teure Updates.

## 3. Alternative (Bonus B2): **Referencing**-Modell

Datenbank `beatbase_ref`, normalisiert wie das relationale Modell:

```js
// users
{ "_id": 17, "username": "maxi.huber", "email": "...", "country": "AT", "createdAt": ISODate("...") }
// artists
{ "_id": 12, "name": "Synthwave Kid", "genre": "Electronic", "country": "DE" }
// tracks
{ "_id": 501, "title": "Neon Rain", "durationSec": 241, "releaseYear": 2021, "artistId": 12 }
// playlists – die m:n-Beziehung als Array von Referenzen MIT Zusatzattributen
{ "_id": ObjectId("..."), "name": "...", "isPublic": true, "createdAt": ISODate("..."), "ownerId": 17,
  "tracks": [ { "position": 1, "trackId": 501, "addedAt": ISODate("...") } ] }
```

Die Detailseite wird mit `$lookup` zusammengesetzt:

```js
db.playlists.aggregate([
  { $lookup: { from: "users",   localField: "ownerId",          foreignField: "_id", as: "owner" } },
  { $unwind: "$owner" },
  { $lookup: { from: "tracks",  localField: "tracks.trackId",   foreignField: "_id", as: "trackDocs" } },
  { $lookup: { from: "artists", localField: "trackDocs.artistId", foreignField: "_id", as: "artistDocs" } }
])
```

Bewusst **nicht** `@DocumentReference`: Spring Data würde die Referenzen in Java einzeln nachladen.
Das wäre genau das N+1-Problem aus JPA. `$lookup` erledigt den Join in der Datenbank.

Damit der Vergleich fair ist, bekommt das Referencing-Modell dieselben Indizes wie das relationale
Schema: Unique auf `users.username` und `artists.name` sowie „Fremdschlüssel-Indizes“ auf
`tracks.artistId`, `playlists.ownerId` und `playlists.tracks.trackId`.

## 4. Embedding vs. Referencing: Faustregeln

| Kriterium | Embedding | Referencing |
|---|---|---|
| Daten werden **zusammen gelesen** | ✔ ein Dokument | ✘ `$lookup` nötig |
| Teil-Daten werden **oft geändert** / geteilt | ✘ viele Kopien ändern | ✔ eine Stelle |
| Array wächst **unbegrenzt** (z. B. alle Plays eines Users) | ✘ 16-MB-Limit, wachsende Dokumente | ✔ |
| Beziehung **1:wenige** | ✔ | – |
| Beziehung **m:n mit vielen Seiten** / eigenständige Abfragen auf das Kind | ✘ | ✔ |
| Konsistenz ohne Transaktionen | ✔ (ein Dokument ist atomar) | ✘ Multi-Dokument-Transaktion nötig |

Hybride Lösungen sind üblich, z. B. das **Extended-Reference-Pattern**: Nur die oft gelesenen Felder
(Artist-Name) werden eingebettet, die Referenz (`artistId`) bleibt erhalten. Genau so ist unser
Embedded-Modell aufgebaut, weil `trackId`/`artistId` mitgespeichert sind. Damit ist eine spätere
Synchronisation (z. B. über Change Streams) jederzeit möglich.

## 5. JSON-Schema (Bonus B4)

Der Validator (`PlaylistJsonSchema`, gebaut mit Spring `MongoJsonSchema`) erzwingt:
Pflichtfelder `name, isPublic, createdAt, owner, tracks, trackCount, totalDurationSec`, Typen
(`bool`, `date`, `array`, `int`/`long`), `name` nicht leer, `owner.country` genau 2 Zeichen,
`trackCount ≥ 0`, `tracks[].durationSec > 0`. Zusätzliche Felder bleiben erlaubt.
Ein Schema-Verstoß löst `MongoWriteException` (Code 121) aus, über Spring
`DataIntegrityViolationException`. MongoDB bleibt damit „schema-flexibel“, die Regeln werden aber
serverseitig erzwungen, ähnlich wie `NOT NULL`/`CHECK` in SQL.
