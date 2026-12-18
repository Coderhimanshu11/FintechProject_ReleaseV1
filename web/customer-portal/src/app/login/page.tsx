'use client';

import { useEffect, useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useAuth } from '@/lib/auth';
import { LogoMark } from '@/components/shell';
import { Alert, Button, Card, Field, TextInput } from '@/components/ui';

/**
 * The brand panel says true things. "Bank-grade" marketing copy would be hollow on a
 * portfolio project; the double-entry ledger, token rotation and idempotent payments
 * are real, so they are the pitch.
 */
function BrandPanel() {
  return (
    <aside
      className="relative hidden flex-col justify-between overflow-hidden p-10 text-white lg:flex"
      style={{ backgroundImage: 'var(--gradient-brand)' }}
    >
      <div className="flex items-center gap-3">
        <LogoMark className="h-8 w-8" inverse />
        <span className="display text-xl font-bold tracking-tight">FinTech</span>
      </div>

      <div>
        <h2 className="display max-w-md text-4xl font-bold leading-tight [text-wrap:balance]">
          Money that always adds up.
        </h2>
        <p className="mt-4 max-w-md text-sm leading-relaxed text-white/75">
          Every movement on your account is a double-entry ledger record — immutable,
          reconciled daily, and yours to inspect line by line.
        </p>
        <ul className="mt-8 space-y-3 text-sm text-white/85">
          {[
            'Immutable double-entry ledger behind every balance',
            'Sessions that detect token theft and shut it down',
            'Payments that can be retried, never duplicated',
          ].map((point) => (
            <li key={point} className="flex items-start gap-2.5">
              <svg
                aria-hidden
                viewBox="0 0 16 16"
                className="mt-0.5 h-4 w-4 shrink-0"
                fill="none"
                stroke="currentColor"
                strokeWidth="1.6"
                strokeLinecap="round"
                strokeLinejoin="round"
              >
                <circle cx="8" cy="8" r="6.5" opacity="0.4" />
                <path d="M5.5 8l1.8 1.8L10.8 6" />
              </svg>
              {point}
            </li>
          ))}
        </ul>
      </div>

      <p className="text-xs text-white/50">
        Demo environment — seeded accounts, simulated providers.
      </p>

      {/* Ambient geometry, not content: two soft rings echoing the coin/ledger mark. */}
      <svg
        aria-hidden
        viewBox="0 0 400 400"
        className="pointer-events-none absolute -right-24 -top-24 h-96 w-96 opacity-20"
        fill="none"
        stroke="white"
      >
        <circle cx="200" cy="200" r="150" strokeWidth="1" />
        <circle cx="200" cy="200" r="110" strokeWidth="1" strokeDasharray="4 6" />
      </svg>
    </aside>
  );
}

export default function LoginPage() {
  const { login, verifyMfa, session, loading } = useAuth();
  const router = useRouter();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [mfaToken, setMfaToken] = useState<string | null>(null);
  const [code, setCode] = useState('');
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!loading && session) router.replace('/dashboard');
  }, [session, loading, router]);

  const submitCredentials = async (event: React.FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(undefined);
    try {
      const outcome = await login(email, password);
      if (outcome.mfaRequired) {
        setMfaToken(outcome.mfaToken);
      } else {
        router.replace('/dashboard');
      }
    } catch (cause) {
      // The server deliberately returns the same message for a wrong password and an
      // unknown account; echoing it verbatim keeps that property instead of leaking
      // which one it was.
      setError(cause instanceof Error ? cause.message : 'Sign in failed');
    } finally {
      setBusy(false);
    }
  };

  const submitCode = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!mfaToken) return;
    setBusy(true);
    setError(undefined);
    try {
      await verifyMfa(mfaToken, code);
      router.replace('/dashboard');
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'That code was not accepted');
    } finally {
      setBusy(false);
    }
  };

  return (
    <main className="min-h-screen lg:grid lg:grid-cols-[1.1fr_1fr]">
      <BrandPanel />
      <div className="flex min-h-screen items-center justify-center p-4">
        <div className="w-full max-w-sm">
          <div className="mb-1 flex items-center gap-2.5 lg:hidden">
            <LogoMark />
            <h1 className="display text-2xl font-bold tracking-tight">FinTech</h1>
          </div>
          <h1 className="display mb-1 hidden text-2xl font-bold tracking-tight lg:block">
            Welcome back
          </h1>
          <p className="mb-6 text-sm text-[var(--color-ink-muted)]">
            {mfaToken ? 'Enter your authenticator code' : 'Sign in to your account'}
          </p>

        <Card>
          {error && (
            <div className="mb-4">
              <Alert tone="negative">{error}</Alert>
            </div>
          )}

          {mfaToken ? (
            <form onSubmit={submitCode} className="space-y-4">
              <Field label="Six-digit code" hint="From your authenticator app">
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    value={code}
                    onChange={(e) => setCode(e.target.value.replace(/\D/g, ''))}
                    inputMode="numeric"
                    autoComplete="one-time-code"
                    maxLength={6}
                    required
                    autoFocus
                    className="tabular tracking-[0.4em]"
                  />
                )}
              </Field>
              <Button type="submit" loading={busy} className="w-full">
                Verify
              </Button>
              <Button
                type="button"
                variant="ghost"
                className="w-full"
                onClick={() => {
                  setMfaToken(null);
                  setCode('');
                  setError(undefined);
                }}
              >
                Back
              </Button>
            </form>
          ) : (
            <form onSubmit={submitCredentials} className="space-y-4">
              <Field label="Email">
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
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
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    type="password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="current-password"
                    required
                  />
                )}
              </Field>
              <Button type="submit" loading={busy} className="w-full">
                Sign in
              </Button>
            </form>
          )}
        </Card>

          <p className="mt-4 text-center text-sm text-[var(--color-ink-muted)]">
            No account?{' '}
            <Link href="/register" className="text-[var(--color-brand)] underline">
              Create one
            </Link>
          </p>
        </div>
      </div>
    </main>
  );
}
