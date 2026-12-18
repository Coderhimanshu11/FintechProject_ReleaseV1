import { NavLink, Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'

const NAV = [
  { section: 'Overview', items: [
    { to: '/', label: 'Dashboard' },
    { to: '/wallet', label: 'Wallet' },
    { to: '/transactions', label: 'Transactions' },
    { to: '/transfer', label: 'Transfer Money' },
  ]},
  { section: 'Credit', items: [
    { to: '/loans/apply', label: 'Loan Apply' },
    { to: '/loans', label: 'Loan EMI' },
    { to: '/cards', label: 'Cards' },
  ]},
  { section: 'People', items: [
    { to: '/beneficiaries', label: 'Beneficiaries' },
    { to: '/notifications', label: 'Notifications' },
  ]},
  { section: 'Intelligence', items: [
    { to: '/insights', label: 'AI Spending Insights' },
    { to: '/assistant', label: 'AI Chat Assistant' },
  ]},
  { section: 'Account', items: [
    { to: '/profile', label: 'Profile' },
    { to: '/security', label: 'Security Settings' },
    { to: '/documents', label: 'Documents' },
  ]},
]

export default function Layout() {
  const { username, logout } = useAuth()
  const navigate = useNavigate()

  return (
    <div className="flex min-h-screen">
      <aside className="hidden w-60 shrink-0 border-r border-black/10 bg-[#fcfcfb] px-4 py-6 md:block">
        <div className="mb-8 px-2 text-lg font-bold text-[#2a78d6]">Mini FinTech</div>
        <nav className="space-y-5">
          {NAV.map((group) => (
            <div key={group.section}>
              <p className="mb-1 px-2 text-xs font-semibold uppercase tracking-wide text-[#898781]">
                {group.section}
              </p>
              {group.items.map((item) => (
                <NavLink
                  key={item.to}
                  to={item.to}
                  end={item.to === '/' || item.to === '/loans'}
                  className={({ isActive }) =>
                    `block rounded-lg px-2 py-1.5 text-sm ${
                      isActive
                        ? 'bg-[#2a78d6]/10 font-medium text-[#1c5cab]'
                        : 'text-[#52514e] hover:bg-black/5'
                    }`
                  }
                >
                  {item.label}
                </NavLink>
              ))}
            </div>
          ))}
        </nav>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex items-center justify-between border-b border-black/10 bg-[#fcfcfb] px-6 py-3">
          <span className="text-sm text-[#52514e]">
            Signed in as <strong className="text-[#0b0b0b]">{username}</strong>
          </span>
          <button
            onClick={() => { logout(); navigate('/login') }}
            className="rounded-lg border border-black/15 px-3 py-1.5 text-sm text-[#52514e] hover:bg-black/5"
          >
            Log out
          </button>
        </header>
        <main className="flex-1 px-6 py-6">
          <div className="mx-auto max-w-5xl">
            <Outlet />
          </div>
        </main>
      </div>
    </div>
  )
}
