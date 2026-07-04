import type { ReactNode } from 'react';
import styles from './BigStatCard.module.css';

export type AccentKey = 'indigo' | 'violet' | 'emerald' | 'amber' | 'rose';

const ACCENT = {
  indigo:  { card: 'border-indigo-500/15',  icon: 'bg-indigo-500/10 text-indigo-400',   val: 'text-indigo-100'  },
  violet:  { card: 'border-violet-500/15',  icon: 'bg-violet-500/10 text-violet-400',   val: 'text-violet-100'  },
  emerald: { card: 'border-emerald-500/15', icon: 'bg-emerald-500/10 text-emerald-400', val: 'text-emerald-100' },
  amber:   { card: 'border-amber-500/15',   icon: 'bg-amber-500/10 text-amber-400',     val: 'text-amber-100'   },
  rose:    { card: 'border-rose-500/15',    icon: 'bg-rose-500/10 text-rose-400',       val: 'text-rose-100'    },
} as const;

export interface BigStatProps {
  label: string;
  value: string;
  sub?: string;
  icon: ReactNode;
  accent?: AccentKey;
}

export function BigStatCard({ label, value, sub, icon, accent = 'indigo' }: BigStatProps) {
  const s = ACCENT[accent];
  return (
    <div className={`${styles.card} border ${s.card}`}>
      <div className={`${styles.iconWrap} ${s.icon}`}>{icon}</div>
      <div className="min-w-0">
        <p className={styles.label}>{label}</p>
        <p className={`${styles.value} ${s.val}`}>{value}</p>
        {sub && <p className={styles.sub}>{sub}</p>}
      </div>
    </div>
  );
}
