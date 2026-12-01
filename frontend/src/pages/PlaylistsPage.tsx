import { useEffect, useState } from 'react';
import {
  api, fmtDuration, fmtInt, fmtMs, timed, VARIANTS,
  type OpResult, type PlaylistDetail, type PlaylistSummary, type VariantKey,
} from '../api';
import { VariantPicker } from '../components/VariantPicker';

const COUNTRIES = ['', 'AT', 'DE', 'CH', 'US', 'GB', 'FR', 'IT', 'SE', 'NL'];
const PAGE_SIZE = 15;

interface Props { variant: VariantKey; setVariant: (v: VariantKey) => void; onDataChanged: () => void }

export function PlaylistsPage({ variant, setVariant, onDataChanged }: Props) {
  const [country, setCountry] = useState('');
  const [page, setPage] = useState(0);
  const [list, setList] = useState<PlaylistSummary[]>([]);
  const [listMs, setListMs] = useState<number | null>(null);
  const [selected, setSelected] = useState<PlaylistDetail | null>(null);
  const [detailMs, setDetailMs] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [mode, setMode] = useState<'view' | 'edit' | 'create'>('view');
  const [busy, setBusy] = useState(false);
  const [seedCount, setSeedCount] = useState(1000);
  const [seedInfo, setSeedInfo] = useState<string | null>(null);

  const variantLabel = VARIANTS.find((v) => v.key === variant)!.label;

  const loadList = async () => {
    try {
      const r = await timed<PlaylistSummary[]>(`/api/${variant}/playlists?size=${PAGE_SIZE}&page=${page}${country ? `&country=${country}` : ''}`);
      setList(r.data);
      setListMs(r.ms);
      setError(null);
    } catch (e) { setError((e as Error).message); }
  };

  const loadDetail = async (id: string) => {
    try {
      const r = await timed<PlaylistDetail>(`/api/${variant}/playlists/${id}`);
      setSelected(r.data);
      setDetailMs(r.ms);
      setMode('view');
    } catch (e) { setError((e as Error).message); }
  };

  useEffect(() => { setSelected(null); setMode('view'); }, [variant]);
  useEffect(() => { loadList(); }, [variant, country, page]);

  const seed = async () => {
    if (!confirm(`Alle Daten in „${variantLabel}“ löschen und ${fmtInt(seedCount)} Playlists neu erzeugen?`)) return;
    setBusy(true);
    setSeedInfo(null);
    try {
      const r = await api<OpResult>(`/api/${variant}/ops/seed?count=${seedCount}`, { method: 'POST' });
      setSeedInfo(`${fmtInt(r.resultCount)} Playlists in ${fmtMs(r.dbMs)} geschrieben`);
      setPage(0);
      setSelected(null);
      await loadList();
      onDataChanged();
    } catch (e) { setError((e as Error).message); }
    setBusy(false);
  };

  const remove = async () => {
    if (!selected || !confirm(`Playlist „${selected.name}“ löschen?`)) return;
    try {
      const r = await timed<void>(`/api/${variant}/playlists/${selected.id}`, { method: 'DELETE' });
      setSeedInfo(`Gelöscht in ${fmtMs(r.ms)}`);
      setSelected(null);
      loadList();
      onDataChanged();
    } catch (e) { setError((e as Error).message); }
  };

  return (
    <div className="stack">
      <div className="card row">
        <VariantPicker value={variant} onChange={(v) => { setVariant(v); setPage(0); }} />
        <label className="row small secondary" style={{ gap: 6 }}>
          Land
          <select value={country} onChange={(e) => { setCountry(e.target.value); setPage(0); }}>
            {COUNTRIES.map((c) => <option key={c} value={c}>{c || 'alle'}</option>)}
          </select>
        </label>
        <div className="spacer" />
        <button className="btn primary" onClick={() => { setMode('create'); }}>+ Neue Playlist</button>
        <div className="row" style={{ gap: 6 }}>
          <select value={seedCount} onChange={(e) => setSeedCount(Number(e.target.value))} aria-label="Anzahl Playlists">
            {[100, 1000, 10000, 100000].map((n) => <option key={n} value={n}>{fmtInt(n)}</option>)}
          </select>
          <button className="btn" disabled={busy} onClick={seed}>{busy ? 'Seede …' : 'Neu seeden'}</button>
        </div>
      </div>

      {error && <div className="alert">{error}</div>}
      {seedInfo && <div className="notice">{seedInfo}</div>}

      <div className="split">
        <div className="card">
          <div className="section-head">
            <h3>Playlists</h3>
            {listMs != null && <span className="timing">{fmtMs(listMs)} (inkl. HTTP)</span>}
          </div>
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>Name</th><th>Owner</th><th className="num">Tracks</th><th className="num">Dauer</th></tr>
              </thead>
              <tbody>
                {list.map((p) => (
                  <tr key={p.id} className={`clickable ${selected?.id === p.id ? 'selected' : ''}`} onClick={() => loadDetail(p.id)}>
                    <td className="wrap">{p.name}</td>
                    <td>{p.ownerUsername}</td>
                    <td className="num">{p.trackCount}</td>
                    <td className="num">{fmtDuration(p.totalDurationSec)}</td>
                  </tr>
                ))}
                {list.length === 0 && <tr><td colSpan={4} className="empty">Keine Playlists – oben „Neu seeden“ klicken.</td></tr>}
              </tbody>
            </table>
          </div>
          <div className="row" style={{ marginTop: 10, justifyContent: 'space-between' }}>
            <button className="btn small" disabled={page === 0} onClick={() => setPage(page - 1)}>← Zurück</button>
            <span className="small muted">Seite {page + 1}</span>
            <button className="btn small" disabled={list.length < PAGE_SIZE} onClick={() => setPage(page + 1)}>Weiter →</button>
          </div>
        </div>

        <div className="card">
          {mode === 'create' && (
            <CreateForm variant={variant} defaultOwner={list[0]?.ownerUsername ?? ''}
              onCancel={() => setMode('view')}
              onCreated={(p, ms) => { setSelected(p); setDetailMs(ms); setMode('view'); loadList(); onDataChanged(); }} />
          )}
          {mode === 'edit' && selected && (
            <EditForm variant={variant} playlist={selected} onCancel={() => setMode('view')}
              onSaved={(p, ms) => { setSelected(p); setDetailMs(ms); setMode('view'); loadList(); }} />
          )}
          {mode === 'view' && selected && (
            <PlaylistDetailView playlist={selected} ms={detailMs} onEdit={() => setMode('edit')} onDelete={remove} />
          )}
          {mode === 'view' && !selected && <div className="empty">Playlist auswählen, um die Detailseite zu sehen.</div>}
        </div>
      </div>
    </div>
  );
}

function PlaylistDetailView({ playlist: p, ms, onEdit, onDelete }:
  { playlist: PlaylistDetail; ms: number | null; onEdit: () => void; onDelete: () => void }) {
  return (
    <div className="stack" style={{ gap: 12 }}>
      <div className="section-head" style={{ marginBottom: 0 }}>
        <div>
          <h2>{p.name}</h2>
          <div className="secondary small">{p.description}</div>
        </div>
        <div className="row" style={{ gap: 6 }}>
          <button className="btn small" onClick={onEdit}>Bearbeiten</button>
          <button className="btn small danger" onClick={onDelete}>Löschen</button>
        </div>
      </div>
      <div className="grid-3">
        <div className="stat"><span className="label">Owner</span><span className="value" style={{ fontSize: 16 }}>{p.owner.username} ({p.owner.country})</span></div>
        <div className="stat"><span className="label">Tracks</span><span className="value">{p.trackCount}</span></div>
        <div className="stat"><span className="label">Gesamtdauer</span><span className="value">{fmtDuration(p.totalDurationSec)}</span></div>
      </div>
      <div className="row small">
        <span className={`badge ${p.isPublic ? 'good' : ''}`}>{p.isPublic ? 'Öffentlich' : 'Privat'}</span>
        <span className="muted">Erstellt {new Date(p.createdAt).toLocaleDateString('de-AT')}</span>
        <span className="muted mono">id {p.id}</span>
        <div className="spacer" />
        {ms != null && <span className="timing">Detailseite geladen in {fmtMs(ms)}</span>}
      </div>
      <div className="table-wrap">
        <table>
          <thead><tr><th>#</th><th>Titel</th><th>Künstler</th><th>Genre</th><th className="num">Jahr</th><th className="num">Dauer</th></tr></thead>
          <tbody>
            {p.tracks.map((t) => (
              <tr key={t.position}>
                <td className="track-num">{t.position}</td>
                <td className="wrap">{t.title}</td>
                <td className="wrap">{t.artist?.name ?? <span className="muted">(verwaist)</span>}</td>
                <td className="secondary">{t.artist?.genre}</td>
                <td className="num">{t.releaseYear}</td>
                <td className="num">{fmtDuration(t.durationSec)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

function CreateForm({ variant, defaultOwner, onCancel, onCreated }:
  { variant: VariantKey; defaultOwner: string; onCancel: () => void; onCreated: (p: PlaylistDetail, ms: number) => void }) {
  const [name, setName] = useState('Late Night Coding');
  const [description, setDescription] = useState('Erstellt im Frontend');
  const [isPublic, setPublic] = useState(true);
  const [owner, setOwner] = useState(defaultOwner);
  const [count, setCount] = useState(12);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    try {
      const r = await timed<PlaylistDetail>(`/api/${variant}/playlists`, {
        method: 'POST',
        body: JSON.stringify({ name, description, isPublic, ownerUsername: owner, randomTrackCount: count }),
      });
      onCreated(r.data, r.ms);
    } catch (e) { setError((e as Error).message); }
  };

  return (
    <div className="stack" style={{ gap: 12 }}>
      <h2>Neue Playlist</h2>
      {error && <div className="alert">{error}</div>}
      <label className="field">Name<input value={name} onChange={(e) => setName(e.target.value)} /></label>
      <label className="field">Beschreibung<textarea rows={2} value={description} onChange={(e) => setDescription(e.target.value)} /></label>
      <div className="grid-2">
        <label className="field">Owner (Username)<input value={owner} onChange={(e) => setOwner(e.target.value)} /></label>
        <label className="field">Anzahl zufälliger Tracks<input type="number" min={1} max={50} value={count} onChange={(e) => setCount(Number(e.target.value))} /></label>
      </div>
      <label className="check"><input type="checkbox" checked={isPublic} onChange={(e) => setPublic(e.target.checked)} /> Öffentlich</label>
      <div className="row">
        <button className="btn primary" onClick={submit} disabled={!name || !owner}>Anlegen</button>
        <button className="btn" onClick={onCancel}>Abbrechen</button>
      </div>
    </div>
  );
}

function EditForm({ variant, playlist, onCancel, onSaved }:
  { variant: VariantKey; playlist: PlaylistDetail; onCancel: () => void; onSaved: (p: PlaylistDetail, ms: number) => void }) {
  const [name, setName] = useState(playlist.name);
  const [description, setDescription] = useState(playlist.description ?? '');
  const [isPublic, setPublic] = useState(playlist.isPublic);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    try {
      const r = await timed<PlaylistDetail>(`/api/${variant}/playlists/${playlist.id}`, {
        method: 'PUT', body: JSON.stringify({ name, description, isPublic }),
      });
      onSaved(r.data, r.ms);
    } catch (e) { setError((e as Error).message); }
  };

  return (
    <div className="stack" style={{ gap: 12 }}>
      <h2>Playlist bearbeiten</h2>
      {error && <div className="alert">{error}</div>}
      <label className="field">Name<input value={name} onChange={(e) => setName(e.target.value)} /></label>
      <label className="field">Beschreibung<textarea rows={3} value={description} onChange={(e) => setDescription(e.target.value)} /></label>
      <label className="check"><input type="checkbox" checked={isPublic} onChange={(e) => setPublic(e.target.checked)} /> Öffentlich</label>
      <div className="row">
        <button className="btn primary" onClick={submit}>Speichern</button>
        <button className="btn" onClick={onCancel}>Abbrechen</button>
      </div>
    </div>
  );
}
