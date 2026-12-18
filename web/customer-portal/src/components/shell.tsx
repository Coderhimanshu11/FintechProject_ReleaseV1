'use client';

import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { useEffect, useState, type ReactNode } from 'react';
import { useAuth } from '@/lib/auth';
import { Button } from './ui';

/**
 * Navigation is grouped by intent — glance, move money, borrow, manage — so the list
 * reads as four short menus instead of one thirteen-item wall. Icons are 16px strokes
 * drawn inline: no icon library, no bundle cost, and they inherit currentColor so the
 * active state recolours them for free.
 */
const NAV_GROUPS: { label: string; items: { href: string; label: string; icon: ReactNode }[] }[] = [
  {
    label: 'Overview',
    items: [
      { href: '/dashboard', label: 'Dashboard', icon: <Icon d="M2 2h5v5H2zM9 2h5v5H9zM2 9h5v5H2zM9 9h5v5H9z" /> },
      { href: '/wallet', label: 'Wallet', icon: <Icon d="M2 4.5A1.5 1.5 0 0 1 3.5 3h9A1.5 1.5 0 0 1 14 4.5v7a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 2 11.5zM10 8h4" /> },
      { href: '/transactions', label: 'Transactions', icon: <Icon d="M2 4h12M2 8h12M2 12h8" /> },
      { href: '/insights', label: 'Insights', icon: <Icon d="M2 14V9m4 5V5m4 9V7m4 7V2" /> },
    ],
  },
  {
    label: 'Money',
    items: [
      { href: '/transfer', label: 'Transfer', icon: <Icon d="M11 2l3 3-3 3M14 5H5M5 8l-3 3 3 3M2 11h9" /> },
      { href: '/beneficiaries', label: 'Beneficiaries', icon: <Icon d="M6 7a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5zM1.5 14a4.5 4.5 0 0 1 9 0M11 2.5a2.5 2.5 0 0 1 0 5M14.5 14a4.5 4.5 0 0 0-3-4.2" /> },
      { href: '/loans', label: 'Loans', icon: <Icon d="M2 12h12M4 12V7m4 5V7m4 5V7M2 5l6-3 6 3z" /> },
      { href: '/cards', label: 'Cards', icon: <Icon d="M2 4.5A1.5 1.5 0 0 1 3.5 3h9A1.5 1.5 0 0 1 14 4.5v7a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 2 11.5zM2 6.5h12" /> },
    ],
  },
  {
    label: 'Account',
    items: [
      { href: '/documents', label: 'Documents', icon: <Icon d="M4 2h5l3 3v9H4zM9 2v3h3" /> },
      { href: '/notifications', label: 'Notifications', icon: <Icon d="M8 2a4 4 0 0 1 4 4c0 3 1 4 1 4H3s1-1 1-4a4 4 0 0 1 4-4zM6.5 13a1.5 1.5 0 0 0 3 0" /> },
      { href: '/profile', label: 'Profile', icon: <Icon d="M8 7.5a2.75 2.75 0 1 0 0-5.5 2.75 2.75 0 0 0 0 5.5zM2.5 14a5.5 5.5 0 0 1 11 0" /> },
      { href: '/security', label: 'Security', icon: <Icon d="M8 1.5l5 2v4c0 3.5-2.2 5.8-5 7-2.8-1.2-5-3.5-5-7v-4zM6 8l1.5 1.5L10.5 6" /> },
    ],
  },
  {
    label: 'Help',
    items: [
      { href: '/assistant', label: 'Assistant', icon: <Icon d="M8 2l1.2 3.3L12.5 6 9.2 7.2 8 10.5 6.8 7.2 3.5 6l3.3-.7zM12.5 10l.6 1.6 1.6.6-1.6.6-.6 1.6-.6-1.6-1.6-.6 1.6-.6z" /> },
    ],
  },
];

function Icon({ d }: { d: string }) {
  return (
    <svg
      aria-hidden
      viewBox="0 0 16 16"
      className="h-4 w-4 shrink-0"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.4"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d={d} />
    </svg>
  );
}

/**
 * The brand mark: two offset ledger pages — a nod to double-entry. `inverse` renders it
 * in white for placement on the brand gradient, where brand-blue would vanish.
 */
export function LogoMark({
  className = 'h-7 w-7',
  inverse = false,
}: {
  className?: string;
  inverse?: boolean;
}) {
  const page = inverse ? '#ffffff' : 'var(--color-brand)';
  const lines = inverse ? 'var(--color-brand)' : 'var(--color-brand-ink)';
  return (
    <svg aria-hidden viewBox="0 0 28 28" className={className} fill="none">
      <rect x="3" y="6" width="14" height="18" rx="3" fill={page} opacity="0.35" />
      <rect x="9" y="3" width="16" height="20" rx="3" fill={page} />
      <path
        d="M13 10h8M13 14h8M13 18h5"
        stroke={lines}
        strokeWidth="1.6"
        strokeLinecap="round"
      />
    </svg>
  );
}

function Wordmark() {
  return (
    <span className="flex items-center gap-2.5">
      <LogoMark />
      <span className="display text-lg font-bold tracking-tight">FinTech</span>
    </span>
  );
}

function ThemeToggle() {
  const [theme, setTheme] = useState<'light' | 'dark' | null>(null);

  useEffect(() => {
    const stored = localStorage.getItem('theme');
    if (stored === 'light' || stored === 'dark') setTheme(stored);
  }, []);

  const toggle = () => {
    const next =
      theme === 'dark'
        ? 'light'
        : theme === 'light'
          ? 'dark'
          : window.matchMedia('(prefers-color-scheme: dark)').matches
            ? 'light'
            : 'dark';
    setTheme(next);
    localStorage.setItem('theme', next);
    document.documentElement.setAttribute('data-theme', next);
  };

  return (
    <Button variant="ghost" onClick={toggle} aria-label="Toggle colour theme">
      {theme === 'dark' ? '☀' : '☾'}
    </Button>
  );
}

/**
 * Authenticated shell.
 *
 * Guards the route as well as rendering the chrome: without the `loading` check, a page
 * reload would flash the login screen for everyone with a valid session while the silent
 * refresh is still in flight.
 */
export function AppShell({ children }: { children: ReactNode }) {
  const { session, loading, logout } = useAuth();
  const pathname = usePathname();
  const router = useRouter();
  const [navOpen, setNavOpen] = useState(false);

  useEffect(() => {
    if (!loading && !session) {
      router.replace('/login');
    }
  }, [loading, session, router]);

  if (loading) {
    return (
      <main className="flex min-h-screen items-center justify-center">
        <p className="text-sm text-[var(--color-ink-muted)]">Loading…</p>
      </main>
    );
  }
  if (!session) return null;

  const identity = session.email || session.subject;

  return (
    <div className="min-h-screen lg:grid lg:grid-cols-[16rem_1fr]">
      <header className="flex items-center justify-between border-b border-[var(--color-border)] px-4 py-3 lg:hidden">
        <Wordmark />
        <div className="flex items-center gap-1">
          <ThemeToggle />
          <Button
            variant="ghost"
            onClick={() => setNavOpen((open) => !open)}
            aria-expanded={navOpen}
            aria-controls="main-nav"
          >
            Menu
          </Button>
        </div>
      </header>

      <nav
        id="main-nav"
        aria-label="Main"
        className={`flex-col border-r border-[var(--color-border)] bg-[var(--color-surface-raised)] p-4 lg:sticky lg:top-0 lg:flex lg:h-screen ${
          navOpen ? 'flex' : 'hidden'
        }`}
      >
        <div className="mb-6 hidden items-center justify-between lg:flex">
          <Wordmark />
          <ThemeToggle />
        </div>

        <div className="min-h-0 flex-1 space-y-5 overflow-y-auto">
          {NAV_GROUPS.map((group) => (
            <div key={group.label}>
              <p className="overline mb-1.5 px-3">{group.label}</p>
              <ul className="space-y-0.5">
                {group.items.map((item) => {
                  const active =
                    pathname === item.href || pathname.startsWith(`${item.href}/`);
                  return (
                    <li key={item.href}>
                      <Link
                        href={item.href}
                        onClick={() => setNavOpen(false)}
                        aria-current={active ? 'page' : undefined}
                        className={`relative flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm transition ${
                          active
                            ? 'bg-[var(--color-surface-sunken)] font-semibold text-[var(--color-brand)]'
                            : 'text-[var(--color-ink-secondary)] hover:bg-[var(--color-surface-sunken)] hover:text-[var(--color-ink)]'
                        }`}
                      >
                        {/* Accent rail marks the active page even for colourblind users:
                            position, weight and colour all say the same thing. */}
                        {active && (
                          <span
                            aria-hidden
                            className="absolute left-0 top-1/2 h-4 w-0.5 -translate-y-1/2 rounded-full bg-[var(--color-brand)]"
                          />
                        )}
                        {item.icon}
                        {item.label}
                      </Link>
                    </li>
                  );
                })}
              </ul>
            </div>
          ))}
        </div>

        <div className="mt-4 border-t border-[var(--color-border)] pt-4">
          <div className="flex items-center gap-2.5 px-1">
            <span
              aria-hidden
              className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[var(--color-brand)] text-sm font-semibold text-[var(--color-brand-ink)]"
            >
              {(identity ?? '?').charAt(0).toUpperCase()}
            </span>
            <p className="min-w-0 truncate text-xs text-[var(--color-ink-muted)]">{identity}</p>
          </div>
          <Button variant="secondary" className="mt-3 w-full" onClick={logout}>
            Sign out
          </Button>
        </div>
      </nav>

      <main
        id="main"
        className="min-w-0 p-4 lg:p-8"
        style={{ backgroundImage: 'var(--gradient-brand-soft)' }}
      >
        <div className="mx-auto max-w-6xl">{children}</div>
      </main>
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
        <h1 className="display text-2xl font-bold tracking-tight">{title}</h1>
        {description && (
          <p className="mt-1 text-sm text-[var(--color-ink-muted)]">{description}</p>
        )}
      </div>
      {actions}
    </div>
  );
}
