'use client';

import Link from 'next/link';
import { useAccount } from '@/lib/account';
import { errorMessage, useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
import type { Balance } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import { LinkAccountPrompt } from '@/components/link-account';
import { Alert, Button, Card, Skeleton } from '@/components/ui';

export default function WalletPage() {
  const { accountId, setAccountId, ready } = useAccount();
  const balance = useQuery<Balance>(accountId ? `/accounts/${accountId}/balance` : null);

  if (!ready) return <Skeleton className="h-40 w-full" />;
  if (!accountId) {
    return (
      <>
        <PageHeader title="Wallet" />
        <LinkAccountPrompt />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title="Wallet"
        description="Your account and its current balance."
        actions={
          <Button variant="secondary" onClick={() => balance.reload()}>
            Refresh
          </Button>
        }
      />

      {balance.error && (
        <div className="mb-6">
          <Alert tone="negative" title="Could not load your balance">
            {errorMessage(balance.error)}
          </Alert>
        </div>
      )}

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Card>
            <p className="text-sm text-[var(--color-ink-muted)]">Available balance</p>
            {balance.loading ? (
              <Skeleton className="mt-2 h-12 w-56" />
            ) : (
              <p className="tabular mt-2 text-4xl font-semibold">
                {balance.data
                  ? formatMoney(balance.data.balanceMinor, balance.data.currency)
                  : '—'}
              </p>
            )}
            {balance.data && (
              <dl className="mt-6 grid gap-4 sm:grid-cols-2">
                <div>
                  <dt className="text-xs text-[var(--color-ink-muted)]">Account number</dt>
                  <dd className="tabular mt-0.5 text-sm">{balance.data.accountNumber}</dd>
                </div>
                <div>
                  <dt className="text-xs text-[var(--color-ink-muted)]">Currency</dt>
                  <dd className="mt-0.5 text-sm">{balance.data.currency}</dd>
                </div>
                <div className="sm:col-span-2">
                  <dt className="text-xs text-[var(--color-ink-muted)]">Account id</dt>
                  <dd className="tabular mt-0.5 break-all text-xs text-[var(--color-ink-secondary)]">
                    {balance.data.accountId}
                  </dd>
                </div>
                <div className="sm:col-span-2">
                  <dt className="text-xs text-[var(--color-ink-muted)]">Last updated</dt>
                  <dd className="mt-0.5 text-sm">
                    {new Date(balance.data.updatedAt).toLocaleString()}
                  </dd>
                </div>
              </dl>
            )}
          </Card>
        </div>

        <div className="space-y-4">
          <Card title="Move money">
            <div className="space-y-2">
              <Link href="/transfer" className="block">
                <Button className="w-full">Send a transfer</Button>
              </Link>
              <Link href="/transactions" className="block">
                <Button variant="secondary" className="w-full">
                  View statement
                </Button>
              </Link>
            </div>
          </Card>

          <Card title="Linked account">
            <p className="text-sm text-[var(--color-ink-muted)]">
              Unlink to use a different account on this device. Nothing is deleted.
            </p>
            <Button
              variant="secondary"
              className="mt-3 w-full"
              onClick={() => setAccountId(null)}
            >
              Unlink
            </Button>
          </Card>
        </div>
      </div>
    </>
  );
}
