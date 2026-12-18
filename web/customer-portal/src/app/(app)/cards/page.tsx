'use client';

import { errorMessage, useQuery } from '@/lib/hooks';
import { formatMoney } from '@/lib/money';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Card as Panel,
  EmptyState,
  Skeleton,
  StatusBadge,
} from '@/components/ui';

interface CreditCard {
  id: string;
  lineId: string;
  lastFour: string;
  status: 'REQUESTED' | 'ACTIVE' | 'BLOCKED' | 'EXPIRED';
  expiryMonth: number;
  expiryYear: number;
}

interface CreditLine {
  id: string;
  limitMinor: number;
  drawnMinor: number;
  currency: string;
}

/**
 * Cards.
 *
 * The full card number does not exist anywhere in this system — credit-service stores an
 * issuer token plus the last four digits, which is what keeps the whole platform out of
 * PCI DSS scope. This page therefore cannot show a PAN, by design rather than omission.
 */
export default function CardsPage() {
  const cards = useQuery<CreditCard[]>('/cards');
  const lines = useQuery<CreditLine[]>('/credit-lines');

  const rows = cards.data ?? [];
  const line = lines.data?.[0];
  const available = line ? line.limitMinor - line.drawnMinor : null;

  return (
    <>
      <PageHeader title="Cards" description="Cards issued against your credit line." />

      {cards.error && (
        <div className="mb-6">
          <Alert tone="negative" title="Could not load your cards">
            {errorMessage(cards.error)}
          </Alert>
        </div>
      )}

      {line && (
        <div className="mb-6 grid gap-4 sm:grid-cols-3">
          <Panel title="Credit limit">
            <p className="tabular text-2xl font-semibold">
              {formatMoney(line.limitMinor, line.currency)}
            </p>
          </Panel>
          <Panel title="Drawn">
            <p className="tabular text-2xl font-semibold">
              {formatMoney(line.drawnMinor, line.currency)}
            </p>
          </Panel>
          <Panel title="Available">
            {/* Computed, never stored: a third number can disagree with the other two. */}
            <p className="tabular text-2xl font-semibold">
              {formatMoney(available ?? 0, line.currency)}
            </p>
          </Panel>
        </div>
      )}

      {cards.loading ? (
        <Skeleton className="h-48 w-full" />
      ) : rows.length === 0 ? (
        <Panel>
          <EmptyState title="No cards yet">
            Cards are issued against an approved credit line.
          </EmptyState>
        </Panel>
      ) : (
        <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
          {rows.map((card) => (
            <div
              key={card.id}
              className="rounded-xl border border-[var(--color-border)] bg-gradient-to-br from-[var(--color-surface-raised)] to-[var(--color-surface-sunken)] p-5"
            >
              <div className="flex items-start justify-between">
                <span className="text-xs uppercase tracking-wide text-[var(--color-ink-muted)]">
                  Credit card
                </span>
                <StatusBadge status={card.status} />
              </div>
              <p className="tabular mt-6 text-xl font-semibold">
                {/* Only the last four exist. The bullets are a label, not a mask over
                    data we hold. */}
                •••• •••• •••• {card.lastFour}
              </p>
              <dl className="mt-4 flex gap-6 text-xs">
                <div>
                  <dt className="text-[var(--color-ink-muted)]">Expires</dt>
                  <dd className="tabular mt-0.5">
                    {String(card.expiryMonth).padStart(2, '0')}/
                    {String(card.expiryYear).slice(-2)}
                  </dd>
                </div>
              </dl>
            </div>
          ))}
        </div>
      )}
    </>
  );
}
