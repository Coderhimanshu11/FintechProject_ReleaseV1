'use client';

import { useState } from 'react';
import { apiFetch } from '@/lib/api';
import { errorMessage, useQuery } from '@/lib/hooks';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Field,
  Skeleton,
  StatusBadge,
  TableWrap,
  TextInput,
} from '@/components/ui';

interface PendingCustomer {
  id: string;
  fullName: string;
  email: string;
  kycStatus: string;
  createdAt: string;
}

/**
 * KYC review queue.
 *
 * A rejection **requires** a reason. That is not politeness: an adverse decision the
 * institution cannot explain is a regulatory problem, and the reason recorded here is
 * what the customer and an auditor both eventually see. The button stays disabled until
 * one is written.
 */
export default function KycQueuePage() {
  const queue = useQuery<PendingCustomer[]>('/customers?kycStatus=PENDING_REVIEW');
  const [decidingId, setDecidingId] = useState<string | null>(null);
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const [done, setDone] = useState<string>();

  const decide = async (customerId: string, decision: 'VERIFIED' | 'REJECTED') => {
    if (decision === 'REJECTED' && reason.trim().length < 5) return;
    setBusy(true);
    setError(undefined);
    try {
      await apiFetch(`/customers/${customerId}/kyc/decision`, {
        method: 'POST',
        idempotencyKey: crypto.randomUUID(),
        body: { decision, reason: reason.trim() || null },
      });
      setDone(
        decision === 'VERIFIED'
          ? 'Customer verified.'
          : 'Customer rejected and notified.',
      );
      setDecidingId(null);
      setReason('');
      queue.reload();
    } catch (cause) {
      setError(errorMessage(cause));
    } finally {
      setBusy(false);
    }
  };

  const rows = queue.data ?? [];

  return (
    <>
      <PageHeader
        title="KYC review queue"
        description="Customers waiting on an identity decision. They cannot transact until this clears."
        actions={
          <Button variant="secondary" onClick={() => queue.reload()}>
            Refresh
          </Button>
        }
      />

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

      <Card>
        {queue.loading ? (
          <Skeleton className="h-48 w-full" />
        ) : rows.length === 0 ? (
          <EmptyState title="Queue is empty">
            Nothing is waiting on a decision right now.
          </EmptyState>
        ) : (
          <TableWrap>
            <table className="w-full min-w-[46rem] text-sm">
              <caption className="sr-only">Customers awaiting KYC review</caption>
              <thead>
                <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                  <th scope="col" className="pb-2 font-medium">Customer</th>
                  <th scope="col" className="pb-2 font-medium">Waiting since</th>
                  <th scope="col" className="pb-2 font-medium">Status</th>
                  <th scope="col" className="pb-2 text-right font-medium">Decision</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((customer) => {
                  const waitingDays = Math.floor(
                    (Date.now() - new Date(customer.createdAt).getTime()) / 86_400_000,
                  );
                  return (
                    <tr key={customer.id} className="border-t border-[var(--color-border)]">
                      <td className="py-3">
                        <span className="block font-medium">{customer.fullName}</span>
                        <span className="text-xs text-[var(--color-ink-muted)]">
                          {customer.email}
                        </span>
                      </td>
                      <td className="py-3">
                        <span>{new Date(customer.createdAt).toLocaleDateString()}</span>
                        {waitingDays > 1 && (
                          <span
                            className={`ml-2 text-xs ${
                              waitingDays > 3 ? 'text-[var(--color-warning)]' : ''
                            }`}
                          >
                            {waitingDays} days
                          </span>
                        )}
                      </td>
                      <td className="py-3">
                        <StatusBadge status={customer.kycStatus} />
                      </td>
                      <td className="py-3 text-right">
                        {decidingId === customer.id ? (
                          <div className="ml-auto max-w-sm space-y-2 text-left">
                            <Field
                              label="Reason"
                              hint="Required to reject; shown to the customer"
                            >
                              {({ id, describedBy }) => (
                                <TextInput
                                  id={id}
                                  aria-describedby={describedBy}
                                  value={reason}
                                  onChange={(e) => setReason(e.target.value)}
                                  autoFocus
                                />
                              )}
                            </Field>
                            <div className="flex flex-wrap justify-end gap-2">
                              <Button
                                loading={busy}
                                onClick={() => decide(customer.id, 'VERIFIED')}
                              >
                                Approve
                              </Button>
                              <Button
                                variant="danger"
                                loading={busy}
                                disabled={reason.trim().length < 5}
                                onClick={() => decide(customer.id, 'REJECTED')}
                              >
                                Reject
                              </Button>
                              <Button
                                variant="ghost"
                                onClick={() => {
                                  setDecidingId(null);
                                  setReason('');
                                }}
                              >
                                Cancel
                              </Button>
                            </div>
                          </div>
                        ) : (
                          <Button
                            variant="secondary"
                            onClick={() => {
                              setDecidingId(customer.id);
                              setReason('');
                              setDone(undefined);
                            }}
                          >
                            Review
                          </Button>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </TableWrap>
        )}
      </Card>
    </>
  );
}
