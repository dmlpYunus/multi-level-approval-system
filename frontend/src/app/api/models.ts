import { components } from './schema';

type S = components['schemas'];
/** The generated schemas mark every field optional; the backend always sends them, null where noted. */
type Sent<T> = { [K in keyof T]-?: Exclude<T[K], undefined> };

export type Role = 'TRADER' | 'REQUESTER' | 'APPROVER' | 'ADMIN';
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

/** One labelled fact a request carries: the system sends them in the order they are shown. */
export type Detail = Sent<S['Detail']>;

export type ApprovalView = Omit<Sent<S['ApprovalView']>, 'subject' | 'votes' | 'eligibleApproverIds' | 'status' | 'details'> & {
  subject: { type: string; id: string };
  status: ApprovalStatus;
  details: Detail[];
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
/**
 * One entry of the audit trail. Fields that do not apply to its action are null; a null actor is the engine itself.
 * Every entry carries the request's title, only the one that opens it carries its details; both are null for a request
 * recorded before titles existed.
 */
export type AuditEntryView = Omit<Sent<S['AuditEntryView']>, 'action' | 'subject' | 'actorId' | 'level' | 'requiredApprovals' | 'eligibleApprovers' | 'deadline' | 'verdict' | 'reason' | 'title' | 'details'> & {
  action: AuditAction;
  subject: { type: string; id: string };
  actorId: string | null;
  level: number | null;
  requiredApprovals: number | null;
  eligibleApprovers: number | null;
  deadline: string | null;
  verdict: 'APPROVE' | 'REJECT' | null;
  reason: string | null;
  title: string | null;
  details: Detail[] | null;
};
/** brokenAt is null while the chain is intact; lastHash is null for an empty trail. */
export type ChainCheck = Omit<Sent<S['ChainCheck']>, 'lastHash' | 'brokenAt'> & { lastHash: string | null; brokenAt: number | null };

/** What the requests of one type are called, and the connected system that sends them. */
export type RequestType = Sent<S['RequestTypeView']>;
/**
 * A requester's own request, as the requester sees it: nothing of how it is decided. kind is missing for a type no
 * system sends; decideBy is there only while the request waits for approval.
 */
export type MyRequest = Omit<Sent<S['MyRequestView']>, 'kind' | 'decideBy' | 'status'> & {
  status: ApprovalStatus;
  kind?: string;
  decideBy?: string;
};
