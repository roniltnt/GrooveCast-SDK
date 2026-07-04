import { useState } from 'react';
import { formatDuration } from '../../services/analyticsService';
import styles from './ErrorTable.module.css';

export interface CrashLog {
  sessionId: string;
  trackId: string;
  userId?: string;
  errorMessage: string;
  positionMs: number;
  recordedAt: string;  // ISO 8601
  isRecovery: boolean; // true if the session later sent a PLAY event (recovered)
}

export interface ErrorTableProps {
  logs: CrashLog[];
  isLoading?: boolean;
  onTrackSelect?: (trackId: string) => void;
  className?: string;
}

function timeAgo(isoString: string): string {
  const diffMs = Date.now() - new Date(isoString).getTime();
  const mins   = Math.floor(diffMs / 60_000);
  if (mins < 1)  return 'just now';
  if (mins < 60) return `${mins}m ago`;
  const hours = Math.floor(mins / 60);
  if (hours < 24) return `${hours}h ago`;
  return `${Math.floor(hours / 24)}d ago`;
}

function truncateId(id: string, maxLen = 10): string {
  return id.length > maxLen ? `${id.slice(0, maxLen - 1)}…` : id;
}

export function ErrorTable({ logs, isLoading, onTrackSelect, className = '' }: ErrorTableProps) {
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const handleCopy = (sessionId: string) => {
    navigator.clipboard.writeText(sessionId).catch(() => {});
    setCopiedId(sessionId);
    setTimeout(() => setCopiedId(null), 2_000);
  };

  const isEmpty = !isLoading && logs.length === 0;

  return (
    <div className={`${styles.tableWrapper} ${className}`}>
      <table className="w-full text-sm">
        <thead>
          <tr className={styles.theadRow}>
            {['Track', 'Session', 'Position', 'Error', 'When', 'Status'].map((col, i) => (
              <th
                key={col}
                className={`${styles.th} ${i === 2 ? 'hidden md:table-cell' : i === 4 ? 'hidden lg:table-cell' : ''}`}
              >
                {col}
              </th>
            ))}
          </tr>
        </thead>

        <tbody className={styles.tbody}>
          {isLoading && Array.from({ length: 5 }).map((_, i) => (
            <tr key={i} className="animate-pulse">
              <td className={styles.td}><div className="h-3 bg-slate-800 rounded w-20" /></td>
              <td className={styles.td}><div className="h-3 bg-slate-800 rounded w-24" /></td>
              <td className={`${styles.td} hidden md:table-cell`}><div className="h-3 bg-slate-800 rounded w-10" /></td>
              <td className={styles.td}><div className="h-3 bg-slate-800 rounded w-44" /></td>
              <td className={`${styles.td} hidden lg:table-cell`}><div className="h-3 bg-slate-800 rounded w-12" /></td>
              <td className={styles.td}><div className="h-5 bg-slate-800 rounded-full w-16" /></td>
            </tr>
          ))}

          {isEmpty && (
            <tr>
              <td colSpan={6} className="px-4 py-14 text-center">
                <p className="text-slate-600 text-sm">No crash logs found.</p>
                <p className="text-slate-700 text-xs mt-1">
                  Errors are recorded when the SDK sends an event of type{' '}
                  <code className="font-mono bg-black/30 px-1 py-0.5 rounded">ERROR</code>.
                </p>
              </td>
            </tr>
          )}

          {!isLoading && logs.map((log) => (
            <tr key={log.sessionId} className={`group ${styles.dataRow}`}>
              <td className={styles.td}>
                <button
                  onClick={() => onTrackSelect?.(log.trackId)}
                  disabled={!onTrackSelect}
                  className={styles.trackIdBtn}
                  title={log.trackId}
                >
                  {log.trackId}
                </button>
              </td>

              <td className={styles.td}>
                <div className="flex items-center gap-1.5">
                  <span className={styles.sessionId} title={log.sessionId}>
                    {truncateId(log.sessionId)}
                  </span>
                  <button
                    onClick={() => handleCopy(log.sessionId)}
                    className={styles.copyBtn}
                    title="Copy full session ID"
                  >
                    {copiedId === log.sessionId ? (
                      <svg className="w-3 h-3 text-emerald-400" viewBox="0 0 20 20" fill="currentColor">
                        <path fillRule="evenodd" d="M16.707 5.293a1 1 0 010 1.414l-8 8a1 1 0 01-1.414 0l-4-4a1 1 0 011.414-1.414L8 12.586l7.293-7.293a1 1 0 011.414 0z" clipRule="evenodd" />
                      </svg>
                    ) : (
                      <svg className="w-3 h-3" viewBox="0 0 20 20" fill="currentColor">
                        <path d="M8 3a1 1 0 011-1h2a1 1 0 110 2H9a1 1 0 01-1-1z" />
                        <path d="M6 3a2 2 0 00-2 2v11a2 2 0 002 2h8a2 2 0 002-2V5a2 2 0 00-2-2 3 3 0 01-3 3H9a3 3 0 01-3-3z" />
                      </svg>
                    )}
                  </button>
                </div>
              </td>

              <td className={`${styles.td} hidden md:table-cell`}>
                <span className="font-mono text-xs text-slate-500">
                  {formatDuration(log.positionMs)}
                </span>
              </td>

              <td className={styles.td}>
                <span
                  className="text-xs text-slate-300 line-clamp-2 max-w-[260px] block leading-relaxed"
                  title={log.errorMessage}
                >
                  {log.errorMessage}
                </span>
              </td>

              <td className={`${styles.td} hidden lg:table-cell`}>
                <span
                  className="text-xs text-slate-500 whitespace-nowrap"
                  title={new Date(log.recordedAt).toLocaleString()}
                >
                  {timeAgo(log.recordedAt)}
                </span>
              </td>

              <td className={styles.td}>
                {log.isRecovery ? (
                  <span className={styles.recoveredBadge}>
                    <span className="w-1 h-1 rounded-full bg-emerald-400 inline-block" />
                    Recovered
                  </span>
                ) : (
                  <span className={styles.fatalBadge}>
                    <span className="w-1 h-1 rounded-full bg-rose-400 inline-block" />
                    Fatal
                  </span>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
