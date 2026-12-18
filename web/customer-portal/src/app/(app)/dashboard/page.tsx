'use client';

import Link from 'next/link';
import { useAccount } from '@/lib/account';
import { useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
import type { Balance, Loan, Notification, StatementPage } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import { LinkAccountPrompt } from '@/components/link-account';
import { Sparkline } from '@/components/charts';
import { Alert, Card, Skeleton, StatTile, StatusBadge, TableWrap } from '@/components/ui';
import { errorMessage } from '@/lib/hooks';

/**
 * The headline figures.
 *
 * Balance is rendered as a hero number rather than a chart: it is one value, and a
 * single value in a bar chart is decoration. Charts live on the Insights page where
 * there is actually a comparison to make.
 */
export default function DashboardPage() {
  const { accountId, ready } = useAccount();

  const balance = useQuery<Balance>(accountId ? `/accounts/${accountId}/balance` : null);
  const statement = useQuery<StatementPage>(
    accountId ? `/accounts/${accountId}/statement?page=0&size=5` : null,
  );
  const loans = useQuery<Loan[]>('/loans?customerId=me');
  const notifications = useQuery<Notification[]>('/notifications?recipientId=me&limit=5');

  if (!ready) return <Skeleton className="h-40 w-full" />;
  if (!accountId) {
    return (
      <>
        <PageHeader title="Dashboard" />
        <LinkAccountPrompt />
      </>
    );
  }

  const activeLoans = (loans.data ?? []).filter((loan) => loan.status === 'ACTIVE');
  const owed = activeLoans.reduce((sum, loan) => sum + loan.outstandingPrincipalMinor, 0);
  const monthly = activeLoans.reduce((sum, loan) => sum + loan.emiMinor, 0);
  const unread = (notifications.data ?? []).filter((n) => !n.read).length;

  // The statement arrives newest-first; reversed it becomes the balance's recent path.
  const trend = (statement.data?.lines ?? [])
    .map((line) => line.resultingBalanceMinor)
    .reverse();

  return (
    <>
      <PageHeader
        title="Dashboard"
        description="Everything at a glance."
      />

      {balance.error && (
        <div className="mb-6">
          <Alert tone="negative" title="Could not load your balance">
            {errorMessage(balance.error)}
          </Alert>
        </div>
      )}

      {/* The balance is THE number, so it gets the one brand-gradient moment on the
          page; everything else stays on quiet surfaces. */}
      <section
        className="relative overflow-hidden rounded-2xl p-6 text-white shadow-[var(--shadow-card-hover)]"
        style={{ backgroundImage: 'var(--gradient-brand)' }}
      >
        <div className="flex flex-wrap items-end justify-between gap-6">
          <div>
            <p className="overline !text-white/70">Available balance</p>
            {balance.loading ? (
              <Skeleton className="mt-2 h-11 w-52 !bg-white/20" />
            ) : (
              <p className="display tabular mt-1 text-4xl font-bold sm:text-5xl">
                {balance.data
                  ? formatMoney(balance.data.balanceMinor, balance.data.currency)
                  : '—'}
              </p>
            )}
            {balance.data && (
              <p className="tabular mt-2 text-xs text-white/70">
                {balance.data.accountNumber}
              </p>
            )}
            <div className="mt-5 flex gap-2">
              <Link
                href="/transfer"
                className="rounded-lg bg-white px-4 py-2 text-sm font-semibold text-[#173ec4] transition hover:bg-white/90"
              >
                Send money
              </Link>
              <Link
                href="/transactions"
                className="rounded-lg border border-white/40 px-4 py-2 text-sm font-medium text-white transition hover:bg-white/10"
              >
                Statement
              </Link>
            </div>
          </div>
          {trend.length >= 2 && (
            <div className="w-48 max-w-full text-white sm:w-64">
              <Sparkline points={trend} height={56} />
              <p className="mt-1 text-right text-[11px] text-white/60">
                last {trend.length} postings
              </p>
            </div>
          )}
        </div>
      </section>

      <div className="mt-4 grid gap-4 sm:grid-cols-3">
        <StatTile
          label="Owed on loans"
          loading={loans.loading}
          value={formatMoney(owed, balance.data?.currency ?? 'USD')}
          footer={`${activeLoans.length} active ${activeLoans.length === 1 ? 'loan' : 'loans'}`}
        />
        <StatTile
          label="Monthly instalments"
          loading={loans.loading}
          value={formatMoney(monthly, balance.data?.currency ?? 'USD')}
          footer="Due each month"
        />
        <StatTile
          label="Notifications"
          loading={notifications.loading}
          value={unread}
          footer={
            <Link href="/notifications" className="text-[var(--color-brand)] underline">
              unread messages
            </Link>
          }
        />
      </div>

      <div className="mt-6 grid gap-4 xl:grid-cols-2">
        <Card
          title="Recent activity"
          actions={
            <Link
              href="/transactions"
              className="text-sm text-[var(--color-brand)] underline"
            >
              View all
            </Link>
          }
        >
          {statement.loading ? (
            <Skeleton className="h-32 w-full" />
          ) : (statement.data?.lines.length ?? 0) === 0 ? (
            <p className="text-sm text-[var(--color-ink-muted)]">Nothing yet.</p>
          ) : (
            <TableWrap>
              <table className="w-full text-sm">
                <caption className="sr-only">Your five most recent postings</caption>
                <thead>
                  <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                    <th scope="col" className="pb-2 font-medium">Description</th>
                    <th scope="col" className="pb-2 text-right font-medium">Amount</th>
                  </tr>
                </thead>
                <tbody>
                  {statement.data?.lines.map((line) => (
                    <tr key={line.postingId} className="border-t border-[var(--color-border)]">
                      <td className="py-2">
                        <span className="block">{line.description}</span>
                        <span className="text-xs text-[var(--color-ink-muted)]">
                          {new Date(line.postedAt).toLocaleDateString()}
                        </span>
                      </td>
                      <td
                        className={`tabular py-2 text-right font-medium ${
                          line.direction === 'CREDIT'
                            ? 'text-[var(--color-positive)]'
                            : ''
                        }`}
                      >
                        {/* Sign comes from the posting's direction, not from the amount:
                            the ledger stores magnitudes and the direction is the truth. */}
                        {line.direction === 'CREDIT' ? '+' : '−'}
                        {formatMoney(line.amountMinor, line.currency).replace('-', '')}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </TableWrap>
          )}
        </Card>

        <Card
          title="Your loans"
          actions={
            <Link href="/loans" className="text-sm text-[var(--color-brand)] underline">
              Manage
            </Link>
          }
        >
          {loans.loading ? (
            <Skeleton className="h-32 w-full" />
          ) : activeLoans.length === 0 ? (
            <p className="text-sm text-[var(--color-ink-muted)]">
              No active loans.{' '}
              <Link href="/loans/apply" className="text-[var(--color-brand)] underline">
                Apply for one
              </Link>
              .
            </p>
          ) : (
            <ul className="space-y-3">
              {activeLoans.slice(0, 4).map((loan) => (
                <li
                  key={loan.id}
                  className="flex items-center justify-between gap-3 border-t border-[var(--color-border)] pt-3 first:border-0 first:pt-0"
                >
                  <div className="min-w-0">
                    <Link
                      href={`/loans/${loan.id}`}
                      className="block truncate text-sm font-medium text-[var(--color-brand)] underline"
                    >
                      {formatMoney(loan.principalMinor, loan.currency)} over{' '}
                      {loan.termMonths} months
                    </Link>
                    <span className="text-xs text-[var(--color-ink-muted)]">
                      {formatMoney(loan.emiMinor, loan.currency)} / month
                    </span>
                  </div>
                  <StatusBadge status={loan.status} />
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </>
  );
}
