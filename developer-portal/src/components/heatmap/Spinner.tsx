export function Spinner({ className = '' }: { className?: string }) {
  return (
    <div
      className={`border-2 border-indigo-400/25 border-t-indigo-400 rounded-full animate-spin ${className}`}
    />
  );
}
