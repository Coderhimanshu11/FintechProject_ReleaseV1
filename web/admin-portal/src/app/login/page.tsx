'use client';

import { useEffect, useState } from 'react';
import { useRouter } from 'next/navigation';
import { useAuth } from '@/lib/auth';
import { Alert, Button, Card, Field, TextInput } from '@/components/ui';

export default function AdminLoginPage() {
  const { login, verifyMfa, session, loading } = useAuth();
  const router = useRouter();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [mfaToken, setMfaToken] = useState<string | null>(null);
  const [code, setCode] = useState('');
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!loading && session) router.replace('/kyc');
  }, [session, loading, router]);

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(undefined);
    try {
      if (mfaToken) {
        await verifyMfa(mfaToken, code);
        router.replace('/kyc');
        return;
      }
      const outcome = await login(email, password);
      if (outcome.mfaRequired) setMfaToken(outcome.mfaToken);
      else router.replace('/kyc');
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Sign in failed');
    } finally {
      setBusy(false);
    }
  };

  return (
    <main className="flex min-h-screen items-center justify-center p-4">
      <div className="w-full max-w-sm">
        <div className="mb-6 flex items-center gap-2">
          <span className="rounded bg-[var(--color-warning)] px-2 py-0.5 text-xs font-bold uppercase text-white">
            Admin
          </span>
          <h1 className="text-xl font-semibold">Operations sign in</h1>
        </div>

        <Card>
          {error && (
            <div className="mb-4">
              <Alert tone="negative">{error}</Alert>
            </div>
          )}
          <form onSubmit={submit} className="space-y-4">
            {mfaToken ? (
              <Field label="Authenticator code">
                {({ id }) => (
                  <TextInput
                    id={id}
                    value={code}
                    onChange={(e) => setCode(e.target.value.replace(/\D/g, ''))}
                    inputMode="numeric"
                    maxLength={6}
                    autoComplete="one-time-code"
                    className="tabular tracking-[0.4em]"
                    required
                    autoFocus
                  />
                )}
              </Field>
            ) : (
              <>
                <Field label="Email">
                  {({ id }) => (
                    <TextInput
                      id={id}
                      type="email"
                      value={email}
                      onChange={(e) => setEmail(e.target.value)}
                      autoComplete="email"
                      required
                      autoFocus
                    />
                  )}
                </Field>
                <Field label="Password">
                  {({ id }) => (
                    <TextInput
                      id={id}
                      type="password"
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      autoComplete="current-password"
                      required
                    />
                  )}
                </Field>
              </>
            )}
            <Button type="submit" loading={busy} className="w-full">
              {mfaToken ? 'Verify' : 'Sign in'}
            </Button>
          </form>
        </Card>

        <p className="mt-4 text-center text-xs text-[var(--color-ink-muted)]">
          Operator actions are attributed to your account and recorded.
        </p>
      </div>
    </main>
  );
}
