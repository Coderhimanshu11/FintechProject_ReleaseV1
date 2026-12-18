import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../api/client'
import type { BeneficiaryResponse } from '../api/types'
import { Alert, Button, Card, EmptyState, Field, Input, PageTitle, Spinner, formatDate } from '../components/ui'

export default function Beneficiaries() {
  const queryClient = useQueryClient()
  const beneficiaries = useQuery({ queryKey: ['beneficiaries'], queryFn: () => api<BeneficiaryResponse[]>('/beneficiaries') })
  const [form, setForm] = useState({ name: '', accountNumber: '', nickname: '' })
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null)

  const add = useMutation({
    mutationFn: () =>
      api<BeneficiaryResponse>('/beneficiaries', {
        method: 'POST',
        body: { ...form, nickname: form.nickname || undefined },
      }),
    onSuccess: (b) => {
      setMessage({ kind: 'success', text: `${b.name} saved.` })
      setForm({ name: '', accountNumber: '', nickname: '' })
      queryClient.invalidateQueries({ queryKey: ['beneficiaries'] })
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Failed to add' }),
  })

  const remove = useMutation({
    mutationFn: (id: number) => api<void>(`/beneficiaries/${id}`, { method: 'DELETE' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['beneficiaries'] }),
  })

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setMessage(null)
    add.mutate()
  }

  if (beneficiaries.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Beneficiaries" subtitle="Saved payees for quick transfers" />
      {message && <div className="mb-4"><Alert kind={message.kind}>{message.text}</Alert></div>}
      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          {beneficiaries.data && beneficiaries.data.length === 0 && (
            <EmptyState message="No beneficiaries saved yet." />
          )}
          <ul className="divide-y divide-black/5">
            {(beneficiaries.data ?? []).map((b) => (
              <li key={b.id} className="flex items-center justify-between py-3">
                <div>
                  <p className="text-sm font-medium">
                    {b.name}
                    {b.nickname && <span className="ml-2 text-xs text-[#898781]">“{b.nickname}”</span>}
                  </p>
                  <p className="font-mono text-xs text-[#898781]">{b.accountNumber} · added {formatDate(b.createdAt)}</p>
                </div>
                <Button variant="danger" onClick={() => remove.mutate(b.id)} disabled={remove.isPending}>
                  Remove
                </Button>
              </li>
            ))}
          </ul>
        </Card>
        <Card>
          <h2 className="mb-4 font-semibold">Add beneficiary</h2>
          <form onSubmit={onSubmit} className="space-y-4">
            <Field label="Name">
              <Input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required />
            </Field>
            <Field label="Account number">
              <Input value={form.accountNumber} onChange={(e) => setForm({ ...form, accountNumber: e.target.value })} required placeholder="AC1234567890" />
            </Field>
            <Field label="Nickname (optional)">
              <Input value={form.nickname} onChange={(e) => setForm({ ...form, nickname: e.target.value })} maxLength={50} />
            </Field>
            <Button type="submit" disabled={add.isPending}>
              {add.isPending ? 'Saving…' : 'Save beneficiary'}
            </Button>
          </form>
        </Card>
      </div>
    </div>
  )
}
