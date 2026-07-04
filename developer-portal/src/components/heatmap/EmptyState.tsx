import styles from './EmptyState.module.css';

export function EmptyState() {
  return (
    <div className={styles.wrapper}>
      <div className={styles.iconWrap}>
        <svg
          className="w-9 h-9 text-indigo-400"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.5"
        >
          <path
            strokeLinecap="round"
            strokeLinejoin="round"
            d="M9 19V6l12-3v13M9 19c0 1.105-1.343 2-3 2s-3-.895-3-2 1.343-2 3-2 3 .895 3 2zm12-3c0 1.105-1.343 2-3 2s-3-.895-3-2 1.343-2 3-2 3 .895 3 2z"
          />
        </svg>
      </div>
      <div className="space-y-2">
        <h3 className={styles.title}>Enter a Track ID</h3>
        <p className={styles.description}>
          Paste any track identifier from your app and see its audience-retention
          curve and drop-off heatmap.
        </p>
      </div>
    </div>
  );
}
