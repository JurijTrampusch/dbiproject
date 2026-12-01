# Benchmark-Ergebnis: crud (docker)

- Start: 30.11.2026 19:18:43, Ende: 30.11.2026 19:31:42
- Skalierungen: [100, 1000, 100000], Läufe: 5 (Writes: 3, Deletes: 3), Warm-up: 1000 Playlists, Filter-Land: AT
- java: Eclipse Adoptium 21.0.13.1
- os: Linux amd64
- cpus: 20
- maxHeapMb: 6144
- postgres: 16.16 (Debian 16.16-1.pgdg13+1)
- mongodb: 7.0.48
- mongoHost: mongo:27017

Alle Werte: **Median in Millisekunden**. Faktor = erste Spalte / zweite Spalte (> 1 → die zweite Variante ist schneller).

| Operation | Skalierung | Relational (ms) | Mongo embedded (ms) | Mongo referencing (ms) | Faktor (rel / mongo) |
|---|---:|---:|---:|---:|---:|
| Ping (Round-Trip) | 100 | 0,14 | 0,48 | 0,33 | 0,30× |
| Insert (JDBC-Batch, ohne ORM) | 100 | 21,0 | – | – | – |
| Insert (Bulk) | 100 | 83,4 | 14,7 | 25,0 | 5,67× |
| Find a) alle (vollständig) | 100 | 7,84 | 5,54 | 15,5 | 1,42× |
| Find a) alle – naiv mit N+1 | 100 | 57,1 | – | – | – |
| Find b) Filter (public, AT) | 100 | 2,29 | 2,07 | 4,47 | 1,11× |
| Find c) Filter + Projektion | 100 | 1,67 | 1,61 | 3,75 | 1,04× |
| Find d) Filter + Projektion + Sort | 100 | 1,78 | 2,08 | 4,26 | 0,85× |
| Aggregation Top-10 Künstler/Land | 100 | 1,24 | 2,84 | 29,3 | 0,44× |
| Update mit Filter (Owner) | 100 | 2,58 | 4,73 | 5,06 | 0,55× |
| Update ohne Filter (isPublic) | 100 | 2,44 | 5,06 | 5,30 | 0,48× |
| Update Künstler umbenennen | 100 | 2,61 | 7,15 | 3,08 | 0,36× |
| Delete mit Filter (trackCount < 8) | 100 | 4,04 | 4,23 | 4,31 | 0,95× |
| Ping (Round-Trip) | 1.000 | 0,26 | 0,28 | 0,17 | 0,92× |
| Insert (JDBC-Batch, ohne ORM) | 1.000 | 182,4 | – | – | – |
| Insert (Bulk) | 1.000 | 237,5 | 62,0 | 68,2 | 3,83× |
| Find a) alle (vollständig) | 1.000 | 61,1 | 28,8 | 121,0 | 2,12× |
| Find a) alle – naiv mit N+1 | 1.000 | 276,7 | – | – | – |
| Find b) Filter (public, AT) | 1.000 | 6,41 | 4,13 | 27,4 | 1,55× |
| Find c) Filter + Projektion | 1.000 | 3,23 | 1,50 | 19,6 | 2,16× |
| Find d) Filter + Projektion + Sort | 1.000 | 2,58 | 1,67 | 20,4 | 1,55× |
| Aggregation Top-10 Künstler/Land | 1.000 | 5,45 | 7,91 | 192,6 | 0,69× |
| Update mit Filter (Owner) | 1.000 | 2,12 | 4,66 | 5,07 | 0,46× |
| Update ohne Filter (isPublic) | 1.000 | 7,15 | 9,84 | 10,0 | 0,73× |
| Update Künstler umbenennen | 1.000 | 1,75 | 10,1 | 2,78 | 0,17× |
| Delete mit Filter (trackCount < 8) | 1.000 | 6,09 | 5,48 | 8,43 | 1,11× |
| Ping (Round-Trip) | 100.000 | 0,20 | 0,15 | 0,15 | 1,35× |
| Insert (JDBC-Batch, ohne ORM) | 100.000 | 20.784,2 | – | – | – |
| Insert (Bulk) | 100.000 | 26.003,6 | 7.279,6 | 9.429,0 | 3,57× |
| Find a) alle (vollständig) | 100.000 | 10.499,8 | 3.226,1 | 19.007,6 | 3,25× |
| Find b) Filter (public, AT) | 100.000 | 920,9 | 349,6 | 3.092,3 | 2,63× |
| Find c) Filter + Projektion | 100.000 | 172,6 | 61,3 | 2.556,1 | 2,82× |
| Find d) Filter + Projektion + Sort | 100.000 | 161,0 | 79,8 | 2.726,3 | 2,02× |
| Aggregation Top-10 Künstler/Land | 100.000 | 444,8 | 1.212,4 | 24.392,4 | 0,37× |
| Update mit Filter (Owner) | 100.000 | 3,66 | 45,3 | 4,95 | 0,08× |
| Update ohne Filter (isPublic) | 100.000 | 652,0 | 1.143,2 | 673,1 | 0,57× |
| Update Künstler umbenennen | 100.000 | 2,09 | 238,5 | 2,83 | 0,01× |
| Delete mit Filter (trackCount < 8) | 100.000 | 299,4 | 347,4 | 564,2 | 0,86× |
