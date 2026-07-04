import { GCLogo } from './GCLogo';
import styles from './TopBar.module.css';

export function TopBar() {
  const apiKey: string = import.meta.env.VITE_API_KEY ?? '';
  const maskedKey = apiKey ? `${apiKey.slice(0, 4)}${'•'.repeat(8)}` : null;

  return (
    <header className={styles.topBar}>
      <GCLogo />
      <span className="font-semibold text-sm text-slate-200 tracking-wide select-none">
        GrooveCast
      </span>
      <span className="text-slate-600 text-xs select-none">Developer Portal</span>

      <div className="ml-auto flex items-center gap-4">
        {maskedKey ? (
          <span className={styles.apiKeyBadge}>{maskedKey}</span>
        ) : (
          <span className={styles.noKeyBadge}>No API key — set VITE_API_KEY</span>
        )}
        <div className="flex items-center gap-1.5">
          <span className={styles.liveDot} />
          <span className="text-emerald-400/80 text-xs select-none">Live</span>
        </div>
      </div>
    </header>
  );
}
