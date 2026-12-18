'use client';

import { useState } from 'react';
import { apiFetch } from '@/lib/api';
import { errorMessage, useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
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

interface Application {
  id: string;
  customerId: string;
  principalMinor: number;
  currency: string;
  termMonths: number;
  annualRateBp: number;
  proposedEmiMinor: number;
  status: string;
  decisionReason: string | null;
  loanId: string | null;
  createdAt: string;
}

/**
 * Disbursement release.
 *
 * Separated from approval on purpose: underwriting says the customer *may* borrow,
 * releasing the funds is a second, human decision. The applicant must never be able to
 * release their own money, which is why credit-service guards this endpoint with a
 * distinct role rather than reusing the customer's own token scope.
 */
export default function LendingPage() {
  const approved = useQuery<Application[]>('/loan-applications?status=APPROVED');
  const [releasingId, setReleasingId] = useState<string | null>(null);
  const [account, setAccount] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const [done, setDone] = useState<string>();

  const release = async (applicationId: string) => {
    setBusy(true);
    setError(undefined);
    try {
      const loan = await apiFetch<{ id: string; status: string }>(
        `/loan-applications/${applicationId}/disburse`,
        {
          method: 'POST',
          idempotencyKey: crypto.randomUUID(),
          body: { disbursementAccountId: account.trim() },
        },
      );
      setDone(
        loan.status === 'ACTIVE'
          ? `Disbursed. Loan ${loan.id} is active.`
          : // Parked is a normal outcome, not a failure — say so plainly rather than
            // letting an operator think it needs re-running.
            `Loan ${loan.id} is ${loan.status.replace(/_/g, ' ').toLowerCase()}. ` +
            'The recovery job will settle it; do not release again.',
      );
      setReleasingId(null);
      setAccount('');
      approved.reload();
    } catch (cause) {
      setError(errorMessage(cause));
    } finally {
      setBusy(false);
    }
  };

  const rows = approved.data ?? [];

  return (
    <>
      <PageHeader
        title="Lending"
        description="Approved applications awaiting disbursement."
        actions={
          <Button variant="secondary" onClick={() => approved.reload()}>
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
        {approved.loading ? (
          <Skeleton className="h-48 w-full" />
        ) : rows.length === 0 ? (
          <EmptyState title="Nothing to disburse">
            Approved applications appear here for release.
          </EmptyState>
        ) : (
          <TableWrap>
            <table className="w-full min-w-[52rem] text-sm">
              <caption className="sr-only">Approved loan applications</caption>
              <thead>
                <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                  <th scope="col" className="pb-2 font-medium">Application</th>
                  <th scope="col" className="pb-2 text-right font-medium">Principal</th>
                  <th scope="col" className="pb-2 font-medium">Term</th>
                  <th scope="col" className="pb-2 text-right font-medium">Instalment</th>
                  <th scope="col" className="pb-2 font-medium">Status</th>
                  <th scope="col" className="pb-2 text-right font-medium">Action</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((application) => (
                  <tr
                    key={application.id}
                    className="border-t border-[var(--color-border)]"
                  >
                    <td className="py-3">
                      <span className="tabular block text-xs">{application.id}</span>
                      <span className="text-xs text-[var(--color-ink-muted)]">
                        {new Date(application.createdAt).toLocaleDateString()}
                      </span>
                    </td>
                    <td className="tabular py-3 text-right font-medium">
                      {formatMoney(application.principalMinor, application.currency)}
                    </td>
                    <td className="py-3">
                      {application.termMonths} mo @{' '}
                      {(application.annualRateBp / 100).toFixed(2)}%
                    </td>
                    <td className="tabular py-3 text-right">
                      {formatMoney(application.proposedEmiMinor, application.currency)}
                    </td>
                    <td className="py-3">
                      <StatusBadge status={application.status} />
                    </td>
                    <td className="py-3 text-right">
                      {releasingId === application.id ? (
                        <div className="ml-auto max-w-xs space-y-2 text-left">
                          <Field
                            label="Disburse to account"
                            hint="The customer's ledger account id"
                          >
                            {({ id, describedBy }) => (
                              <TextInput
                                id={id}
                                aria-describedby={describedBy}
                                value={account}
                                onChange={(e) => setAccount(e.target.value)}
                                spellCheck={false}
                                autoFocus
                              />
                            )}
                          </Field>
                          <div className="flex justify-end gap-2">
                            <Button
                              loading={busy}
                              disabled={account.trim().length < 10}
                              onClick={() => release(application.id)}
                            >
                              Release funds
                            </Button>
                            <Button
                              variant="ghost"
                              onClick={() => {
                                setReleasingId(null);
                                setAccount('');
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
                            setReleasingId(application.id);
                            setDone(undefined);
                          }}
                        >
                          Disburse
                        </Button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </TableWrap>
        )}
      </Card>
    </>
  );
}
