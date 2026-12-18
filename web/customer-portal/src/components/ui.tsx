'use client';

import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode } from 'react';
import { useId } from 'react';

export function Card({
  title,
  description,
  actions,
  children,
  className = '',
}: {
  title?: string;
  description?: string;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <section
      className={`rounded-xl border border-[var(--color-border)] bg-[var(--color-surface-raised)] p-5 shadow-[var(--shadow-card)] ${className}`}
    >
      {(title || actions) && (
        <header className="mb-4 flex items-start justify-between gap-4">
          <div>
            {title && <h2 className="text-base font-semibold">{title}</h2>}
            {description && (
              <p className="mt-1 text-sm text-[var(--color-ink-muted)]">{description}</p>
            )}
          </div>
          {actions}
        </header>
      )}
      {children}
    </section>
  );
}

/**
 * A headline metric. The label sits above the number in an overline so a row of tiles
 * scans as a table of facts; the optional footer carries context ("2 active loans"),
 * never a second number competing for attention.
 */
export function StatTile({
  label,
  value,
  footer,
  loading = false,
  icon,
}: {
  label: string;
  value: ReactNode;
  footer?: ReactNode;
  loading?: boolean;
  icon?: ReactNode;
}) {
  return (
    <section className="rounded-xl border border-[var(--color-border)] bg-[var(--color-surface-raised)] p-5 shadow-[var(--shadow-card)]">
      <div className="flex items-center justify-between gap-3">
        <p className="overline">{label}</p>
        {icon && (
          <span aria-hidden className="text-[var(--color-ink-muted)]">
            {icon}
          </span>
        )}
      </div>
      {loading ? (
        <Skeleton className="mt-2 h-9 w-32" />
      ) : (
        <p className="display tabular mt-1 text-3xl font-semibold">{value}</p>
      )}
      {footer && <div className="mt-1 text-xs text-[var(--color-ink-muted)]">{footer}</div>}
    </section>
  );
}

type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: 'primary' | 'secondary' | 'danger' | 'ghost';
  loading?: boolean;
};

export function Button({
  variant = 'primary',
  loading = false,
  disabled,
  children,
  className = '',
  ...rest
}: ButtonProps) {
  const styles: Record<string, string> = {
    primary:
      'bg-[var(--color-brand)] text-[var(--color-brand-ink)] shadow-[var(--shadow-card)] hover:brightness-110 active:brightness-95',
    secondary:
      'border border-[var(--color-border)] bg-[var(--color-surface)] hover:bg-[var(--color-surface-sunken)]',
    danger: 'bg-[var(--color-negative)] text-white hover:brightness-110 active:brightness-95',
    ghost: 'hover:bg-[var(--color-surface-sunken)]',
  };
  return (
    <button
      {...rest}
      // Disabled while loading so a double-click cannot submit a payment twice. The
      // idempotency key makes that safe server-side; this makes it not happen at all.
      disabled={disabled || loading}
      aria-busy={loading}
      className={`inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2 text-sm font-medium transition active:scale-[0.99] disabled:cursor-not-allowed disabled:opacity-50 ${styles[variant]} ${className}`}
    >
      {loading && (
        <span
          aria-hidden
          className="h-3.5 w-3.5 animate-spin rounded-full border-2 border-current border-t-transparent"
        />
      )}
      {children}
    </button>
  );
}

export function Field({
  label,
  hint,
  error,
  children,
}: {
  label: string;
  hint?: string;
  error?: string;
  children: (props: { id: string; describedBy: string | undefined }) => ReactNode;
}) {
  const id = useId();
  const hintId = hint ? `${id}-hint` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  const describedBy = [hintId, errorId].filter(Boolean).join(' ') || undefined;

  return (
    <div className="space-y-1.5">
      <label htmlFor={id} className="block text-sm font-medium">
        {label}
      </label>
      {children({ id, describedBy })}
      {hint && !error && (
        <p id={hintId} className="text-xs text-[var(--color-ink-muted)]">
          {hint}
        </p>
      )}
      {error && (
        // role="alert" so a screen reader announces the failure rather than leaving the
        // user to discover it visually.
        <p id={errorId} role="alert" className="text-xs text-[var(--color-negative)]">
          {error}
        </p>
      )}
    </div>
  );
}

export function TextInput({
  invalid,
  className = '',
  ...rest
}: InputHTMLAttributes<HTMLInputElement> & { invalid?: boolean }) {
  return (
    <input
      {...rest}
      aria-invalid={invalid || undefined}
      className={`w-full rounded-lg border bg-[var(--color-surface)] px-3 py-2 text-sm ${
        invalid ? 'border-[var(--color-negative)]' : 'border-[var(--color-border)]'
      } ${className}`}
    />
  );
}

export function Alert({
  tone = 'info',
  title,
  children,
}: {
  tone?: 'info' | 'positive' | 'negative' | 'warning';
  title?: string;
  children: ReactNode;
}) {
  const tones = {
    info: 'border-[var(--color-info)] bg-[var(--color-info-soft)] text-[var(--color-info)]',
    positive:
      'border-[var(--color-positive)] bg-[var(--color-positive-soft)] text-[var(--color-positive)]',
    negative:
      'border-[var(--color-negative)] bg-[var(--color-negative-soft)] text-[var(--color-negative)]',
    warning:
      'border-[var(--color-warning)] bg-[var(--color-warning-soft)] text-[var(--color-warning)]',
  };
  return (
    <div
      // Errors are announced; informational messages are not, so a status update does
      // not interrupt whatever the user is reading.
      role={tone === 'negative' ? 'alert' : 'status'}
      className={`rounded-lg border-l-4 px-4 py-3 text-sm ${tones[tone]}`}
    >
      {title && <p className="font-semibold">{title}</p>}
      <div className={title ? 'mt-1' : ''}>{children}</div>
    </div>
  );
}

/**
 * Status pill. Always carries text — colour alone is not an accessible signal, and
 * "is my payment complete" is not a question to answer with a hue.
 */
export function StatusBadge({ status }: { status: string }) {
  const tone = ((): string => {
    switch (status) {
      case 'COMPLETED':
      case 'ACTIVE':
      case 'PAID':
      case 'VERIFIED':
      case 'APPROVED':
      case 'DELIVERED':
      case 'SENT':
        return 'bg-[var(--color-positive-soft)] text-[var(--color-positive)]';
      case 'FAILED':
      case 'REJECTED':
      case 'OVERDUE':
      case 'DEFAULTED':
      case 'DISBURSEMENT_FAILED':
        return 'bg-[var(--color-negative-soft)] text-[var(--color-negative)]';
      case 'LEDGER_PENDING':
      case 'DISBURSEMENT_PENDING':
      case 'PENDING_REVIEW':
      case 'DUE':
      case 'PARTIAL':
        return 'bg-[var(--color-warning-soft)] text-[var(--color-warning)]';
      default:
        return 'bg-[var(--color-surface-sunken)] text-[var(--color-ink-secondary)]';
    }
  })();
  return (
    <span
      className={`inline-flex items-center gap-1.5 whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-medium ${tone}`}
    >
      {/* The dot restates the tone for fast scanning; the text remains the signal. */}
      <span aria-hidden className="h-1.5 w-1.5 rounded-full bg-current" />
      {status.replace(/_/g, ' ').toLowerCase()}
    </span>
  );
}

export function Skeleton({ className = '' }: { className?: string }) {
  return (
    <div
      aria-hidden
      className={`animate-pulse rounded bg-[var(--color-surface-sunken)] ${className}`}
    />
  );
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="rounded-lg border border-dashed border-[var(--color-border)] px-6 py-10 text-center">
      <p className="font-medium">{title}</p>
      {children && (
        <p className="mt-1 text-sm text-[var(--color-ink-muted)]">{children}</p>
      )}
    </div>
  );
}

/** Wide content scrolls inside its own container; the page body never scrolls sideways. */
export function TableWrap({ children }: { children: ReactNode }) {
  return <div className="overflow-x-auto">{children}</div>;
}
