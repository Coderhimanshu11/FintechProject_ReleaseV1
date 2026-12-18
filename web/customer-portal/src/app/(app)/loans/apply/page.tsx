'use client';

import { useCallback, useState } from 'react';
import { useRouter } from 'next/navigation';
import { useAuth } from '@/lib/auth';
import { apiFetch } from '@/lib/api';
import { errorMessage, useMutation } from '@/lib/hooks';
import { formatMoney, InvalidAmountError, parseAmountToMinor } from '@/lib/money';
import type { LoanApplication } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import { Alert, Button, Card, Field, StatusBadge, TextInput } from '@/components/ui';

const TERMS = [6, 12, 24, 36, 48, 60];

/**
 * Loan application.
 *
 * The estimate shown before submitting is explicitly labelled as an estimate. The
 * authoritative EMI comes back from credit-service, which computes the amortisation
 * schedule with exact integer arithmetic — reproducing that formula in the browser would
 * create a second source of truth that can disagree with the real one.
 */
export default function LoanApplyPage() {
  const router = useRouter();
  const { session } = useAuth();

  const [principal, setPrincipal] = useState('');
  const [termMonths, setTermMonths] = useState(12);
  const [amountError, setAmountError] = useState<string>();
  const [decision, setDecision] = useState<LoanApplication>();

  const currency = 'USD';

  const apply = useCallback(
    (input: { principalMinor: number; termMonths: number }, idempotencyKey: string) =>
      apiFetch<LoanApplication>('/loan-applications', {
        method: 'POST',
        idempotencyKey,
        body: {
          customerId: session?.customerId ?? session?.subject,
          principalMinor: input.principalMinor,
          currency,
          termMonths: input.termMonths,
        },
      }),
    [session],
  );

  const { mutate, loading, error } = useMutation(apply);

  const parsed = (() => {
    if (principal.trim() === '') return null;
    try {
      return parseAmountToMinor(principal, currency);
    } catch {
      return null;
    }
  })();

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    setAmountError(undefined);
    setDecision(undefined);

    let principalMinor: number;
    try {
      principalMinor = parseAmountToMinor(principal, currency);
    } catch (cause) {
      setAmountError(
        cause instanceof InvalidAmountError ? cause.message : 'Enter a valid amount',
      );
      return;
    }
    if (principalMinor <= 0) {
      setAmountError('Amount must be greater than zero');
      return;
    }

    const application = await mutate({ principalMinor, termMonths });
    if (application) setDecision(application);
  };

  return (
    <>
      <PageHeader
        title="Apply for a loan"
        description="A decision is returned immediately."
      />

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Card>
            {error && (
              <div className="mb-4">
                <Alert tone="negative" title="Application not submitted">
                  {errorMessage(error)}
                </Alert>
              </div>
            )}

            {decision && (
              <div className="mb-4">
                <Alert
                  tone={decision.status === 'APPROVED' ? 'positive' : 'warning'}
                  title={
                    decision.status === 'APPROVED'
                      ? 'Approved'
                      : decision.status === 'REJECTED'
                        ? 'Not approved'
                        : 'Received'
                  }
                >
                  <p className="flex flex-wrap items-center gap-2">
                    <StatusBadge status={decision.status} />
                    {decision.status === 'APPROVED' && (
                      <span>
                        Monthly instalment{' '}
                        <strong className="tabular">
                          {formatMoney(decision.proposedEmiMinor, decision.currency)}
                        </strong>
                      </span>
                    )}
                  </p>
                  {/* Every rejection carries a reason: adverse action has to be
                      explainable, and "computer says no" is not an explanation. */}
                  {decision.decisionReason && (
                    <p className="mt-1">{decision.decisionReason}</p>
                  )}
                  {decision.status === 'APPROVED' && (
                    <p className="mt-2 text-xs opacity-80">
                      Disbursement is released by an officer — you will be notified.
                    </p>
                  )}
                </Alert>
              </div>
            )}

            <form onSubmit={submit} className="space-y-4">
              <Field
                label={`How much do you need? (${currency})`}
                error={amountError}
              >
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    value={principal}
                    onChange={(e) => {
                      setPrincipal(e.target.value);
                      setAmountError(undefined);
                    }}
                    inputMode="decimal"
                    placeholder="0.00"
                    invalid={Boolean(amountError)}
                    className="tabular"
                    required
                  />
                )}
              </Field>

              <fieldset>
                <legend className="mb-2 block text-sm font-medium">
                  Over how long?
                </legend>
                <div className="flex flex-wrap gap-2">
                  {TERMS.map((term) => (
                    <button
                      key={term}
                      type="button"
                      onClick={() => setTermMonths(term)}
                      aria-pressed={termMonths === term}
                      className={`rounded-lg border px-3 py-1.5 text-sm transition ${
                        termMonths === term
                          ? 'border-[var(--color-brand)] bg-[var(--color-brand)] text-[var(--color-brand-ink)]'
                          : 'border-[var(--color-border)] hover:bg-[var(--color-surface-sunken)]'
                      }`}
                    >
                      {term} months
                    </button>
                  ))}
                </div>
              </fieldset>

              <Button
                type="submit"
                loading={loading}
                disabled={parsed === null || parsed <= 0}
              >
                Submit application
              </Button>
            </form>
          </Card>
        </div>

        <div className="space-y-4">
          <Card title="What you asked for">
            <dl className="space-y-3 text-sm">
              <div className="flex justify-between gap-4">
                <dt className="text-[var(--color-ink-muted)]">Amount</dt>
                <dd className="tabular font-medium">
                  {parsed !== null ? formatMoney(parsed, currency) : '—'}
                </dd>
              </div>
              <div className="flex justify-between gap-4">
                <dt className="text-[var(--color-ink-muted)]">Term</dt>
                <dd className="font-medium">{termMonths} months</dd>
              </div>
            </dl>
            <p className="mt-4 text-xs text-[var(--color-ink-muted)]">
              The exact instalment is calculated by the lender and shown with your
              decision. Nothing is agreed until you see the full schedule.
            </p>
          </Card>

          {decision?.loanId && (
            <Card title="Next step">
              <Button
                className="w-full"
                onClick={() => router.push(`/loans/${decision.loanId}`)}
              >
                View schedule
              </Button>
            </Card>
          )}
        </div>
      </div>
    </>
  );
}
