import { useQuery } from '@tanstack/react-query'
import { api } from '../api/client'
import type { SpendingInsights } from '../api/types'
import { Card, EmptyState, PageTitle, Spinner, StatTile, formatDateTime, money } from '../components/ui'

/* Chart colors: validated reference palette, categorical slots 1–2 (light mode).
   Inflow is always series 1 (blue), outflow always series 2 (orange) — color
   follows the entity, never the rank. */
const SERIES = { inflow: '#2a78d6', outflow: '#eb6834' }
const SEQUENTIAL = '#2a78d6'

function LegendSwatch({ color, label }: { color: string; label: string }) {
  return (
    <span className="inline-flex items-center gap-1.5 text-xs text-[#52514e]">
      <span className="inline-block h-2.5 w-2.5 rounded-sm" style={{ backgroundColor: color }} />
      {label}
    </span>
  )
}

function HBar({ value, max, color, title }: { value: number; max: number; color: string; title: string }) {
  const pct = max > 0 ? Math.max(0, (value / max) * 100) : 0
  return (
    <div className="h-3.5 w-full rounded-r bg-transparent" title={title}>
      <div
        className="h-full rounded-r"
        style={{ width: `${pct}%`, backgroundColor: color, minWidth: value > 0 ? 3 : 0 }}
      />
    </div>
  )
}

export default function Insights() {
  const insights = useQuery({ queryKey: ['insights'], queryFn: () => api<SpendingInsights>('/insights/spending') })

  if (insights.isLoading) return <Spinner />
  const data = insights.data
  if (!data) return <EmptyState message="No insight data available." />

  const monthlyMax = Math.max(1, ...data.monthly.flatMap((m) => [m.inflow, m.outflow]))
  const typeMax = Math.max(1, ...data.outflowByType.map((t) => t.total))

  return (
    <div>
      <PageTitle title="AI Spending Insights" subtitle="Analysis of your last 90 days of activity" />
      <div className="grid gap-4 sm:grid-cols-3">
        <StatTile label="Inflow" value={money(data.totalInflow)} hint="money in, last 90 days" />
        <StatTile label="Outflow" value={money(data.totalOutflow)} hint="money out, last 90 days" />
        <StatTile label="Net" value={money(data.net)} hint={data.net >= 0 ? 'you saved money' : 'you spent more than you earned'} />
      </div>

      <div className="mt-6 grid gap-4 lg:grid-cols-2">
        <Card>
          <div className="mb-1 flex items-center justify-between">
            <h2 className="font-semibold">Monthly cash flow</h2>
            <div className="flex gap-3">
              <LegendSwatch color={SERIES.inflow} label="Inflow" />
              <LegendSwatch color={SERIES.outflow} label="Outflow" />
            </div>
          </div>
          {data.monthly.length === 0 && <EmptyState message="No activity yet." />}
          <div className="mt-3 space-y-4">
            {data.monthly.map((m) => (
              <div key={m.month}>
                <p className="mb-1 text-xs font-medium text-[#898781]">{m.month}</p>
                <div className="space-y-0.5 border-l-2 border-[#c3c2b7] pl-0.5">
                  <div className="flex items-center gap-2">
                    <HBar value={m.inflow} max={monthlyMax} color={SERIES.inflow}
                          title={`${m.month} inflow: ${money(m.inflow)}`} />
                    <span className="w-20 shrink-0 text-right text-xs text-[#52514e]"
                          style={{ fontVariantNumeric: 'tabular-nums' }}>{money(m.inflow)}</span>
                  </div>
                  <div className="flex items-center gap-2">
                    <HBar value={m.outflow} max={monthlyMax} color={SERIES.outflow}
                          title={`${m.month} outflow: ${money(m.outflow)}`} />
                    <span className="w-20 shrink-0 text-right text-xs text-[#52514e]"
                          style={{ fontVariantNumeric: 'tabular-nums' }}>{money(m.outflow)}</span>
                  </div>
                </div>
              </div>
            ))}
          </div>
        </Card>

        <Card>
          <h2 className="mb-1 font-semibold">Spending by type</h2>
          <p className="mb-3 text-xs text-[#898781]">Outflow over the last 90 days</p>
          {data.outflowByType.length === 0 && <EmptyState message="No outgoing transactions yet." />}
          <div className="space-y-3">
            {data.outflowByType.map((t) => (
              <div key={t.type}>
                <div className="mb-0.5 flex justify-between text-xs">
                  <span className="font-medium text-[#52514e]">{t.type.replaceAll('_', ' ')}</span>
                  <span className="text-[#52514e]" style={{ fontVariantNumeric: 'tabular-nums' }}>{money(t.total)}</span>
                </div>
                <div className="border-l-2 border-[#c3c2b7] pl-0.5">
                  <HBar value={t.total} max={typeMax} color={SEQUENTIAL}
                        title={`${t.type}: ${money(t.total)}`} />
                </div>
              </div>
            ))}
          </div>
        </Card>
      </div>

      <div className="mt-6 grid gap-4 lg:grid-cols-2">
        <Card>
          <h2 className="mb-3 font-semibold">Largest outgoing payments</h2>
          {data.topOutgoing.length === 0 && <EmptyState message="Nothing to show yet." />}
          <ul className="divide-y divide-black/5">
            {data.topOutgoing.map((t) => (
              <li key={t.reference} className="flex items-center justify-between py-2.5 text-sm">
                <div>
                  <p className="font-medium">{t.type.replaceAll('_', ' ')}</p>
                  <p className="text-xs text-[#898781]">{formatDateTime(t.createdAt)}{t.description ? ` · ${t.description}` : ''}</p>
                </div>
                <span className="font-semibold" style={{ fontVariantNumeric: 'tabular-nums' }}>{money(t.amount)}</span>
              </li>
            ))}
          </ul>
        </Card>
        <Card>
          <h2 className="mb-3 font-semibold">Insights &amp; tips</h2>
          <ul className="space-y-2">
            {data.tips.map((tip, i) => (
              <li key={i} className="flex gap-2 text-sm text-[#52514e]">
                <span aria-hidden className="text-[#2a78d6]">•</span>
                {tip}
              </li>
            ))}
          </ul>
        </Card>
      </div>
    </div>
  )
}
