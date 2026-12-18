'use client';

import { useMemo } from 'react';
import { useAccount } from '@/lib/account';
import { errorMessage, useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
import type { StatementPage } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import { LinkAccountPrompt } from '@/components/link-account';
import { CategoryBars, GroupedBarChart } from '@/components/charts';
import { Alert, Card, EmptyState, Skeleton } from '@/components/ui';

/**
 * Spending insights.
 *
 * Everything here is derived from the customer's own statement, client-side, and is
 * labelled as such. There is no model behind it — calling a monthly sum "AI insights"
 * would be a claim the system cannot support, and a bank overstating what its analytics
 * do is a compliance problem, not a marketing one.
 *
 * Inflow and outflow are two series on ONE axis. A dual axis here would let the chart
 * imply whatever relationship the author wanted.
 */
export default function InsightsPage() {
  const { accountId, ready } = useAccount();
  const statement = useQuery<StatementPage>(
    accountId ? `/accounts/${accountId}/statement?page=0&size=500` : null,
  );

  const lines = useMemo(() => statement.data?.lines ?? [], [statement.data]);
  const currency = lines[0]?.currency ?? 'USD';

  const monthly = useMemo(() => {
    const buckets = new Map<string, { in: number; out: number }>();
    for (const line of lines) {
      const date = new Date(line.postedAt);
      const key = `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`;
      const bucket = buckets.get(key) ?? { in: 0, out: 0 };
      if (line.direction === 'CREDIT') bucket.in += line.amountMinor;
      else bucket.out += line.amountMinor;
      buckets.set(key, bucket);
    }
    return [...buckets.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .slice(-6)
      .map(([key, bucket]) => ({
        label: new Date(`${key}-01`).toLocaleDateString(undefined, { month: 'short' }),
        values: [bucket.in, bucket.out],
      }));
  }, [lines]);

  const categories = useMemo(() => {
    // Grouped by the description's leading word — an honest heuristic, not a classifier.
    const buckets = new Map<string, number>();
    for (const line of lines) {
      if (line.direction !== 'DEBIT') continue;
      const word = (line.description ?? 'Other').trim().split(/\s+/)[0] ?? 'Other';
      const key = word.charAt(0).toUpperCase() + word.slice(1).toLowerCase();
      buckets.set(key, (buckets.get(key) ?? 0) + line.amountMinor);
    }
    const sorted = [...buckets.entries()].sort(([, a], [, b]) => b - a);
    const top = sorted.slice(0, 5);
    const rest = sorted.slice(5).reduce((sum, [, value]) => sum + value, 0);
    // A 6th+ category folds into "Other" rather than being given a generated colour.
    if (rest > 0) top.push(['Other', rest]);
    return top.map(([label, value]) => ({ label, value }));
  }, [lines]);

  const totalIn = lines
    .filter((l) => l.direction === 'CREDIT')
    .reduce((sum, l) => sum + l.amountMinor, 0);
  const totalOut = lines
    .filter((l) => l.direction === 'DEBIT')
    .reduce((sum, l) => sum + l.amountMinor, 0);

  if (!ready) return <Skeleton className="h-40 w-full" />;
  if (!accountId) {
    return (
      <>
        <PageHeader title="Spending insights" />
        <LinkAccountPrompt />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title="Spending insights"
        description="Calculated from your statement in your browser."
      />

      {statement.error && (
        <div className="mb-6">
          <Alert tone="negative" title="Could not load your statement">
            {errorMessage(statement.error)}
          </Alert>
        </div>
      )}

      {statement.loading ? (
        <Skeleton className="h-96 w-full" />
      ) : lines.length === 0 ? (
        <Card>
          <EmptyState title="Not enough activity yet">
            Insights appear once you have some transactions.
          </EmptyState>
        </Card>
      ) : (
        <>
          <div className="mb-4 grid gap-4 sm:grid-cols-3">
            <Card title="Money in">
              <p className="tabular text-2xl font-semibold text-[var(--color-positive)]">
                {formatMoney(totalIn, currency)}
              </p>
            </Card>
            <Card title="Money out">
              <p className="tabular text-2xl font-semibold">
                {formatMoney(totalOut, currency)}
              </p>
            </Card>
            <Card title="Net">
              <p
                className={`tabular text-2xl font-semibold ${
                  totalIn - totalOut < 0 ? 'text-[var(--color-negative)]' : ''
                }`}
              >
                {formatMoney(totalIn - totalOut, currency)}
              </p>
            </Card>
          </div>

          <div className="grid gap-4 xl:grid-cols-2">
            <Card
              title="Money in and out"
              description="Last six months, same scale for both series."
            >
              <GroupedBarChart
                data={monthly}
                series={[
                  { label: 'In', colorVar: '--color-series-1' },
                  { label: 'Out', colorVar: '--color-series-2' },
                ]}
                currency={currency}
              />
            </Card>

            <Card
              title="Where your money went"
              description="Grouped by transaction description."
            >
              <CategoryBars data={categories} currency={currency} />
              <p className="mt-4 text-xs text-[var(--color-ink-muted)]">
                Grouping is based on the description text, not a spending classifier.
                Treat it as a rough guide.
              </p>
            </Card>
          </div>
        </>
      )}
    </>
  );
}
