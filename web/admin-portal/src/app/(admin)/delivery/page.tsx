'use client';

import { useState } from 'react';
import { apiFetch } from '@/lib/api';
import { errorMessage } from '@/lib/hooks';
import { PageHeader } from '@/components/shell';
import { Alert, Button, Card, Field, TextInput } from '@/components/ui';

/**
 * Notification delivery tooling.
 *
 * Redrive returns a permanently-failed notification to the queue. It is safe by
 * construction: the `(event_id, channel, recipient_id)` unique constraint means the row
 * already exists, so re-driving cannot produce a second message — it retries the one
 * that is already there.
 *
 * The one thing an operator must not be able to do is silence a security notice, so
 * there is no suppression control here at all.
 */
export default function DeliveryPage() {
  const [notificationId, setNotificationId] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const [done, setDone] = useState<string>();

  const redrive = async (event: React.FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(undefined);
    setDone(undefined);
    try {
      await apiFetch(`/notifications/${notificationId.trim()}/redrive`, {
        method: 'POST',
        idempotencyKey: crypto.randomUUID(),
      });
      setDone('Queued for another delivery attempt.');
      setNotificationId('');
    } catch (cause) {
      setError(errorMessage(cause));
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <PageHeader
        title="Notification delivery"
        description="Retry messages that exhausted their backoff."
      />

      <div className="grid gap-4 lg:grid-cols-2">
        <Card
          title="Redrive a failed notification"
          description="Returns it to PENDING with the attempt counter reset."
        >
          {error && (
            <div className="mb-4">
              <Alert tone="negative">{error}</Alert>
            </div>
          )}
          {done && (
            <div className="mb-4">
              <Alert tone="positive">{done}</Alert>
            </div>
          )}
          <form onSubmit={redrive} className="space-y-4">
            <Field
              label="Notification id"
              hint="From the customer's inbox or the failure alert"
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  value={notificationId}
                  onChange={(e) => setNotificationId(e.target.value)}
                  spellCheck={false}
                  required
                />
              )}
            </Field>
            <Button
              type="submit"
              loading={busy}
              disabled={notificationId.trim().length < 10}
            >
              Redrive
            </Button>
          </form>
          <Alert tone="info">
            Safe to repeat. The message already exists as a row, so this retries it rather
            than creating a duplicate.
          </Alert>
        </Card>

        <Card title="Delivery health">
          <ul className="space-y-3 text-sm">
            <li className="border-b border-[var(--color-border)] pb-3">
              <p className="font-medium">Failed deliveries</p>
              <p className="tabular text-xs text-[var(--color-ink-muted)]">
                notification_failed_total
              </p>
              <p className="mt-1 text-xs text-[var(--color-ink-secondary)]">
                Split by reason: <code>rejected</code> is a bad address and will never
                succeed; <code>unavailable</code> is a provider outage and will.
              </p>
            </li>
            <li className="border-b border-[var(--color-border)] pb-3">
              <p className="font-medium">Awaiting delivery</p>
              <p className="tabular text-xs text-[var(--color-ink-muted)]">
                notification_pending_current
              </p>
            </li>
            <li>
              <p className="font-medium">Duplicates suppressed</p>
              <p className="tabular text-xs text-[var(--color-ink-muted)]">
                notification_duplicate_total
              </p>
              <p className="mt-1 text-xs text-[var(--color-ink-secondary)]">
                Expected to be non-zero — it is the dedup constraint doing its job under
                at-least-once delivery.
              </p>
            </li>
          </ul>
          <a
            href="http://localhost:8087/actuator/prometheus"
            target="_blank"
            rel="noreferrer"
            className="mt-4 inline-block text-sm text-[var(--color-brand)] underline"
          >
            Open live metrics
          </a>
        </Card>
      </div>
    </>
  );
}
