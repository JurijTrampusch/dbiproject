import { useEffect, useState } from 'react';
import {
  api, fmtDuration, fmtMs, VARIANTS,
  type ArtistRanking, type PlaylistDetail, type TrackCandidate, type VariantKey,
} from '../api';
import { VariantPicker, VARIANT_COLOR } from '../components/VariantPicker';
import { GroupedBarChart } from '../components/GroupedBarChart';

interface TopArtists { variant: string; dbMs: number; rows: ArtistRanking[] }
interface SmartResult {
  variant: string; queryMs: number; candidateCount: number; totalDurationSec: number;
  tracks: TrackCandidate[]; saved: PlaylistDetail | null;
}

export function InsightsPage({ variant, setVariant }: { variant: VariantKey; setVariant: (v: VariantKey) => void }) {
  return (
    <div className="stack">
      <AggregationCard />
      <SmartPlaylistCard variant={variant} setVariant={setVariant} />
    </div>
  );
}

/** Bonus B1: Top-10-Künstler pro Land – alle drei Varianten nebeneinander. */
function AggregationCard() {
  const [results, setResults] = useState<Partial<Record<VariantKey, TopArtists>>>({});
  const [country, setCountry] = useState('AT');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const run = async () => {
    setBusy(true);
    setError(null);
    const next: Partial<Record<VariantKey, TopArtists>> = {};
    try {
      for (const v of VARIANTS) {   // nacheinander, damit sich die Messungen nicht beeinflussen
        next[v.key] = await api<TopArtists>(`/api/${v.key}/stats/top-artists?limit=10`);
      }
      setResults(next);
    } catch (e) { setError((e as Error).message); }
    setBusy(false);
  };

  const reference = results.rel?.rows ?? [];
  const countries = [...new Set(reference.map((r) => r.country))];
  const identical = VARIANTS.every((v) => JSON.stringify(results[v.key]?.rows) === JSON.stringify(reference));
  const rows = reference.filter((r) => r.country === country);

  return (
    <div className="card stack" style={{ gap: 12 }}>
      <div className="section-head" style={{ marginBottom: 0 }}>
        <h2>Aggregation: Top-10-Künstler pro Land</h2>
        <button className="btn primary" onClick={run} disabled={busy}>{busy ? 'Läuft …' : 'Alle drei Varianten ausführen'}</button>
      </div>
      <p className="small muted" style={{ margin: 0 }}>
        SQL: 4 JOINs + GROUP BY + <code>ROW_NUMBER() OVER (PARTITION BY country)</code> ·
        Embedded: <code>$match → $unwind → $group → $sort → $group/$push → $slice</code> ·
        Referencing: zusätzlich zwei <code>$lookup</code>.
      </p>
      {error && <div className="alert">{error}</div>}
      {reference.length > 0 && (
        <>
          <div className="grid-3">
            {VARIANTS.map((v) => (
              <div key={v.key} className="stat">
                <span className="label"><i className="swatch" style={{ background: VARIANT_COLOR[v.key] }} />{v.label}</span>
                <span className="value">{results[v.key] ? fmtMs(results[v.key]!.dbMs) : '–'}</span>
              </div>
            ))}
          </div>
          <GroupedBarChart
            rows={[{ label: 'Top-10-Künstler/Land', values: Object.fromEntries(VARIANTS.map((v) => [v.key, results[v.key]?.dbMs])) }]}
            series={VARIANTS.map((v) => ({ key: v.key, label: v.label, color: VARIANT_COLOR[v.key] }))} />
          <div className="row small">
            <span className={`badge ${identical ? 'good' : 'critical'}`}>{identical ? '✓ alle Varianten liefern dasselbe Ergebnis' : '✕ Ergebnisse unterscheiden sich'}</span>
            <div className="spacer" />
            <div className="segmented">
              {countries.map((c) => <button key={c} className={country === c ? 'active' : ''} onClick={() => setCountry(c)}>{c}</button>)}
            </div>
          </div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>#</th><th>Künstler</th><th className="num">Vorkommen in öffentlichen Playlists ({country})</th></tr></thead>
              <tbody>
                {rows.map((r, i) => (
                  <tr key={r.artistName}><td className="track-num">{i + 1}</td><td>{r.artistName}</td><td className="num">{r.occurrences}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}

/** Bonus B8: Smart Playlist Generator. */
function SmartPlaylistCard({ variant, setVariant }: { variant: VariantKey; setVariant: (v: VariantKey) => void }) {
  const [genres, setGenres] = useState<string[]>([]);
  const [genre, setGenre] = useState('');
  const [decade, setDecade] = useState<number | ''>(1990);
  const [minutes, setMinutes] = useState(45);
  const [owner, setOwner] = useState('');
  const [save, setSave] = useState(false);
  const [result, setResult] = useState<SmartResult | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api<string[]>(`/api/${variant}/genres`).then((g) => { setGenres(g); if (!g.includes(genre)) setGenre(g[0] ?? ''); }).catch(() => {});
    api<{ ownerUsername: string }[]>(`/api/${variant}/playlists?size=1`).then((l) => setOwner(l[0]?.ownerUsername ?? '')).catch(() => {});
  }, [variant]);

  const generate = async () => {
    setError(null);
    try {
      setResult(await api<SmartResult>(`/api/${variant}/smart-playlist`, {
        method: 'POST',
        body: JSON.stringify({ genre: genre || null, decade: decade === '' ? null : decade, targetMinutes: minutes, ownerUsername: owner, save }),
      }));
    } catch (e) { setError((e as Error).message); }
  };

  return (
    <div className="card stack" style={{ gap: 12 }}>
      <div className="section-head" style={{ marginBottom: 0 }}>
        <h2>Smart Playlist Generator</h2>
        <VariantPicker value={variant} onChange={setVariant} />
      </div>
      <p className="small muted" style={{ margin: 0 }}>
        Wählt zufällige Tracks nach Genre + Jahrzehnt bis zur Zieldauer. Im Embedded-Modell gibt es keine Track-Collection:
        Die Tracks müssen per <code>$unwind</code>/<code>$group</code> aus allen Playlists gesammelt werden. Vergleich die Zeiten!
      </p>
      <div className="row" style={{ alignItems: 'flex-end' }}>
        <label className="field">Genre
          <select value={genre} onChange={(e) => setGenre(e.target.value)}>
            <option value="">alle</option>
            {genres.map((g) => <option key={g} value={g}>{g}</option>)}
          </select>
        </label>
        <label className="field">Jahrzehnt
          <select value={decade} onChange={(e) => setDecade(e.target.value === '' ? '' : Number(e.target.value))}>
            <option value="">alle</option>
            {[1960, 1970, 1980, 1990, 2000, 2010, 2020].map((d) => <option key={d} value={d}>{d}er</option>)}
          </select>
        </label>
        <label className="field">Zieldauer (min)<input type="number" min={5} max={300} value={minutes} onChange={(e) => setMinutes(Number(e.target.value))} style={{ width: 80 }} /></label>
        <label className="field">Owner<input value={owner} onChange={(e) => setOwner(e.target.value)} /></label>
        <label className="check"><input type="checkbox" checked={save} onChange={(e) => setSave(e.target.checked)} /> speichern</label>
        <button className="btn primary" onClick={generate}>Generieren</button>
      </div>
      {error && <div className="alert">{error}</div>}
      {result && (
        <>
          <div className="row small">
            <span className="timing">Kandidaten-Abfrage: {fmtMs(result.queryMs)} ({result.candidateCount} Kandidaten)</span>
            <span className="timing">Ergebnis: {result.tracks.length} Tracks, {fmtDuration(result.totalDurationSec)}</span>
            {result.saved && <span className="badge good">gespeichert als „{result.saved.name}“</span>}
          </div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>#</th><th>Titel</th><th>Künstler</th><th>Genre</th><th className="num">Jahr</th><th className="num">Dauer</th></tr></thead>
              <tbody>
                {result.tracks.map((t, i) => (
                  <tr key={t.trackId}>
                    <td className="track-num">{i + 1}</td><td>{t.title}</td><td>{t.artistName}</td>
                    <td className="secondary">{t.genre}</td><td className="num">{t.releaseYear}</td><td className="num">{fmtDuration(t.durationSec)}</td>
                  </tr>
                ))}
                {result.tracks.length === 0 && <tr><td colSpan={6} className="empty">Keine passenden Tracks gefunden.</td></tr>}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}
