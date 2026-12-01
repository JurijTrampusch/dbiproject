import { useEffect, useMemo, useState } from 'react';
import { api, fmtInt, fmtMs, VARIANTS, type BenchmarkResult, type BenchmarkStatus } from '../api';
import { GroupedBarChart, type Series } from '../components/GroupedBarChart';
import { VARIANT_COLOR } from '../components/VariantPicker';

type Kind = 'crud' | 'index' | 'schema';

const KIND_LABEL: Record<Kind, string> = {
  crud: 'CRUD (Relational vs. Mongo)',
  index: 'Index-Vergleich (Mongo)',
  schema: 'JSON-Schema-Validator (Mongo)',
};

const SERIES: Record<Kind, Series[]> = {
  crud: VARIANTS.map((v) => ({ key: v.key, label: v.label, color: VARIANT_COLOR[v.key] })),
  index: [
    { key: 'none', label: 'Ohne Index', color: 'var(--series-1)' },
    { key: 'single', label: 'Einzel-Indizes', color: 'var(--series-2)' },
    { key: 'compound', label: 'Einzel + ESR-Compound', color: 'var(--series-3)' },
  ],
  schema: [
    { key: 'ohne-validator', label: 'Ohne Validator', color: 'var(--series-1)' },
    { key: 'mit-validator', label: 'Mit Validator', color: 'var(--series-2)' },
  ],
};

const ALL_SCALES = [100, 1000, 10000, 100000];

export function BenchmarkPage({ onFinished }: { onFinished: () => void }) {
  const [results, setResults] = useState<Record<string, BenchmarkResult>>({});
  const [status, setStatus] = useState<BenchmarkStatus | null>(null);
  const [view, setView] = useState<Kind>('crud');
  const [scale, setScale] = useState<number | null>(null);
  const [log, setLog] = useState(true);
  const [error, setError] = useState<string | null>(null);

  // Start-Formular
  const [kind, setKind] = useState<Kind>('crud');
  const [variants, setVariants] = useState<string[]>(VARIANTS.map((v) => v.key));
  const [scales, setScales] = useState<number[]>([100, 1000, 10000]);
  const [runs, setRuns] = useState(5);

  const loadResults = () => api<Record<string, BenchmarkResult>>('/api/benchmark/latest').then(setResults).catch(() => {});
  const loadStatus = () => api<BenchmarkStatus>('/api/benchmark/status').then(setStatus).catch(() => {});

  useEffect(() => { loadResults(); loadStatus(); }, []);

  useEffect(() => {
    if (!status?.running) return;
    const id = setInterval(async () => {
      const s = await api<BenchmarkStatus>('/api/benchmark/status');
      setStatus(s);
      if (!s.running) {
        loadResults();
        onFinished();
        if (s.kind) setView(s.kind as Kind);
      }
    }, 1000);
    return () => clearInterval(id);
  }, [status?.running]);

  const start = async () => {
    setError(null);
    try {
      const s = await api<BenchmarkStatus>(`/api/benchmark/${kind}`, {
        method: 'POST',
        body: JSON.stringify({ scales, variants, runs, writeRuns: Math.min(3, runs), deleteRuns: Math.min(3, runs), warmupScale: 1000 }),
      });
      setStatus(s);
    } catch (e) { setError((e as Error).message); }
  };

  const result = results[view];
  const availableScales = useMemo(
    () => [...new Set(result?.measurements.map((m) => m.scale) ?? [])].sort((a, b) => a - b), [result]);
  const activeScale = scale != null && availableScales.includes(scale) ? scale : availableScales[availableScales.length - 1];

  const rows = useMemo(() => {
    if (!result || activeScale == null) return [];
    const byOp = new Map<string, Record<string, number>>();
    for (const m of result.measurements.filter((m) => m.scale === activeScale)) {
      if (!byOp.has(m.operation)) byOp.set(m.operation, {});
      byOp.get(m.operation)![m.variant] = m.median;
    }
    return [...byOp.entries()].map(([label, values]) => ({ label, values }));
  }, [result, activeScale]);

  const series = SERIES[view].filter((s) => rows.some((r) => r.values[s.key] != null));
  const progress = status && status.total > 0 ? (status.done / status.total) * 100 : 0;

  return (
    <div className="stack">
      <div className="card stack" style={{ gap: 12 }}>
        <div className="section-head" style={{ marginBottom: 0 }}>
          <h2>Benchmark starten</h2>
          <span className="small muted">Ein globaler Warm-up-Lauf wird verworfen; gemessen wird der Median aus {runs} Läufen.</span>
        </div>
        <div className="row" style={{ alignItems: 'flex-end', gap: 20 }}>
          <label className="field">Art
            <select value={kind} onChange={(e) => setKind(e.target.value as Kind)}>
              {(Object.keys(KIND_LABEL) as Kind[]).map((k) => <option key={k} value={k}>{KIND_LABEL[k]}</option>)}
            </select>
          </label>
          {kind === 'crud' && (
            <div className="field"><span className="small secondary">Varianten</span>
              <div className="row" style={{ gap: 10 }}>
                {VARIANTS.map((v) => (
                  <label key={v.key} className="check">
                    <input type="checkbox" checked={variants.includes(v.key)}
                      onChange={(e) => setVariants(e.target.checked ? [...variants, v.key] : variants.filter((x) => x !== v.key))} />
                    <i className="swatch" style={{ background: VARIANT_COLOR[v.key] }} />{v.short}
                  </label>
                ))}
              </div>
            </div>
          )}
          <div className="field"><span className="small secondary">Skalierung (Playlists)</span>
            <div className="row" style={{ gap: 10 }}>
              {ALL_SCALES.map((s) => (
                <label key={s} className="check">
                  <input type="checkbox" checked={scales.includes(s)}
                    onChange={(e) => setScales(e.target.checked ? [...scales, s].sort((a, b) => a - b) : scales.filter((x) => x !== s))} />
                  {fmtInt(s)}
                </label>
              ))}
            </div>
          </div>
          <label className="field">Läufe
            <input type="number" min={1} max={20} value={runs} onChange={(e) => setRuns(Number(e.target.value))} style={{ width: 70 }} />
          </label>
          <button className="btn primary" onClick={start} disabled={status?.running || scales.length === 0 || (kind === 'crud' && variants.length === 0)}>
            {status?.running ? 'Läuft …' : 'Benchmark starten'}
          </button>
        </div>
        {scales.includes(100000) && <div className="notice small">100.000 Playlists dauern pro Variante mehrere Minuten. Die Datenbanken werden dabei geleert und neu befüllt.</div>}
        {error && <div className="alert">{error}</div>}
        {status && (status.running || status.log.length > 0) && (
          <div className="stack" style={{ gap: 8 }}>
            <div className="row small">
              <span className={`badge ${status.running ? '' : status.error ? 'critical' : 'good'}`}>
                {status.running ? `läuft: ${status.kind}` : status.error ? 'Fehler' : 'fertig'}
              </span>
              <span className="muted">{status.done}/{status.total} Schritte</span>
              {status.lastFile && <span className="muted">→ results/{status.lastFile}</span>}
            </div>
            {status.running && <div className="progress"><div style={{ width: `${progress}%` }} /></div>}
            {status.error && <div className="alert">{status.error}</div>}
            <div className="log">{status.log.slice(-40).join('\n')}</div>
          </div>
        )}
      </div>

      <div className="card">
        <div className="section-head">
          <h2>Ergebnisse</h2>
          <div className="row">
            <div className="segmented">
              {(Object.keys(KIND_LABEL) as Kind[]).map((k) => (
                <button key={k} className={view === k ? 'active' : ''} onClick={() => setView(k)} disabled={!results[k]}>
                  {k === 'crud' ? 'CRUD' : k === 'index' ? 'Index' : 'Schema'}
                </button>
              ))}
            </div>
            <div className="segmented">
              {availableScales.map((s) => (
                <button key={s} className={activeScale === s ? 'active' : ''} onClick={() => setScale(s)}>{fmtInt(s)}</button>
              ))}
            </div>
            <label className="check small"><input type="checkbox" checked={log} onChange={(e) => setLog(e.target.checked)} /> log. Skala</label>
          </div>
        </div>
        {!result && <div className="empty">Noch keine Ergebnisse. Benchmark oben starten oder per CLI ausführen.</div>}
        {result && (
          <>
            <p className="small muted" style={{ marginTop: 0 }}>
              {KIND_LABEL[view]} · Label „{result.label}“ · {new Date(result.startedAt).toLocaleString('de-AT')} ·
              PostgreSQL {result.environment.postgres} · MongoDB {result.environment.mongodb} · {result.environment.cpus} CPUs ·
              Median in ms, kürzer = schneller
            </p>
            <GroupedBarChart rows={rows} series={series} log={log} />
            <h3 style={{ margin: '20px 0 8px' }}>Tabelle ({fmtInt(activeScale ?? 0)} Playlists)</h3>
            <ResultTable rows={rows} series={series} />
            {view === 'index' && result.extras.length > 0 && <ExplainTable extras={result.extras} scale={activeScale} />}
          </>
        )}
      </div>
    </div>
  );
}

function ResultTable({ rows, series }: { rows: { label: string; values: Record<string, number> }[]; series: Series[] }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>Operation</th>
            {series.map((s) => <th key={s.key} className="num"><span className="row" style={{ gap: 6, justifyContent: 'flex-end' }}><i className="swatch" style={{ background: s.color }} />{s.label}</span></th>)}
            {series.length >= 2 && <th className="num">Faktor {series[0].label.split(' ')[0]} / {series[1].label.split(' ')[0]}</th>}
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => {
            const a = r.values[series[0]?.key];
            const b = r.values[series[1]?.key];
            const fastest = Math.min(...series.map((s) => r.values[s.key] ?? Infinity));
            return (
              <tr key={r.label}>
                <td>{r.label}</td>
                {series.map((s) => (
                  <td key={s.key} className="num" style={{ fontWeight: r.values[s.key] === fastest ? 700 : 400 }}>
                    {r.values[s.key] != null ? fmtMs(r.values[s.key]) : '–'}
                  </td>
                ))}
                {series.length >= 2 && <td className="num">{a != null && b != null ? `${(a / b).toFixed(2)}×` : '–'}</td>}
              </tr>
            );
          })}
        </tbody>
      </table>
      <p className="small muted">Fett = schnellste Variante. Faktor &gt; 1 heißt: die zweite Spalte ist schneller.</p>
    </div>
  );
}

function ExplainTable({ extras, scale }: { extras: Record<string, unknown>[]; scale: number | undefined }) {
  const rows = extras.filter((e) => e['Skalierung'] === scale);
  return (
    <>
      <h3 style={{ margin: '20px 0 8px' }}>explain("executionStats")</h3>
      <div className="table-wrap">
        <table>
          <thead><tr><th>Index-Modus</th><th>Abfrage</th><th>Plan</th><th>Index</th><th className="num">Keys</th><th className="num">Docs</th><th className="num">Treffer</th><th className="num">ms</th></tr></thead>
          <tbody>
            {rows.map((e, i) => (
              <tr key={i}>
                <td>{String(e['Index-Modus'])}</td>
                <td>{String(e['Abfrage'])}</td>
                <td className="mono">{String(e['Plan'])}</td>
                <td className="mono">{String(e['Index'])}</td>
                <td className="num">{fmtInt(Number(e['keysExamined']))}</td>
                <td className="num">{fmtInt(Number(e['docsExamined']))}</td>
                <td className="num">{fmtInt(Number(e['nReturned']))}</td>
                <td className="num">{String(e['execMs'])}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
