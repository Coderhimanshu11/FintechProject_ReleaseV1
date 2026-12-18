import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useMemo, useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { api, ApiError } from '../api/client'
import type { AccountResponse, LoanResponse } from '../api/types'
import { Alert, Button, Card, Field, Input, PageTitle, Select, Spinner, money } from '../components/ui'

const ANNUAL_RATE_PCT = 12.0

function previewEmi(principal: number, termMonths: number): number {
  const r = ANNUAL_RATE_PCT / 1200
  if (!principal || !termMonths) return 0
  const compounded = Math.pow(1 + r, termMonths)
  return (principal * r * compounded) / (compounded - 1)
}

export default function LoanApply() {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const accounts = useQuery({ queryKey: ['accounts'], queryFn: () => api<AccountResponse[]>('/accounts') })

  const [accountNumber, setAccountNumber] = useState('')
  const [principal, setPrincipal] = useState('10000')
  const [termMonths, setTermMonths] = useState('12')
  const [purpose, setPurpose] = useState('')
  const [error, setError] = useState<string | null>(null)

  const emi = useMemo(() => previewEmi(Number(principal), Number(termMonths)), [principal, termMonths])

  const apply = useMutation({
    mutationFn: (body: object) => api<LoanResponse>('/loans', { method: 'POST', body }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['loans'] })
      queryClient.invalidateQueries({ queryKey: ['accounts'] })
      navigate('/loans')
    },
    onError: (e) => setError(e instanceof ApiError ? e.message : 'Application failed'),
  })

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setError(null)
    apply.mutate({
      accountNumber: accountNumber || accounts.data?.[0]?.accountNumber,
      principal: Number(principal),
      termMonths: Number(termMonths),
      purpose: purpose || undefined,
    })
  }

  if (accounts.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Loan Apply" subtitle={`Instant demo loans at ${ANNUAL_RATE_PCT}% APR, standard amortization`} />
      {error && <div className="mb-4"><Alert kind="error">{error}</Alert></div>}
      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <form onSubmit={onSubmit} className="space-y-4">
            <Field label="Disburse to account">
              <Select value={accountNumber} onChange={(e) => setAccountNumber(e.target.value)}>
                {(accounts.data ?? []).map((a) => (
                  <option key={a.accountNumber} value={a.accountNumber}>{a.accountNumber}</option>
                ))}
              </Select>
            </Field>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Loan amount (USD)">
                <Input type="number" min="100" max="1000000" step="100" value={principal}
                       onChange={(e) => setPrincipal(e.target.value)} required />
              </Field>
              <Field label="Term (months)">
                <Input type="number" min="3" max="360" value={termMonths}
                       onChange={(e) => setTermMonths(e.target.value)} required />
              </Field>
            </div>
            <Field label="Purpose (optional)">
              <Input value={purpose} onChange={(e) => setPurpose(e.target.value)} maxLength={255} placeholder="e.g. new laptop" />
            </Field>
            <Button type="submit" disabled={apply.isPending}>
              {apply.isPending ? 'Submitting…' : 'Apply & disburse'}
            </Button>
          </form>
        </Card>
        <Card>
          <h2 className="mb-3 font-semibold">EMI preview</h2>
          <p className="text-sm text-[#52514e]">Monthly payment</p>
          <p className="mt-1 text-3xl font-semibold">{money(emi || 0)}</p>
          <dl className="mt-4 space-y-2 text-sm">
            <div className="flex justify-between"><dt className="text-[#52514e]">Interest rate</dt><dd>{ANNUAL_RATE_PCT}% APR</dd></div>
            <div className="flex justify-between"><dt className="text-[#52514e]">Total repaid</dt><dd>{money((emi || 0) * Number(termMonths || 0))}</dd></div>
            <div className="flex justify-between"><dt className="text-[#52514e]">Total interest</dt><dd>{money(Math.max(0, (emi || 0) * Number(termMonths || 0) - Number(principal || 0)))}</dd></div>
          </dl>
          <p className="mt-4 text-xs text-[#898781]">Demo product: loans are auto-approved and disbursed instantly to your account.</p>
        </Card>
      </div>
    </div>
  )
}
