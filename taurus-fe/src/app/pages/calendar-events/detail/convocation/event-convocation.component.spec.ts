import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { defer, of, Subject, throwError } from 'rxjs';
import { ConvocationReferenceService } from '../../../../components/convocation-editor/convocation-reference.service';
import { StateEnums } from '../../../../constants';
import { ConvocationInvitee, EventConvocation, SeriesConvocation } from '../../../../module';
import { ConfirmService, EventConvocationsService, HANDLED_ERRORS, ToastService } from '../../../../service';
import { EventConvocationComponent } from './event-convocation.component';

const ada: ConvocationInvitee = { userId: 8, name: 'Ada', lastName: 'Riva', instrumentId: 2, instrumentName: 'Clarinetto', instrumentOverridden: false, origin: 'INSTRUMENT', active: true, answer: 'AVAILABLE', present: true };
const ugo: ConvocationInvitee = { userId: 9, name: 'Ugo', lastName: 'Neri', instrumentId: 3, instrumentName: 'Tromba', instrumentOverridden: true, origin: 'USER', active: true, answer: null, present: false };

const view = (changes: Partial<EventConvocation> = {}): EventConvocation => ({
    version: 4,
    mode: 'SELECTED',
    rules: [{ type: 'INSTRUMENT', instrumentId: 2, instrumentName: 'Clarinetto' }],
    invitees: [ada, ugo],
    availableNotInvited: [],
    matchingNotInvited: [],
    invitedNotMatching: [],
    staffing: [{ instrumentId: 3, instrumentName: 'Tromba', required: 3, available: 1, unavailable: 0, missing: 1 }],
    ...changes
});

const conflict = () => throwError(() => new HttpErrorResponse({ status: 409 }));

describe('EventConvocationComponent', () => {
    let fixture: ComponentFixture<EventConvocationComponent>;
    let service: jasmine.SpyObj<EventConvocationsService>;
    let confirm: jasmine.SpyObj<ConfirmService>;
    let toast: jasmine.SpyObj<ToastService>;
    let changed: EventConvocation[];
    let dirty: string[];
    let reloads: number;

    const state = () => fixture.componentInstance as unknown as Record<string, any>;
    const text = () => fixture.nativeElement.textContent.replace(/\s+/g, ' ') as string;
    const button = (label: string) => Array.from(fixture.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find((value) => (value.getAttribute('aria-label') ?? value.textContent)?.trim() === label);

    beforeEach(() => {
        service = jasmine.createSpyObj<EventConvocationsService>('EventConvocationsService', ['replace', 'refresh', 'invite', 'changeInstrument', 'preview', 'getSeries', 'replaceSeries']);
        service.preview.and.returnValue(of({ count: 0, invitees: [], incompatible: [] }));
        service.getSeries.and.returnValue(of({ version: 11, mode: 'ALL', rules: [], staffing: [] } as SeriesConvocation));
        confirm = jasmine.createSpyObj<ConfirmService>('ConfirmService', ['confirmReversible']);
        toast = jasmine.createSpyObj<ToastService>('ToastService', ['success']);
        const instruments = [
            { id: 2, name: 'Clarinetto' },
            { id: 3, name: 'Tromba' }
        ];
        TestBed.configureTestingModule({
            imports: [EventConvocationComponent],
            providers: [
                { provide: EventConvocationsService, useValue: service },
                { provide: ConfirmService, useValue: confirm },
                { provide: ToastService, useValue: toast },
                { provide: ConvocationReferenceService, useValue: { load: () => of({ instruments, members: [] }) } }
            ]
        });
        fixture = TestBed.createComponent(EventConvocationComponent);
        changed = [];
        dirty = [];
        reloads = 0;
        fixture.componentInstance.changed.subscribe((value) => changed.push(value));
        fixture.componentInstance.dirtyChange.subscribe((value) => dirty.push(`${value.unit}:${value.dirty}`));
        fixture.componentInstance.reload.subscribe(() => reloads++);
        fixture.componentRef.setInput('eventId', 42);
        fixture.componentRef.setInput('state', StateEnums.PUBLIC);
    });

    const show = (convocation: EventConvocation, inputs: Record<string, unknown> = {}) => {
        Object.entries({ convocation, ...inputs }).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
        fixture.detectChanges();
    };
    // I riquadri usano la strategia Eager: dopo una modifica diretta del componente serve una nuova rilevazione.
    const render = () => {
        fixture.changeDetectorRef.markForCheck();
        fixture.detectChanges();
    };
    const editCriteria = (instrumentIds: number[]) => {
        state()['changeDraft']({ ...state()['draft'], mode: 'SELECTED', instrumentIds });
        render();
    };
    const editStaffing = (requiredCount: number) => {
        state()['changeStaffing']([{ instrumentId: 3, instrumentName: 'Tromba', requiredCount }]);
        render();
    };

    it('lists the invitees with their answers and the state of the staffing', () => {
        show(view());

        expect(text()).toContain('2 convocati: 1 disponibile, 0 non disponibili, 1 senza risposta.');
        expect(text()).toContain('Riva Ada');
        expect(text()).toContain('Senza risposta');
        expect(text()).toContain('Mancano 2 trombe');
        expect(text()).not.toContain('Non registrata');
    });

    it('shows who came once the event has started', () => {
        show(view({ invitees: [ada, { ...ugo, active: false }] }), { started: true });

        expect(text()).toContain('Presente');
        expect(text()).toContain('Non registrata');
        expect(text()).toContain('Non più attivo');
    });

    it('hides the list of the invitees while the event addresses the whole association', () => {
        show(view({ mode: 'ALL', rules: [], invitees: [], staffing: [] }));

        expect(text()).not.toContain('Nessun convocato');
        expect(text()).toContain('Nessun organico richiesto');
    });

    it('saves the criteria without sending the staffing, which stays as saved', () => {
        show(view());
        expect(button('Salva convocazione')?.disabled).toBeTrue();
        const saved = view({ version: 5, rules: [{ type: 'INSTRUMENT', instrumentId: 3, instrumentName: 'Tromba' }], invitees: [ugo] });
        service.replace.and.returnValue(of(saved));

        editCriteria([3]);
        button('Salva convocazione')!.click();

        const [eventId, request, context] = service.replace.calls.mostRecent().args;
        expect(eventId).toBe(42);
        expect(request).toEqual({ version: 4, mode: 'SELECTED', rules: [{ type: 'INSTRUMENT', instrumentId: 3 }] });
        expect(context?.get(HANDLED_ERRORS)).toEqual(['calendar.convocation.versionConflict']);
        expect(changed).toEqual([saved]);
        expect(dirty).toEqual(['convocazione:true', 'convocazione:false']);
        expect(toast.success).toHaveBeenCalledOnceWith('Convocazione salvata', '1 persona convocata.');
    });

    it('saves the staffing with the saved mode, also while the criteria are still being changed', () => {
        show(view());
        service.replace.and.returnValue(of(view({ version: 5, staffing: [{ instrumentId: 3, instrumentName: 'Tromba', required: 1, available: 1, unavailable: 0, missing: 0 }] })));

        editCriteria([3]);
        editStaffing(1);
        button('Salva organico')!.click();

        expect(service.replace.calls.mostRecent().args[1]).toEqual({ version: 4, mode: 'SELECTED', staffing: [{ instrumentId: 3, requiredCount: 1 }] });
        expect(toast.success).toHaveBeenCalledOnceWith('Organico salvato', 'Organico completo.');
        expect(state()['draft'].instrumentIds).withContext('the criteria keep their changes').toEqual([3]);

        // Il proprio salvataggio non è un conflitto: i criteri si salvano sulla versione appena ottenuta.
        state()['saveCriteria']();
        expect(service.replace.calls.mostRecent().args[1].version).toBe(5);
    });

    it('keeps the changes through a reload and meets the conflict when the same data have changed', () => {
        show(view());
        editCriteria([3]);

        show(view({ version: 9, rules: [{ type: 'USER', userId: 8, name: 'Ada', lastName: 'Riva' }] }));
        expect(state()['draft'].instrumentIds).toEqual([3]);
        service.replace.and.returnValue(conflict());
        state()['saveCriteria']();

        expect(service.replace.calls.mostRecent().args[1].version).toBe(4);
        const request = confirm.confirmReversible.calls.mostRecent().args[0];
        expect(request.consequence).toContain('ai criteri andranno perse');
        request.accept();
        expect(reloads).toBe(1);
        expect(dirty.at(-1)).toBe('convocazione:false');
    });

    it('leaves the other errors to the messages of the application', () => {
        show(view());
        editStaffing(1);
        service.replace.and.returnValue(throwError(() => new HttpErrorResponse({ status: 422 })));
        state()['saveStaffing']();

        expect(confirm.confirmReversible).not.toHaveBeenCalled();
        expect(state()['staffingDirty']).toBeTrue();
    });

    it('goes back to the saved data', () => {
        show(view());
        editCriteria([3]);
        button('Annulla modifiche')!.click();

        expect(state()['draft'].instrumentIds).toEqual([2]);
        expect(dirty).toEqual(['convocazione:true', 'convocazione:false']);
    });

    it('reports who entered or left the criteria and brings the list up to date', () => {
        const entering = [
            { userId: 1, name: 'Eva', lastName: 'Blu' },
            { userId: 2, name: 'Leo', lastName: 'Sala' }
        ];
        show(view({ matchingNotInvited: entering, invitedNotMatching: [ugo] }));
        service.refresh.and.returnValue(of(view({ version: 5 })));

        expect(text()).toContain('2 persone corrispondono ai criteri ma non sono convocate: Blu Eva, Sala Leo.');
        expect(text()).toContain('1 persona è convocata ma non corrisponde più ai criteri: Neri Ugo.');
        button('Aggiorna convocati')!.click();

        expect(service.refresh).toHaveBeenCalledOnceWith(42);
        expect(changed.at(-1)?.version).toBe(5);
    });

    it('names only the first people of a long mismatch', () => {
        const people = Array.from({ length: 7 }, (_, index) => ({ userId: index, name: '', lastName: `P${index}` }));
        show(view({ matchingNotInvited: people }));

        expect(text()).toContain('P0, P1, P2, P3, P4 e altre 2.');
    });

    it('invites who declared themselves available, once the criteria are saved', () => {
        show(view({ availableNotInvited: [{ userId: 5, name: 'Ida', lastName: 'Po', instrumentName: 'Oboe' }] }));
        service.invite.and.returnValue(of(view({ version: 5 })));
        expect(text()).toContain('Disponibili non convocati');
        expect(text()).toContain('Po Ida · Oboe');

        editCriteria([3]);
        expect(button('Convoca Po Ida')?.disabled).toBeTrue();
        expect(text()).toContain('Salva o annulla le modifiche ai criteri');
        state()['discard']('convocazione');
        render();
        button('Convoca Po Ida')!.click();

        expect(service.invite).toHaveBeenCalledOnceWith(42, 5);
        expect(toast.success).toHaveBeenCalledOnceWith('Persona convocata', 'Po Ida ha ricevuto la convocazione.');
    });

    it('changes the instrument of an invitee and gives the choice back to the criteria', () => {
        show(view());
        service.changeInstrument.and.returnValue(of(view({ invitees: [ada, { ...ugo, instrumentId: 2, instrumentName: 'Clarinetto' }] })));

        state()['changeInstrument'](ugo, 3);
        expect(service.changeInstrument).withContext('same instrument').not.toHaveBeenCalled();
        expect(button('Torna allo strumento dei criteri per Riva Ada')).toBeUndefined();
        button('Torna allo strumento dei criteri per Neri Ugo')!.click();

        expect(service.changeInstrument).toHaveBeenCalledOnceWith(42, 9, null);
        expect(toast.success).toHaveBeenCalledOnceWith('Strumento aggiornato', 'Neri Ugo: Clarinetto.');
    });

    it('draws the saved instrument again after a refused change', () => {
        show(view());
        const before = state()['convocation'].invitees[0];
        service.changeInstrument.and.returnValue(throwError(() => new HttpErrorResponse({ status: 422 })));

        state()['changeInstrument'](ada, 3);

        expect(state()['convocation'].invitees[0]).not.toBe(before);
        expect(state()['convocation'].invitees[0]).toEqual(before);
        expect(changed).toEqual([]);
    });

    it('runs one command at a time', () => {
        show(view());
        const pending = new Subject<EventConvocation>();
        let sent = 0;
        service.refresh.and.returnValue(
            defer(() => {
                sent++;
                return pending;
            })
        );
        state()['refresh']();
        state()['refresh']();

        expect(sent).toBe(1);
        pending.next(view());
        pending.complete();
        expect(state()['running']).toBeUndefined();
    });

    describe('on an event of a series', () => {
        const updated = (changes: Partial<SeriesConvocation>) => of({ version: 12, mode: 'SELECTED', rules: [], staffing: [], ...changes } as SeriesConvocation);

        it('extends the criteria to the following events with the staffing saved on this one', () => {
            show(view(), { seriesId: 7 });
            service.replaceSeries.and.returnValue(updated({ updatedCount: 8, keptExceptionCount: 1 }));

            editCriteria([3]);
            expect(button('Convoca solo per questo evento')?.disabled).toBeFalse();
            button('Convoca da questo evento in poi')!.click();

            expect(confirm.confirmReversible).not.toHaveBeenCalled();
            expect(service.replaceSeries.calls.mostRecent().args[0]).toBe(7);
            expect(service.replaceSeries.calls.mostRecent().args[1]).toEqual({
                version: 11,
                mode: 'SELECTED',
                rules: [{ type: 'INSTRUMENT', instrumentId: 3 }],
                staffing: [{ instrumentId: 3, requiredCount: 3 }],
                sourceOccurrenceId: 42
            });
            expect(toast.success).toHaveBeenCalledOnceWith('Serie aggiornata', '8 eventi aggiornati, 1 lasciato come eccezione.');
            expect(reloads).toBe(1);
            expect(dirty.at(-1)).toBe('convocazione:false');
        });

        it('extends the staffing with the saved criteria, after warning about the exceptions', () => {
            show(view(), { seriesId: 7, otherExceptions: 2 });
            service.replaceSeries.and.returnValue(updated({ updatedCount: 1 }));

            editCriteria([3]);
            editStaffing(5);
            button('Salva organico da questo evento in poi')!.click();
            expect(service.replaceSeries).not.toHaveBeenCalled();
            const request = confirm.confirmReversible.calls.mostRecent().args[0];
            expect(request.consequence).toContain('2 occorrenze');
            request.accept();

            expect(service.replaceSeries.calls.mostRecent().args[1]).toEqual({
                version: 11,
                mode: 'SELECTED',
                rules: [{ type: 'INSTRUMENT', instrumentId: 2 }],
                staffing: [{ instrumentId: 3, requiredCount: 5 }],
                sourceOccurrenceId: 42
            });
            expect(toast.success).toHaveBeenCalledOnceWith('Serie aggiornata', '1 evento aggiornato.');
            expect(state()['criteriaDirty']).withContext('the criteria are still to save').toBeTrue();
        });

        it('proposes to reload when the series has changed meanwhile', () => {
            show(view(), { seriesId: 7, otherExceptions: 1 });
            service.replaceSeries.and.returnValue(conflict());
            editStaffing(5);

            state()['saveSeries']('organico');
            confirm.confirmReversible.calls.mostRecent().args[0].accept();
            const reload = confirm.confirmReversible.calls.mostRecent().args[0];
            expect(reload.consequence).toContain('all’organico andranno perse');
            reload.accept();

            expect(reloads).toBe(1);
        });
    });
});
