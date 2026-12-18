'use client';

import { errorMessage, useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Skeleton,
  TableWrap,
} from '@/components/ui';

interface DriftRow {
  accountId: string;
  projectedMinor: number;
  journalMinor: number;
}

interface ReconReport {
  totalDebitsMinor: number;
  totalCreditsMinor: number;
  journalBalanced: boolean;
  drift: DriftRow[];
}

/**
 * Ledger integrity.
 *
 * The double-entry invariant, shown to a human. Debits must equal credits exactly and no
 * account's balance projection may disagree with the journal — this is the same check
 * that backs the platform's only page-severity alert.
 *
 * There is no "fix" button. Drift is repaired by rebuilding the projection from the
 * journal, which is a deliberate operation with its own controls, not something to
 * trigger from a web page.
 */
export default function LedgerIntegrityPage() {
  const recon = useQuery<ReconReport>('/recon/daily');
  const report = recon.data;
  const currency = 'USD';

  const imbalance = report
    ? Math.abs(report.totalDebitsMinor - report.totalCreditsMinor)
    : 0;
  const healthy = report ? report.journalBalanced && report.drift.length === 0 : false;

  return (
    <>
      <PageHeader
        title="Ledger integrity"
        description="Double-entry reconciliation across the whole book."
        actions={
          <Button variant="secondary" onClick={() => recon.reload()}>
            Re-run
          </Button>
        }
      />

      {recon.error && (
        <div className="mb-4">
          <Alert tone="negative" title="Could not run reconciliation">
            {errorMessage(recon.error)}
          </Alert>
        </div>
      )}

      {recon.loading ? (
        <Skeleton className="h-48 w-full" />
      ) : report ? (
        <>
          <div className="mb-4">
            <Alert
              tone={healthy ? 'positive' : 'negative'}
              title={healthy ? 'The books balance' : 'The books do not balance'}
            >
              {healthy
                ? 'Debits equal credits and every projected balance matches the journal.'
                : 'Freeze postings on the affected accounts and rebuild the balance projection from the journal. Do not resume until drift is zero.'}
            </Alert>
          </div>

          <div className="mb-4 grid gap-4 sm:grid-cols-3">
            <Card title="Total debits">
              <p className="tabular text-2xl font-semibold">
                {formatMoney(report.totalDebitsMinor, currency)}
              </p>
            </Card>
            <Card title="Total credits">
              <p className="tabular text-2xl font-semibold">
                {formatMoney(report.totalCreditsMinor, currency)}
              </p>
            </Card>
            <Card title="Imbalance">
              <p
                className={`tabular text-2xl font-semibold ${
                  imbalance === 0 ? 'text-[var(--color-positive)]' : 'text-[var(--color-negative)]'
                }`}
              >
                {formatMoney(imbalance, currency)}
              </p>
              <p className="mt-1 text-xs text-[var(--color-ink-muted)]">
                Structurally zero. Anything else means a write path bypassed the invariant.
              </p>
            </Card>
          </div>

          <Card
            title="Accounts with drift"
            description="Projected balance versus the sum of the journal."
          >
            {report.drift.length === 0 ? (
              <EmptyState title="No drift">
                Every account&apos;s projection matches its journal entries.
              </EmptyState>
            ) : (
              <TableWrap>
                <table className="w-full min-w-[40rem] text-sm">
                  <caption className="sr-only">Accounts whose balances have drifted</caption>
                  <thead>
                    <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                      <th scope="col" className="pb-2 font-medium">Account</th>
                      <th scope="col" className="pb-2 text-right font-medium">Projected</th>
                      <th scope="col" className="pb-2 text-right font-medium">Journal</th>
                      <th scope="col" className="pb-2 text-right font-medium">Difference</th>
                    </tr>
                  </thead>
                  <tbody>
                    {report.drift.map((row) => (
                      <tr
                        key={row.accountId}
                        className="border-t border-[var(--color-border)]"
                      >
                        <td className="tabular py-2.5 text-xs">{row.accountId}</td>
                        <td className="tabular py-2.5 text-right">
                          {formatMoney(row.projectedMinor, currency)}
                        </td>
                        <td className="tabular py-2.5 text-right">
                          {formatMoney(row.journalMinor, currency)}
                        </td>
                        <td className="tabular py-2.5 text-right font-medium text-[var(--color-negative)]">
                          {formatMoney(row.projectedMinor - row.journalMinor, currency)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </TableWrap>
            )}
          </Card>
        </>
      ) : null}
    </>
  );
}
