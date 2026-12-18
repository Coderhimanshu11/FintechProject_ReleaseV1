'use client';

import { useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { Alert, Button, Card, Field, TextInput } from '@/components/ui';

/** Mirrors identity-service's policy so the user is not told "too short" by the server. */
function passwordProblems(password: string): string[] {
  const problems: string[] = [];
  if (password.length < 12) problems.push('at least 12 characters');
  if (!/[a-z]/.test(password)) problems.push('a lowercase letter');
  if (!/[A-Z]/.test(password)) problems.push('an uppercase letter');
  if (!/\d/.test(password)) problems.push('a number');
  return problems;
}

export default function RegisterPage() {
  const router = useRouter();
  const [form, setForm] = useState({
    fullName: '',
    email: '',
    password: '',
    confirm: '',
  });
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  const problems = passwordProblems(form.password);
  const mismatch = form.confirm.length > 0 && form.confirm !== form.password;

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (problems.length > 0 || mismatch) return;

    setBusy(true);
    setError(undefined);
    try {
      const response = await fetch('/api/gateway/auth/register', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          // Registration is a write: a double-submit must not create two accounts.
          'Idempotency-Key': crypto.randomUUID(),
        },
        body: JSON.stringify({
          fullName: form.fullName,
          email: form.email,
          password: form.password,
        }),
      });
      if (!response.ok) {
        const problem = (await response.json().catch(() => ({}))) as {
          detail?: string;
          title?: string;
        };
        throw new Error(problem.detail ?? problem.title ?? 'Registration failed');
      }
      router.replace('/login?registered=1');
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Registration failed');
    } finally {
      setBusy(false);
    }
  };

  return (
    <main className="flex min-h-screen items-center justify-center p-4">
      <div className="w-full max-w-sm">
        <h1 className="mb-1 text-2xl font-semibold">Create your account</h1>
        <p className="mb-6 text-sm text-[var(--color-ink-muted)]">
          You will verify your identity before you can transact.
        </p>

        <Card>
          {error && (
            <div className="mb-4">
              <Alert tone="negative">{error}</Alert>
            </div>
          )}
          <form onSubmit={submit} className="space-y-4">
            <Field label="Full name">
              {({ id }) => (
                <TextInput
                  id={id}
                  value={form.fullName}
                  onChange={(e) => setForm({ ...form, fullName: e.target.value })}
                  autoComplete="name"
                  required
                  autoFocus
                />
              )}
            </Field>
            <Field label="Email">
              {({ id }) => (
                <TextInput
                  id={id}
                  type="email"
                  value={form.email}
                  onChange={(e) => setForm({ ...form, email: e.target.value })}
                  autoComplete="email"
                  required
                />
              )}
            </Field>
            <Field
              label="Password"
              hint={
                form.password.length === 0
                  ? 'At least 12 characters, with upper, lower and a number'
                  : undefined
              }
              error={
                form.password.length > 0 && problems.length > 0
                  ? `Needs ${problems.join(', ')}`
                  : undefined
              }
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  type="password"
                  value={form.password}
                  onChange={(e) => setForm({ ...form, password: e.target.value })}
                  autoComplete="new-password"
                  invalid={form.password.length > 0 && problems.length > 0}
                  required
                />
              )}
            </Field>
            <Field
              label="Confirm password"
              error={mismatch ? 'Passwords do not match' : undefined}
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  type="password"
                  value={form.confirm}
                  onChange={(e) => setForm({ ...form, confirm: e.target.value })}
                  autoComplete="new-password"
                  invalid={mismatch}
                  required
                />
              )}
            </Field>
            <Button
              type="submit"
              loading={busy}
              disabled={problems.length > 0 || mismatch}
              className="w-full"
            >
              Create account
            </Button>
          </form>
        </Card>

        <p className="mt-4 text-center text-sm text-[var(--color-ink-muted)]">
          Already registered?{' '}
          <Link href="/login" className="text-[var(--color-brand)] underline">
            Sign in
          </Link>
        </p>
      </div>
    </main>
  );
}
