'use client';

import { useCallback, useState } from 'react';
import Link from 'next/link';
import { useAccount, isAccountId } from '@/lib/account';
import { useBeneficiaries } from '@/lib/beneficiaries';
import { apiFetch } from '@/lib/api';
import { errorMessage, useMutation, useQuery } from '@/lib/hooks';
import { formatMoney, InvalidAmountError, parseAmountToMinor } from '@/lib/money';
import type { Balance, Payment } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import { LinkAccountPrompt } from '@/components/link-account';
import {
  Alert,
  Button,
  Card,
  Field,
  Skeleton,
  StatusBadge,
  TextInput,
} from '@/components/ui';

/**
 * Sending money.
 *
 * Two rules shape this screen:
 *
 *  1. **Nothing is confirmed optimistically.** The UI shows exactly the status the
 *     server returned. A payment that parks in LEDGER_PENDING is reported as pending,
 *     not as sent — telling a customer their money arrived when the outcome is unknown
 *     is the worst thing this page could do.
 *  2. **One idempotency key per intent.** `useMutation` holds the key across retries, so
 *     pressing Send twice after a timeout replays the original payment instead of making
 *     a second one.
 */
export default function TransferPage() {
  const { accountId, ready } = useAccount();
  const { beneficiaries } = useBeneficiaries();
  const balance = useQuery<Balance>(accountId ? `/accounts/${accountId}/balance` : null);

  const [destination, setDestination] = useState('');
  const [amount, setAmount] = useState('');
  const [description, setDescription] = useState('');
  const [amountError, setAmountError] = useState<string>();
  const [result, setResult] = useState<Payment>();

  const currency = balance.data?.currency ?? 'USD';

  const send = useCallback(
    (input: { destinationAccountId: string; amountMinor: number; description: string },
     idempotencyKey: string) =>
      apiFetch<Payment>('/payments', {
        method: 'POST',
        idempotencyKey,
        body: {
          type: 'TRANSFER',
          sourceAccountId: accountId,
          destinationAccountId: input.destinationAccountId,
          amountMinor: input.amountMinor,
          currency,
          description: input.description || 'Transfer',
        },
      }),
    [accountId, currency],
  );

  const { mutate, loading, error } = useMutation(send);

  if (!ready) return <Skeleton className="h-40 w-full" />;
  if (!accountId) {
    return (
      <>
        <PageHeader title="Transfer money" />
        <LinkAccountPrompt />
      </>
    );
  }

  const parsed = (() => {
    if (amount.trim() === '') return null;
    try {
      return parseAmountToMinor(amount, currency);
    } catch {
      return null;
    }
  })();

  const insufficient =
    parsed !== null &&
    balance.data !== undefined &&
    parsed > balance.data.balanceMinor;

  const destinationValid = isAccountId(destination);
  const canSubmit =
    destinationValid && parsed !== null && parsed > 0 && !insufficient && !loading;

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    setAmountError(undefined);
    setResult(undefined);

    let amountMinor: number;
    try {
      amountMinor = parseAmountToMinor(amount, currency);
    } catch (cause) {
      setAmountError(
        cause instanceof InvalidAmountError ? cause.message : 'Enter a valid amount',
      );
      return;
    }
    if (amountMinor <= 0) {
      setAmountError('Amount must be greater than zero');
      return;
    }

    const payment = await mutate({
      destinationAccountId: destination.trim(),
      amountMinor,
      description,
    });
    if (payment) {
      setResult(payment);
      balance.reload();
      if (payment.status === 'COMPLETED') {
        setAmount('');
        setDescription('');
      }
    }
  };

  return (
    <>
      <PageHeader
        title="Transfer money"
        description="Send funds to another account on the platform."
      />

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Card>
            {error && (
              <div className="mb-4">
                <Alert tone="negative" title="Transfer not completed">
                  {errorMessage(error)}
                  {/* Safe to retry: the same key is reused, so this cannot double-send. */}
                  <p className="mt-1 text-xs opacity-80">
                    You can press Send again — the request carries the same reference, so
                    it will not be applied twice.
                  </p>
                </Alert>
              </div>
            )}

            {result && (
              <div className="mb-4">
                <Alert
                  tone={
                    result.status === 'COMPLETED'
                      ? 'positive'
                      : result.status === 'FAILED'
                        ? 'negative'
                        : 'warning'
                  }
                  title={
                    result.status === 'COMPLETED'
                      ? 'Transfer sent'
                      : result.status === 'FAILED'
                        ? 'Transfer failed'
                        : 'Transfer in progress'
                  }
                >
                  <p>
                    {formatMoney(result.amountMinor, result.currency)} ·{' '}
                    <StatusBadge status={result.status} />
                  </p>
                  {result.status === 'LEDGER_PENDING' && (
                    <p className="mt-1">
                      The outcome is not yet confirmed. It will settle automatically —
                      do not send it again.
                    </p>
                  )}
                  {result.failureReason && (
                    <p className="mt-1">Reason: {result.failureReason}</p>
                  )}
                  <p className="mt-1 text-xs opacity-80">Reference {result.id}</p>
                </Alert>
              </div>
            )}

            <form onSubmit={submit} className="space-y-4">
              <Field
                label="To account"
                hint={
                  beneficiaries.length > 0
                    ? 'Pick a saved payee below or paste an account id'
                    : 'Paste the recipient account id'
                }
                error={
                  destination.length > 0 && !destinationValid
                    ? 'That does not look like an account id'
                    : undefined
                }
              >
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    value={destination}
                    onChange={(e) => setDestination(e.target.value)}
                    invalid={destination.length > 0 && !destinationValid}
                    spellCheck={false}
                    required
                  />
                )}
              </Field>

              {beneficiaries.length > 0 && (
                <div className="flex flex-wrap gap-2">
                  {beneficiaries.map((b) => (
                    <button
                      key={b.id}
                      type="button"
                      onClick={() => setDestination(b.accountId)}
                      className="rounded-full border border-[var(--color-border)] px-3 py-1 text-xs hover:bg-[var(--color-surface-sunken)]"
                    >
                      {b.nickname || b.name}
                    </button>
                  ))}
                </div>
              )}

              <Field
                label={`Amount (${currency})`}
                hint={
                  balance.data
                    ? `Available ${formatMoney(balance.data.balanceMinor, currency)}`
                    : undefined
                }
                error={
                  amountError ??
                  (insufficient ? 'That is more than your available balance' : undefined)
                }
              >
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    value={amount}
                    onChange={(e) => {
                      setAmount(e.target.value);
                      setAmountError(undefined);
                    }}
                    inputMode="decimal"
                    placeholder="0.00"
                    invalid={Boolean(amountError) || insufficient}
                    className="tabular"
                    required
                  />
                )}
              </Field>

              <Field label="Description" hint="Shown on both statements">
                {({ id, describedBy }) => (
                  <TextInput
                    id={id}
                    aria-describedby={describedBy}
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                    maxLength={140}
                  />
                )}
              </Field>

              <Button type="submit" loading={loading} disabled={!canSubmit}>
                {parsed !== null && parsed > 0
                  ? `Send ${formatMoney(parsed, currency)}`
                  : 'Send'}
              </Button>
            </form>
          </Card>
        </div>

        <div className="space-y-4">
          <Card title="Available balance">
            {balance.loading ? (
              <Skeleton className="h-9 w-40" />
            ) : (
              <p className="tabular text-2xl font-semibold">
                {balance.data
                  ? formatMoney(balance.data.balanceMinor, balance.data.currency)
                  : '—'}
              </p>
            )}
          </Card>
          <Card title="Saved payees">
            <p className="text-sm text-[var(--color-ink-muted)]">
              Manage the accounts you send to most.
            </p>
            <Link href="/beneficiaries" className="mt-3 block">
              <Button variant="secondary" className="w-full">
                Beneficiaries
              </Button>
            </Link>
          </Card>
        </div>
      </div>
    </>
  );
}
