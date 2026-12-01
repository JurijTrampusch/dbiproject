// K6-Lasttest: CRUD-Zyklus (Create → Read → Update → Delete) + Update mit Filter unter Last.
//
//   docker compose --profile app --profile k6 run --rm k6 run /scripts/write.js
import { sleep } from 'k6';
import http from 'k6/http';
import { createMetrics, sequentialScenarios, call, summaryTable, timestamp, BASE_URL, DURATION_SEC } from './lib.js';

const WRITE_VUS = parseInt(__ENV.VUS || '10', 10);

const OPS = ['create', 'read', 'update', 'delete', 'update-owner'];
const metrics = createMetrics(OPS);

export const options = {
  scenarios: sequentialScenarios('crudCycle', WRITE_VUS),
  thresholds: { checks: ['rate>0.99'] },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)'],
};

/** Owner ermitteln, der in allen Varianten existiert (aus der ersten Seite der Playlist-Liste). */
export function setup() {
  const owners = {};
  for (const v of (__ENV.VARIANTS || 'rel,mongo,mongo-ref').split(',')) {
    const res = http.get(`${BASE_URL}/api/${v}/playlists?size=1`);
    owners[v] = res.status === 200 && res.json().length > 0 ? res.json()[0].ownerUsername : null;
  }
  return { owners };
}

export function crudCycle(data) {
  const owner = data.owners[__ENV.VARIANT];
  if (!owner) return;
  const created = call(metrics, 'create', 'POST', '/playlists', {
    name: `K6 Mix ${__VU}-${__ITER}`, description: 'Lasttest', isPublic: true,
    ownerUsername: owner, randomTrackCount: 10,
  });
  if (created.status !== 201) return;
  const id = created.json().id;
  call(metrics, 'read', 'GET', `/playlists/${id}`);
  call(metrics, 'update', 'PUT', `/playlists/${id}`, { name: `K6 Mix ${__VU}-${__ITER} (edit)`, isPublic: false });
  call(metrics, 'delete', 'DELETE', `/playlists/${id}`);
  if (__ITER % 5 === 0) {
    call(metrics, 'update-owner', 'POST', `/ops/update-owner?owner=${encodeURIComponent(owner)}&description=k6-${__ITER}`);
  }
  sleep(0.1);
}

export function handleSummary(data) {
  const md = summaryTable(data, OPS, DURATION_SEC, 'CRUD-Zyklus unter Last', WRITE_VUS);
  const ts = timestamp();
  return {
    stdout: md,
    [`/results/k6_write_${ts}.md`]: md,
    [`/results/k6_write_${ts}.json`]: JSON.stringify(data, null, 2),
  };
}
