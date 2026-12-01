// Gemeinsame Hilfsfunktionen für alle K6-Skripte.
import http from 'k6/http';
import { check } from 'k6';
import { Trend, Counter } from 'k6/metrics';

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
export const VARIANTS = (__ENV.VARIANTS || 'rel,mongo,mongo-ref').split(',');
export const DURATION_SEC = parseInt(__ENV.DURATION || '30', 10);
export const VUS = parseInt(__ENV.VUS || '20', 10);
export const PAUSE_SEC = 5;

/** Eine Trend- und eine Counter-Metrik pro (Operation, Variante) → saubere Auswertung im Summary. */
export function createMetrics(ops) {
  const m = {};
  for (const op of ops) {
    for (const v of VARIANTS) {
      const key = `${op}__${v}`.replace(/-/g, '_');
      m[`${op}|${v}`] = {
        trend: new Trend(`dur__${key}`, true),
        count: new Counter(`req__${key}`),
      };
    }
  }
  return m;
}

/**
 * Ein Szenario pro Variante, NACHEINANDER (startTime), damit sich die Datenbanken nicht
 * gegenseitig Ressourcen wegnehmen, genau wie beim Java-Benchmark.
 */
export function sequentialScenarios(execName, vus = VUS, duration = DURATION_SEC) {
  const scenarios = {};
  VARIANTS.forEach((v, i) => {
    scenarios[`${execName}_${v.replace('-', '_')}`] = {
      executor: 'constant-vus',
      vus,
      duration: `${duration}s`,
      startTime: `${i * (duration + PAUSE_SEC)}s`,
      exec: execName,
      env: { VARIANT: v },
      tags: { variant: v },
    };
  });
  return scenarios;
}

export function call(metrics, op, method, path, body) {
  const v = __ENV.VARIANT;
  const url = `${BASE_URL}/api/${v}${path}`;
  const params = { headers: { 'Content-Type': 'application/json' }, tags: { op, variant: v } };
  const res = method === 'GET' ? http.get(url, params)
    : method === 'POST' ? http.post(url, body ? JSON.stringify(body) : null, params)
    : method === 'PUT' ? http.put(url, JSON.stringify(body), params)
    : http.del(url, null, params);
  check(res, { [`${op} ok`]: (r) => r.status >= 200 && r.status < 300 });
  const m = metrics[`${op}|${v}`];
  if (m) {
    m.trend.add(res.timings.duration);
    m.count.add(1);
  }
  return res;
}

/** Erzeugt eine Markdown-Tabelle: Operation | Variante | avg | p95 | req/s | Fehler. */
export function summaryTable(data, ops, durationSec, title, vus = VUS) {
  let md = `# K6: ${title}\n\n`;
  md += `- BASE_URL: ${BASE_URL}, VUs: ${vus}, Dauer pro Variante: ${durationSec}s\n\n`;
  md += '| Operation | Variante | Requests | avg (ms) | p95 (ms) | max (ms) | req/s |\n';
  md += '|---|---|---:|---:|---:|---:|---:|\n';
  for (const op of ops) {
    for (const v of VARIANTS) {
      const key = `${op}__${v}`.replace(/-/g, '_');
      const t = data.metrics[`dur__${key}`];
      const c = data.metrics[`req__${key}`];
      if (!t || !c) continue;
      const n = c.values.count;
      md += `| ${op} | ${v} | ${n} | ${t.values.avg.toFixed(1)} | ${t.values['p(95)'].toFixed(1)} | `
        + `${t.values.max.toFixed(1)} | ${(n / durationSec).toFixed(1)} |\n`;
    }
  }
  const failed = data.metrics.checks ? data.metrics.checks.values.fails : 0;
  md += `\nFehlgeschlagene Checks: ${failed}\n`;
  return md;
}

export function timestamp() {
  return new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
}
