import { ConvocationMode, ConvocationRequest, ConvocationRule, ConvocationRuleRequest, EnsembleInstrument, INSTRUMENT_FAMILY_LABELS, InstrumentFamily, StaffingCoverage, StaffingRequest, Users } from '../../module';

/** Gli stessi limiti del server. */
export const MAX_CONVOCATION_RULES = 200;
export const MAX_STAFFING_ROWS = 100;
export const MAX_REQUIRED_COUNT = 99;

/** I criteri in corso di modifica, divisi come li presenta il riquadro. */
export interface ConvocationDraft {
    mode: ConvocationMode;
    instrumentIds: number[];
    userIds: number[];
    excludedUserIds: number[];
}

export interface StaffingDraftRow {
    instrumentId: number;
    instrumentName: string;
    requiredCount: number;
}

/** Una persona da scegliere, con ciò che aiuta a riconoscerla. */
export interface MemberOption {
    id: number;
    label: string;
    instruments: string;
    external: boolean;
}

export interface FamilyShortcut {
    family: InstrumentFamily;
    label: string;
    instrumentIds: number[];
}

export function emptyDraft(): ConvocationDraft {
    return { mode: 'ALL', instrumentIds: [], userIds: [], excludedUserIds: [] };
}

export function draftOf(mode: ConvocationMode, rules: readonly ConvocationRule[]): ConvocationDraft {
    const ids = (type: ConvocationRule['type']) => rules.filter((rule) => rule.type === type).flatMap((rule) => (type === 'INSTRUMENT' ? rule.instrumentId : rule.userId) ?? []);
    return { mode, instrumentIds: ids('INSTRUMENT'), userIds: ids('USER'), excludedUserIds: ids('EXCLUDED_USER') };
}

export function rulesOf(draft: ConvocationDraft): ConvocationRuleRequest[] {
    return [
        ...draft.instrumentIds.map((instrumentId) => ({ type: 'INSTRUMENT' as const, instrumentId })),
        ...draft.userIds.map((userId) => ({ type: 'USER' as const, userId })),
        ...draft.excludedUserIds.map((userId) => ({ type: 'EXCLUDED_USER' as const, userId }))
    ];
}

/** Che cosa impedisce di salvare i criteri; `undefined` quando sono completi. */
export function draftProblem(draft: ConvocationDraft): string | undefined {
    if (draft.mode === 'SELECTED' && !draft.instrumentIds.length && !draft.userIds.length) return 'Scegli almeno uno strumento o una persona.';
    if (rulesOf(draft).length > MAX_CONVOCATION_RULES) return `I criteri possono essere al massimo ${MAX_CONVOCATION_RULES}.`;
    return undefined;
}

export function staffingOf(rows: readonly StaffingDraftRow[]): StaffingRequest[] {
    return rows.map(({ instrumentId, requiredCount }) => ({ instrumentId, requiredCount }));
}

export function staffingDraft(rows: readonly StaffingCoverage[]): StaffingDraftRow[] {
    return rows.map((row) => ({ instrumentId: row.instrumentId, instrumentName: row.instrumentName, requiredCount: row.required }));
}

export function staffingProblem(rows: readonly StaffingDraftRow[]): string | undefined {
    if (rows.some((row) => !row.requiredCount || row.requiredCount < 1 || row.requiredCount > MAX_REQUIRED_COUNT)) return `Indica da 1 a ${MAX_REQUIRED_COUNT} persone per ogni strumento.`;
    if (rows.length > MAX_STAFFING_ROWS) return `L’organico può avere al massimo ${MAX_STAFFING_ROWS} righe.`;
    return undefined;
}

/** La convocazione di un evento nuovo: assente quando non cambia nulla rispetto a un evento generale. */
export function creationRequest(draft: ConvocationDraft, staffing: readonly StaffingDraftRow[]): ConvocationRequest | undefined {
    if (draft.mode === 'ALL' && staffing.length === 0) return undefined;
    return { mode: draft.mode, rules: draft.mode === 'SELECTED' ? rulesOf(draft) : [], staffing: staffingOf(staffing) };
}

export function memberOptions(users: readonly Users[]): MemberOption[] {
    return users
        .filter((user) => !!user.id)
        .map((user) => ({
            id: user.id,
            label: personName(user),
            instruments: (user.instruments ?? []).flatMap((instrument) => instrument.name ?? []).join(', '),
            external: (user.roles ?? []).includes('ROLE_USER_EXTERNAL')
        }))
        .sort((left, right) => left.label.localeCompare(right.label, 'it'));
}

export function personName(person: { name?: string | null; lastName?: string | null }): string {
    return [person.lastName, person.name].filter((part) => !!part?.trim()).join(' ') || 'Senza nome';
}

/** Le famiglie con almeno uno strumento, nell'ordine dell'organico di riferimento. */
export function familyShortcuts(instruments: readonly EnsembleInstrument[]): FamilyShortcut[] {
    return (Object.keys(INSTRUMENT_FAMILY_LABELS) as InstrumentFamily[])
        .map((family) => ({ family, label: INSTRUMENT_FAMILY_LABELS[family], instrumentIds: instruments.filter((instrument) => instrument.family === family).map((instrument) => instrument.id) }))
        .filter((shortcut) => shortcut.instrumentIds.length > 0);
}

/** Quante persone mancano a una riga: rispetto ai disponibili, e dall'inizio dell'evento rispetto ai presenti. */
export function uncovered(row: StaffingCoverage): number {
    return Math.max(0, row.required - (row.present ?? row.available));
}

/** «Organico completo», «Mancano 2 trombe» oppure, con nomi di più parole, «Mancano 3 persone: Clarinetto basso (2), Corno (1)». */
export function staffingSummary(rows: readonly StaffingCoverage[]): string {
    const gaps = rows.map((row) => ({ name: row.instrumentName.trim(), count: uncovered(row) })).filter((gap) => gap.count > 0);
    if (gaps.length === 0) return 'Organico completo';
    const total = gaps.reduce((sum, gap) => sum + gap.count, 0);
    const verb = total === 1 ? 'Manca' : 'Mancano';
    const spoken = gaps.map((gap) => countedInstrument(gap.name, gap.count));
    if (spoken.every((value) => value !== undefined)) return `${verb} ${joinWords(spoken as string[])}`;
    return `${verb} ${total === 1 ? '1 persona' : `${total} persone`}: ${gaps.map((gap) => `${gap.name} (${gap.count})`).join(', ')}`;
}

/** Il nome di uno strumento con il suo numero, se è una parola sola con il plurale regolare: degli altri non si tira a indovinare. */
function countedInstrument(name: string, count: number): string | undefined {
    const word = name.toLocaleLowerCase('it');
    if (!/^\p{L}{2,}[aeo]$/u.test(word) || /([cg][ao]|[ij]o)$/.test(word)) return undefined;
    if (count === 1) return `1 ${word}`;
    return `${count} ${word.slice(0, -1)}${word.endsWith('a') ? 'e' : 'i'}`;
}

function joinWords(values: string[]): string {
    return values.length === 1 ? values[0] : `${values.slice(0, -1).join(', ')} e ${values.at(-1)}`;
}
