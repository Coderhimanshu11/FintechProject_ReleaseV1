import { Navigate, Route, Routes } from 'react-router-dom'
import type { ReactNode } from 'react'
import { useAuth } from './auth/AuthContext'
import Layout from './components/Layout'
import Login from './pages/Login'
import Register from './pages/Register'
import Dashboard from './pages/Dashboard'
import Wallet from './pages/Wallet'
import Transactions from './pages/Transactions'
import Transfer from './pages/Transfer'
import LoanApply from './pages/LoanApply'
import LoanEmi from './pages/LoanEmi'
import Cards from './pages/Cards'
import Beneficiaries from './pages/Beneficiaries'
import Notifications from './pages/Notifications'
import Profile from './pages/Profile'
import SecuritySettings from './pages/SecuritySettings'
import Insights from './pages/Insights'
import AiChat from './pages/AiChat'
import Documents from './pages/Documents'

function RequireAuth({ children }: { children: ReactNode }) {
  const { token } = useAuth()
  if (!token) return <Navigate to="/login" replace />
  return <>{children}</>
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/register" element={<Register />} />
      <Route
        element={
          <RequireAuth>
            <Layout />
          </RequireAuth>
        }
      >
        <Route path="/" element={<Dashboard />} />
        <Route path="/wallet" element={<Wallet />} />
        <Route path="/transactions" element={<Transactions />} />
        <Route path="/transfer" element={<Transfer />} />
        <Route path="/loans/apply" element={<LoanApply />} />
        <Route path="/loans" element={<LoanEmi />} />
        <Route path="/cards" element={<Cards />} />
        <Route path="/beneficiaries" element={<Beneficiaries />} />
        <Route path="/notifications" element={<Notifications />} />
        <Route path="/profile" element={<Profile />} />
        <Route path="/security" element={<SecuritySettings />} />
        <Route path="/insights" element={<Insights />} />
        <Route path="/assistant" element={<AiChat />} />
        <Route path="/documents" element={<Documents />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}
