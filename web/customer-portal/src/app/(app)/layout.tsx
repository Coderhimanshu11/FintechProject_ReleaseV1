import type { ReactNode } from 'react';
import { AppShell } from '@/components/shell';
import { AccountProvider } from '@/lib/account';

/** Every route in this group is behind the session guard in AppShell. */
export default function AppLayout({ children }: { children: ReactNode }) {
  return (
    <AccountProvider>
      <AppShell>{children}</AppShell>
    </AccountProvider>
  );
}
