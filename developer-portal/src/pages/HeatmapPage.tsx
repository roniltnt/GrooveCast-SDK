import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';

import { HeatmapChart }   from '../components/heatmap/HeatmapChart';
import { StatCard }        from '../components/heatmap/StatCard';
import { Spinner }         from '../components/heatmap/Spinner';
import { LoadingSkeleton } from '../components/heatmap/LoadingSkeleton';
import { EmptyState }      from '../components/heatmap/EmptyState';
import { ErrorCard }       from '../components/heatmap/ErrorCard';
import { useRetentionData } from '../hooks/useRetentionData';
import { formatDuration, getTrackStats } from '../services/analyticsService';
import { isCancelledError } from '../services/api';
import type { TrackStatsResponse } from '../services/analyticsService';

const BUCKET_OPTIONS = [
  { label: '5s',  value: 5_000   },
  { label: '10s', value: 10_000  },
  { label: '30s', value: 30_000  },
  { label: '1m',  value: 60_000  },
  { label: '5m',  value: 300_000 },
] as const;

type AccentColor = 'green' | 'amber' | 'rose';

function completionAccent(rate: number): AccentColor {
  if (rate >= 60) return 'green';
  if (rate >= 30) return 'amber';
  return 'rose';
}

export default function HeatmapPage() {
  const [searchParams, setSearchParams] = useSearchParams();

  const [inputValue,   setInputValue]   = useState(() => searchParams.get('trackId') ?? '');
  const [trackId,      setTrackId]      = useState(() => searchParams.get('trackId') ?? '');
  const [bucketSizeMs, setBucketSizeMs] = useState(10_000);

  const [recentTracks, setRecentTracks] = useState<string[]>(() => {
    try { return JSON.parse(localStorage.getItem('gc_recent_tracks') ?? '[]'); }
    catch { return []; }
  });

  const { data, isLoading, isValidating, error, refetch } = useRetentionData({
    trackId,
    bucketSizeMs,
    enabled: trackId.length > 0,
  });

  const [stats,        setStats]        = useState<TrackStatsResponse | null>(null);
  const [statsLoading, setStatsLoading] = useState(false);

  useEffect(() => {
    if (!trackId) { setStats(null); return; }
    const controller = new AbortController();
    setStatsLoading(true);
    getTrackStats(trackId, controller.signal)
      .then(setStats)
      .catch(err => { if (!isCancelledError(err)) setStats(null); })
      .finally(() => setStatsLoading(false));
    return () => controller.abort();
  }, [trackId]);

  const lastRecordedRef = useRef<string | null>(null);

  useEffect(() => {
    if (!trackId || lastRecordedRef.current === trackId) return;
    lastRecordedRef.current = trackId;
    setRecentTracks(prev => {
      const updated = [trackId, ...prev.filter(t => t !== trackId)].slice(0, 5);
      localStorage.setItem('gc_recent_tracks', JSON.stringify(updated));
      return updated;
    });
  }, [trackId]);

  const firstPoint = data?.points[0] ?? null;
  const lastPoint  = data?.points ? data.points[data.points.length - 1] ?? null : null;

  const peakDropOff = useMemo(() => {
    if (!data?.points || data.points.length < 2) return null;
    return data.points.slice(1).reduce((m, p) => (p.dropOffRate > m.dropOffRate ? p : m));
  }, [data]);

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    const trimmed = inputValue.trim();
    if (trimmed) {
      setTrackId(trimmed);
      setSearchParams({ trackId: trimmed });
    }
  };

  const loadTrack = (id: string) => {
    setInputValue(id);
    setTrackId(id);
    setSearchParams({ trackId: id });
  };

  return (
    <div className="h-full flex min-h-0">

      <aside className="w-72 shrink-0 border-r border-white/[0.06] bg-black/20 flex flex-col overflow-y-auto">

        <div className="p-5 space-y-4 border-b border-white/[0.05]">
          <p className="text-[11px] text-slate-500 font-medium uppercase tracking-widest">Track</p>

          <form onSubmit={handleSubmit} className="space-y-2.5">
            <input
              type="text"
              value={inputValue}
              onChange={e => setInputValue(e.target.value)}
              placeholder="Enter track ID…"
              className="w-full bg-white/[0.05] border border-white/10 rounded-xl px-3.5 py-2.5 text-sm text-slate-200 placeholder-slate-600 focus:outline-none focus:border-indigo-500/50 focus:ring-1 focus:ring-indigo-500/20 transition-colors"
            />
            <button
              type="submit"
              disabled={!inputValue.trim()}
              className="w-full bg-indigo-600 hover:bg-indigo-500 active:bg-indigo-700 disabled:opacity-40 disabled:pointer-events-none text-white text-sm font-medium rounded-xl py-2.5 transition-colors"
            >
              Analyze Track
            </button>
          </form>

          {recentTracks.length > 0 && (
            <div className="space-y-1">
              <p className="text-[11px] text-slate-600 uppercase tracking-wider mb-2">Recent</p>
              {recentTracks.map(id => (
                <button
                  key={id}
                  onClick={() => loadTrack(id)}
                  className={`w-full text-left px-3 py-1.5 rounded-lg text-xs transition-colors truncate ${
                    id === trackId
                      ? 'bg-indigo-500/15 text-indigo-300 border border-indigo-500/20'
                      : 'text-slate-500 hover:text-slate-300 hover:bg-white/5 border border-transparent'
                  }`}
                >
                  {id}
                </button>
              ))}
            </div>
          )}
        </div>

        <div className="p-5 space-y-3 border-b border-white/[0.05]">
          <p className="text-[11px] text-slate-500 font-medium uppercase tracking-widest">Resolution</p>
          <div className="flex gap-1.5 flex-wrap">
            {BUCKET_OPTIONS.map(opt => (
              <button
                key={opt.value}
                onClick={() => setBucketSizeMs(opt.value)}
                className={`px-3 py-1.5 rounded-lg text-xs font-medium border transition-colors ${
                  bucketSizeMs === opt.value
                    ? 'bg-indigo-500/20 border-indigo-500/40 text-indigo-300'
                    : 'bg-white/[0.04] border-white/[0.08] text-slate-500 hover:text-slate-300 hover:border-white/20'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>
          <p className="text-[11px] text-slate-600 leading-relaxed">
            Smaller = more granular. 10s–30s works best for most tracks.
          </p>
        </div>

        <div className="p-5 space-y-3 flex-1">
          <p className="text-[11px] text-slate-500 font-medium uppercase tracking-widest">Stats</p>

          {statsLoading && (
            <div className="flex items-center gap-2 text-slate-600 text-xs">
              <Spinner className="w-3 h-3" />
              Loading stats…
            </div>
          )}

          {!statsLoading && stats && (
            <div className="space-y-2.5">
              <StatCard label="Total Sessions" value={stats.totalSessions.toLocaleString()} sub="unique listeners" />
              <StatCard
                label="Avg. Listen Time"
                value={formatDuration(stats.avgListenedMs)}
                sub={lastPoint ? `of ${formatDuration(lastPoint.positionMs)} total` : undefined}
              />
              <StatCard
                label="Completion Rate"
                value={`${stats.completionRate.toFixed(1)}%`}
                sub={`${stats.completedSessions.toLocaleString()} finished`}
                accent={completionAccent(stats.completionRate)}
              />
              <StatCard label="Total Events" value={stats.totalEventCount.toLocaleString()} sub="heartbeats ingested" />
            </div>
          )}

          {!statsLoading && !stats && trackId && (
            <p className="text-slate-600 text-xs">No stats found for this track.</p>
          )}
          {!trackId && (
            <p className="text-slate-700 text-xs">Enter a track ID to see stats.</p>
          )}
        </div>
      </aside>

      <main className="flex-1 overflow-y-auto p-8">
        {!trackId ? (
          <EmptyState />
        ) : (
          <div className="max-w-5xl mx-auto space-y-6">

            <div className="bg-white/[0.025] border border-white/[0.06] rounded-2xl p-6 shadow-[0_0_80px_rgba(99,102,241,0.07)] relative">
              <div className="flex items-start justify-between mb-6">
                <div>
                  <h2 className="text-slate-200 font-semibold text-base">Audience Retention</h2>
                  <p className="text-slate-600 text-xs mt-0.5 font-mono">{trackId}</p>
                </div>
                <div className="flex items-center gap-2.5">
                  {isValidating && !isLoading && <Spinner className="w-4 h-4" />}
                  {data && (
                    <button
                      onClick={refetch}
                      className="text-xs text-slate-600 hover:text-slate-400 border border-white/[0.08] hover:border-white/20 rounded-lg px-3 py-1.5 transition-colors"
                    >
                      Refresh
                    </button>
                  )}
                </div>
              </div>

              {isLoading && <LoadingSkeleton />}
              {!isLoading && error && <ErrorCard message={error.message} onRetry={refetch} />}
              {!isLoading && !error && data && <HeatmapChart data={data} />}
            </div>

            {firstPoint && lastPoint && peakDropOff && (
              <div className="grid grid-cols-3 gap-4">
                <div className="bg-white/[0.025] border border-white/[0.06] rounded-xl p-4 space-y-1">
                  <p className="text-slate-500 text-xs uppercase tracking-wider">Starting audience</p>
                  <p className="text-white font-semibold text-2xl">{firstPoint.listenerCount.toLocaleString()}</p>
                  <p className="text-slate-600 text-xs">listeners at {formatDuration(firstPoint.positionMs)}</p>
                </div>

                <div className="bg-rose-500/[0.06] border border-rose-500/[0.15] rounded-xl p-4 space-y-1">
                  <p className="text-rose-400/60 text-xs uppercase tracking-wider">Peak drop-off</p>
                  <p className="text-rose-300 font-semibold text-2xl">{formatDuration(peakDropOff.positionMs)}</p>
                  <p className="text-rose-400/50 text-xs">−{peakDropOff.dropOffRate.toFixed(1)}% of listeners left here</p>
                </div>

                <div className="bg-white/[0.025] border border-white/[0.06] rounded-xl p-4 space-y-1">
                  <p className="text-slate-500 text-xs uppercase tracking-wider">End retention</p>
                  <p className="text-indigo-300 font-semibold text-2xl">{lastPoint.retentionRate.toFixed(1)}%</p>
                  <p className="text-slate-600 text-xs">
                    {lastPoint.listenerCount.toLocaleString()} still listening at{' '}
                    {formatDuration(lastPoint.positionMs)}
                  </p>
                </div>
              </div>
            )}
          </div>
        )}
      </main>
    </div>
  );
}
