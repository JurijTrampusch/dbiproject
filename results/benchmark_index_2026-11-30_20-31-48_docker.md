# Benchmark-Ergebnis: index (docker)

- Start: 30.11.2026 20:31:48, Ende: 30.11.2026 20:34:18
- Skalierungen: [10000, 100000], Läufe: 5 (Writes: 3, Deletes: 3), Warm-up: 1000 Playlists, Filter-Land: AT
- java: Eclipse Adoptium 21.0.13.1
- os: Linux amd64
- cpus: 20
- maxHeapMb: 6144
- postgres: 16.16 (Debian 16.16-1.pgdg13+1)
- mongodb: 7.0.48
- mongoHost: mongo:27017

Alle Werte: **Median in Millisekunden**. Faktor = erste Spalte / zweite Spalte (> 1 → die zweite Variante ist schneller).

| Operation | Skalierung | none (ms) | single (ms) | compound (ms) | Faktor (none / single) |
|---|---:|---:|---:|---:|---:|
| Insert (Bulk) | 10.000 | 620,6 | 964,1 | 963,6 | 0,64× |
| Find b) Filter (public, AT) | 10.000 | 42,3 | 33,8 | 34,2 | 1,25× |
| Find c) Filter + Projektion | 10.000 | 8,57 | 10,1 | 5,68 | 0,85× |
| Find d) Filter + Projektion + Sort | 10.000 | 9,08 | 16,4 | 5,72 | 0,55× |
| Find Playlists mit Künstler X (count) | 10.000 | 22,3 | 1,30 | 0,99 | 17,09× |
| Update mit Filter (Owner) | 10.000 | 8,73 | 4,68 | 3,89 | 1,86× |
| Update Künstler umbenennen | 10.000 | 30,8 | 17,1 | 20,9 | 1,80× |
| Delete mit Filter (trackCount < 8) | 10.000 | 16,7 | 43,2 | 56,6 | 0,39× |
| Insert (Bulk) | 100.000 | 6.870,8 | 13.709,2 | 14.185,8 | 0,50× |
| Find b) Filter (public, AT) | 100.000 | 356,5 | 345,6 | 333,2 | 1,03× |
| Find c) Filter + Projektion | 100.000 | 57,8 | 32,3 | 35,8 | 1,79× |
| Find d) Filter + Projektion + Sort | 100.000 | 65,5 | 208,5 | 35,3 | 0,31× |
| Find Playlists mit Künstler X (count) | 100.000 | 210,8 | 1,19 | 0,76 | 177,76× |
| Update mit Filter (Owner) | 100.000 | 45,1 | 4,31 | 3,92 | 10,46× |
| Update Künstler umbenennen | 100.000 | 220,8 | 17,8 | 17,8 | 12,37× |
| Delete mit Filter (trackCount < 8) | 100.000 | 144,3 | 801,2 | 906,8 | 0,18× |

## Details

| Index-Modus | Skalierung | Abfrage | Plan | Index | nReturned | keysExamined | docsExamined | execMs | 
|---|---|---|---|---|---|---|---|---|
| NONE | 10000 | Find b) Filter (public, AT) | COLLSCAN | – | 1045 | 0 | 10000 | 5 | 
| NONE | 10000 | Find c) Filter + Projektion | PROJECTION_DEFAULT → COLLSCAN | – | 1045 | 0 | 10000 | 5 | 
| NONE | 10000 | Find d) Filter + Projektion + Sort | SORT → PROJECTION_DEFAULT → COLLSCAN | – | 1045 | 0 | 10000 | 5 | 
| NONE | 10000 | Find Playlists mit Künstler X | COLLSCAN | – | 562 | 0 | 10000 | 19 | 
| NONE | 10000 | Update-Filter (owner.username) | COLLSCAN | – | 14 | 0 | 10000 | 4 | 
| NONE | 10000 | Delete-Filter (trackCount < 8) | COLLSCAN | – | 1161 | 0 | 10000 | 4 | 
| SINGLE | 10000 | Find b) Filter (public, AT) | FETCH → IXSCAN | bb_country | 1045 | 1502 | 1502 | 2 | 
| SINGLE | 10000 | Find c) Filter + Projektion | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_country | 1045 | 1502 | 1502 | 2 | 
| SINGLE | 10000 | Find d) Filter + Projektion + Sort | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_duration | 1045 | 10000 | 10000 | 15 | 
| SINGLE | 10000 | Find Playlists mit Künstler X | FETCH → IXSCAN | bb_artistName | 562 | 562 | 562 | 2 | 
| SINGLE | 10000 | Update-Filter (owner.username) | FETCH → IXSCAN | bb_owner | 14 | 14 | 14 | 0 | 
| SINGLE | 10000 | Delete-Filter (trackCount < 8) | FETCH → IXSCAN | bb_trackCount | 1161 | 1161 | 1161 | 1 | 
| COMPOUND | 10000 | Find b) Filter (public, AT) | FETCH → IXSCAN | bb_esr_country_public_duration | 1045 | 1045 | 1045 | 2 | 
| COMPOUND | 10000 | Find c) Filter + Projektion | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_esr_country_public_duration | 1045 | 1045 | 1045 | 2 | 
| COMPOUND | 10000 | Find d) Filter + Projektion + Sort | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_esr_country_public_duration | 1045 | 1045 | 1045 | 2 | 
| COMPOUND | 10000 | Find Playlists mit Künstler X | FETCH → IXSCAN | bb_artistName | 562 | 562 | 562 | 2 | 
| COMPOUND | 10000 | Update-Filter (owner.username) | FETCH → IXSCAN | bb_owner | 14 | 14 | 14 | 0 | 
| COMPOUND | 10000 | Delete-Filter (trackCount < 8) | FETCH → IXSCAN | bb_trackCount | 1161 | 1161 | 1161 | 3 | 
| NONE | 100000 | Find b) Filter (public, AT) | COLLSCAN | – | 10762 | 0 | 100000 | 44 | 
| NONE | 100000 | Find c) Filter + Projektion | PROJECTION_DEFAULT → COLLSCAN | – | 10762 | 0 | 100000 | 48 | 
| NONE | 100000 | Find d) Filter + Projektion + Sort | SORT → PROJECTION_DEFAULT → COLLSCAN | – | 10762 | 0 | 100000 | 52 | 
| NONE | 100000 | Find Playlists mit Künstler X | COLLSCAN | – | 558 | 0 | 100000 | 201 | 
| NONE | 100000 | Update-Filter (owner.username) | COLLSCAN | – | 16 | 0 | 100000 | 38 | 
| NONE | 100000 | Delete-Filter (trackCount < 8) | COLLSCAN | – | 11477 | 0 | 100000 | 38 | 
| SINGLE | 100000 | Find b) Filter (public, AT) | FETCH → IXSCAN | bb_country | 10762 | 15391 | 15391 | 16 | 
| SINGLE | 100000 | Find c) Filter + Projektion | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_country | 10762 | 15391 | 15391 | 19 | 
| SINGLE | 100000 | Find d) Filter + Projektion + Sort | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_duration | 10762 | 100000 | 100000 | 199 | 
| SINGLE | 100000 | Find Playlists mit Künstler X | FETCH → IXSCAN | bb_artistName | 558 | 558 | 558 | 2 | 
| SINGLE | 100000 | Update-Filter (owner.username) | FETCH → IXSCAN | bb_owner | 16 | 16 | 16 | 0 | 
| SINGLE | 100000 | Delete-Filter (trackCount < 8) | FETCH → IXSCAN | bb_trackCount | 11477 | 11477 | 11477 | 16 | 
| COMPOUND | 100000 | Find b) Filter (public, AT) | FETCH → IXSCAN | bb_esr_country_public_duration | 10762 | 10762 | 10762 | 19 | 
| COMPOUND | 100000 | Find c) Filter + Projektion | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_esr_country_public_duration | 10762 | 10762 | 10762 | 22 | 
| COMPOUND | 100000 | Find d) Filter + Projektion + Sort | PROJECTION_DEFAULT → FETCH → IXSCAN | bb_esr_country_public_duration | 10762 | 10762 | 10762 | 23 | 
| COMPOUND | 100000 | Find Playlists mit Künstler X | FETCH → IXSCAN | bb_artistName | 558 | 558 | 558 | 2 | 
| COMPOUND | 100000 | Update-Filter (owner.username) | FETCH → IXSCAN | bb_owner | 16 | 16 | 16 | 0 | 
| COMPOUND | 100000 | Delete-Filter (trackCount < 8) | FETCH → IXSCAN | bb_trackCount | 11477 | 11477 | 11477 | 39 | 
