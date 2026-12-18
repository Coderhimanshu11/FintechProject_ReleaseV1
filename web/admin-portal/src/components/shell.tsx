'use client';

import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { useEffect, type ReactNode } from 'react';
import { useAuth } from '@/lib/auth';
import { Button } from './ui';

const NAV = [
  { href: '/kyc', label: 'KYC queue' },
  { href: '/lending', label: 'Lending' },
  { href: '/recovery', label: 'Stuck items' },
  { href: '/delivery', label: 'Notifications' },
  { href: '/ledger', label: 'Ledger integrity' },
];

/**
 * Operator shell.
 *
 * Visually distinct from the customer portal on purpose: an operator with both open
 * must never be in doubt about which one they are acting in. Approving a KYC case in
 * what you thought was your own account is the kind of mistake a colour scheme can
 * genuinely prevent.
 */
export function AdminShell({ children }: { children: ReactNode }) {
  const { session, loading, logout } = useAuth();
  const pathname = usePathname();
  const router = useRouter();

  useEffect(() => {
    if (!loading && !session) router.replace('/login');
  }, [loading, session, router]);

  if (loading) {
    return (
      <main className="flex min-h-screen items-center justify-center">
        <p className="text-sm text-[var(--color-ink-muted)]">Loading…</p>
      </main>
    );
  }
  if (!session) return null;

  return (
    <div className="min-h-screen">
      <header className="border-b-2 border-[var(--color-warning)] bg-[var(--color-surface-raised)]">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-3 px-4 py-3">
          <div className="flex items-center gap-3">
            <span className="rounded bg-[var(--color-warning)] px-2 py-0.5 text-xs font-bold uppercase tracking-wide text-white">
              Admin
            </span>
            <span className="font-semibold">FinTech Operations</span>
          </div>
          <div className="flex items-center gap-3">
            <span className="text-xs text-[var(--color-ink-muted)]">
              {session.email || session.subject}
            </span>
            <Button variant="secondary" onClick={logout}>
              Sign out
            </Button>
          </div>
        </div>
        <nav aria-label="Sections" className="mx-auto max-w-7xl px-4">
          <ul className="flex flex-wrap gap-1">
            {NAV.map((item) => {
              const active = pathname.startsWith(item.href);
              return (
                <li key={item.href}>
                  <Link
                    href={item.href}
                    aria-current={active ? 'page' : undefined}
                    className={`block border-b-2 px-3 py-2 text-sm transition ${
                      active
                        ? 'border-[var(--color-brand)] font-medium text-[var(--color-brand)]'
                        : 'border-transparent hover:bg-[var(--color-surface-sunken)]'
                    }`}
                  >
                    {item.label}
                  </Link>
                </li>
              );
            })}
          </ul>
        </nav>
      </header>
      <main className="mx-auto max-w-7xl p-4 lg:p-6">{children}</main>
    </div>
  );
}

export function PageHeader({
  title,
  description,
  actions,
}: {
  title: string;
  description?: string;
  actions?: ReactNode;
}) {
  return (
    <div className="mb-6 flex flex-wrap items-start justify-between gap-4">
      <div>
        <h1 className="text-xl font-semibold">{title}</h1>
        {description && (
          <p className="mt-1 text-sm text-[var(--color-ink-muted)]">{description}</p>
        )}
      </div>
      {actions}
    </div>
  );
}
