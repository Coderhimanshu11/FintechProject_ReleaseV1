import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, ApiError } from '../api/client'
import type { AccountResponse, CardIssueResponse, CardResponse } from '../api/types'
import { Alert, Badge, Button, Card, EmptyState, Field, PageTitle, Select, Spinner } from '../components/ui'

export default function Cards() {
  const queryClient = useQueryClient()
  const cards = useQuery({ queryKey: ['cards'], queryFn: () => api<CardResponse[]>('/cards') })
  const accounts = useQuery({ queryKey: ['accounts'], queryFn: () => api<AccountResponse[]>('/accounts') })
  const [linkAccount, setLinkAccount] = useState('')
  const [issued, setIssued] = useState<CardIssueResponse | null>(null)
  const [error, setError] = useState<string | null>(null)

  const issue = useMutation({
    mutationFn: () =>
      api<CardIssueResponse>('/cards', {
        method: 'POST',
        body: { accountNumber: linkAccount || undefined },
      }),
    onSuccess: (res) => {
      setIssued(res)
      queryClient.invalidateQueries({ queryKey: ['cards'] })
    },
    onError: (e) => setError(e instanceof ApiError ? e.message : 'Issue failed'),
  })

  const changeStatus = useMutation({
    mutationFn: (vars: { id: number; action: 'freeze' | 'unfreeze' | 'cancel' }) =>
      api<CardResponse>(`/cards/${vars.id}/${vars.action}`, { method: 'POST' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['cards'] }),
    onError: (e) => setError(e instanceof ApiError ? e.message : 'Action failed'),
  })

  if (cards.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Cards" subtitle="Virtual debit cards linked to your accounts" />
      {error && <div className="mb-4"><Alert kind="error">{error}</Alert></div>}
      {issued && (
        <div className="mb-4">
          <Alert kind="info">
            <strong>Save these now — shown only once.</strong>
            <span className="mt-1 block font-mono">
              Number: {issued.fullNumber} · CVV: {issued.cvv} · Expires{' '}
              {String(issued.card.expiryMonth).padStart(2, '0')}/{issued.card.expiryYear}
            </span>
          </Alert>
        </div>
      )}
      <div className="grid gap-4 lg:grid-cols-3">
        <div className="space-y-4 lg:col-span-2">
          {cards.data && cards.data.length === 0 && (
            <Card><EmptyState message="No cards yet — issue your first virtual card." /></Card>
          )}
          <div className="grid gap-4 sm:grid-cols-2">
            {(cards.data ?? []).map((card) => (
              <div key={card.id}
                   className={`rounded-2xl p-5 text-white shadow ${
                     card.status === 'CANCELLED' ? 'bg-[#898781]'
                       : card.status === 'FROZEN' ? 'bg-[#52514e]'
                       : 'bg-gradient-to-br from-[#1c5cab] to-[#2a78d6]'
                   }`}>
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold uppercase tracking-widest opacity-80">
                    {card.cardType.replaceAll('_', ' ')}
                  </span>
                  <Badge tone={card.status === 'ACTIVE' ? 'good' : card.status === 'FROZEN' ? 'warn' : 'bad'}>
                    {card.status}
                  </Badge>
                </div>
                <p className="mt-6 font-mono text-lg tracking-wider">{card.maskedNumber}</p>
                <div className="mt-4 flex items-end justify-between text-xs opacity-90">
                  <div>
                    <p className="uppercase opacity-70">Card holder</p>
                    <p className="font-medium">{card.cardHolder}</p>
                  </div>
                  <div className="text-right">
                    <p className="uppercase opacity-70">Expires</p>
                    <p className="font-medium">{String(card.expiryMonth).padStart(2, '0')}/{card.expiryYear % 100}</p>
                  </div>
                </div>
                <div className="mt-4 flex gap-2">
                  {card.status === 'ACTIVE' && (
                    <button onClick={() => changeStatus.mutate({ id: card.id, action: 'freeze' })}
                            className="rounded-md bg-white/15 px-3 py-1 text-xs font-medium hover:bg-white/25">
                      Freeze
                    </button>
                  )}
                  {card.status === 'FROZEN' && (
                    <button onClick={() => changeStatus.mutate({ id: card.id, action: 'unfreeze' })}
                            className="rounded-md bg-white/15 px-3 py-1 text-xs font-medium hover:bg-white/25">
                      Unfreeze
                    </button>
                  )}
                  {card.status !== 'CANCELLED' && (
                    <button onClick={() => changeStatus.mutate({ id: card.id, action: 'cancel' })}
                            className="rounded-md bg-white/15 px-3 py-1 text-xs font-medium hover:bg-white/25">
                      Cancel
                    </button>
                  )}
                </div>
              </div>
            ))}
          </div>
        </div>
        <Card>
          <h2 className="mb-4 font-semibold">Issue a new card</h2>
          <div className="space-y-4">
            <Field label="Link to account">
              <Select value={linkAccount} onChange={(e) => setLinkAccount(e.target.value)}>
                {(accounts.data ?? []).map((a) => (
                  <option key={a.accountNumber} value={a.accountNumber}>{a.accountNumber}</option>
                ))}
              </Select>
            </Field>
            <Button onClick={() => { setError(null); setIssued(null); issue.mutate() }} disabled={issue.isPending}>
              {issue.isPending ? 'Issuing…' : 'Issue virtual card'}
            </Button>
            <p className="text-xs text-[#898781]">
              The full card number and CVV are shown once at issue time and never stored.
            </p>
          </div>
        </Card>
      </div>
    </div>
  )
}
