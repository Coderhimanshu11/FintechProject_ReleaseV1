'use client';

import { useState } from 'react';
import { useAccount } from '@/lib/account';
import { errorMessage, useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
import type { StatementPage } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import { LinkAccountPrompt } from '@/components/link-account';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Skeleton,
  TableWrap,
} from '@/components/ui';

const PAGE_SIZE = 20;

export default function TransactionsPage() {
  const { accountId, ready } = useAccount();
  const [page, setPage] = useState(0);

  const statement = useQuery<StatementPage>(
    accountId
      ? `/accounts/${accountId}/statement?page=${page}&size=${PAGE_SIZE}`
      : null,
    [page],
  );

  if (!ready) return <Skeleton className="h-40 w-full" />;
  if (!accountId) {
    return (
      <>
        <PageHeader title="Transactions" />
        <LinkAccountPrompt />
      </>
    );
  }

  const lines = statement.data?.lines ?? [];
  const total = statement.data?.totalElements ?? 0;
  const lastPage = Math.max(0, Math.ceil(total / PAGE_SIZE) - 1);

  return (
    <>
      <PageHeader
        title="Transactions"
        description="Every posting against your account, newest first."
      />

      {statement.error && (
        <div className="mb-6">
          <Alert tone="negative" title="Could not load your statement">
            {errorMessage(statement.error)}
          </Alert>
        </div>
      )}

      <Card>
        {statement.loading ? (
          <Skeleton className="h-64 w-full" />
        ) : lines.length === 0 ? (
          <EmptyState title="No transactions yet">
            Postings appear here as soon as money moves.
          </EmptyState>
        ) : (
          <>
            <TableWrap>
              <table className="w-full min-w-[42rem] text-sm">
                <caption className="sr-only">
                  Account statement, page {page + 1}
                </caption>
                <thead>
                  <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                    <th scope="col" className="pb-2 font-medium">Date</th>
                    <th scope="col" className="pb-2 font-medium">Description</th>
                    <th scope="col" className="pb-2 font-medium">Reference</th>
                    <th scope="col" className="pb-2 text-right font-medium">Amount</th>
                    <th scope="col" className="pb-2 text-right font-medium">Balance</th>
                  </tr>
                </thead>
                <tbody>
                  {lines.map((line) => {
                    const credit = line.direction === 'CREDIT';
                    return (
                      <tr
                        key={line.postingId}
                        className="border-t border-[var(--color-border)]"
                      >
                        <td className="whitespace-nowrap py-2.5">
                          {new Date(line.postedAt).toLocaleDateString()}
                        </td>
                        <td className="py-2.5">{line.description}</td>
                        <td className="tabular py-2.5 text-xs text-[var(--color-ink-muted)]">
                          {line.entryRef}
                        </td>
                        <td
                          className={`tabular whitespace-nowrap py-2.5 text-right font-medium ${
                            credit ? 'text-[var(--color-positive)]' : ''
                          }`}
                        >
                          {/* Direction carries the sign; the stored amount is a magnitude. */}
                          {credit ? '+' : '−'}
                          {formatMoney(line.amountMinor, line.currency).replace('-', '')}
                        </td>
                        <td className="tabular whitespace-nowrap py-2.5 text-right">
                          {formatMoney(line.resultingBalanceMinor, line.currency)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </TableWrap>

            <nav
              aria-label="Statement pages"
              className="mt-4 flex items-center justify-between gap-4"
            >
              <p className="text-xs text-[var(--color-ink-muted)]">
                Showing {page * PAGE_SIZE + 1}–{page * PAGE_SIZE + lines.length} of{' '}
                {total}
              </p>
              <div className="flex gap-2">
                <Button
                  variant="secondary"
                  disabled={page === 0}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </Button>
                <Button
                  variant="secondary"
                  disabled={page >= lastPage}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Next
                </Button>
              </div>
            </nav>
          </>
        )}
      </Card>
    </>
  );
}
