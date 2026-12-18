import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { api } from '../api/client'
import type { AccountResponse, SpendingInsights, TransactionResponse } from '../api/types'
import { Badge, Card, EmptyState, PageTitle, Spinner, StatTile, formatDateTime, money } from '../components/ui'

export default function Dashboard() {
  const accounts = useQuery({
    queryKey: ['accounts'],
    queryFn: () => api<AccountResponse[]>('/accounts'),
  })
  const insights = useQuery({
    queryKey: ['insights'],
    queryFn: () => api<SpendingInsights>('/insights/spending'),
  })
  const firstAccount = accounts.data?.[0]?.accountNumber
  const recent = useQuery({
    queryKey: ['transactions', firstAccount],
    queryFn: () => api<TransactionResponse[]>(`/transactions?accountNumber=${firstAccount}`),
    enabled: !!firstAccount,
  })

  if (accounts.isLoading) return <Spinner />

  const totalBalance = (accounts.data ?? []).reduce((sum, a) => sum + a.balance, 0)

  return (
    <div>
      <PageTitle title="Dashboard" subtitle="Your money at a glance" />
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <StatTile label="Total balance" value={money(totalBalance)} hint={`${accounts.data?.length ?? 0} account(s)`} />
        <StatTile label="Inflow (90 days)" value={money(insights.data?.totalInflow ?? 0)} />
        <StatTile label="Outflow (90 days)" value={money(insights.data?.totalOutflow ?? 0)} />
        <StatTile label="Net (90 days)" value={money(insights.data?.net ?? 0)} />
      </div>

      <div className="mt-6 grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="font-semibold">Recent activity</h2>
            <Link to="/transactions" className="text-sm text-[#2a78d6] hover:underline">View all</Link>
          </div>
          {recent.isLoading && <Spinner />}
          {recent.data && recent.data.length === 0 && <EmptyState message="No transactions yet — make a deposit from the Wallet page." />}
          <ul className="divide-y divide-black/5">
            {(recent.data ?? []).slice(0, 6).map((t) => (
              <li key={t.reference} className="flex items-center justify-between py-2.5">
                <div>
                  <p className="text-sm font-medium">{t.type.replaceAll('_', ' ')}</p>
                  <p className="text-xs text-[#898781]">{formatDateTime(t.createdAt)}</p>
                </div>
                <span className="text-sm font-semibold">{money(t.amount)}</span>
              </li>
            ))}
          </ul>
        </Card>
        <Card>
          <h2 className="mb-3 font-semibold">Quick actions</h2>
          <div className="space-y-2">
            <Link to="/transfer" className="block rounded-lg bg-[#2a78d6] px-4 py-2 text-center text-sm font-medium text-white hover:bg-[#256abf]">Transfer money</Link>
            <Link to="/wallet" className="block rounded-lg border border-black/15 px-4 py-2 text-center text-sm hover:bg-black/5">Deposit / withdraw</Link>
            <Link to="/loans/apply" className="block rounded-lg border border-black/15 px-4 py-2 text-center text-sm hover:bg-black/5">Apply for a loan</Link>
            <Link to="/assistant" className="block rounded-lg border border-black/15 px-4 py-2 text-center text-sm hover:bg-black/5">Ask the AI assistant</Link>
          </div>
          <h3 className="mb-2 mt-5 text-sm font-semibold">Accounts</h3>
          <ul className="space-y-2">
            {(accounts.data ?? []).map((a) => (
              <li key={a.accountNumber} className="flex items-center justify-between text-sm">
                <span className="font-mono text-xs text-[#52514e]">{a.accountNumber}</span>
                <span className="flex items-center gap-2">
                  {money(a.balance)}
                  <Badge tone={a.status === 'ACTIVE' ? 'good' : 'warn'}>{a.status}</Badge>
                </span>
              </li>
            ))}
          </ul>
        </Card>
      </div>
    </div>
  )
}
