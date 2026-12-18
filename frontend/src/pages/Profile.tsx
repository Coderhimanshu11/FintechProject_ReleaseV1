import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../api/client'
import type { ProfileResponse } from '../api/types'
import { Alert, Badge, Button, Card, Field, Input, PageTitle, Spinner, formatDate } from '../components/ui'

export default function Profile() {
  const queryClient = useQueryClient()
  const profile = useQuery({ queryKey: ['profile'], queryFn: () => api<ProfileResponse>('/users/me') })
  const [fullName, setFullName] = useState('')
  const [email, setEmail] = useState('')
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null)

  useEffect(() => {
    if (profile.data) {
      setFullName(profile.data.fullName)
      setEmail(profile.data.email)
    }
  }, [profile.data])

  const update = useMutation({
    mutationFn: () => api<ProfileResponse>('/users/me', { method: 'PATCH', body: { fullName, email } }),
    onSuccess: () => {
      setMessage({ kind: 'success', text: 'Profile updated.' })
      queryClient.invalidateQueries({ queryKey: ['profile'] })
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Update failed' }),
  })

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setMessage(null)
    update.mutate()
  }

  if (profile.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Profile" subtitle="Your personal details" />
      {message && <div className="mb-4"><Alert kind={message.kind}>{message.text}</Alert></div>}
      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <h2 className="mb-4 font-semibold">Account</h2>
          <dl className="space-y-3 text-sm">
            <div className="flex justify-between"><dt className="text-[#52514e]">Username</dt><dd className="font-medium">{profile.data?.username}</dd></div>
            <div className="flex justify-between"><dt className="text-[#52514e]">Role</dt><dd><Badge>{profile.data?.role}</Badge></dd></div>
            <div className="flex justify-between"><dt className="text-[#52514e]">Member since</dt><dd>{profile.data && formatDate(profile.data.createdAt)}</dd></div>
          </dl>
        </Card>
        <Card>
          <h2 className="mb-4 font-semibold">Edit details</h2>
          <form onSubmit={onSubmit} className="space-y-4">
            <Field label="Full name">
              <Input value={fullName} onChange={(e) => setFullName(e.target.value)} required maxLength={100} />
            </Field>
            <Field label="Email">
              <Input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required />
            </Field>
            <Button type="submit" disabled={update.isPending}>
              {update.isPending ? 'Saving…' : 'Save changes'}
            </Button>
          </form>
        </Card>
      </div>
    </div>
  )
}
