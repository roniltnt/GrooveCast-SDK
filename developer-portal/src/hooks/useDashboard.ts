import { useCallback, useEffect, useState } from 'react';
import { ApiError, apiClient, isCancelledError } from '../services/api';
import type { CrashLog } from '../components/errors/ErrorTable';
import type { DashboardOverviewResponse } from '../types/dashboard';

export interface UseDashboardResult {
  overview: DashboardOverviewResponse | null;
  overviewLoading: boolean;
  overviewError: 'NOT_FOUND' | string | null;
  crashLogs: CrashLog[];
  logsLoading: boolean;
  lastRefreshed: Date | null;
  refresh: () => void;
}

export function useDashboard(): UseDashboardResult {
  const [overview,        setOverview]        = useState<DashboardOverviewResponse | null>(null);
  const [overviewLoading, setOverviewLoading] = useState(false);
  const [overviewError,   setOverviewError]   = useState<'NOT_FOUND' | string | null>(null);
  const [crashLogs,       setCrashLogs]       = useState<CrashLog[]>([]);
  const [logsLoading,     setLogsLoading]     = useState(false);
  const [refreshKey,      setRefreshKey]      = useState(0);
  const [lastRefreshed,   setLastRefreshed]   = useState<Date | null>(null);

  const fetchOverview = useCallback((signal: AbortSignal) => {
    setOverviewLoading(true);
    setOverviewError(null);
    return apiClient
      .get<DashboardOverviewResponse>('/api/v1/portal/dashboard/overview', { signal })
      .then(res => {
        setOverview(res.data);
        setLastRefreshed(new Date());
      })
      .catch((err: unknown) => {
        if (isCancelledError(err)) return;
        const apiErr = err instanceof ApiError ? err : null;
        setOverviewError(apiErr?.status === 404 ? 'NOT_FOUND' : (apiErr?.message ?? 'Failed to load stats'));
      })
      .finally(() => setOverviewLoading(false));
  }, []);

  const fetchLogs = useCallback((signal: AbortSignal) => {
    setLogsLoading(true);
    return apiClient
      .get<CrashLog[]>('/api/v1/portal/errors/recent', { params: { limit: 10 }, signal })
      .then(res => setCrashLogs(res.data))
      .catch((err: unknown) => { if (!isCancelledError(err)) setCrashLogs([]); })
      .finally(() => setLogsLoading(false));
  }, []);

  useEffect(() => {
    const ctrl = new AbortController();
    fetchOverview(ctrl.signal);
    fetchLogs(ctrl.signal);
    return () => ctrl.abort();
  }, [fetchOverview, fetchLogs, refreshKey]);

  const refresh = useCallback(() => setRefreshKey(k => k + 1), []);

  return { overview, overviewLoading, overviewError, crashLogs, logsLoading, lastRefreshed, refresh };
}
