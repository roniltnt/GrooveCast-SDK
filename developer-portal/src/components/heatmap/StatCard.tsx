import styles from './StatCard.module.css';

type AccentColor = 'green' | 'amber' | 'rose' | 'indigo';

const ACCENT_CLASS: Record<AccentColor, string> = {
  green:  'text-emerald-400',
  amber:  'text-amber-400',
  rose:   'text-rose-400',
  indigo: 'text-indigo-300',
};

export interface StatCardProps {
  label: string;
  value: string;
  sub?: string;
  accent?: AccentColor;
}

export function StatCard({ label, value, sub, accent = 'indigo' }: StatCardProps) {
  return (
    <div className={styles.card}>
      <p className={styles.label}>{label}</p>
      <p className={`${styles.value} ${ACCENT_CLASS[accent]}`}>{value}</p>
      {sub && <p className={styles.sub}>{sub}</p>}
    </div>
  );
}
