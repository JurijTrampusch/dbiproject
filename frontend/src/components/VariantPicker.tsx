import { VARIANTS, type VariantKey } from '../api';

export const VARIANT_COLOR: Record<VariantKey, string> = {
  rel: 'var(--series-1)',
  mongo: 'var(--series-2)',
  'mongo-ref': 'var(--series-3)',
};

export function VariantPicker({ value, onChange }: { value: VariantKey; onChange: (v: VariantKey) => void }) {
  return (
    <div className="segmented" role="radiogroup" aria-label="Datenbank-Variante">
      {VARIANTS.map((v) => (
        <button key={v.key} className={value === v.key ? 'active' : ''} role="radio" aria-checked={value === v.key}
          onClick={() => onChange(v.key)}>
          <i className="swatch" style={{ background: VARIANT_COLOR[v.key] }} />{v.short}
        </button>
      ))}
    </div>
  );
}
