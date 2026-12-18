'use client';

import { useId, useState } from 'react';
import { formatMoney } from '@/lib/money';

/**
 * Small SVG charts, no dependencies.
 *
 * Rules applied throughout, and worth stating because they are easy to break:
 *  - **One value axis only.** Two measures of different scale get two charts, never a
 *    second y-scale — a dual axis lets the author imply any correlation they like.
 *  - **Colour follows the series, never its rank**, so filtering does not repaint bars.
 *  - **Identity is never colour-alone**: a legend is always present and every chart has
 *    a table view for screen readers and for anyone who wants the numbers.
 *  - Axes start at zero. A truncated bar axis exaggerates differences.
 */

export interface Series {
  label: string;
  colorVar: string;
}

export interface GroupedDatum {
  label: string;
  values: number[];
}

/** Grouped bars: monthly in/out, one bar per series per period. */
export function GroupedBarChart({
  data,
  series,
  currency,
  height = 220,
}: {
  data: GroupedDatum[];
  series: Series[];
  currency: string;
  height?: number;
}) {
  const titleId = useId();
  const [hover, setHover] = useState<{ group: number; series: number } | null>(null);
  const [showTable, setShowTable] = useState(false);

  const max = Math.max(1, ...data.flatMap((d) => d.values));
  const groupWidth = 100 / Math.max(1, data.length);
  const barWidth = (groupWidth * 0.7) / Math.max(1, series.length);
  const plotHeight = height - 28;

  return (
    <figure className="m-0">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
        <ul className="flex flex-wrap gap-4">
          {series.map((entry) => (
            <li key={entry.label} className="flex items-center gap-2 text-xs">
              <span
                aria-hidden
                className="inline-block h-2.5 w-2.5 rounded-sm"
                style={{ background: `var(${entry.colorVar})` }}
              />
              {/* Text in ink tokens, never the series colour. */}
              <span className="text-[var(--color-ink-secondary)]">{entry.label}</span>
            </li>
          ))}
        </ul>
        <button
          type="button"
          onClick={() => setShowTable((open) => !open)}
          className="text-xs text-[var(--color-brand)] underline"
        >
          {showTable ? 'Show chart' : 'Show table'}
        </button>
      </div>

      {showTable ? (
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                <th scope="col" className="pb-2 font-medium">Period</th>
                {series.map((entry) => (
                  <th key={entry.label} scope="col" className="pb-2 text-right font-medium">
                    {entry.label}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.map((group) => (
                <tr key={group.label} className="border-t border-[var(--color-border)]">
                  <th scope="row" className="py-2 text-left font-normal">
                    {group.label}
                  </th>
                  {group.values.map((value, index) => (
                    <td key={index} className="tabular py-2 text-right">
                      {formatMoney(value, currency)}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div className="relative">
          <svg
            viewBox={`0 0 100 ${height}`}
            preserveAspectRatio="none"
            role="img"
            aria-labelledby={titleId}
            className="w-full"
            style={{ height }}
          >
            <title id={titleId}>
              {series.map((s) => s.label).join(' and ')} by period
            </title>
            {/* Recessive gridlines: present for reading values, never competing with data. */}
            {[0.25, 0.5, 0.75, 1].map((fraction) => (
              <line
                key={fraction}
                x1="0"
                x2="100"
                y1={plotHeight - plotHeight * fraction}
                y2={plotHeight - plotHeight * fraction}
                stroke="var(--color-border)"
                strokeWidth="0.5"
                vectorEffect="non-scaling-stroke"
              />
            ))}
            {data.map((group, groupIndex) =>
              group.values.map((value, seriesIndex) => {
                const barHeight = (value / max) * plotHeight;
                const x =
                  groupIndex * groupWidth +
                  groupWidth * 0.15 +
                  seriesIndex * barWidth;
                const active =
                  hover?.group === groupIndex && hover?.series === seriesIndex;
                return (
                  <rect
                    key={`${groupIndex}-${seriesIndex}`}
                    x={x}
                    // A 2px surface gap between adjacent bars so they read as separate.
                    width={Math.max(0.5, barWidth - 0.6)}
                    y={plotHeight - barHeight}
                    height={Math.max(0, barHeight)}
                    rx="1"
                    fill={`var(${series[seriesIndex]?.colorVar ?? '--color-series-1'})`}
                    opacity={hover && !active ? 0.55 : 1}
                    onMouseEnter={() =>
                      setHover({ group: groupIndex, series: seriesIndex })
                    }
                    onMouseLeave={() => setHover(null)}
                  />
                );
              }),
            )}
            {data.map((group, index) => (
              <text
                key={group.label}
                x={index * groupWidth + groupWidth / 2}
                y={height - 8}
                textAnchor="middle"
                fontSize="7"
                fill="var(--color-ink-muted)"
              >
                {group.label}
              </text>
            ))}
          </svg>

          {hover && (
            <div
              role="status"
              className="pointer-events-none absolute left-1/2 top-0 -translate-x-1/2 rounded-lg border border-[var(--color-border)] bg-[var(--color-surface)] px-3 py-1.5 text-xs shadow"
            >
              <span className="font-medium">{data[hover.group]?.label}</span>{' '}
              <span className="text-[var(--color-ink-muted)]">
                {series[hover.series]?.label}
              </span>{' '}
              <span className="tabular font-medium">
                {formatMoney(data[hover.group]?.values[hover.series] ?? 0, currency)}
              </span>
            </div>
          )}
        </div>
      )}
    </figure>
  );
}

/** Horizontal bars for ranked categories — long labels stay readable. */
export function CategoryBars({
  data,
  currency,
}: {
  data: { label: string; value: number }[];
  currency: string;
}) {
  const max = Math.max(1, ...data.map((d) => d.value));

  return (
    <ul className="space-y-3">
      {data.map((item, index) => (
        <li key={item.label}>
          <div className="mb-1 flex items-baseline justify-between gap-3 text-sm">
            <span>{item.label}</span>
            <span className="tabular font-medium">
              {formatMoney(item.value, currency)}
            </span>
          </div>
          <div className="h-2 w-full overflow-hidden rounded-full bg-[var(--color-surface-sunken)]">
            <div
              className="h-full rounded-full"
              style={{
                // Fixed order, never cycled: a 7th category folds into "Other" upstream
                // rather than reusing series 1's colour and implying a relationship.
                width: `${(item.value / max) * 100}%`,
                background: `var(--color-series-${Math.min(index + 1, 6)})`,
              }}
            />
          </div>
        </li>
      ))}
    </ul>
  );
}

/**
 * A trend glyph, not a chart: no axes, no labels, no interaction. It answers exactly one
 * question — "which way is this heading" — so anything more would be noise. The endpoint
 * dot anchors the eye on "now". Strokes inherit currentColor so the same glyph works on
 * a card or on the brand gradient.
 */
export function Sparkline({
  points,
  height = 44,
  className = '',
}: {
  points: number[];
  height?: number;
  className?: string;
}) {
  if (points.length < 2) return null;
  const width = 160;
  const min = Math.min(...points);
  const max = Math.max(...points);
  const span = max - min || 1;
  const step = width / (points.length - 1);
  const pad = 4;
  const plot = height - pad * 2;
  const coords = points.map(
    (value, index) =>
      [index * step, pad + plot - ((value - min) / span) * plot] as const,
  );
  const path = coords.map(([x, y], i) => `${i === 0 ? 'M' : 'L'}${x.toFixed(1)},${y.toFixed(1)}`).join(' ');
  // Non-null: the length-2 guard above means coords is never empty.
  const [endX, endY] = coords[coords.length - 1]!;

  return (
    <svg
      aria-hidden
      viewBox={`0 0 ${width} ${height}`}
      className={`overflow-visible ${className}`}
      style={{ width: '100%', height }}
      preserveAspectRatio="none"
    >
      <path
        d={`${path} L${width},${height} L0,${height} Z`}
        fill="currentColor"
        opacity="0.12"
        stroke="none"
      />
      <path d={path} fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round" />
      <circle cx={endX} cy={endY} r="3" fill="currentColor" />
    </svg>
  );
}
