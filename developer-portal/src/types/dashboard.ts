export interface DashboardOverviewResponse {
  totalSessions: number;
  totalListenedMs: number;
  avgListenedMs: number;
  totalTracks: number;
  totalCrashSessions: number;
  crashRate: number;         // percentage, 2 d.p.
  avgCompletionRate: number; // percentage, 2 d.p.
  sessionsLast24h: number;
  computedAtMs: number;
}
