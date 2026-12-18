import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../api/client'
import type { AccountResponse, BeneficiaryResponse, TransactionResponse } from '../api/types'
import { Alert, Button, Card, Field, Input, PageTitle, Select, Spinner, money } from '../components/ui'

export default function Transfer() {
  const queryClient = useQueryClient()
  const accounts = useQuery({ queryKey: ['accounts'], queryFn: () => api<AccountResponse[]>('/accounts') })
  const beneficiaries = useQuery({ queryKey: ['beneficiaries'], queryFn: () => api<BeneficiaryResponse[]>('/beneficiaries') })

  const [source, setSource] = useState('')
  const [destination, setDestination] = useState('')
  const [amount, setAmount] = useState('')
  const [description, setDescription] = useState('')
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null)

  const transfer = useMutation({
    mutationFn: (body: object) =>
      api<TransactionResponse>('/transactions/transfer', {
        method: 'POST',
        body,
        headers: { 'Idempotency-Key': crypto.randomUUID() },
      }),
    onSuccess: (t) => {
      setMessage({ kind: 'success', text: `Sent ${money(t.amount)} to ${t.destinationAccountNumber} (ref ${t.reference.slice(0, 8)}…).` })
      setAmount('')
      setDescription('')
      queryClient.invalidateQueries({ queryKey: ['accounts'] })
      queryClient.invalidateQueries({ queryKey: ['transactions'] })
      queryClient.invalidateQueries({ queryKey: ['insights'] })
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Transfer failed' }),
  })

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setMessage(null)
    transfer.mutate({
      sourceAccountNumber: source || accounts.data?.[0]?.accountNumber,
      destinationAccountNumber: destination,
      amount: Number(amount),
      description: description || undefined,
    })
  }

  if (accounts.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Transfer Money" subtitle="Send money to any account — repeat-safe via idempotency keys" />
      {message && <div className="mb-4"><Alert kind={message.kind}>{message.text}</Alert></div>}
      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <form onSubmit={onSubmit} className="space-y-4">
            <Field label="From account">
              <Select value={source} onChange={(e) => setSource(e.target.value)}>
                {(accounts.data ?? []).map((a) => (
                  <option key={a.accountNumber} value={a.accountNumber}>
                    {a.accountNumber} — {money(a.balance)}
                  </option>
                ))}
              </Select>
            </Field>
            <Field label="To account number">
              <Input
                value={destination}
                onChange={(e) => setDestination(e.target.value)}
                placeholder="AC1234567890"
                required
              />
            </Field>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Amount (USD)">
                <Input type="number" min="0.01" step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} required />
              </Field>
              <Field label="Description (optional)">
                <Input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={255} />
              </Field>
            </div>
            <Button type="submit" disabled={transfer.isPending}>
              {transfer.isPending ? 'Sending…' : 'Send money'}
            </Button>
          </form>
        </Card>
        <Card>
          <h2 className="mb-3 font-semibold">Saved beneficiaries</h2>
          {beneficiaries.data && beneficiaries.data.length === 0 && (
            <p className="text-sm text-[#898781]">None yet — add them on the Beneficiaries page.</p>
          )}
          <ul className="space-y-1">
            {(beneficiaries.data ?? []).map((b) => (
              <li key={b.id}>
                <button
                  type="button"
                  onClick={() => setDestination(b.accountNumber)}
                  className="w-full rounded-lg px-2 py-1.5 text-left text-sm hover:bg-black/5"
                >
                  <span className="font-medium">{b.nickname || b.name}</span>
                  <span className="block font-mono text-xs text-[#898781]">{b.accountNumber}</span>
                </button>
              </li>
            ))}
          </ul>
        </Card>
      </div>
    </div>
  )
}
