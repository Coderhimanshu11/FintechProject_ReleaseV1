import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api, ApiError } from '../api/client'
import type { EmiScheduleEntry, LoanResponse } from '../api/types'
import { Alert, Badge, Button, Card, EmptyState, PageTitle, Spinner, formatDate, money } from '../components/ui'

function Schedule({ loanId }: { loanId: number }) {
  const schedule = useQuery({
    queryKey: ['loan-schedule', loanId],
    queryFn: () => api<EmiScheduleEntry[]>(`/loans/${loanId}/schedule`),
  })
  if (schedule.isLoading) return <Spinner />
  return (
    <div className="mt-3 overflow-x-auto">
      <table className="w-full text-sm">
        <thead>
          <tr className="border-b border-black/10 text-left text-xs uppercase tracking-wide text-[#898781]">
            <th className="py-1.5 pr-3">#</th>
            <th className="py-1.5 pr-3 text-right">Payment</th>
            <th className="py-1.5 pr-3 text-right">Principal</th>
            <th className="py-1.5 pr-3 text-right">Interest</th>
            <th className="py-1.5 pr-3 text-right">Balance after</th>
            <th className="py-1.5">Status</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-black/5" style={{ fontVariantNumeric: 'tabular-nums' }}>
          {(schedule.data ?? []).map((row) => (
            <tr key={row.installmentNo} className={row.paid ? 'text-[#898781]' : ''}>
              <td className="py-1.5 pr-3">{row.installmentNo}</td>
              <td className="py-1.5 pr-3 text-right">{money(row.payment)}</td>
              <td className="py-1.5 pr-3 text-right">{money(row.principalComponent)}</td>
              <td className="py-1.5 pr-3 text-right">{money(row.interestComponent)}</td>
              <td className="py-1.5 pr-3 text-right">{money(row.remainingBalance)}</td>
              <td className="py-1.5">{row.paid ? <Badge tone="good">Paid</Badge> : <Badge>Due</Badge>}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export default function LoanEmi() {
  const queryClient = useQueryClient()
  const loans = useQuery({ queryKey: ['loans'], queryFn: () => api<LoanResponse[]>('/loans') })
  const [expanded, setExpanded] = useState<number | null>(null)
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null)

  const payEmi = useMutation({
    mutationFn: (loanId: number) => api<LoanResponse>(`/loans/${loanId}/pay-emi`, { method: 'POST' }),
    onSuccess: (loan) => {
      setMessage({
        kind: 'success',
        text: loan.status === 'CLOSED'
          ? `Loan #${loan.id} fully repaid — congratulations!`
          : `EMI paid. Outstanding on loan #${loan.id}: ${money(loan.outstanding)}.`,
      })
      queryClient.invalidateQueries({ queryKey: ['loans'] })
      queryClient.invalidateQueries({ queryKey: ['loan-schedule'] })
      queryClient.invalidateQueries({ queryKey: ['accounts'] })
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Payment failed' }),
  })

  if (loans.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Loan EMI" subtitle="Your loans, repayment progress, and amortization schedules" />
      {message && <div className="mb-4"><Alert kind={message.kind}>{message.text}</Alert></div>}
      {loans.data && loans.data.length === 0 && (
        <Card>
          <EmptyState message="No loans yet." />
          <div className="text-center">
            <Link to="/loans/apply" className="text-sm font-medium text-[#2a78d6] hover:underline">Apply for a loan →</Link>
          </div>
        </Card>
      )}
      <div className="space-y-4">
        {(loans.data ?? []).map((loan) => {
          const progress = loan.termMonths > 0 ? Math.min(100, (loan.paidMonths / loan.termMonths) * 100) : 0
          return (
            <Card key={loan.id}>
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div>
                  <div className="flex items-center gap-2">
                    <h2 className="font-semibold">Loan #{loan.id}</h2>
                    <Badge tone={loan.status === 'ACTIVE' ? 'warn' : 'good'}>{loan.status}</Badge>
                  </div>
                  <p className="mt-0.5 text-xs text-[#898781]">
                    {money(loan.principal)} at {loan.annualRatePct}% APR · {loan.termMonths} months
                    {loan.purpose ? ` · ${loan.purpose}` : ''} · opened {formatDate(loan.createdAt)}
                  </p>
                </div>
                <div className="text-right">
                  <p className="text-sm text-[#52514e]">Outstanding</p>
                  <p className="text-xl font-semibold">{money(loan.outstanding)}</p>
                  <p className="text-xs text-[#898781]">EMI {money(loan.monthlyEmi)}/month</p>
                </div>
              </div>
              <div className="mt-3 h-2 overflow-hidden rounded-full bg-black/5">
                <div className="h-full rounded-full bg-[#2a78d6]" style={{ width: `${progress}%` }} />
              </div>
              <p className="mt-1 text-xs text-[#898781]">{loan.paidMonths} of {loan.termMonths} installments paid</p>
              <div className="mt-3 flex gap-2">
                {loan.status === 'ACTIVE' && (
                  <Button onClick={() => { setMessage(null); payEmi.mutate(loan.id) }} disabled={payEmi.isPending}>
                    {payEmi.isPending ? 'Paying…' : 'Pay EMI now'}
                  </Button>
                )}
                <Button variant="secondary" onClick={() => setExpanded(expanded === loan.id ? null : loan.id)}>
                  {expanded === loan.id ? 'Hide schedule' : 'View schedule'}
                </Button>
              </div>
              {expanded === loan.id && <Schedule loanId={loan.id} />}
            </Card>
          )
        })}
      </div>
    </div>
  )
}
