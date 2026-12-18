import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../api/client'
import type { AccountResponse, TransactionResponse } from '../api/types'
import { Badge, Card, EmptyState, Field, PageTitle, Select, Spinner, formatDateTime, money } from '../components/ui'

export default function Transactions() {
  const accounts = useQuery({ queryKey: ['accounts'], queryFn: () => api<AccountResponse[]>('/accounts') })
  const [selected, setSelected] = useState('')
  const accountNumber = selected || accounts.data?.[0]?.accountNumber

  const txns = useQuery({
    queryKey: ['transactions', accountNumber],
    queryFn: () => api<TransactionResponse[]>(`/transactions?accountNumber=${accountNumber}`),
    enabled: !!accountNumber,
  })

  return (
    <div>
      <PageTitle title="Transactions" subtitle="Full history per account" />
      <Card>
        <div className="mb-4 max-w-xs">
          <Field label="Account">
            <Select value={selected} onChange={(e) => setSelected(e.target.value)}>
              {(accounts.data ?? []).map((a) => (
                <option key={a.accountNumber} value={a.accountNumber}>{a.accountNumber}</option>
              ))}
            </Select>
          </Field>
        </div>
        {txns.isLoading && <Spinner />}
        {txns.data && txns.data.length === 0 && <EmptyState message="No transactions on this account yet." />}
        {txns.data && txns.data.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-black/10 text-left text-xs uppercase tracking-wide text-[#898781]">
                  <th className="py-2 pr-4">Date</th>
                  <th className="py-2 pr-4">Type</th>
                  <th className="py-2 pr-4">From</th>
                  <th className="py-2 pr-4">To</th>
                  <th className="py-2 pr-4">Description</th>
                  <th className="py-2 pr-4 text-right">Amount</th>
                  <th className="py-2">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-black/5">
                {txns.data.map((t) => (
                  <tr key={t.reference}>
                    <td className="py-2.5 pr-4 whitespace-nowrap">{formatDateTime(t.createdAt)}</td>
                    <td className="py-2.5 pr-4">{t.type.replaceAll('_', ' ')}</td>
                    <td className="py-2.5 pr-4 font-mono text-xs">{t.sourceAccountNumber ?? '—'}</td>
                    <td className="py-2.5 pr-4 font-mono text-xs">{t.destinationAccountNumber ?? '—'}</td>
                    <td className="py-2.5 pr-4 text-[#52514e]">{t.description ?? '—'}</td>
                    <td className="py-2.5 pr-4 text-right font-semibold" style={{ fontVariantNumeric: 'tabular-nums' }}>
                      {money(t.amount)}
                    </td>
                    <td className="py-2.5">
                      <Badge tone={t.status === 'COMPLETED' ? 'good' : 'warn'}>{t.status}</Badge>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </div>
  )
}
