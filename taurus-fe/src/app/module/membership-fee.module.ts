/** Quote associative annuali (docs/membership-fees-spec.md): stati e importi arrivano già calcolati dal backend. */

export type MembershipFeeStatus = 'EXEMPT' | 'OVERPAID' | 'PAID' | 'PARTIALLY_PAID' | 'UNPAID';

export interface MembershipFeeRate {
    id: number;
    name: string;
    amount: number;
    defaultRate: boolean;
    displayOrder: number;
    /** Usata da almeno una posizione: si può rinominare, non eliminare. */
    inUse: boolean;
}

export interface MembershipFeeRateRequest {
    id?: number | null;
    name: string;
    amount: number;
    defaultRate: boolean;
}

export interface MembershipFeePlanTotals {
    positions: number;
    due: number;
    paid: number;
    remaining: number;
    exempt: number;
    overpaid: number;
    fullyPaid: number;
    partiallyPaid: number;
    unpaid: number;
    overdue: number;
}

export interface MembershipFeePlan {
    id: number;
    year: number;
    name: string;
    description?: string | null;
    dueDate: string;
    categoryId: number;
    categoryName: string;
    currency: string;
    rates: MembershipFeeRate[];
    totals: MembershipFeePlanTotals;
    version: number;
}

export interface MembershipFeePlanRequest {
    year: number;
    name: string;
    description?: string | null;
    dueDate: string;
    categoryId: number;
    rates: MembershipFeeRateRequest[];
    version?: number | null;
}

export interface MembershipFeePaymentLink {
    id: number;
    movementId: number;
    bookingDate?: string | null;
    accountName?: string | null;
    amount: number;
}

export interface MembershipFeePosition {
    id: number;
    planId: number;
    userId: number;
    userName: string;
    userActive: boolean;
    rateId: number;
    rateName?: string | null;
    amountDue: number;
    amountOverridden: boolean;
    exempt: boolean;
    due: number;
    paid: number;
    remaining: number;
    status: MembershipFeeStatus;
    overdue: boolean;
    notes?: string | null;
    payments: MembershipFeePaymentLink[];
    version: number;
}

export interface MembershipFeePositionPage {
    items: MembershipFeePosition[];
    totalItems: number;
}

export interface MembershipFeePositionFilters {
    status?: MembershipFeeStatus | null;
    overdue?: boolean | null;
    rateId?: number | null;
    text?: string | null;
    page?: number;
    size?: number;
}

export interface MembershipFeePositionUpdate {
    rateId?: number | null;
    /** Senza importo la posizione deve l'importo della tariffa. */
    amountDue?: number | null;
    exempt: boolean;
    notes?: string | null;
    version?: number | null;
}

/** Un utente senza posizione nel piano, esterni e non attivi compresi. */
export interface MembershipFeeMemberOption {
    id: number;
    name: string;
    active: boolean;
    external: boolean;
}

export interface MembershipFeeAllocation {
    positionId: number;
    amount: number;
}

export interface MembershipFeePaymentRequest {
    requestKey: string;
    accountId: number;
    bookingDate: string;
    description?: string | null;
    documentReference?: string | null;
    allocations: MembershipFeeAllocation[];
}

export interface MembershipFeeLinkRequest {
    movementId: number;
    allocations: MembershipFeeAllocation[];
}

export interface MembershipFeePaymentAllocation {
    id: number;
    positionId: number;
    userId?: number | null;
    userName?: string | null;
    amount: number;
}

export interface MembershipFeePayment {
    movementId: number;
    planId?: number | null;
    planName?: string | null;
    bookingDate: string;
    accountName: string;
    amount: number;
    counterparty?: string | null;
    allocations: MembershipFeePaymentAllocation[];
}

/** Un'entrata ordinaria che si può collegare alle quote. */
export interface MembershipFeeCandidate {
    movementId: number;
    bookingDate: string;
    accountName: string;
    categoryName?: string | null;
    amount: number;
    description?: string | null;
    counterparty?: string | null;
}

/** La posizione dell'utente autenticato, senza conti né note. */
export interface OwnMembershipFee {
    planId: number;
    year: number;
    planName: string;
    dueDate: string;
    rateName?: string | null;
    due: number;
    paid: number;
    remaining: number;
    status: MembershipFeeStatus;
    overdue: boolean;
    paymentDates: string[];
}

/** Le etichette italiane degli stati: «Scaduta» è un'indicazione aggiuntiva, non uno stato. */
export const MEMBERSHIP_FEE_STATUS_LABELS: Record<MembershipFeeStatus, { label: string; severity: 'success' | 'info' | 'warn' | 'danger' | 'secondary' }> = {
    EXEMPT: { label: 'Esente', severity: 'secondary' },
    OVERPAID: { label: 'Versata in eccesso', severity: 'info' },
    PAID: { label: 'Versata', severity: 'success' },
    PARTIALLY_PAID: { label: 'Parziale', severity: 'warn' },
    UNPAID: { label: 'Da versare', severity: 'danger' }
};
