import { components } from './schema';

type S = components['schemas'];
/** The generated schemas mark every field optional; the backend always sends them, null where noted. */
type Sent<T> = { [K in keyof T]-?: Exclude<T[K], undefined> };

export type Role = 'TRADER' | 'APPROVER' | 'ADMIN';
export type OrderSide = 'BUY' | 'SELL';
export type ApprovalStatus = 'PENDING_APPROVAL' | 'APPROVED' | 'REJECTED' | 'EXPIRED' | 'CANCELLED';
/** An approved order goes on to the exchange, which executes it or not. */
export type OrderStatus = ApprovalStatus | 'EXECUTED' | 'FAILED';

export type UserProfile = Omit<Sent<S['UserProfile']>, 'approvalLevel'> & { approvalLevel: number | null };
export type UserSummary = Omit<Sent<S['UserSummary']>, 'approvalLevel'> & { approvalLevel: number | null };

/** Traders get no level, approval request id; closedAt and decideBy are null when they do not apply. */
export type OrderView = Omit<Sent<S['OrderView']>, 'level' | 'approvalRequestId' | 'decideBy' | 'closedAt' | 'side' | 'status'> & {
  side: OrderSide;
  status: OrderStatus;
  level?: number;
  approvalRequestId?: string;
  decideBy?: string;
  closedAt?: string;
};

export type VoteView = Omit<Sent<S['VoteView']>, 'reason'> & { verdict: 'APPROVE' | 'REJECT'; reason: string | null };

export type ApprovalView = Omit<Sent<S['ApprovalView']>, 'votes' | 'eligibleApproverIds' | 'status'> & {
  status: ApprovalStatus;
  votes: VoteView[] | null;
  eligibleApproverIds: string[] | null;
};

export type ContextSignal = { code: 'RATIO_HIGH' | 'RATIO_USUAL' | 'FIRST_ON_SYMBOL_SIDE' | 'ABOVE_LARGEST' | 'SPLIT_SUSPECT'; tone: 'warn' | 'ok'; values: Record<string, unknown> };

export type RequesterContext = {
  requester: UserSummary | null;
  recent: OrderView[];
  averageAmount: number | null;
  ratio: number | null;
  otherPending: OrderView[];
  signals: ContextSignal[];
};

export type QuorumRule = { type: 'AUTO' | 'COUNT' | 'MAJORITY' | 'ALL'; approvals?: number };
export type PolicyView = { level: number; name: string; policy: { quorum: QuorumRule; timeout: string; otpRequired: boolean; smsEnabled: boolean } };

export type LoginResponse = { accessToken: string; tokenType: string; expiresAt: string; user: UserProfile };
export type PlaceOrder = { symbol: string; side: OrderSide; quantity: number; price: number };

export type AuditAction = NonNullable<S['AuditEntryView']['action']>;
/** One entry of the audit trail. Fields that do not apply to its action are null; a null actor is the engine itself. */
export type AuditEntryView = Omit<Sent<S['AuditEntryView']>, 'action' | 'subject' | 'actorId' | 'level' | 'requiredApprovals' | 'eligibleApprovers' | 'deadline' | 'verdict' | 'reason'> & {
  action: AuditAction;
  subject: { type: string; id: string };
  actorId: string | null;
  level: number | null;
  requiredApprovals: number | null;
  eligibleApprovers: number | null;
  deadline: string | null;
  verdict: 'APPROVE' | 'REJECT' | null;
  reason: string | null;
};
/** brokenAt is null while the chain is intact; lastHash is null for an empty trail. */
export type ChainCheck = Omit<Sent<S['ChainCheck']>, 'lastHash' | 'brokenAt'> & { lastHash: string | null; brokenAt: number | null };
