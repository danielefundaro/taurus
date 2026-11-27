import { StateEnums } from '../constants';

/** `ALL` si rivolge a tutta l'associazione, `SELECTED` ai soli convocati. */
export type ConvocationMode = 'ALL' | 'SELECTED';
export type ConvocationRuleType = 'INSTRUMENT' | 'USER' | 'EXCLUDED_USER';
export type ConvocationAnswer = 'AVAILABLE' | 'UNAVAILABLE';

export interface ConvocationRuleRequest {
    type: ConvocationRuleType;
    instrumentId?: number;
    userId?: number;
}

export interface StaffingRequest {
    instrumentId: number;
    requiredCount: number;
}

/** Un elenco assente conserva quello salvato, uno vuoto lo azzera. `version` manca soltanto nella creazione. */
export interface ConvocationRequest {
    version?: number;
    mode: ConvocationMode;
    rules?: ConvocationRuleRequest[];
    staffing?: StaffingRequest[];
}

/** Con `sourceOccurrenceId` la modifica vale da quell'occorrenza in poi, altrimenti per tutte quelle future. */
export interface SeriesConvocationRequest extends ConvocationRequest {
    sourceOccurrenceId?: number;
}

export interface ConvocationRule {
    type: ConvocationRuleType;
    instrumentId?: number | null;
    instrumentName?: string | null;
    userId?: number | null;
    name?: string | null;
    lastName?: string | null;
}

export interface ConvocationPerson {
    userId: number;
    name?: string | null;
    lastName?: string | null;
    instrumentId?: number | null;
    instrumentName?: string | null;
}

export interface ConvocationInvitee extends ConvocationPerson {
    /** Strumento scelto dal gestore: il ricalcolo dai criteri non lo cambia. */
    instrumentOverridden: boolean;
    origin: 'INSTRUMENT' | 'USER';
    /** Falso per chi ha lasciato l'associazione ed è ancora nell'elenco salvato. */
    active: boolean;
    answer?: ConvocationAnswer | null;
    respondedAt?: string | null;
    present: boolean;
    invitedAt?: string | null;
    notifiedAt?: string | null;
}

/** Copertura di uno strumento; `present` manca finché l'evento non comincia. */
export interface StaffingCoverage {
    instrumentId: number;
    instrumentName: string;
    required: number;
    available: number;
    unavailable: number;
    missing: number;
    present?: number | null;
}

export interface EventConvocation {
    version: number;
    mode: ConvocationMode;
    rules: ConvocationRule[];
    invitees: ConvocationInvitee[];
    /** Chi si è detto disponibile senza essere convocato. */
    availableNotInvited: ConvocationPerson[];
    /** Chi corrisponde oggi ai criteri e non è convocato. */
    matchingNotInvited: ConvocationPerson[];
    /** Chi è convocato e non corrisponde più ai criteri. */
    invitedNotMatching: ConvocationPerson[];
    staffing: StaffingCoverage[];
}

export interface SeriesConvocation {
    version: number;
    mode: ConvocationMode;
    rules: ConvocationRule[];
    staffing: StaffingCoverage[];
    updatedCount?: number | null;
    keptExceptionCount?: number | null;
}

export interface ConvocationPreview {
    count: number;
    invitees: ConvocationPerson[];
    /** Persone indicate per nome che non vedrebbero l'evento nello stato richiesto. */
    incompatible: ConvocationPerson[];
}

export interface ConvocationPreviewRequest {
    state?: StateEnums;
    rules: ConvocationRuleRequest[];
}
