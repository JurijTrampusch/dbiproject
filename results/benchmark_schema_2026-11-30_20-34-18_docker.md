# Benchmark-Ergebnis: schema (docker)

- Start: 30.11.2026 20:34:18, Ende: 30.11.2026 20:35:13
- Skalierungen: [1000, 10000, 100000], Läufe: 5 (Writes: 3, Deletes: 3), Warm-up: 1000 Playlists, Filter-Land: AT
- java: Eclipse Adoptium 21.0.13.1
- os: Linux amd64
- cpus: 20
- maxHeapMb: 6144
- postgres: 16.16 (Debian 16.16-1.pgdg13+1)
- mongodb: 7.0.48
- mongoHost: mongo:27017

Alle Werte: **Median in Millisekunden**. Faktor = erste Spalte / zweite Spalte (> 1 → die zweite Variante ist schneller).

| Operation | Skalierung | ohne-validator (ms) | mit-validator (ms) | Faktor (ohne-validator / mit-validator) |
|---|---:|---:|---:|---:|
| Insert (Bulk) | 1.000 | 60,7 | 79,3 | 0,77× |
| Insert (Bulk) | 10.000 | 564,2 | 777,1 | 0,73× |
| Insert (Bulk) | 100.000 | 6.658,1 | 8.677,0 | 0,77× |
