import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { Bricolage_Grotesque, Public_Sans } from 'next/font/google';
import { AuthProvider } from '@/lib/auth';
import './globals.css';

/*
 * Two faces, two jobs. Public Sans carries the UI: designed for government/financial
 * legibility, with real tabular figures for money columns. Bricolage Grotesque is the
 * display voice — headlines and the wordmark only, so it stays distinctive instead of
 * becoming wallpaper.
 */
const body = Public_Sans({
  subsets: ['latin'],
  variable: '--font-body',
  display: 'swap',
});
const display = Bricolage_Grotesque({
  subsets: ['latin'],
  variable: '--font-display',
  display: 'swap',
});

export const metadata: Metadata = {
  title: 'FinTech — Customer Portal',
  description: 'Accounts, payments, lending and insights.',
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="en" suppressHydrationWarning className={`${body.variable} ${display.variable}`}>
      <head>
        {/*
          Applied before paint so a returning dark-mode user never sees a white flash.
          Inline because any external script would arrive too late to prevent it.
        */}
        <script
          dangerouslySetInnerHTML={{
            __html: `try{var t=localStorage.getItem('theme');if(t)document.documentElement.setAttribute('data-theme',t)}catch(e){}`,
          }}
        />
      </head>
      <body>
        <a
          href="#main"
          className="sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-4 focus:z-50 focus:rounded focus:bg-[var(--color-brand)] focus:px-4 focus:py-2 focus:text-[var(--color-brand-ink)]"
        >
          Skip to content
        </a>
        <AuthProvider>{children}</AuthProvider>
      </body>
    </html>
  );
}
