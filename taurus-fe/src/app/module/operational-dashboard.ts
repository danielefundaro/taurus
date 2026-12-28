export type DashboardResultStatus = 'COMPLETE' | 'PARTIAL';
export type DashboardDomain = 'LEGAL' | 'CALENDAR' | 'CATALOGUE' | 'INVENTORY' | 'FINANCE' | 'NOTIFICATIONS';
export type DashboardSeverity = 'DANGER' | 'WARNING' | 'INFO';

export type DashboardOperationType =
    | 'LEGAL_ACCEPTANCE_REQUIRED'
    | 'CALENDAR_AVAILABILITY_REQUIRED'
    | 'CALENDAR_RESPONSES_MISSING'
    | 'CALENDAR_STAFFING_INCOMPLETE'
    | 'EVENT_PREPARATION_BLOCKED'
    | 'EVENT_PREPARATION_ATTENTION'
    | 'EVENT_FOLLOW_UP_REQUIRED'
    | 'CATALOGUE_UPLOADS_FAILED'
    | 'INVENTORY_DECISION_REQUIRED'
    | 'INVENTORY_DECISIONS_PENDING'
    | 'INVENTORY_SIGNATURE_REQUIRED'
    | 'INVENTORY_RETURNS_PENDING'
    | 'INVENTORY_ASSIGNMENTS_EXPIRING'
    | 'INVENTORY_UNSAFE_ISSUES'
    | 'INVENTORY_LIMITING_ISSUES'
    | 'INVENTORY_ERASURES_PENDING'
    | 'FINANCE_MOVEMENTS_UNRECONCILED'
    | 'FINANCE_EVENTS_OPEN'
    | 'MEMBERSHIP_FEES_OVERDUE'
    | 'NOTIFICATION_DELIVERY_FAILED';

export interface OperationalSummary {
    groupCount: number;
    dangerCount: number;
    warningCount: number;
    infoCount: number;
}

export interface OperationalItem {
    key: string;
    type: DashboardOperationType;
    domain: DashboardDomain;
    severity: DashboardSeverity;
    count: number;
    relatedCount?: number | null;
    title: string;
    description: string;
    dueAt?: string | null;
    actionLabel: string;
    targetPath: string;
}

export interface OperationalDashboard {
    generatedAt: string;
    status: DashboardResultStatus;
    summary: OperationalSummary;
    items: OperationalItem[];
    unavailableDomains: DashboardDomain[];
}

/** Filtri del calendario che il server risolve con la stessa selezione delle righe della dashboard. */
export type DashboardCalendarAttention = 'missing-availability' | 'staffing-incomplete' | 'event-preparation' | 'event-follow-up';

/** Filtro dell'elenco dei brani che il server risolve con la stessa selezione della riga dei caricamenti non riusciti. */
export type DashboardTrackAttention = 'upload-failed';

/** Filtro della scheda Eventi dell'economia: gli eventi contati dalla riga degli importi da saldare. */
export type FinanceEventsAttention = 'open-positions';

export type NotificationDeliveryStatus = 'PENDING' | 'DELIVERED' | 'FAILED' | 'SKIPPED';

export type NotificationDeliveryOrigin = 'OUTBOX' | 'PUSH' | 'REMINDER';

export interface NotificationDeliveryAdmin {
    rowKey: string;
    id: number;
    origin: NotificationDeliveryOrigin;
    source: string;
    operation?: string | null;
    deliveryType: string;
    status: NotificationDeliveryStatus;
    occurredAt: string;
    attempts: number;
    updatedAt: string;
    nextAttemptAt?: string | null;
    errorClass?: string | null;
    skipReason?: string | null;
    eventKeyHash: string;
}

export interface NotificationDeliveryFilters {
    origin?: NotificationDeliveryOrigin | null;
    source?: string | null;
    operation?: string | null;
    from?: string | null;
    to?: string | null;
}
