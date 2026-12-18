import { useMutation } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../api/client'
import { Alert, Button, Card, Field, Input, PageTitle } from '../components/ui'

export default function SecuritySettings() {
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null)

  const change = useMutation({
    mutationFn: () =>
      api<void>('/users/me/password', { method: 'POST', body: { currentPassword, newPassword } }),
    onSuccess: () => {
      setMessage({ kind: 'success', text: 'Password changed successfully.' })
      setCurrentPassword('')
      setNewPassword('')
      setConfirm('')
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Change failed' }),
  })

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setMessage(null)
    if (newPassword !== confirm) {
      setMessage({ kind: 'error', text: 'New passwords do not match.' })
      return
    }
    change.mutate()
  }

  return (
    <div>
      <PageTitle title="Security Settings" subtitle="Keep your account safe" />
      {message && <div className="mb-4"><Alert kind={message.kind}>{message.text}</Alert></div>}
      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <h2 className="mb-4 font-semibold">Change password</h2>
          <form onSubmit={onSubmit} className="space-y-4">
            <Field label="Current password">
              <Input type="password" value={currentPassword} onChange={(e) => setCurrentPassword(e.target.value)} required />
            </Field>
            <Field label="New password (min 8 characters)">
              <Input type="password" value={newPassword} onChange={(e) => setNewPassword(e.target.value)} required minLength={8} />
            </Field>
            <Field label="Confirm new password">
              <Input type="password" value={confirm} onChange={(e) => setConfirm(e.target.value)} required minLength={8} />
            </Field>
            <Button type="submit" disabled={change.isPending}>
              {change.isPending ? 'Updating…' : 'Update password'}
            </Button>
          </form>
        </Card>
        <Card>
          <h2 className="mb-4 font-semibold">How your account is protected</h2>
          <ul className="list-disc space-y-2 pl-5 text-sm text-[#52514e]">
            <li>Passwords are hashed with BCrypt — never stored in plain text.</li>
            <li>Sessions use short-lived JWT tokens; log out to invalidate this device.</li>
            <li>Login and registration are rate-limited to block credential stuffing.</li>
            <li>Every money movement and security change is recorded in an audit log.</li>
            <li>Card numbers and CVVs are shown once at issue time and never stored.</li>
          </ul>
        </Card>
      </div>
    </div>
  )
}
