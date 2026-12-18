export interface AuthResponse {
  token: string
  username: string
  defaultAccountNumber?: string
}

export interface AccountResponse {
  accountNumber: string
  accountType: 'SAVINGS' | 'CURRENT' | 'SYSTEM'
  nickname?: string
  currency: string
  balance: number
  status: 'ACTIVE' | 'FROZEN' | 'CLOSED'
  createdAt: string
}

export interface TransactionResponse {
  reference: string
  type: 'DEPOSIT' | 'WITHDRAWAL' | 'TRANSFER' | 'LOAN_DISBURSEMENT' | 'LOAN_EMI'
  status: string
  sourceAccountNumber?: string
  destinationAccountNumber?: string
  amount: number
  currency: string
  description?: string
  createdAt: string
}

export interface LoanResponse {
  id: number
  accountNumber: string
  principal: number
  annualRatePct: number
  termMonths: number
  monthlyEmi: number
  outstanding: number
  paidMonths: number
  status: 'ACTIVE' | 'CLOSED'
  purpose?: string
  createdAt: string
}

export interface EmiScheduleEntry {
  installmentNo: number
  payment: number
  principalComponent: number
  interestComponent: number
  remainingBalance: number
  paid: boolean
}

export interface CardResponse {
  id: number
  maskedNumber: string
  cardHolder: string
  expiryMonth: number
  expiryYear: number
  cardType: string
  status: 'ACTIVE' | 'FROZEN' | 'CANCELLED'
  linkedAccountNumber: string
  createdAt: string
}

export interface CardIssueResponse {
  card: CardResponse
  fullNumber: string
  cvv: string
}

export interface BeneficiaryResponse {
  id: number
  name: string
  accountNumber: string
  nickname?: string
  createdAt: string
}

export interface NotificationResponse {
  id: number
  title: string
  message: string
  read: boolean
  createdAt: string
}

export interface ProfileResponse {
  username: string
  email: string
  fullName: string
  role: string
  createdAt: string
}

export interface MonthlyFlow {
  month: string
  inflow: number
  outflow: number
}

export interface TypeTotal {
  type: string
  total: number
}

export interface SpendingInsights {
  totalInflow: number
  totalOutflow: number
  net: number
  currency: string
  monthly: MonthlyFlow[]
  outflowByType: TypeTotal[]
  topOutgoing: TransactionResponse[]
  tips: string[]
}

export interface ChatResponse {
  reply: string
  model?: string
  fallback: boolean
}

export interface DocumentResponse {
  id: number
  fileName: string
  contentType?: string
  sizeBytes: number
  category?: string
  createdAt: string
}
