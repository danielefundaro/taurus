import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { DialogService } from 'primeng/dynamicdialog';
import { of, throwError } from 'rxjs';
import { CalendarEvents, CalendarEventsCriteria, Page, Users } from '../../module';
import {
    CalendarEventSeriesService,
    CalendarEventsService,
    ConfirmService,
    KeycloakService,
    ListLayout,
    ListLayoutService,
    OperationalDashboardService,
    TenantFeatureService,
    ToastService,
    UsersService
} from '../../service';
import { CalendarEventsComponent } from './calendar-events.component';

interface CalendarState {
    attention?: string;
    attentionDetail: string;
    layout: ListLayout;
    events: CalendarEvents[];
    totalRecords: number;
    loading: boolean;
    dataViewLazyLoadEvent: { first?: number; rows?: number; sortField?: string; sortOrder?: number };
    loadElements(search?: string): void;
    onConvokedOnlyChange(value: boolean): void;
    onEmptyAction(): void;
    convocation(event: Partial<CalendarEvents>): { label: string } | undefined;
    searchTerm: string;
    convokedOnly: boolean;
    emptyHeading: string;
    emptyActionLabel?: string;
}

const page = (content: CalendarEvents[], totalElements = content.length): Page<CalendarEvents> => ({ content, totalElements }) as Page<CalendarEvents>;

describe('CalendarEventsComponent attention filters', () => {
    let getAll: jasmine.Spy;
    let getAttentionEvents: jasmine.Spy;
    let getOwn: jasmine.Spy;

    const create = (attention: string | null, keycloak: object = { isTenantManager: true }, layout: ListLayout = 'grid'): CalendarState => {
        const component = new CalendarEventsComponent(
            { getAll } as unknown as CalendarEventsService,
            {} as CalendarEventSeriesService,
            {} as ToastService,
            {} as DialogService,
            {} as ConfirmService,
            { observe: (_key: string, callback: (value: ListLayout) => void) => callback(layout), set: () => undefined } as unknown as ListLayoutService,
            { snapshot: { queryParamMap: convertToParamMap(attention ? { attention } : {}) } } as unknown as ActivatedRoute,
            { getOwn, getAll: () => of({ content: [] }) } as unknown as UsersService,
            keycloak as KeycloakService,
            { getAttentionEvents } as unknown as OperationalDashboardService,
            { eventConvocationsEnabled: signal(true) } as unknown as TenantFeatureService
        );
        component.ngOnInit();
        return component as unknown as CalendarState;
    };

    beforeEach(() => {
        getAll = jasmine.createSpy('getAll').and.returnValue(of(page([])));
        getAttentionEvents = jasmine.createSpy('getAttentionEvents').and.returnValue(of([]));
        getOwn = jasmine.createSpy('getOwn').and.returnValue(of({ id: 5 } as Users));
    });

    it('pages on the server the events counted by the preparation rows of the dashboard', () => {
        getAttentionEvents.and.returnValue(of([42, 7, 19]));
        getAll.and.returnValue(of(page([{ id: 42 } as CalendarEvents], 3)));
        const state = create('event-preparation');
        state.dataViewLazyLoadEvent = { first: 12, rows: 12, sortField: 'startDate', sortOrder: 1 };

        state.loadElements('prova');

        expect(getAttentionEvents).toHaveBeenCalledOnceWith('event-preparation');
        const criteria = getAll.calls.mostRecent().args[0] as CalendarEventsCriteria;
        expect(criteria.id?.in).toEqual([42, 7, 19]);
        expect(criteria.page).toBe(1);
        expect(criteria.size).toBe(12);
        expect(criteria.name?.contains).toBe('prova');
        // Gli eventi da chiudere sono già passati: nessun filtro di data si aggiunge alla selezione del server.
        expect(criteria.startDate).toBeUndefined();
        expect(state.totalRecords).toBe(3);
        expect(state.events.map((event) => event.id)).toEqual([42]);
    });

    it('reads the event identifiers once and reuses them while paging', () => {
        getAttentionEvents.and.returnValue(of([4]));
        const state = create('event-follow-up');

        state.loadElements();
        state.loadElements();

        expect(getAttentionEvents).toHaveBeenCalledOnceWith('event-follow-up');
        expect(getAll).toHaveBeenCalledTimes(2);
        expect(state.attentionDetail).toBe('Sono mostrati gli eventi conclusi con le attività successive ancora da completare.');
    });

    it('shows an empty list without asking for every event when nothing is counted', () => {
        const state = create('event-preparation');

        state.loadElements();

        // Un filtro id.in vuoto sarebbe ignorato dal server e restituirebbe l'intero calendario.
        expect(getAll).not.toHaveBeenCalled();
        expect(state.events).toEqual([]);
        expect(state.totalRecords).toBe(0);
        expect(state.loading).toBeFalse();
    });

    it('forces the list layout while a filter of the dashboard is applied', () => {
        expect(create('event-preparation').layout).toBe('list');
        expect(create(null).layout).toBe('grid');
    });

    it('ignores attention values that are not offered by the dashboard', () => {
        for (const value of ['toString', 'constructor', 'unknown']) {
            const state = create(value);
            expect(state.attention).withContext(value).toBeUndefined();
            expect(state.attentionDetail).toBe('');
        }
    });

    it('keeps filtering on the client the events the user has not answered yet', () => {
        getAll.and.returnValue(
            of(
                page([
                    { id: 1, state: 'COMPLETE', availableUsers: [{ index: 5 }] } as unknown as CalendarEvents,
                    { id: 2, state: 'PUBLIC', availableUsers: [], unavailableUsers: [] } as unknown as CalendarEvents,
                    { id: 3, state: 'DRAFT' } as unknown as CalendarEvents,
                    { id: 4, state: 'PUBLIC', expectedToRespond: false } as unknown as CalendarEvents
                ])
            )
        );
        const state = create('my-missing-availability');

        state.loadElements();

        expect(getOwn).toHaveBeenCalledTimes(1);
        expect(getAttentionEvents).not.toHaveBeenCalled();
        const criteria = getAll.calls.mostRecent().args[0] as CalendarEventsCriteria;
        expect(criteria.startDate?.greaterThanOrEqual).toBeDefined();
        expect(state.events.map((event) => event.id)).toEqual([2]);
        expect(state.attentionDetail).toBe('Sono mostrati gli eventi futuri a cui devi ancora rispondere.');
    });

    it('asks the server for the events with missing answers or an incomplete staffing', () => {
        getAttentionEvents.and.returnValue(of([4]));
        for (const attention of ['missing-availability', 'staffing-incomplete']) {
            create(attention).loadElements();
            expect(getAttentionEvents.calls.mostRecent().args).toEqual([attention]);
            expect((getAll.calls.mostRecent().args[0] as CalendarEventsCriteria).id?.in).toEqual([4]);
        }
        expect(getOwn).not.toHaveBeenCalled();
        expect(create('staffing-incomplete').attentionDetail).toContain('organico richiesto');
    });

    it('keeps to their own answers who does not manage the association', () => {
        const state = create('missing-availability', { isUser: true });
        getOwn.and.returnValue(throwError(() => new Error('offline')));
        getAll.and.returnValue(of(page([{ id: 2, state: 'PUBLIC' } as unknown as CalendarEvents])));

        state.loadElements();

        expect(state.attention).toBe('my-missing-availability');
        expect(getAttentionEvents).not.toHaveBeenCalled();
        expect(state.events).withContext('without the reader nothing can be missing').toEqual([]);
    });

    it('filters the list and the month by the own convocations', () => {
        const list = create(null, { isUser: true }, 'list');
        list.dataViewLazyLoadEvent = { first: 24, rows: 12, sortField: 'startDate', sortOrder: 1 };
        list.loadElements();
        expect((getAll.calls.mostRecent().args[0] as CalendarEventsCriteria).convokedOnly).toBeUndefined();

        list.onConvokedOnlyChange(true);
        const criteria = getAll.calls.mostRecent().args[0] as CalendarEventsCriteria;
        expect(criteria.convokedOnly).toBeTrue();
        expect(criteria.page).withContext('back to the first page').toBe(0);
        expect(list.emptyHeading).toBe('Nessuna convocazione');
        expect(list.emptyActionLabel).toBe('Mostra tutti gli eventi');
        list.onEmptyAction();
        expect(list.convokedOnly).toBeFalse();
        expect(list.emptyActionLabel).withContext('members do not create events').toBeUndefined();

        const month = create(null, { isUser: true });
        month.onConvokedOnlyChange(true);
        expect((getAll.calls.mostRecent().args[0] as CalendarEventsCriteria).convokedOnly).toBeTrue();
        expect((getAll.calls.mostRecent().args[0] as CalendarEventsCriteria).endDate).toBeDefined();
    });

    it('offers the action that empties a search, or the first event to who manages them', () => {
        const state = create(null, { isTenantManager: true }, 'list');
        expect(state.emptyActionLabel).toBe('Nuovo evento');
        state.searchTerm = 'marcia';
        expect(state.emptyHeading).toBe('Nessun risultato');
        state.onEmptyAction();
        expect(state.searchTerm).toBe('');
        expect(create('event-follow-up').emptyActionLabel).toBeUndefined();
    });

    it('labels the events with the convocation of who reads', () => {
        const member = create(null, { isUser: true });
        expect(member.convocation({ convoked: true, convocationInstrumentName: 'Clarinetto' })?.label).toBe('Convocato · Clarinetto');
        expect(member.convocation({ convoked: false })?.label).toBe('Non convocato');
        expect(create(null).convocation({ convoked: false })).withContext('managers').toBeUndefined();
    });
});
