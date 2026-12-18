import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../api/client'
import type { AccountResponse, TransactionResponse } from '../api/types'
import { Alert, Badge, Button, Card, Field, Input, PageTitle, Select, Spinner, money } from '../components/ui'

export default function Wallet() {
  const queryClient = useQueryClient()
  const accounts = useQuery({ queryKey: ['accounts'], queryFn: () => api<AccountResponse[]>('/accounts') })
  const [action, setAction] = useState<'deposit' | 'withdraw'>('deposit')
  const [accountNumber, setAccountNumber] = useState('')
  const [amount, setAmount] = useState('')
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null)

  const createAccount = useMutation({
    mutationFn: () => api<AccountResponse>('/accounts', { method: 'POST', body: { accountType: 'SAVINGS' } }),
    onSuccess: (a) => {
      setMessage({ kind: 'success', text: `Account ${a.accountNumber} created.` })
      queryClient.invalidateQueries({ queryKey: ['accounts'] })
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Failed' }),
  })

  const move = useMutation({
    mutationFn: (vars: { path: string; body: unknown }) =>
      api<TransactionResponse>(vars.path, {
        method: 'POST',
        body: vars.body,
        headers: { 'Idempotency-Key': crypto.randomUUID() },
      }),
    onSuccess: (t) => {
      setMessage({ kind: 'success', text: `${t.type} of ${money(t.amount)} completed (ref ${t.reference.slice(0, 8)}…).` })
      setAmount('')
      queryClient.invalidateQueries({ queryKey: ['accounts'] })
      queryClient.invalidateQueries({ queryKey: ['transactions'] })
      queryClient.invalidateQueries({ queryKey: ['insights'] })
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Failed' }),
  })

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setMessage(null)
    const target = accountNumber || accounts.data?.[0]?.accountNumber
    if (!target) return
    move.mutate({
      path: `/transactions/${action}`,
      body: { accountNumber: target, amount: Number(amount) },
    })
  }

  if (accounts.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Wallet" subtitle="Your accounts, deposits, and withdrawals" />
      {message && <div className="mb-4"><Alert kind={message.kind}>{message.text}</Alert></div>}
      <div className="grid gap-4 lg:grid-cols-2">
        <div className="space-y-4">
          {(accounts.data ?? []).map((a) => (
            <Card key={a.accountNumber}>
              <div className="flex items-center justify-between">
                <div>
                  <p className="font-mono text-sm text-[#52514e]">{a.accountNumber}</p>
                  <p className="mt-1 text-2xl font-semibold">{money(a.balance)}</p>
                </div>
                <Badge tone={a.status === 'ACTIVE' ? 'good' : 'warn'}>{a.status}</Badge>
              </div>
            </Card>
          ))}
          <Button variant="secondary" onClick={() => createAccount.mutate()} disabled={createAccount.isPending}>
            + Open another account
          </Button>
        </div>
        <Card>
          <h2 className="mb-4 font-semibold">Move money</h2>
          <form onSubmit={onSubmit} className="space-y-4">
            <Field label="Action">
              <Select value={action} onChange={(e) => setAction(e.target.value as 'deposit' | 'withdraw')}>
                <option value="deposit">Deposit</option>
                <option value="withdraw">Withdraw</option>
              </Select>
            </Field>
            <Field label="Account">
              <Select value={accountNumber} onChange={(e) => setAccountNumber(e.target.value)}>
                {(accounts.data ?? []).map((a) => (
                  <option key={a.accountNumber} value={a.accountNumber}>
                    {a.accountNumber} — {money(a.balance)}
                  </option>
                ))}
              </Select>
            </Field>
            <Field label="Amount (USD)">
              <Input type="number" min="0.01" step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} required />
            </Field>
            <Button type="submit" disabled={move.isPending}>
              {move.isPending ? 'Processing…' : action === 'deposit' ? 'Deposit' : 'Withdraw'}
            </Button>
          </form>
        </Card>
      </div>
    </div>
  )
}
