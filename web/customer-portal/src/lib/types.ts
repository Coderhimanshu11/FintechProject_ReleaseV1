/** Wire types. Every amount is minor units — see lib/money.ts for why. */

export type PaymentStatus =
  | 'RECEIVED'
  | 'RISK_APPROVED'
  | 'LEDGER_PENDING'
  | 'POSTED'
  | 'COMPLETED'
  | 'FAILED';

export interface Payment {
  id: string;
  type: 'TRANSFER' | 'DEPOSIT' | 'WITHDRAWAL';
  status: PaymentStatus;
  sourceAccountId: string | null;
  destinationAccountId: string | null;
  amountMinor: number;
  currency: string;
  description: string | null;
  failureReason: string | null;
  ledgerEntryId: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface Balance {
  accountId: string;
  accountNumber: string;
  balanceMinor: number;
  currency: string;
  updatedAt: string;
}

export interface StatementLine {
  postingId: number;
  entryRef: string;
  description: string;
  direction: 'DEBIT' | 'CREDIT';
  amountMinor: number;
  currency: string;
  resultingBalanceMinor: number;
  postedAt: string;
}

export interface StatementPage {
  lines: StatementLine[];
  page: number;
  size: number;
  totalElements: number;
}

export type ApplicationStatus =
  | 'RECEIVED'
  | 'UNDER_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'DISBURSED';

export interface LoanApplication {
  id: string;
  customerId: string;
  principalMinor: number;
  currency: string;
  termMonths: number;
  annualRateBp: number;
  proposedEmiMinor: number;
  status: ApplicationStatus;
  decisionReasonCode: string | null;
  decisionReason: string | null;
  loanId: string | null;
  createdAt: string;
}

export type LoanStatus =
  | 'PENDING_DISBURSEMENT'
  | 'DISBURSEMENT_PENDING'
  | 'ACTIVE'
  | 'CLOSED'
  | 'DEFAULTED'
  | 'WRITTEN_OFF'
  | 'DISBURSEMENT_FAILED';

export interface Loan {
  id: string;
  applicationId: string;
  customerId: string;
  principalMinor: number;
  currency: string;
  annualRateBp: number;
  termMonths: number;
  emiMinor: number;
  outstandingPrincipalMinor: number;
  status: LoanStatus;
  ledgerEntryId: string | null;
  disbursedAt: string | null;
}

export type InstallmentStatus = 'SCHEDULED' | 'DUE' | 'PARTIAL' | 'PAID' | 'OVERDUE';

export interface Installment {
  sequenceNo: number;
  dueDate: string;
  principalMinor: number;
  interestMinor: number;
  totalMinor: number;
  paidMinor: number;
  outstandingMinor: number;
  status: InstallmentStatus;
}

export interface Schedule {
  loanId: string;
  installments: Installment[];
  totalPrincipalMinor: number;
  totalInterestMinor: number;
  totalMinor: number;
}

export interface Notification {
  id: string;
  channel: string;
  category: 'TRANSACTIONAL' | 'SECURITY' | 'MARKETING';
  subject: string | null;
  status: string;
  read: boolean;
  createdAt: string;
}

export interface Customer {
  id: string;
  email: string;
  fullName: string;
  phone: string | null;
  kycStatus: 'NOT_STARTED' | 'PENDING_REVIEW' | 'VERIFIED' | 'REJECTED';
  createdAt: string;
}

export interface KycDocument {
  id: string;
  type: string;
  status: string;
  fileName: string | null;
  uploadedAt: string | null;
}
