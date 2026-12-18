'use client';

import Link from 'next/link';
import { errorMessage, useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
import type { Loan } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Skeleton,
  StatusBadge,
  TableWrap,
} from '@/components/ui';

export default function LoansPage() {
  const loans = useQuery<Loan[]>('/loans?customerId=me');
  const rows = loans.data ?? [];

  return (
    <>
      <PageHeader
        title="Loans"
        description="Your borrowing, past and present."
        actions={
          <Link href="/loans/apply">
            <Button>Apply for a loan</Button>
          </Link>
        }
      />

      {loans.error && (
        <div className="mb-6">
          <Alert tone="negative" title="Could not load your loans">
            {errorMessage(loans.error)}
          </Alert>
        </div>
      )}

      <Card>
        {loans.loading ? (
          <Skeleton className="h-48 w-full" />
        ) : rows.length === 0 ? (
          <EmptyState title="No loans yet">
            Apply and you will see the full repayment schedule before anything is agreed.
          </EmptyState>
        ) : (
          <TableWrap>
            <table className="w-full min-w-[44rem] text-sm">
              <caption className="sr-only">Your loans</caption>
              <thead>
                <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                  <th scope="col" className="pb-2 font-medium">Principal</th>
                  <th scope="col" className="pb-2 font-medium">Term</th>
                  <th scope="col" className="pb-2 font-medium">Rate</th>
                  <th scope="col" className="pb-2 text-right font-medium">Instalment</th>
                  <th scope="col" className="pb-2 text-right font-medium">Outstanding</th>
                  <th scope="col" className="pb-2 font-medium">Status</th>
                  <th scope="col" className="pb-2 text-right font-medium">
                    <span className="sr-only">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((loan) => (
                  <tr key={loan.id} className="border-t border-[var(--color-border)]">
                    <td className="tabular py-2.5 font-medium">
                      {formatMoney(loan.principalMinor, loan.currency)}
                    </td>
                    <td className="py-2.5">{loan.termMonths} months</td>
                    <td className="tabular py-2.5">
                      {/* Basis points are integers end to end; dividing by 100 here is
                          presentation only and never feeds back into a calculation. */}
                      {(loan.annualRateBp / 100).toFixed(2)}%
                    </td>
                    <td className="tabular py-2.5 text-right">
                      {formatMoney(loan.emiMinor, loan.currency)}
                    </td>
                    <td className="tabular py-2.5 text-right">
                      {formatMoney(loan.outstandingPrincipalMinor, loan.currency)}
                    </td>
                    <td className="py-2.5">
                      <StatusBadge status={loan.status} />
                    </td>
                    <td className="py-2.5 text-right">
                      <Link
                        href={`/loans/${loan.id}`}
                        className="text-sm text-[var(--color-brand)] underline"
                      >
                        Schedule
                      </Link>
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
