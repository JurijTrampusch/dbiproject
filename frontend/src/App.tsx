import { useEffect, useState } from 'react';
import { api, type Meta, type VariantKey } from './api';
import { PlaylistsPage } from './pages/PlaylistsPage';
import { BenchmarkPage } from './pages/BenchmarkPage';
import { MongoAdminPage } from './pages/MongoAdminPage';
import { InsightsPage } from './pages/InsightsPage';
import { LivePage } from './pages/LivePage';

type Tab = 'playlists' | 'benchmark' | 'mongo' | 'insights' | 'live';

const TABS: { key: Tab; label: string }[] = [
  { key: 'playlists', label: 'Playlists' },
  { key: 'benchmark', label: 'Benchmark' },
  { key: 'mongo', label: 'Index & Schema' },
  { key: 'insights', label: 'Aggregation & Smart Mix' },
  { key: 'live', label: 'Live' },
];

type Theme = 'system' | 'light' | 'dark';

export default function App() {
  const [tab, setTab] = useState<Tab>(() => (localStorageGet('bb.tab') as Tab) || 'playlists');
  const [variant, setVariant] = useState<VariantKey>(() => (localStorageGet('bb.variant') as VariantKey) || 'rel');
  const [theme, setTheme] = useState<Theme>(() => (localStorageGet('bb.theme') as Theme) || 'system');
  const [meta, setMeta] = useState<Meta | null>(null);
  const [metaError, setMetaError] = useState<string | null>(null);

  const reloadMeta = () => api<Meta>('/api/meta').then(setMeta).then(() => setMetaError(null))
    .catch((e) => setMetaError(String(e.message ?? e)));

  useEffect(() => { reloadMeta(); }, []);
  useEffect(() => { localStorageSet('bb.tab', tab); }, [tab]);
  useEffect(() => { localStorageSet('bb.variant', variant); }, [variant]);
  useEffect(() => {
    localStorageSet('bb.theme', theme);
    if (theme === 'system') document.documentElement.removeAttribute('data-theme');
    else document.documentElement.setAttribute('data-theme', theme);
  }, [theme]);

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <div className="brand-logo" aria-hidden>
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
              <path d="M9 18V5l12-2v13" /><circle cx="6" cy="18" r="3" fill="currentColor" /><circle cx="18" cy="16" r="3" fill="currentColor" />
            </svg>
          </div>
          <div>BeatBase<small>PostgreSQL vs. MongoDB</small></div>
        </div>
        <nav className="tabs">
          {TABS.map((t) => (
            <button key={t.key} className={`tab ${tab === t.key ? 'active' : ''}`} onClick={() => setTab(t.key)}>{t.label}</button>
          ))}
        </nav>
        <div className="spacer" />
        {meta && (
          <span className="small muted">
            {Object.entries(meta.counts).map(([k, v]) => `${k}: ${v.toLocaleString('de-AT')}`).join(' · ')} Playlists
          </span>
        )}
        <select aria-label="Farbschema" value={theme} onChange={(e) => setTheme(e.target.value as Theme)}>
          <option value="system">System</option>
          <option value="light">Hell</option>
          <option value="dark">Dunkel</option>
        </select>
      </header>

      {metaError && <div className="alert" style={{ marginBottom: 16 }}>Backend nicht erreichbar: {metaError}</div>}

      {tab === 'playlists' && <PlaylistsPage variant={variant} setVariant={setVariant} onDataChanged={reloadMeta} />}
      {tab === 'benchmark' && <BenchmarkPage onFinished={reloadMeta} />}
      {tab === 'mongo' && <MongoAdminPage />}
      {tab === 'insights' && <InsightsPage variant={variant} setVariant={setVariant} />}
      {tab === 'live' && <LivePage />}
    </div>
  );
}

function localStorageGet(key: string): string | null {
  try { return window.localStorage.getItem(key); } catch { return null; }
}

function localStorageSet(key: string, value: string) {
  try { window.localStorage.setItem(key, value); } catch { /* privates Fenster o. Ä. */ }
}
