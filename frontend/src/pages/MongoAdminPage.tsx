import { useEffect, useState } from 'react';
import { api, fmtInt, timed, type ExplainSummary, type SchemaCase } from '../api';

type Mode = 'NONE' | 'SINGLE' | 'COMPOUND';

const MODE_LABEL: Record<Mode, string> = {
  NONE: 'Kein Index (nur _id)',
  SINGLE: 'Einzel-Indizes',
  COMPOUND: 'Einzel + ESR-Compound',
};

/** Bonus B4 + B5: Indizes und JSON-Schema-Validator zur Laufzeit umschalten. */
export function MongoAdminPage() {
  const [mode, setMode] = useState<Mode>('NONE');
  const [indexes, setIndexes] = useState<string[]>([]);
  const [explain, setExplain] = useState<ExplainSummary[]>([]);
  const [country, setCountry] = useState('AT');
  const [owner, setOwner] = useState('');
  const [artist, setArtist] = useState('');
  const [validator, setValidator] = useState(false);
  const [schemaDoc, setSchemaDoc] = useState<unknown>(null);
  const [cases, setCases] = useState<SchemaCase[]>([]);
  const [busy, setBusy] = useState(false);
  const [info, setInfo] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const loadIndexes = () => api<{ mode: Mode; indexes: string[] }>('/api/mongo/indexes')
    .then((r) => { setMode(r.mode); setIndexes(r.indexes); });
  const loadSchema = () => api<{ enabled: boolean; validator: unknown }>('/api/mongo/schema')
    .then((r) => { setValidator(r.enabled); setSchemaDoc(r.validator); });

  useEffect(() => {
    loadIndexes().catch((e) => setError(e.message));
    loadSchema().catch(() => {});
    // Standardwerte für Owner/Künstler aus der ersten Playlist holen
    api<{ id: string; ownerUsername: string }[]>('/api/mongo/playlists?size=1').then(async (list) => {
      if (list[0]) {
        setOwner(list[0].ownerUsername);
        const d = await api<{ tracks: { artist: { name: string } }[] }>(`/api/mongo/playlists/${list[0].id}`);
        if (d.tracks[0]) setArtist(d.tracks[0].artist.name);
      }
    }).catch(() => {});
  }, []);

  const applyMode = async (m: Mode) => {
    setBusy(true);
    try {
      const r = await timed<{ mode: Mode; indexes: string[] }>(`/api/mongo/indexes?mode=${m}`, { method: 'PUT' });
      setMode(r.data.mode);
      setIndexes(r.data.indexes);
      setInfo(`Index-Modus ${m} gesetzt in ${(r.ms / 1000).toFixed(2)} s (Indexaufbau auf allen Dokumenten)`);
      setExplain([]);
    } catch (e) { setError((e as Error).message); }
    setBusy(false);
  };

  const runExplain = async () => {
    try {
      setExplain(await api<ExplainSummary[]>(`/api/mongo/explain?country=${country}&owner=${encodeURIComponent(owner)}&artist=${encodeURIComponent(artist)}`));
    } catch (e) { setError((e as Error).message); }
  };

  const toggleValidator = async (on: boolean) => {
    try {
      const r = await api<{ enabled: boolean; validator: unknown }>(`/api/mongo/schema?enabled=${on}`, { method: 'PUT' });
      setValidator(r.enabled);
      setSchemaDoc(r.validator);
      setCases([]);
    } catch (e) { setError((e as Error).message); }
  };

  const testSchema = async () => {
    try { setCases(await api<SchemaCase[]>('/api/mongo/schema/test', { method: 'POST' })); }
    catch (e) { setError((e as Error).message); }
  };

  return (
    <div className="stack">
      {error && <div className="alert">{error}</div>}
      {info && <div className="notice">{info}</div>}

      <div className="card stack" style={{ gap: 12 }}>
        <div className="section-head" style={{ marginBottom: 0 }}>
          <h2>Indizes auf <code>playlists</code> (Embedded-Modell)</h2>
          <span className="small muted">Aktiv: {indexes.join(', ') || '–'}</span>
        </div>
        <div className="row">
          <div className="segmented">
            {(Object.keys(MODE_LABEL) as Mode[]).map((m) => (
              <button key={m} className={mode === m ? 'active' : ''} disabled={busy} onClick={() => applyMode(m)}>{MODE_LABEL[m]}</button>
            ))}
          </div>
          {busy && <span className="small muted">Indizes werden aufgebaut …</span>}
        </div>
        <div className="row" style={{ alignItems: 'flex-end' }}>
          <label className="field">Land<input value={country} onChange={(e) => setCountry(e.target.value)} style={{ width: 70 }} /></label>
          <label className="field">Owner (Update-Filter)<input value={owner} onChange={(e) => setOwner(e.target.value)} /></label>
          <label className="field">Künstler (Multikey)<input value={artist} onChange={(e) => setArtist(e.target.value)} /></label>
          <button className="btn primary" onClick={runExplain}>explain() ausführen</button>
        </div>
        {explain.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead><tr><th>Abfrage</th><th>Plan</th><th>Index</th><th className="num">Keys geprüft</th><th className="num">Docs geprüft</th><th className="num">Treffer</th><th className="num">ms</th></tr></thead>
              <tbody>
                {explain.map((e) => (
                  <tr key={e.query}>
                    <td>{e.query}</td>
                    <td className="mono">
                      <span className={`badge ${e.plan.includes('COLLSCAN') ? 'critical' : 'good'}`}>{e.plan.includes('COLLSCAN') ? 'COLLSCAN' : 'IXSCAN'}</span>{' '}
                      {e.plan}
                    </td>
                    <td className="mono">{e.indexName}</td>
                    <td className="num">{fmtInt(e.totalKeysExamined)}</td>
                    <td className="num">{fmtInt(e.totalDocsExamined)}</td>
                    <td className="num">{fmtInt(e.nReturned)}</td>
                    <td className="num">{e.executionTimeMillis}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p className="small muted" style={{ margin: 0 }}>
          Ideal ist „Docs geprüft ≈ Treffer“. Bei COLLSCAN liest MongoDB jedes Dokument der Collection.
          Der ESR-Compound-Index (Equality → Sort → Range) liefert Find d) bereits sortiert, ohne SORT-Stufe.
        </p>
      </div>

      <div className="card stack" style={{ gap: 12 }}>
        <div className="section-head" style={{ marginBottom: 0 }}>
          <h2>JSON-Schema-Validator</h2>
          <span className={`badge ${validator ? 'good' : ''}`}>{validator ? 'aktiv' : 'aus'}</span>
        </div>
        <div className="row">
          <button className="btn" onClick={() => toggleValidator(!validator)}>{validator ? 'Validator ausschalten' : 'Validator einschalten'}</button>
          <button className="btn primary" onClick={testSchema}>Ungültige Dokumente einfügen</button>
        </div>
        {cases.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead><tr><th>Testfall</th><th>Ergebnis</th><th>Exception</th><th>Meldung</th></tr></thead>
              <tbody>
                {cases.map((c) => (
                  <tr key={c.testCase}>
                    <td>{c.testCase}</td>
                    <td><span className={`badge ${c.rejected ? 'critical' : 'good'}`}>{c.rejected ? '✕ abgelehnt' : '✓ akzeptiert'}</span></td>
                    <td className="mono small">{c.exception ?? '–'}</td>
                    <td className="wrap small secondary" style={{ maxWidth: 420 }}>{c.message}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {validator && schemaDoc != null && (
          <details>
            <summary className="small secondary" style={{ cursor: 'pointer' }}>Aktiver $jsonSchema anzeigen</summary>
            <pre className="log">{JSON.stringify(schemaDoc, null, 2)}</pre>
          </details>
        )}
      </div>
    </div>
  );
}
