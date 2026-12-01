import { useState } from 'react';
import { useWidth } from './useWidth';
import type { Series } from './GroupedBarChart';

interface Props {
  points: { t: number; values: Record<string, number> }[];  // t = Sekunden relativ (−59..0)
  series: Series[];
}

const H = 220;
const PAD = { l: 48, r: 12, t: 8, b: 24 };

/** Liniendiagramm „Änderungen pro Sekunde“ der letzten 60 s mit Crosshair-Tooltip. */
export function LiveLineChart({ points, series }: Props) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [hover, setHover] = useState<number | null>(null);
  const plotW = Math.max(60, width - PAD.l - PAD.r);
  const plotH = H - PAD.t - PAD.b;
  const max = Math.max(10, ...points.flatMap((p) => series.map((s) => p.values[s.key] ?? 0)));
  const step = niceStep(max / 4);
  const top = Math.ceil(max / step) * step;
  const x = (i: number) => PAD.l + (i / Math.max(1, 59)) * plotW;
  const y = (v: number) => PAD.t + plotH - (v / top) * plotH;
  const offset = 60 - points.length;
  const ticks: number[] = [];
  for (let t = 0; t <= top + 1e-9; t += step) ticks.push(t);

  return (
    <div className="chart" ref={ref} onMouseLeave={() => setHover(null)}>
      <div className="legend">
        {series.map((s) => <span key={s.key}><i className="swatch" style={{ background: s.color }} />{s.label}</span>)}
      </div>
      <svg viewBox={`0 0 ${width} ${H}`} height={H}
        onMouseMove={(e) => {
          const box = e.currentTarget.getBoundingClientRect();
          const i = Math.round(((e.clientX - box.left - PAD.l) / plotW) * 59) - offset;
          setHover(i >= 0 && i < points.length ? i : null);
        }}>
        <g className="axis">
          {ticks.map((t) => (
            <g key={t}>
              <line x1={PAD.l} x2={PAD.l + plotW} y1={y(t)} y2={y(t)} />
              <text x={PAD.l - 6} y={y(t) + 4} textAnchor="end">{t.toLocaleString('de-AT')}</text>
            </g>
          ))}
          <text x={PAD.l} y={H - 6}>−60 s</text>
          <text x={PAD.l + plotW} y={H - 6} textAnchor="end">jetzt</text>
        </g>
        {series.map((s) => (
          <polyline key={s.key} fill="none" stroke={s.color} strokeWidth={2} strokeLinejoin="round"
            points={points.map((p, i) => `${x(i + offset)},${y(p.values[s.key] ?? 0)}`).join(' ')} />
        ))}
        {hover != null && (
          <g>
            <line x1={x(hover + offset)} x2={x(hover + offset)} y1={PAD.t} y2={PAD.t + plotH} stroke="var(--text-muted)" />
            {series.map((s) => (
              <circle key={s.key} cx={x(hover + offset)} cy={y(points[hover].values[s.key] ?? 0)} r={4}
                fill={s.color} stroke="var(--surface-1)" strokeWidth={2} />
            ))}
          </g>
        )}
      </svg>
      {hover != null && (
        <div className="tooltip" style={{ left: Math.min(x(hover + offset) + 12, width - 200), top: 30 }}>
          <div className="t-title">{points.length - 1 - hover} s zuvor</div>
          {series.map((s) => (
            <div className="t-row" key={s.key}>
              <span><i className="swatch" style={{ background: s.color }} />{s.label}</span>
              <b>{(points[hover].values[s.key] ?? 0).toLocaleString('de-AT')}/s</b>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function niceStep(raw: number) {
  const p = Math.pow(10, Math.floor(Math.log10(raw || 1)));
  const n = raw / p;
  return (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * p;
}
