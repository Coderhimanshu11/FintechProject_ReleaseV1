'use client';

import { use, useCallback, useState } from 'react';
import Link from 'next/link';
import { useAccount } from '@/lib/account';
import { apiFetch } from '@/lib/api';
import { errorMessage, useMutation, useQuery } from '@/lib/hooks';
import { formatMoney, sumMinor } from '@/lib/money';
import type { Loan, Schedule } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  Skeleton,
  StatusBadge,
  TableWrap,
} from '@/components/ui';

interface RepaymentResult {
  loanId: string;
  installmentSequenceNo: number;
  appliedMinor: number;
  outstandingPrincipalMinor: number;
  loanClosed: boolean;
}

/**
 * The EMI schedule.
 *
 * The totals row is computed from the returned installments and checked against the
 * loan's principal. If they ever disagree, the page says so loudly rather than
 * displaying a plausible-looking table — a schedule that does not sum to the principal
 * is exactly the defect credit-service's nightly drift check exists to catch, and the
 * customer should not be the last to know.
 */
export default function LoanDetailPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = use(params);
  const { accountId } = useAccount();
  const loan = useQuery<Loan>(`/loans/${id}`);
  const schedule = useQuery<Schedule>(`/loans/${id}/schedule`);
  const [paid, setPaid] = useState<RepaymentResult>();

  const repay = useCallback(
    (input: { amountMinor: number; sourceAccountId: string }, idempotencyKey: string) =>
      apiFetch<RepaymentResult>(`/loans/${id}/repayments`, {
        method: 'POST',
        idempotencyKey,
        body: input,
      }),
    [id],
  );
  const { mutate, loading: paying, error: payError } = useMutation(repay);

  if (loan.loading || schedule.loading) {
    return <Skeleton className="h-96 w-full" />;
  }
  if (loan.error || !loan.data) {
    return (
      <>
        <PageHeader title="Loan" />
        <Alert tone="negative" title="Could not load this loan">
          {errorMessage(loan.error)}
        </Alert>
      </>
    );
  }

  const data = loan.data;
  const installments = schedule.data?.installments ?? [];
  const principalSum = sumMinor(installments.map((i) => i.principalMinor));
  const interestSum = sumMinor(installments.map((i) => i.interestMinor));
  const scheduleIntact =
    installments.length === 0 || principalSum === data.principalMinor;
  const next = installments.find((i) => i.status !== 'PAID');

  // Repayments debit the customer's linked account. The loan response does not carry a
  // source account — the disbursement target is not necessarily where repayments come
  // from — so it is taken from the linked account rather than assumed.
  const payNext = async () => {
    if (!next || !accountId) return;
    const result = await mutate({
      amountMinor: next.outstandingMinor,
      sourceAccountId: accountId,
    });
    if (result) {
      setPaid(result);
      loan.reload();
      schedule.reload();
    }
  };

  return (
    <>
      <PageHeader
        title={`${formatMoney(data.principalMinor, data.currency)} loan`}
        description={`${data.termMonths} months at ${(data.annualRateBp / 100).toFixed(2)}%`}
        actions={
          <Link href="/loans">
            <Button variant="secondary">All loans</Button>
          </Link>
        }
      />

      {!scheduleIntact && (
        <div className="mb-6">
          <Alert tone="negative" title="This schedule does not add up">
            The instalments total {formatMoney(principalSum, data.currency)} but the loan
            principal is {formatMoney(data.principalMinor, data.currency)}. Please contact
            support before making a payment.
          </Alert>
        </div>
      )}

      {payError && (
        <div className="mb-6">
          <Alert tone="negative" title="Payment not applied">
            {errorMessage(payError)}
          </Alert>
        </div>
      )}

      {paid && (
        <div className="mb-6">
          <Alert tone="positive" title="Payment applied">
            Instalment {paid.installmentSequenceNo} paid.{' '}
            {paid.loanClosed
              ? 'This loan is now fully repaid.'
              : `Outstanding principal is now ${formatMoney(
                  paid.outstandingPrincipalMinor,
                  data.currency,
                )}.`}
          </Alert>
        </div>
      )}

      <div className="mb-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Card title="Status">
          <StatusBadge status={data.status} />
        </Card>
        <Card title="Monthly instalment">
          <p className="tabular text-2xl font-semibold">
            {formatMoney(data.emiMinor, data.currency)}
          </p>
        </Card>
        <Card title="Outstanding principal">
          <p className="tabular text-2xl font-semibold">
            {formatMoney(data.outstandingPrincipalMinor, data.currency)}
          </p>
        </Card>
        <Card title="Total interest">
          <p className="tabular text-2xl font-semibold">
            {formatMoney(interestSum, data.currency)}
          </p>
        </Card>
      </div>

      <Card
        title="Repayment schedule"
        description="Generated once when the loan was disbursed and never recalculated."
        actions={
          next && data.status === 'ACTIVE' && accountId ? (
            <Button onClick={payNext} loading={paying}>
              Pay instalment {next.sequenceNo}
            </Button>
          ) : undefined
        }
      >
        {installments.length === 0 ? (
          <p className="text-sm text-[var(--color-ink-muted)]">
            The schedule appears once the loan is disbursed.
          </p>
        ) : (
          <TableWrap>
            <table className="w-full min-w-[46rem] text-sm">
              <caption className="sr-only">
                Instalment schedule for this loan
              </caption>
              <thead>
                <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                  <th scope="col" className="pb-2 font-medium">#</th>
                  <th scope="col" className="pb-2 font-medium">Due</th>
                  <th scope="col" className="pb-2 text-right font-medium">Principal</th>
                  <th scope="col" className="pb-2 text-right font-medium">Interest</th>
                  <th scope="col" className="pb-2 text-right font-medium">Total</th>
                  <th scope="col" className="pb-2 text-right font-medium">Paid</th>
                  <th scope="col" className="pb-2 font-medium">Status</th>
                </tr>
              </thead>
              <tbody>
                {installments.map((line) => (
                  <tr
                    key={line.sequenceNo}
                    className={`border-t border-[var(--color-border)] ${
                      line.sequenceNo === next?.sequenceNo
                        ? 'bg-[var(--color-surface-sunken)]'
                        : ''
                    }`}
                  >
                    <td className="tabular py-2.5">{line.sequenceNo}</td>
                    <td className="whitespace-nowrap py-2.5">
                      {new Date(line.dueDate).toLocaleDateString()}
                    </td>
                    <td className="tabular py-2.5 text-right">
                      {formatMoney(line.principalMinor, data.currency)}
                    </td>
                    <td className="tabular py-2.5 text-right">
                      {formatMoney(line.interestMinor, data.currency)}
                    </td>
                    <td className="tabular py-2.5 text-right font-medium">
                      {formatMoney(line.totalMinor, data.currency)}
                    </td>
                    <td className="tabular py-2.5 text-right">
                      {formatMoney(line.paidMinor, data.currency)}
                    </td>
                    <td className="py-2.5">
                      <StatusBadge status={line.status} />
                    </td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr className="border-t-2 border-[var(--color-border)] font-medium">
                  <td className="py-2.5" colSpan={2}>
                    Total
                  </td>
                  <td className="tabular py-2.5 text-right">
                    {formatMoney(principalSum, data.currency)}
                  </td>
                  <td className="tabular py-2.5 text-right">
                    {formatMoney(interestSum, data.currency)}
                  </td>
                  <td className="tabular py-2.5 text-right">
                    {formatMoney(principalSum + interestSum, data.currency)}
                  </td>
                  <td colSpan={2} />
                </tr>
              </tfoot>
            </table>
          </TableWrap>
        )}
      </Card>
    </>
  );
}
