import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';

import { BigStatCard } from '../components/dashboard/BigStatCard';
import { StatsSkeleton } from '../components/dashboard/StatsSkeleton';
import { ErrorTable } from '../components/errors/ErrorTable';
import { useDashboard } from '../hooks/useDashboard';
import { formatDuration } from '../services/analyticsService';
import type { AccentKey } from '../components/dashboard/BigStatCard';

export default function DashboardPage() {
  const navigate = useNavigate();
  const {
    overview, overviewLoading, overviewError,
    crashLogs, logsLoading,
    lastRefreshed, refresh,
  } = useDashboard();

  const [relTime, setRelTime] = useState('');

  useEffect(() => {
    if (!lastRefreshed) return;
    const update = () => {
      const mins = Math.floor((Date.now() - lastRefreshed.getTime()) / 60_000);
      setRelTime(mins < 1 ? 'just now' : `${mins}m ago`);
    };
    update();
    const id = setInterval(update, 30_000);
    return () => clearInterval(id);
  }, [lastRefreshed]);

  const hoursStreamed = overview
    ? (overview.totalListenedMs / 3_600_000).toFixed(1)
    : null;

  const crashAccent: AccentKey = !overview
    ? 'indigo'
    : overview.crashRate >= 5 ? 'rose'
    : overview.crashRate >= 2 ? 'amber'
    : 'emerald';

  return (
    <div className="h-full overflow-y-auto">
      <div className="max-w-6xl mx-auto p-8 space-y-8">

        <div className="flex items-start justify-between">
          <div>
            <h1 className="text-xl font-semibold text-slate-100">Overview</h1>
            {relTime && <p className="text-slate-600 text-xs mt-0.5">Updated {relTime}</p>}
          </div>
          <button
            onClick={refresh}
            disabled={overviewLoading}
            className="flex items-center gap-2 text-xs text-slate-500 hover:text-slate-300 border border-white/[0.08] hover:border-white/20 rounded-xl px-4 py-2 transition-colors disabled:opacity-40"
          >
            <svg
              className={`w-3.5 h-3.5 ${overviewLoading ? 'animate-spin' : ''}`}
              viewBox="0 0 20 20"
              fill="currentColor"
            >
              <path fillRule="evenodd" d="M4 2a1 1 0 011 1v2.101a7.002 7.002 0 0111.601 2.566 1 1 0 11-1.885.666A5.002 5.002 0 005.999 7H9a1 1 0 010 2H4a1 1 0 01-1-1V3a1 1 0 011-1zm.008 9.057a1 1 0 011.276.61A5.002 5.002 0 0014.001 13H11a1 1 0 110-2h5a1 1 0 011 1v5a1 1 0 11-2 0v-2.101a7.002 7.002 0 01-11.601-2.566 1 1 0 01.61-1.276z" clipRule="evenodd" />
            </svg>
            Refresh
          </button>
        </div>

        {overviewLoading && <StatsSkeleton />}

        {!overviewLoading && overviewError === 'NOT_FOUND' && (
          <div className="bg-amber-500/[0.07] border border-amber-500/20 rounded-2xl px-6 py-5 space-y-1.5">
            <p className="text-amber-300 text-sm font-medium">Dashboard endpoint not yet available</p>
            <p className="text-amber-500/60 text-xs leading-relaxed">
              Add{' '}
              <code className="bg-black/30 px-1.5 py-0.5 rounded font-mono">
                GET /api/v1/portal/dashboard/overview
              </code>{' '}
              to the Spring Boot <code className="bg-black/30 px-1 py-0.5 rounded font-mono">PortalController</code>{' '}
              to populate these cards.
            </p>
          </div>
        )}

        {!overviewLoading && overviewError && overviewError !== 'NOT_FOUND' && (
          <div className="bg-rose-500/[0.07] border border-rose-500/20 rounded-2xl px-6 py-5">
            <p className="text-rose-400 text-sm">{overviewError}</p>
          </div>
        )}

        {!overviewLoading && !overviewError && overview && (
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
            <BigStatCard
              label="Total Sessions"
              value={overview.totalSessions.toLocaleString()}
              sub={`${overview.sessionsLast24h.toLocaleString()} in last 24h`}
              accent="indigo"
              icon={
                <svg className="w-5 h-5" viewBox="0 0 20 20" fill="currentColor">
                  <path d="M9 6a3 3 0 11-6 0 3 3 0 016 0zM17 6a3 3 0 11-6 0 3 3 0 016 0zM12.93 17c.046-.327.07-.66.07-1a6.97 6.97 0 00-1.5-4.33A5 5 0 0119 16v1h-6.07zM6 11a5 5 0 015 5v1H1v-1a5 5 0 015-5z" />
                </svg>
              }
            />
            <BigStatCard
              label="Hours Streamed"
              value={`${hoursStreamed}h`}
              sub={`avg ${formatDuration(overview.avgListenedMs)} per session`}
              accent="violet"
              icon={
                <svg className="w-5 h-5" viewBox="0 0 20 20" fill="currentColor">
                  <path fillRule="evenodd" d="M10 18a8 8 0 100-16 8 8 0 000 16zm1-12a1 1 0 10-2 0v4a1 1 0 00.293.707l2.828 2.829a1 1 0 101.415-1.415L11 9.586V6z" clipRule="evenodd" />
                </svg>
              }
            />
            <BigStatCard
              label="Active Tracks"
              value={overview.totalTracks.toLocaleString()}
              sub={`${overview.avgCompletionRate.toFixed(1)}% avg completion`}
              accent="emerald"
              icon={
                <svg className="w-5 h-5" viewBox="0 0 20 20" fill="currentColor">
                  <path d="M18 3a1 1 0 00-1.196-.98l-10 2A1 1 0 006 5v9.114A4.369 4.369 0 005 14c-1.657 0-3 .895-3 2s1.343 2 3 2 3-.895 3-2V7.82l8-1.6v5.894A4.37 4.37 0 0015 12c-1.657 0-3 .895-3 2s1.343 2 3 2 3-.895 3-2V3z" />
                </svg>
              }
            />
            <BigStatCard
              label="Crash Rate"
              value={`${overview.crashRate.toFixed(1)}%`}
              sub={`${overview.totalCrashSessions.toLocaleString()} sessions with errors`}
              accent={crashAccent}
              icon={
                <svg className="w-5 h-5" viewBox="0 0 20 20" fill="currentColor">
                  <path fillRule="evenodd" d="M18 10a8 8 0 11-16 0 8 8 0 0116 0zm-7 4a1 1 0 11-2 0 1 1 0 012 0zm-1-9a1 1 0 00-1 1v4a1 1 0 102 0V6a1 1 0 00-1-1z" clipRule="evenodd" />
                </svg>
              }
            />
          </div>
        )}

        <div className="space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="text-slate-200 font-medium">Recent Crash Logs</h2>
            {crashLogs.length > 0 && (
              <span className="text-[11px] text-slate-500">{crashLogs.length} most recent</span>
            )}
          </div>

          <ErrorTable
            logs={crashLogs}
            isLoading={logsLoading}
            onTrackSelect={(id) =>
              navigate(`/heatmap?trackId=${encodeURIComponent(id)}`)
            }
          />

          {!logsLoading && crashLogs.length === 0 && (
            <p className="text-center text-slate-700 text-xs py-2">
              Add{' '}
              <code className="font-mono bg-black/30 px-1 py-0.5 rounded">
                GET /api/v1/portal/errors/recent
              </code>{' '}
              to the backend to populate this table.
            </p>
          )}
        </div>
      </div>
    </div>
  );
}
