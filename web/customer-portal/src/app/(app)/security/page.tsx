'use client';

import { useState } from 'react';
import { apiFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { errorMessage, useQuery } from '@/lib/hooks';
import { PageHeader } from '@/components/shell';
import { Alert, Button, Card, Field, TextInput } from '@/components/ui';

interface MfaEnrolment {
  secret: string;
  otpauthUri: string;
}

/**
 * Security settings.
 *
 * The notification preference panel deliberately offers no way to switch off security
 * alerts: the platform refuses that at the API and again with a database constraint, and
 * showing a toggle that always fails would be worse than showing none. The reason is
 * stated instead.
 */
export default function SecurityPage() {
  const { logout } = useAuth();

  const [passwords, setPasswords] = useState({
    current: '',
    next: '',
    confirm: '',
  });
  const [passwordBusy, setPasswordBusy] = useState(false);
  const [passwordError, setPasswordError] = useState<string>();
  const [passwordDone, setPasswordDone] = useState(false);

  const [enrolment, setEnrolment] = useState<MfaEnrolment>();
  const [code, setCode] = useState('');
  const [mfaBusy, setMfaBusy] = useState(false);
  const [mfaError, setMfaError] = useState<string>();
  const [mfaDone, setMfaDone] = useState(false);

  const mismatch =
    passwords.confirm.length > 0 && passwords.confirm !== passwords.next;
  const tooShort = passwords.next.length > 0 && passwords.next.length < 12;

  const changePassword = async (event: React.FormEvent) => {
    event.preventDefault();
    if (mismatch || tooShort) return;
    setPasswordBusy(true);
    setPasswordError(undefined);
    setPasswordDone(false);
    try {
      await apiFetch('/auth/password', {
        method: 'POST',
        idempotencyKey: crypto.randomUUID(),
        body: {
          currentPassword: passwords.current,
          newPassword: passwords.next,
        },
      });
      setPasswordDone(true);
      setPasswords({ current: '', next: '', confirm: '' });
    } catch (cause) {
      setPasswordError(errorMessage(cause));
    } finally {
      setPasswordBusy(false);
    }
  };

  const startEnrolment = async () => {
    setMfaBusy(true);
    setMfaError(undefined);
    try {
      const result = await apiFetch<MfaEnrolment>('/mfa/enrol', {
        method: 'POST',
        idempotencyKey: crypto.randomUUID(),
      });
      setEnrolment(result);
    } catch (cause) {
      setMfaError(errorMessage(cause));
    } finally {
      setMfaBusy(false);
    }
  };

  const confirmEnrolment = async (event: React.FormEvent) => {
    event.preventDefault();
    setMfaBusy(true);
    setMfaError(undefined);
    try {
      await apiFetch('/mfa/confirm', {
        method: 'POST',
        idempotencyKey: crypto.randomUUID(),
        body: { code },
      });
      setMfaDone(true);
      setEnrolment(undefined);
      setCode('');
    } catch (cause) {
      setMfaError(errorMessage(cause));
    } finally {
      setMfaBusy(false);
    }
  };

  return (
    <>
      <PageHeader
        title="Security"
        description="Password, two-factor authentication and sessions."
      />

      <div className="grid gap-4 lg:grid-cols-2">
        <Card title="Change password">
          {passwordError && (
            <div className="mb-4">
              <Alert tone="negative">{passwordError}</Alert>
            </div>
          )}
          {passwordDone && (
            <div className="mb-4">
              <Alert tone="positive">
                Password changed. Other devices will be signed out.
              </Alert>
            </div>
          )}
          <form onSubmit={changePassword} className="space-y-4">
            <Field label="Current password">
              {({ id }) => (
                <TextInput
                  id={id}
                  type="password"
                  value={passwords.current}
                  onChange={(e) =>
                    setPasswords({ ...passwords, current: e.target.value })
                  }
                  autoComplete="current-password"
                  required
                />
              )}
            </Field>
            <Field
              label="New password"
              hint="At least 12 characters"
              error={tooShort ? 'Use at least 12 characters' : undefined}
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  type="password"
                  value={passwords.next}
                  onChange={(e) => setPasswords({ ...passwords, next: e.target.value })}
                  autoComplete="new-password"
                  invalid={tooShort}
                  required
                />
              )}
            </Field>
            <Field
              label="Confirm new password"
              error={mismatch ? 'Passwords do not match' : undefined}
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  type="password"
                  value={passwords.confirm}
                  onChange={(e) =>
                    setPasswords({ ...passwords, confirm: e.target.value })
                  }
                  autoComplete="new-password"
                  invalid={mismatch}
                  required
                />
              )}
            </Field>
            <Button
              type="submit"
              loading={passwordBusy}
              disabled={mismatch || tooShort}
            >
              Change password
            </Button>
          </form>
        </Card>

        <Card
          title="Two-factor authentication"
          description="An authenticator app code in addition to your password."
        >
          {mfaError && (
            <div className="mb-4">
              <Alert tone="negative">{mfaError}</Alert>
            </div>
          )}
          {mfaDone && (
            <div className="mb-4">
              <Alert tone="positive">
                Two-factor authentication is on. You will be asked for a code at sign in.
              </Alert>
            </div>
          )}

          {enrolment ? (
            <form onSubmit={confirmEnrolment} className="space-y-4">
              <Alert tone="warning" title="Save this secret now">
                It is shown once. Add it to your authenticator app before continuing.
              </Alert>
              <p className="tabular break-all rounded-lg bg-[var(--color-surface-sunken)] p-3 text-sm">
                {enrolment.secret}
              </p>
              <Field label="Enter the six-digit code to confirm">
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
                  />
                )}
              </Field>
              <Button type="submit" loading={mfaBusy} disabled={code.length !== 6}>
                Confirm
              </Button>
            </form>
          ) : (
            <Button onClick={startEnrolment} loading={mfaBusy}>
              Set up two-factor authentication
            </Button>
          )}
        </Card>

        <Card title="Notification preferences">
          <p className="text-sm text-[var(--color-ink-muted)]">
            You can mute marketing messages and set quiet hours from the notifications
            settings.
          </p>
          <Alert tone="info" title="Security alerts cannot be switched off">
            Messages about sign-ins, password changes and suspected fraud are always
            delivered. If someone takes over your account, silencing those alerts would be
            their first move.
          </Alert>
        </Card>

        <Card title="Sessions">
          <p className="text-sm text-[var(--color-ink-muted)]">
            Signing out revokes this device&apos;s refresh token immediately.
          </p>
          <Button variant="danger" className="mt-3" onClick={logout}>
            Sign out of this device
          </Button>
        </Card>
      </div>
    </>
  );
}
