import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { api, ApiError } from '../api/client'
import type { AuthResponse } from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { Alert, Button, Card, Field, Input } from '../components/ui'

export default function Register() {
  const { login } = useAuth()
  const navigate = useNavigate()
  const [form, setForm] = useState({ username: '', email: '', fullName: '', password: '' })
  const [error, setError] = useState<string | null>(null)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)

  function set(key: keyof typeof form, value: string) {
    setForm((f) => ({ ...f, [key]: value }))
  }

  async function onSubmit(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setFieldErrors({})
    setBusy(true)
    try {
      const res = await api<AuthResponse>('/auth/register', { method: 'POST', body: form })
      login(res.token, res.username)
      navigate('/')
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message)
        setFieldErrors(err.fieldErrors ?? {})
      } else {
        setError('Registration failed')
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center px-4">
      <Card className="w-full max-w-sm">
        <h1 className="mb-1 text-xl font-bold text-[#2a78d6]">Create your account</h1>
        <p className="mb-5 text-sm text-[#52514e]">A USD wallet account is created automatically.</p>
        {error && <div className="mb-4"><Alert kind="error">{error}</Alert></div>}
        <form onSubmit={onSubmit} className="space-y-4">
          <Field label="Full name" error={fieldErrors.fullName}>
            <Input value={form.fullName} onChange={(e) => set('fullName', e.target.value)} required />
          </Field>
          <Field label="Username" error={fieldErrors.username}>
            <Input value={form.username} onChange={(e) => set('username', e.target.value)} required minLength={3} />
          </Field>
          <Field label="Email" error={fieldErrors.email}>
            <Input type="email" value={form.email} onChange={(e) => set('email', e.target.value)} required />
          </Field>
          <Field label="Password (min 8 characters)" error={fieldErrors.password}>
            <Input type="password" value={form.password} onChange={(e) => set('password', e.target.value)} required minLength={8} />
          </Field>
          <Button type="submit" disabled={busy} className="w-full">
            {busy ? 'Creating…' : 'Create account'}
          </Button>
        </form>
        <p className="mt-4 text-center text-sm text-[#52514e]">
          Already registered?{' '}
          <Link to="/login" className="font-medium text-[#2a78d6] hover:underline">
            Sign in
          </Link>
        </p>
      </Card>
    </div>
  )
}
