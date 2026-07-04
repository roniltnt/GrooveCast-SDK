export function LoadingSkeleton() {
  return (
    <div className="space-y-3 animate-pulse">
      <div className="flex gap-2">
        <div className="h-6 w-40 bg-slate-800 rounded-full" />
        <div className="h-6 w-52 bg-slate-800 rounded-full" />
      </div>
      <div className="h-72 bg-slate-800/60 rounded-xl" />
      <div className="flex gap-3 pt-1">
        <div className="h-3 w-24 bg-slate-800 rounded" />
        <div className="h-3 w-20 bg-slate-800 rounded" />
        <div className="h-3 w-32 bg-slate-800 rounded" />
      </div>
    </div>
  );
}
