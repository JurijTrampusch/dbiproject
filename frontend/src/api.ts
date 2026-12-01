// Typen + Fetch-Helfer für die BeatBase-REST-API.

export type VariantKey = 'rel' | 'mongo' | 'mongo-ref';

export const VARIANTS: { key: VariantKey; label: string; short: string }[] = [
  { key: 'rel', label: 'Relational (PostgreSQL)', short: 'Relational' },
  { key: 'mongo', label: 'Mongo embedded', short: 'Embedded' },
  { key: 'mongo-ref', label: 'Mongo referencing', short: 'Referencing' },
];

export interface Owner { id: string; username: string; country: string }
export interface Artist { id: string; name: string; genre: string }
export interface TrackEntry {
  position: number; trackId: string; title: string; durationSec: number;
  releaseYear: number; artist: Artist | null; addedAt: string;
}
export interface PlaylistDetail {
  id: string; name: string; description: string; isPublic: boolean; createdAt: string;
  owner: Owner; trackCount: number; totalDurationSec: number; tracks: TrackEntry[];
}
export interface PlaylistSummary { id: string; name: string; ownerUsername: string; trackCount: number; totalDurationSec: number }
export interface OpResult { variant: string; operation: string; resultCount: number; dbMs: number }
export interface ArtistRanking { country: string; artistName: string; occurrences: number }
export interface TrackCandidate { trackId: string; title: string; durationSec: number; releaseYear: number; artistName: string; genre: string }

export interface Measurement {
  group: string; operation: string; scale: number; variant: string;
  samplesMs: number[]; resultCount: number; median: number; mean: number; min: number; max: number; stdDev: number;
}
export interface BenchmarkResult {
  kind: string; label: string; startedAt: string; finishedAt: string;
  environment: Record<string, string>; measurements: Measurement[]; extras: Record<string, unknown>[];
}
export interface BenchmarkStatus {
  running: boolean; kind: string | null; startedAt: string | null; done: number; total: number;
  log: string[]; error: string | null; lastFile: string | null;
}
export interface Meta {
  variants: { key: VariantKey; label: string }[]; countries: string[]; indexMode: string;
  validatorEnabled: boolean; liveStatus: string; counts: Record<string, number>;
}
export interface ExplainSummary {
  query: string; plan: string; indexName: string; nReturned: number;
  totalKeysExamined: number; totalDocsExamined: number; executionTimeMillis: number;
}
export interface SchemaCase { testCase: string; rejected: boolean; exception: string | null; message: string }

/** Ergebnis inkl. gemessener Round-Trip-Zeit im Browser. */
export interface Timed<T> { data: T; ms: number }

export async function api<T>(path: string, init?: RequestInit): Promise<T> {
  return (await timed<T>(path, init)).data;
}

export async function timed<T>(path: string, init?: RequestInit): Promise<Timed<T>> {
  const t0 = performance.now();
  const res = await fetch(path, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...(init?.headers || {}) },
  });
  const ms = performance.now() - t0;
  if (!res.ok) {
    let msg = `${res.status} ${res.statusText}`;
    try {
      const body = await res.json();
      if (body?.error) msg = body.error;
    } catch { /* kein JSON */ }
    throw new Error(msg);
  }
  const data = res.status === 204 ? (undefined as T) : await res.json();
  return { data, ms };
}

export function fmtDuration(sec: number): string {
  const h = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  const s = sec % 60;
  return h > 0 ? `${h} h ${m} min` : `${m}:${String(s).padStart(2, '0')}`;
}

export function fmtMs(ms: number): string {
  if (ms == null || Number.isNaN(ms)) return '–';
  if (ms < 10) return `${ms.toFixed(2)} ms`;
  if (ms < 1000) return `${ms.toFixed(1)} ms`;
  return `${(ms / 1000).toFixed(2)} s`;
}

export const fmtInt = (n: number) => n.toLocaleString('de-AT');
