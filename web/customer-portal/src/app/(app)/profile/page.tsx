'use client';

import { useEffect, useState } from 'react';
import { apiFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { errorMessage, useQuery } from '@/lib/hooks';
import type { Customer } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  Field,
  Skeleton,
  StatusBadge,
  TextInput,
} from '@/components/ui';

export default function ProfilePage() {
  const { session } = useAuth();
  const customerId = session?.customerId ?? session?.subject ?? '';
  const customer = useQuery<Customer>(customerId ? `/customers/${customerId}` : null);

  const [form, setForm] = useState({ fullName: '', phone: '' });
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  // Seeded once the profile arrives; without this the inputs would be permanently
  // empty because the fetch resolves after the first render.
  useEffect(() => {
    if (customer.data) {
      setForm({
        fullName: customer.data.fullName ?? '',
        phone: customer.data.phone ?? '',
      });
    }
  }, [customer.data]);

  const save = async (event: React.FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(undefined);
    setSaved(false);
    try {
      await apiFetch(`/customers/${customerId}`, {
        method: 'PATCH',
        idempotencyKey: crypto.randomUUID(),
        body: { fullName: form.fullName, phone: form.phone || null },
      });
      setSaved(true);
      customer.reload();
    } catch (cause) {
      setError(errorMessage(cause));
    } finally {
      setBusy(false);
    }
  };

  if (customer.loading) return <Skeleton className="h-64 w-full" />;

  return (
    <>
      <PageHeader title="Profile" description="Your details on file." />

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Card title="Personal details">
            {error && (
              <div className="mb-4">
                <Alert tone="negative">{error}</Alert>
              </div>
            )}
            {saved && (
              <div className="mb-4">
                <Alert tone="positive">Your details were saved.</Alert>
              </div>
            )}
            <form onSubmit={save} className="space-y-4">
              <Field label="Full name">
                {({ id }) => (
                  <TextInput
                    id={id}
                    value={form.fullName}
                    onChange={(e) => setForm({ ...form, fullName: e.target.value })}
                    autoComplete="name"
                    required
                  />
                )}
              </Field>
              <Field label="Phone" hint="Used for security alerts">
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    value={form.phone}
                    onChange={(e) => setForm({ ...form, phone: e.target.value })}
                    autoComplete="tel"
                    type="tel"
                  />
                )}
              </Field>
              <Field label="Email" hint="Contact support to change your email">
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    value={customer.data?.email ?? session?.email ?? ''}
                    // Email is the account identifier; changing it is an identity
                    // operation with its own verification flow, not a profile edit.
                    readOnly
                    disabled
                  />
                )}
              </Field>
              <Button type="submit" loading={busy}>
                Save changes
              </Button>
            </form>
          </Card>
        </div>

        <Card title="Verification">
          {customer.data ? (
            <>
              <StatusBadge status={customer.data.kycStatus} />
              <p className="mt-3 text-sm text-[var(--color-ink-muted)]">
                {customer.data.kycStatus === 'VERIFIED'
                  ? 'Your identity is confirmed.'
                  : 'Upload identity documents to unlock all features.'}
              </p>
              <p className="mt-4 text-xs text-[var(--color-ink-muted)]">
                Customer since{' '}
                {new Date(customer.data.createdAt).toLocaleDateString()}
              </p>
            </>
          ) : (
            <p className="text-sm text-[var(--color-ink-muted)]">
              Profile details are unavailable.
            </p>
          )}
        </Card>
      </div>
    </>
  );
}
