import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, SelectHTMLAttributes } from 'react'

export function Card({ children, className = '' }: { children: ReactNode; className?: string }) {
  return (
    <div className={`rounded-xl border border-black/10 bg-[#fcfcfb] p-5 shadow-sm ${className}`}>
      {children}
    </div>
  )
}

export function PageTitle({ title, subtitle }: { title: string; subtitle?: string }) {
  return (
    <div className="mb-6">
      <h1 className="text-2xl font-semibold text-[#0b0b0b]">{title}</h1>
      {subtitle && <p className="mt-1 text-sm text-[#52514e]">{subtitle}</p>}
    </div>
  )
}

export function Button({
  variant = 'primary',
  className = '',
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: 'primary' | 'secondary' | 'danger' }) {
  const styles = {
    primary: 'bg-[#2a78d6] text-white hover:bg-[#256abf] disabled:bg-[#9ec5f4]',
    secondary: 'border border-black/15 bg-white text-[#0b0b0b] hover:bg-black/5',
    danger: 'bg-[#d03b3b] text-white hover:bg-[#b53232] disabled:opacity-50',
  }[variant]
  return (
    <button
      className={`rounded-lg px-4 py-2 text-sm font-medium transition-colors disabled:cursor-not-allowed ${styles} ${className}`}
      {...props}
    />
  )
}

export function Field({ label, children, error }: { label: string; children: ReactNode; error?: string }) {
  return (
    <label className="block">
      <span className="mb-1 block text-sm font-medium text-[#52514e]">{label}</span>
      {children}
      {error && <span className="mt-1 block text-xs text-[#d03b3b]">{error}</span>}
    </label>
  )
}

const inputClass =
  'w-full rounded-lg border border-black/15 bg-white px-3 py-2 text-sm outline-none focus:border-[#2a78d6] focus:ring-2 focus:ring-[#2a78d6]/20'

export function Input(props: InputHTMLAttributes<HTMLInputElement>) {
  return <input className={inputClass} {...props} />
}

export function Select(props: SelectHTMLAttributes<HTMLSelectElement>) {
  return <select className={inputClass} {...props} />
}

export function Alert({ kind, children }: { kind: 'error' | 'success' | 'info'; children: ReactNode }) {
  const styles = {
    error: 'border-[#d03b3b]/30 bg-[#d03b3b]/5 text-[#a32e2e]',
    success: 'border-[#0ca30c]/30 bg-[#0ca30c]/5 text-[#006300]',
    info: 'border-[#2a78d6]/30 bg-[#2a78d6]/5 text-[#1c5cab]',
  }[kind]
  return <div className={`rounded-lg border px-4 py-3 text-sm ${styles}`}>{children}</div>
}

export function Badge({ children, tone = 'neutral' }: { children: ReactNode; tone?: 'neutral' | 'good' | 'warn' | 'bad' }) {
  const styles = {
    neutral: 'bg-black/5 text-[#52514e]',
    good: 'bg-[#0ca30c]/10 text-[#006300]',
    warn: 'bg-[#fab219]/15 text-[#7a5600]',
    bad: 'bg-[#d03b3b]/10 text-[#a32e2e]',
  }[tone]
  return <span className={`inline-block rounded-full px-2.5 py-0.5 text-xs font-medium ${styles}`}>{children}</span>
}

export function Spinner() {
  return (
    <div className="flex justify-center py-10">
      <div className="h-7 w-7 animate-spin rounded-full border-2 border-[#2a78d6] border-t-transparent" />
    </div>
  )
}

export function EmptyState({ message }: { message: string }) {
  return <p className="py-8 text-center text-sm text-[#898781]">{message}</p>
}

const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' })

export function money(value: number): string {
  return usd.format(value)
}

export function formatDate(iso: string): string {
  return new Date(iso).toLocaleDateString('en-US', { year: 'numeric', month: 'short', day: 'numeric' })
}

export function formatDateTime(iso: string): string {
  return new Date(iso).toLocaleString('en-US', {
    year: 'numeric', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit',
  })
}

export function StatTile({ label, value, hint }: { label: string; value: string; hint?: string }) {
  return (
    <Card>
      <p className="text-sm text-[#52514e]">{label}</p>
      <p className="mt-1 text-2xl font-semibold text-[#0b0b0b]">{value}</p>
      {hint && <p className="mt-1 text-xs text-[#898781]">{hint}</p>}
    </Card>
  )
}
