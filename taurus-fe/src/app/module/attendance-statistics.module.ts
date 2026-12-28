/** Le statistiche delle presenze (docs/attendance-statistics-spec.md): conteggi e tassi li calcola il backend. */

export type AttendanceGroup = 'MEMBER' | 'INSTRUMENT' | 'EVENT_TYPE';
export type AttendanceEventType = 'PERFORMANCE' | 'REHEARSAL' | 'OTHER' | 'UNSPECIFIED';

/** I tassi sono frazioni fra 0 e 1, `null` quando il denominatore è zero. */
export interface AttendanceIndicators {
    expected: number;
    answers: number;
    responseRate: number | null;
    registeredEvents: number;
    presences: number;
    attendanceRate: number | null;
    /** Il tasso di presenza si basa su meno di tre eventi con registro. */
    fewEvents: boolean;
    /** Eventi con registro a cui la risposta era «disponibile»: il denominatore dell'affidabilità. */
    available: number;
    availableAbsent: number;
    presentWithoutAvailability: number;
    reliability: number | null;
    unexpectedPresences: number;
}

/** Quanti eventi del periodo hanno il registro delle presenze. */
export interface AttendanceCoverage {
    events: number;
    registered: number;
    unregistered: number;
}

/** Un socio, uno strumento o un tipo di evento; `id` e `label` mancano a chi non suona alcuno strumento. */
export interface AttendanceRow {
    id: number | null;
    label: string | null;
    eventType: AttendanceEventType | null;
    indicators: AttendanceIndicators;
}

export interface AttendanceOverview {
    from: string;
    to: string;
    groupBy: AttendanceGroup;
    /** Falso senza la preparazione degli eventi, che dà il tipo. */
    eventTypesAvailable: boolean;
    coverage: AttendanceCoverage;
    totals: AttendanceIndicators;
    rows: AttendanceRow[];
    page: number;
    size: number;
    totalRows: number;
}

export interface AttendancePersonEvent {
    eventId: number;
    name: string;
    startDate: string;
    eventType: AttendanceEventType;
    expected: boolean;
    answer: 'AVAILABLE' | 'UNAVAILABLE' | null;
    registered: boolean;
    present: boolean;
}

/** Le statistiche di una persona: `userId` e `name` mancano quando sono le proprie. */
export interface AttendancePersonStatistics {
    from: string;
    to: string;
    userId: number | null;
    name: string | null;
    eventTypesAvailable: boolean;
    indicators: AttendanceIndicators;
    events: AttendancePersonEvent[];
}

export interface AttendanceUncoveredEvent {
    eventId: number;
    name: string;
    startDate: string;
    eventType: AttendanceEventType;
}

/** Date ISO, estremi compresi. */
export interface AttendancePeriod {
    from: string;
    to: string;
}

export interface AttendanceFilters extends AttendancePeriod {
    instrumentId?: number | null;
    eventType?: AttendanceEventType | null;
}

/** Pagina e ordinamento delle righe, come li legge il backend: `proprietà,asc` o `proprietà,desc`. */
export interface AttendanceQuery {
    page: number;
    size: number;
    sort: string;
}

export const ATTENDANCE_EVENT_TYPE_LABELS: Record<AttendanceEventType, string> = {
    PERFORMANCE: 'Esibizione o concerto',
    REHEARSAL: 'Prova',
    OTHER: 'Altro evento',
    UNSPECIFIED: 'Non indicato'
};

/** Mostrato al posto di un tasso senza denominatore: uno zero si leggerebbe come un giudizio. */
export const NO_RATE = '—';

const percentage = new Intl.NumberFormat('it-IT', { style: 'percent', maximumFractionDigits: 1 });

export function formatRate(rate: number | null): string {
    return rate === null ? NO_RATE : percentage.format(rate);
}

export function attendanceRowLabel(row: AttendanceRow): string {
    if (row.eventType) return ATTENDANCE_EVENT_TYPE_LABELS[row.eventType];
    return row.label ?? 'Senza strumento';
}

/** «12 eventi su 40 non hanno presenze registrate», come nel file esportato. */
export function attendanceCoverageText({ events, unregistered }: AttendanceCoverage): string {
    if (!events) return 'Nessun evento concluso nel periodo.';
    if (!unregistered) return events === 1 ? 'L’unico evento concluso ha le presenze registrate.' : `Tutti i ${events} eventi conclusi hanno le presenze registrate.`;
    return unregistered === 1 ? `1 evento su ${events} non ha presenze registrate: è escluso dai tassi di presenza.` : `${unregistered} eventi su ${events} non hanno presenze registrate: sono esclusi dai tassi di presenza.`;
}
