import { useEffect, useRef, useState } from 'react';
import { fmtInt } from '../api';
import { LiveLineChart } from '../components/LiveLineChart';
import type { Series } from '../components/GroupedBarChart';

interface Stats { time: string; status: string; perSecond: Record<string, number>; totals: Record<string, number> }

const SERIES: Series[] = [
  { key: 'beatbase', label: 'beatbase (embedded)', color: 'var(--series-2)' },
  { key: 'beatbase_ref', label: 'beatbase_ref (referencing)', color: 'var(--series-3)' },
];

/** Bonus B8: Live-Dashboard über MongoDB Change Streams + Server-Sent Events. */
export function LivePage() {
  const [points, setPoints] = useState<{ t: number; values: Record<string, number> }[]>([]);
  const [stats, setStats] = useState<Stats | null>(null);
  const [connected, setConnected] = useState(false);
  const [log, setLog] = useState<string[]>([]);
  const logRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const es = new EventSource('/api/live/stream');
    es.onopen = () => setConnected(true);
    es.onerror = () => setConnected(false);
    es.addEventListener('stats', (e) => {
      const s: Stats = JSON.parse((e as MessageEvent).data);
      setStats(s);
      const values: Record<string, number> = {};
      for (const [key, n] of Object.entries(s.perSecond)) {
        const db = key.split('.')[0];
        values[db] = (values[db] ?? 0) + n;
      }
      setPoints((p) => [...p.slice(-59), { t: Date.now(), values }]);
    });
    es.addEventListener('progress', (e) => {
      const { message } = JSON.parse((e as MessageEvent).data);
      setLog((l) => [...l.slice(-300), message]);
    });
    es.addEventListener('finished', () => setLog((l) => [...l, '— Benchmark beendet —']));
    return () => es.close();
  }, []);

  useEffect(() => { logRef.current?.scrollTo(0, logRef.current.scrollHeight); }, [log]);

  const last = points[points.length - 1]?.values ?? {};
  const totals = Object.entries(stats?.totals ?? {}).sort((a, b) => b[1] - a[1]);

  return (
    <div className="stack">
      <div className="card stack" style={{ gap: 12 }}>
        <div className="section-head" style={{ marginBottom: 0 }}>
          <h2>Live: MongoDB-Änderungen pro Sekunde</h2>
          <div className="row small">
            <span className={`badge ${connected ? 'good' : 'critical'}`}>{connected ? '● SSE verbunden' : '○ getrennt'}</span>
            <span className="muted">Change Stream: {stats?.status ?? '…'}</span>
          </div>
        </div>
        <p className="small muted" style={{ margin: 0 }}>
          Starte im Tab „Benchmark“ oder „Playlists → Neu seeden“ einen Lauf und beobachte hier jedes Insert, Update und Delete.
          Die Grundlage ist <code>MongoClient.watch()</code> (braucht ein Replica-Set), weitergegeben per Server-Sent Events.
        </p>
        <div className="grid-3">
          {SERIES.map((s) => (
            <div className="stat" key={s.key}>
              <span className="label"><i className="swatch" style={{ background: s.color }} />{s.label}</span>
              <span className="value">{fmtInt(last[s.key] ?? 0)}<span className="small muted"> /s</span></span>
            </div>
          ))}
          <div className="stat">
            <span className="label">Ereignisse gesamt</span>
            <span className="value">{fmtInt(totals.reduce((a, [, n]) => a + n, 0))}</span>
          </div>
        </div>
        <LiveLineChart points={points} series={SERIES} />
      </div>

      <div className="grid-2">
        <div className="card">
          <h3 style={{ marginBottom: 8 }}>Ereignisse nach Collection und Typ</h3>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Collection</th><th>Operation</th><th className="num">Anzahl</th></tr></thead>
              <tbody>
                {totals.map(([key, n]) => {
                  const [ns, op] = key.split('|');
                  return <tr key={key}><td className="mono">{ns}</td><td>{op}</td><td className="num">{fmtInt(n)}</td></tr>;
                })}
                {totals.length === 0 && <tr><td colSpan={3} className="empty">Noch keine Änderungen beobachtet.</td></tr>}
              </tbody>
            </table>
          </div>
        </div>
        <div className="card">
          <h3 style={{ marginBottom: 8 }}>Benchmark-Fortschritt</h3>
          <div className="log" ref={logRef}>{log.length ? log.join('\n') : 'Kein Benchmark aktiv.'}</div>
        </div>
      </div>
    </div>
  );
}
