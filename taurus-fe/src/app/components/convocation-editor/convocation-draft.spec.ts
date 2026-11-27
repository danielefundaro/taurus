import { ConvocationRule, EnsembleInstrument, StaffingCoverage, Users } from '../../module';
import { creationRequest, draftOf, draftProblem, emptyDraft, familyShortcuts, memberOptions, personName, rulesOf, staffingProblem, staffingSummary } from './convocation-draft';

const row = (instrumentName: string, required: number, available: number, present?: number): StaffingCoverage => ({ instrumentId: instrumentName.length, instrumentName, required, available, unavailable: 0, missing: 0, present });

describe('convocation draft', () => {
    it('splits the saved criteria by kind and puts them back in the same request', () => {
        const rules: ConvocationRule[] = [
            { type: 'INSTRUMENT', instrumentId: 3, instrumentName: 'Clarinetto' },
            { type: 'USER', userId: 8, name: 'Ada', lastName: 'Riva' },
            { type: 'EXCLUDED_USER', userId: 9, name: 'Ugo', lastName: 'Neri' }
        ];

        const draft = draftOf('SELECTED', rules);

        expect(draft).toEqual({ mode: 'SELECTED', instrumentIds: [3], userIds: [8], excludedUserIds: [9] });
        expect(rulesOf(draft)).toEqual([
            { type: 'INSTRUMENT', instrumentId: 3 },
            { type: 'USER', userId: 8 },
            { type: 'EXCLUDED_USER', userId: 9 }
        ]);
    });

    it('asks a selective convocation for an instrument or a person, within the limit of the server', () => {
        expect(draftProblem(emptyDraft())).toBeUndefined();
        expect(draftProblem({ ...emptyDraft(), mode: 'SELECTED', excludedUserIds: [1] })).toBe('Scegli almeno uno strumento o una persona.');
        expect(draftProblem({ ...emptyDraft(), mode: 'SELECTED', userIds: [1] })).toBeUndefined();
        expect(draftProblem({ ...emptyDraft(), mode: 'SELECTED', userIds: Array.from({ length: 201 }, (_, index) => index + 1) })).toContain('al massimo 200');
    });

    it('checks the quantity of every row of the staffing', () => {
        const line = { instrumentId: 1, instrumentName: 'Tromba' };
        expect(staffingProblem([{ ...line, requiredCount: 2 }])).toBeUndefined();
        expect(staffingProblem([{ ...line, requiredCount: 0 }])).toContain('da 1 a 99');
        expect(staffingProblem([{ ...line, requiredCount: null as unknown as number }])).toContain('da 1 a 99');
        expect(staffingProblem(Array.from({ length: 101 }, (_, index) => ({ ...line, instrumentId: index, requiredCount: 1 })))).toContain('al massimo 100');
    });

    it('leaves the convocation out of a new event that addresses everybody without a staffing', () => {
        expect(creationRequest(emptyDraft(), [])).toBeUndefined();
        expect(creationRequest({ ...emptyDraft(), userIds: [4] }, [{ instrumentId: 1, instrumentName: 'Tromba', requiredCount: 2 }])).toEqual({ mode: 'ALL', rules: [], staffing: [{ instrumentId: 1, requiredCount: 2 }] });
        expect(creationRequest({ ...emptyDraft(), mode: 'SELECTED', userIds: [4] }, [])).toEqual({ mode: 'SELECTED', rules: [{ type: 'USER', userId: 4 }], staffing: [] });
    });

    it('says in words what the staffing lacks', () => {
        expect(staffingSummary([])).toBe('Organico completo');
        expect(staffingSummary([row('Tromba', 2, 3)])).toBe('Organico completo');
        expect(staffingSummary([row('Tromba', 4, 2)])).toBe('Mancano 2 trombe');
        expect(staffingSummary([row('Trombone', 1, 0)])).toBe('Manca 1 trombone');
        expect(staffingSummary([row('Tromba', 2, 0), row('Clarinetto', 3, 2)])).toBe('Mancano 2 trombe e 1 clarinetto');
        // Di un nome composto, o con un plurale incerto, il programma non inventa la forma.
        expect(staffingSummary([row('Clarinetto basso', 2, 0), row('Tromba', 1, 0)])).toBe('Mancano 3 persone: Clarinetto basso (2), Tromba (1)');
        expect(staffingSummary([row('Arco', 2, 0)])).toBe('Mancano 2 persone: Arco (2)');
    });

    it('compares the staffing with who came once the event has started', () => {
        expect(staffingSummary([row('Tromba', 2, 2, 1)])).toBe('Manca 1 tromba');
        expect(staffingSummary([row('Tromba', 2, 0, 2)])).toBe('Organico completo');
    });

    it('offers only the families that have instruments, in the reference order', () => {
        const instruments = [
            { id: 1, name: 'Tromba', family: 'TRUMPETS' },
            { id: 2, name: 'Flauto', family: 'WOODWINDS' },
            { id: 3, name: 'Clarinetto', family: 'WOODWINDS' },
            { id: 4, name: 'Altro' }
        ] as unknown as EnsembleInstrument[];

        const shortcuts = familyShortcuts(instruments);

        expect(shortcuts.every((shortcut) => shortcut.instrumentIds.length > 0)).toBeTrue();
        expect(shortcuts.find((shortcut) => shortcut.instrumentIds.includes(2))?.instrumentIds).toEqual([2, 3]);
        expect(shortcuts.flatMap((shortcut) => shortcut.instrumentIds)).not.toContain(4);
    });

    it('lists the people by last name with the instruments that tell them apart', () => {
        const users = [
            { id: 2, name: 'Ugo', lastName: 'Riva', roles: ['ROLE_USER_EXTERNAL'], instruments: [] },
            { id: 1, name: 'Ada', lastName: 'Neri', roles: ['ROLE_USER'], instruments: [{ name: 'Flauto' }, { name: 'Ottavino' }] }
        ] as unknown as Users[];

        expect(memberOptions(users)).toEqual([
            { id: 1, label: 'Neri Ada', instruments: 'Flauto, Ottavino', external: false },
            { id: 2, label: 'Riva Ugo', instruments: '', external: true }
        ]);
        expect(personName({ name: '', lastName: null })).toBe('Senza nome');
    });
});
