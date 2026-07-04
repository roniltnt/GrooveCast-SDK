import { useMemo } from 'react';
import {
  Area,
  Bar,
  CartesianGrid,
  Cell,
  ComposedChart,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';

import type { RetentionCurveResponse, RetentionDataPoint } from '../../services/analyticsService';
import { formatDuration } from '../../services/analyticsService';
import styles from './HeatmapChart.module.css';

export interface HeatmapChartProps {
  data: RetentionCurveResponse;
  className?: string;
}

interface TooltipEntry {
  payload: RetentionDataPoint;
}

interface CustomTooltipProps {
  active?: boolean;
  payload?: TooltipEntry[];
  label?: number;
}

function getDropOffBarColor(rate: number, maxRate: number): string {
  if (maxRate === 0 || rate === 0) return 'rgba(99, 102, 241, 0.12)';
  const intensity = rate / maxRate;
  if (intensity > 0.65) return 'rgba(244, 63, 94, 0.65)';  // rose-500
  if (intensity > 0.35) return 'rgba(251, 146, 60, 0.55)'; // orange-400
  return 'rgba(129, 140, 248, 0.38)';                       // indigo-400
}

function CustomTooltip({ active, payload, label }: CustomTooltipProps) {
  if (!active || !payload?.length) return null;
  const point = payload[0].payload;

  return (
    <div className={styles.tooltip}>
      <p className={styles.tooltipLabel}>
        {formatDuration(label ?? point.positionMs)}
      </p>
      <div className="space-y-1.5">
        <div className="flex items-center justify-between gap-5">
          <span className="text-slate-400 text-xs">Retention</span>
          <span className="text-white font-semibold text-sm">{point.retentionRate.toFixed(1)}%</span>
        </div>
        <div className="flex items-center justify-between gap-5">
          <span className="text-slate-400 text-xs">Listeners</span>
          <span className="text-indigo-300 text-sm">{point.listenerCount.toLocaleString()}</span>
        </div>
        {point.dropOffRate > 0.1 && (
          <div className="flex items-center justify-between gap-5 pt-1.5 border-t border-slate-700/40">
            <span className="text-rose-400 text-xs">Drop-off</span>
            <span className="text-rose-400 font-medium text-sm">−{point.dropOffRate.toFixed(1)}%</span>
          </div>
        )}
      </div>
    </div>
  );
}

function EmptyChartState() {
  return (
    <div className={styles.emptyState}>
      <svg viewBox="0 0 96 32" className="w-24 h-8" fill="none">
        <path
          d="M0 16 Q12 4 24 16 Q36 28 48 16 Q60 4 72 16 Q84 28 96 16"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
        />
      </svg>
      <p className="text-sm text-center">No listening data recorded yet for this track.</p>
    </div>
  );
}

export function HeatmapChart({ data, className = '' }: HeatmapChartProps) {
  const peakDropOffPoint = useMemo(() => {
    if (data.points.length < 2) return null;
    return data.points
      .slice(1)
      .reduce((max, p) => (p.dropOffRate > max.dropOffRate ? p : max));
  }, [data.points]);

  const maxDropOff = useMemo(
    () => data.points.reduce((m, p) => Math.max(m, p.dropOffRate), 0),
    [data.points],
  );

  const avgRetention = useMemo(() => {
    if (!data.points.length) return 0;
    return data.points.reduce((s, p) => s + p.retentionRate, 0) / data.points.length;
  }, [data.points]);

  if (data.points.length === 0) return <EmptyChartState />;

  return (
    <div className={`flex flex-col gap-1 ${className}`}>

      <div className={styles.pills}>
        <span className={styles.retentionPill}>
          <span className="w-1.5 h-1.5 rounded-full bg-indigo-400 inline-block" />
          Avg retention: <strong>{avgRetention.toFixed(1)}%</strong>
        </span>
        {peakDropOffPoint && (
          <span className={styles.dropoffPill}>
            <span className="w-1.5 h-1.5 rounded-full bg-rose-400 inline-block" />
            Peak drop-off:&nbsp;
            <strong>{formatDuration(peakDropOffPoint.positionMs)}</strong>
            &nbsp;(−{peakDropOffPoint.dropOffRate.toFixed(1)}%)
          </span>
        )}
        <span className={styles.bucketPill}>
          {data.totalBuckets} data points · {Math.round(data.bucketSizeMs / 1_000)}s buckets
        </span>
      </div>

      <div className={styles.chartContainer}>
        <ResponsiveContainer width="100%" height="100%">
          <ComposedChart
            data={data.points}
            margin={{ top: 12, right: 16, bottom: 0, left: 0 }}
          >
            <defs>
              <linearGradient id="gc-retention-fill" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%"   stopColor="#818cf8" stopOpacity={0.5} />
                <stop offset="55%"  stopColor="#6366f1" stopOpacity={0.15} />
                <stop offset="100%" stopColor="#4338ca" stopOpacity={0.02} />
              </linearGradient>
            </defs>

            <CartesianGrid
              strokeDasharray="3 3"
              stroke="rgba(99, 102, 241, 0.08)"
              vertical={false}
            />

            <XAxis
              dataKey="positionMs"
              type="number"
              domain={['dataMin', 'dataMax']}
              tickFormatter={formatDuration}
              tick={{ fill: '#64748b', fontSize: 11, fontFamily: 'monospace' }}
              tickLine={false}
              axisLine={{ stroke: 'rgba(99, 102, 241, 0.15)' }}
              tickCount={8}
            />

            <YAxis
              yAxisId="retention"
              domain={[0, 100]}
              tickFormatter={(v: number) => `${v}%`}
              tick={{ fill: '#64748b', fontSize: 11 }}
              tickLine={false}
              axisLine={false}
              width={42}
            />

            {/* Hidden Y-axis: scales drop-off bars to fill chart height visually */}
            <YAxis
              yAxisId="dropOff"
              hide
              orientation="right"
              domain={[0, maxDropOff > 0 ? maxDropOff * 3.5 : 1]}
            />

            <Tooltip
              content={<CustomTooltip />}
              cursor={{
                stroke: 'rgba(129, 140, 248, 0.25)',
                strokeWidth: 1,
                strokeDasharray: '4 4',
              }}
            />

            <Bar
              yAxisId="dropOff"
              dataKey="dropOffRate"
              maxBarSize={5}
              radius={[1, 1, 0, 0]}
              isAnimationActive={false}
            >
              {data.points.map((entry, i) => (
                <Cell key={i} fill={getDropOffBarColor(entry.dropOffRate, maxDropOff)} />
              ))}
            </Bar>

            {/* Glow layer: wide translucent stroke for bloom effect */}
            <Area
              yAxisId="retention"
              dataKey="retentionRate"
              stroke="#818cf8"
              strokeWidth={10}
              strokeOpacity={0.1}
              fill="none"
              dot={false}
              activeDot={false}
              isAnimationActive={false}
            />

            <Area
              yAxisId="retention"
              dataKey="retentionRate"
              stroke="#818cf8"
              strokeWidth={2.5}
              fill="url(#gc-retention-fill)"
              dot={false}
              activeDot={{ r: 5, fill: '#818cf8', stroke: '#0d0d2a', strokeWidth: 2 }}
              animationDuration={700}
              animationEasing="ease-out"
            />

            {peakDropOffPoint && (
              <ReferenceLine
                yAxisId="retention"
                x={peakDropOffPoint.positionMs}
                stroke="rgba(244, 63, 94, 0.55)"
                strokeWidth={1.5}
                strokeDasharray="5 3"
                label={{
                  value: `−${peakDropOffPoint.dropOffRate.toFixed(0)}%`,
                  position: 'insideTopRight',
                  fill: '#f87171',
                  fontSize: 10,
                  fontFamily: 'monospace',
                  dy: -4,
                }}
              />
            )}
          </ComposedChart>
        </ResponsiveContainer>
      </div>

      <div className={styles.legend}>
        <div className={styles.legendItem}>
          <span className="w-6 h-0.5 rounded bg-indigo-400/70 inline-block" />
          Retention curve
        </div>
        <div className={styles.legendItem}>
          <span className="w-2 h-3 rounded-sm bg-rose-500/50 inline-block" />
          Drop-off spikes
        </div>
        {peakDropOffPoint && (
          <div className={styles.legendItem}>
            <span className="w-4 h-0 border-t border-dashed border-rose-500/55 inline-block" />
            Peak drop-off marker
          </div>
        )}
      </div>
    </div>
  );
}
