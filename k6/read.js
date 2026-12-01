// K6-Lasttest: die 4 Finds + Aggregation unter paralleler Last, pro Variante nacheinander.
//
//   docker compose --profile app --profile k6 run --rm k6 run /scripts/read.js
//   (lokal installiert:  k6 run -e BASE_URL=http://localhost:8080 k6/read.js)
//
// Vorher Daten laden, z. B.:  docker compose run --rm app --mode=seed --db=all --count=10000
import { sleep } from 'k6';
import { createMetrics, sequentialScenarios, call, summaryTable, timestamp, DURATION_SEC } from './lib.js';

const OPS = ['find-filter', 'find-projection', 'find-sorted', 'aggregation', 'detail-page'];
const metrics = createMetrics(OPS);

export const options = {
  scenarios: sequentialScenarios('readMix'),
  thresholds: {
    checks: ['rate>0.99'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)'],
};

const COUNTRIES = ['AT', 'DE', 'CH', 'US', 'GB'];

export function setup() {
  return {};
}

export function readMix() {
  const country = COUNTRIES[Math.floor(Math.random() * COUNTRIES.length)];
  call(metrics, 'find-filter', 'GET', `/ops/find-filter?country=${country}`);
  call(metrics, 'find-projection', 'GET', `/ops/find-projection?country=${country}`);
  call(metrics, 'find-sorted', 'GET', `/ops/find-sorted?country=${country}`);
  // Frontend-Szenario: Liste laden, dann eine Detailseite öffnen
  const list = call(metrics, 'detail-page', 'GET', `/playlists?size=20&page=${Math.floor(Math.random() * 20)}`);
  if (list.status === 200) {
    const items = list.json();
    if (items.length > 0) {
      call(metrics, 'detail-page', 'GET', `/playlists/${items[Math.floor(Math.random() * items.length)].id}`);
    }
  }
  if (Math.random() < 0.1) {
    call(metrics, 'aggregation', 'GET', '/ops/aggregation');
  }
  sleep(0.1);
}

export function handleSummary(data) {
  const md = summaryTable(data, OPS, DURATION_SEC, 'Read-Mix (Finds, Detailseite, Aggregation)');
  const ts = timestamp();
  return {
    stdout: md,
    [`/results/k6_read_${ts}.md`]: md,
    [`/results/k6_read_${ts}.json`]: JSON.stringify(data, null, 2),
  };
}
