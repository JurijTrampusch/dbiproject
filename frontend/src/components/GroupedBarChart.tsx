import { useMemo, useState } from 'react';
import { useWidth } from './useWidth';
import { fmtMs } from '../api';

export interface Series { key: string; label: string; color: string }
export interface Row { label: string; values: Record<string, number | undefined> }

interface Props {
  rows: Row[];
  series: Series[];
  log?: boolean;
  unit?: (v: number) => string;
}

const BAR = 11;       // Balkenhöhe
const GAP = 2;        // Abstand zwischen Balken einer Gruppe (Oberflächen-Lücke)
const GROUP_PAD = 14; // Abstand zwischen Gruppen
const AXIS_H = 26;

/**
 * Horizontales, gruppiertes Balkendiagramm (eine Gruppe pro Operation, ein Balken pro Variante).
 * Optional logarithmische Achse, weil die Laufzeiten mehrere Größenordnungen umfassen.
 */
export function GroupedBarChart({ rows, series, log = false, unit = fmtMs }: Props) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [hover, setHover] = useState<{ row: number; x: number; y: number } | null>(null);

  const labelW = Math.min(250, Math.max(120, width * 0.34));
  const plotW = Math.max(80, width - labelW - 16);
  const groupH = series.length * BAR + (series.length - 1) * GAP;
  const height = rows.length * (groupH + GROUP_PAD) + AXIS_H;

  const values = rows.flatMap((r) => series.map((s) => r.values[s.key]).filter((v): v is number => v != null && v > 0));
  const max = Math.max(1e-9, ...values);
  const min = Math.min(max, ...values);

  const scale = useMemo(() => {
    if (log) {
      const lo = Math.pow(10, Math.floor(Math.log10(Math.max(min, 1e-3))));
      const hi = Math.pow(10, Math.ceil(Math.log10(max)));
      const ticks: number[] = [];
      for (let t = lo; t <= hi * 1.0001; t *= 10) ticks.push(t);
      const f = (v: number) => (Math.log10(Math.max(v, lo)) - Math.log10(lo)) / (Math.log10(hi) - Math.log10(lo) || 1) * plotW;
      return { f, ticks };
    }
    const step = niceStep(max / 5);
    const hi = Math.ceil(max / step) * step;
    const ticks: number[] = [];
    for (let t = 0; t <= hi + 1e-9; t += step) ticks.push(t);
    return { f: (v: number) => (v / hi) * plotW, ticks };
  }, [log, min, max, plotW]);

  return (
    <div className="chart" ref={ref} onMouseLeave={() => setHover(null)}>
      <div className="legend">
        {series.map((s) => (
          <span key={s.key}><i className="swatch" style={{ background: s.color }} />{s.label}</span>
        ))}
      </div>
      <svg viewBox={`0 0 ${width} ${height}`} height={height} role="img"
        aria-label="Laufzeiten pro Operation und Variante">
        <g className="axis" transform={`translate(${labelW},0)`}>
          {scale.ticks.map((t) => (
            <g key={t} transform={`translate(${scale.f(t)},0)`}>
              <line y1={0} y2={height - AXIS_H} />
              <text y={height - AXIS_H + 16} textAnchor="middle">{unit(t)}</text>
            </g>
          ))}
        </g>
        {rows.map((r, i) => {
          const y0 = i * (groupH + GROUP_PAD) + GROUP_PAD / 2;
          return (
            <g key={r.label}
              onMouseMove={(e) => {
                const box = (e.currentTarget.ownerSVGElement as SVGSVGElement).getBoundingClientRect();
                setHover({ row: i, x: e.clientX - box.left, y: e.clientY - box.top });
              }}>
              {/* Hit-Fläche über die ganze Zeile, größer als die Balken */}
              <rect x={0} y={y0 - GROUP_PAD / 2} width={width} height={groupH + GROUP_PAD}
                fill={hover?.row === i ? 'var(--surface-2)' : 'transparent'} />
              <text x={labelW - 10} y={y0 + groupH / 2 + 4} textAnchor="end" fontSize={12}
                fill="var(--text-secondary)">
                <title>{r.label}</title>
                {truncate(r.label, Math.floor(labelW / 6.6))}
              </text>
              {series.map((s, j) => {
                const v = r.values[s.key];
                if (v == null) return null;
                const w = Math.max(2, scale.f(v));
                const y = y0 + j * (BAR + GAP);
                return <path key={s.key} d={roundedRight(labelW, y, w, BAR, 4)} fill={s.color} />;
              })}
            </g>
          );
        })}
        <line className="baseline" x1={labelW} x2={labelW} y1={0} y2={height - AXIS_H} />
      </svg>
      {hover && rows[hover.row] && (
        <div className="tooltip" style={{
          left: Math.min(hover.x + 14, width - 200), top: hover.y + 14,
        }}>
          <div className="t-title">{rows[hover.row].label}</div>
          {series.map((s) => (
            <div className="t-row" key={s.key}>
              <span><i className="swatch" style={{ background: s.color }} />{s.label}</span>
              <b>{rows[hover.row].values[s.key] != null ? unit(rows[hover.row].values[s.key]!) : '–'}</b>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function roundedRight(x: number, y: number, w: number, h: number, r: number) {
  const rr = Math.min(r, w, h / 2);
  return `M${x},${y} H${x + w - rr} Q${x + w},${y} ${x + w},${y + rr} V${y + h - rr} Q${x + w},${y + h} ${x + w - rr},${y + h} H${x} Z`;
}

function niceStep(raw: number) {
  const p = Math.pow(10, Math.floor(Math.log10(raw || 1)));
  const n = raw / p;
  return (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * p;
}

function truncate(s: string, n: number) {
  return s.length > n ? s.slice(0, n - 1) + '…' : s;
}
