export function StatsSkeleton() {
  return (
    <div className="grid grid-cols-2 lg:grid-cols-4 gap-4 animate-pulse">
      {Array.from({ length: 4 }).map((_, i) => (
        <div key={i} className="bg-white/[0.03] border border-white/[0.06] rounded-2xl p-5 flex items-start gap-4">
          <div className="w-10 h-10 rounded-xl bg-slate-800 shrink-0" />
          <div className="flex-1 space-y-2 min-w-0">
            <div className="h-2.5 bg-slate-800 rounded w-20" />
            <div className="h-7 bg-slate-800 rounded w-16" />
            <div className="h-2.5 bg-slate-800 rounded w-24" />
          </div>
        </div>
      ))}
    </div>
  );
}
